# Self Service Portal: microservices

Backend for the self service access portal: catalogues, requests, two-level approval,
automatic provisioning, a tamper-evident audit log and notifications. Open Policy Agent (OPA)
decides who may do what, so rules live in policy files and data, not in Java.

Java 21, Spring Boot 3.3, H2 in-memory, OPA 1.22.4. Maven multi-module.

## Services

| Service | Internal port | What it does |
| --- | --- | --- |
| `gateway` | 8090 on host (`8080` in Compose) | Only entry point. Checks the SSO token, sets `X-User`, routes to the services, blocks `/internal` |
| `catalog-service` | 8081 | Catalogues, capability cards and options, Service details (services provided, tools and resources) |
| `request-service` | 8082 | Requests, approval chain (L1, L2), delegation, cancel, escalation, hands approved requests to provisioning |
| `provisioning-service` | 8083 | Gives and removes access through connectors, expiry job, publishes approved OPA changes |
| `audit-service` | 8084 | Append-only hash-chained log, verify, CSV export, counts |
| `notification-service` | 8085 | Stores notifications per person |
| `opa` | 8181 | Policies in `opa/` (`approval.rego`, `hierarchy.rego`, `data.json`) |

`portal-common` holds what every service shares: error format, OPA client, audit and notification sender.

```
Browser ──> gateway ──> catalog / request / provisioning / audit / notification
                              │            │
                              └── OPA ◄────┘   request ──> provisioning ──> connector
                                               every step ──> audit + notification
```

## Run the backend

You need Docker.

```
docker compose up --build -d
```

Compose starts OPA, the gateway and the backend services. The gateway is available at
http://localhost:8090.

The Compose stack uses one H2 in-memory database per service. Requests, notifications and audit
events are cleared when the corresponding service restarts. The gateway is bound to localhost on
port 8090 rather than 8080 to avoid conflicts with common local development servers. OPA and the
individual services remain on the private Compose network.

### Inspect H2 databases (local development only)

The H2 web console is disabled by default. To enable it for local inspection, apply the optional
overlay. It enables H2's `web-allow-others` setting because Docker-forwarded browser traffic is
treated as remote by H2, while each published service port remains bound to localhost only:

```
docker compose -f docker-compose.yml -f docker-compose.h2-console.yml up --build -d
```

This recreates the services, so their in-memory databases are reset. Open the console for the
service you want to inspect:

| Service | Console URL | JDBC URL |
| --- | --- | --- |
| Catalogue | http://127.0.0.1:18081/h2-console | `jdbc:h2:mem:catalog;DB_CLOSE_DELAY=-1` |
| Requests | http://127.0.0.1:18082/h2-console | `jdbc:h2:mem:requests;DB_CLOSE_DELAY=-1` |
| Provisioning | http://127.0.0.1:18083/h2-console | `jdbc:h2:mem:provisioning;DB_CLOSE_DELAY=-1` |
| Audit | http://127.0.0.1:18084/h2-console | `jdbc:h2:mem:audit;DB_CLOSE_DELAY=-1` |
| Notifications | http://127.0.0.1:18085/h2-console | `jdbc:h2:mem:notification;DB_CLOSE_DELAY=-1` |

Use user `sa` and leave the password blank. Useful schema queries:

The H2 login page may prefill `jdbc:h2:~/test`. Replace it with the service-specific JDBC URL
from the table above. Leaving the default makes H2 look for a file database under the container's
home directory (`/home/app/test`) instead of connecting to the portal's in-memory database.

```sql
SELECT TABLE_NAME
FROM INFORMATION_SCHEMA.TABLES
WHERE TABLE_SCHEMA = 'PUBLIC'
ORDER BY TABLE_NAME;

SELECT TABLE_NAME, COLUMN_NAME, DATA_TYPE
FROM INFORMATION_SCHEMA.COLUMNS
WHERE TABLE_SCHEMA = 'PUBLIC'
ORDER BY TABLE_NAME, ORDINAL_POSITION;
```

When finished, return to the normal Compose configuration:

```
docker compose -f docker-compose.yml up -d
```

Do not expose the H2 console beyond localhost or enable it in a shared/production environment.

The backend's local mode has no SSO. The standalone React UI sends its selected sample identity as
`X-User`; this mode is for local development only and is not suitable for a shared or production
deployment. The App Engg sample employees are Shraddha (`shraddha`), Aman (`aman`), Deepesh
(`deepesh`) and Shreya (`shreya`). Their L1/L2 approvers and the other sample identities come
from `opa/data.json`.

Without Docker, start OPA (`opa run --server --addr=0.0.0.0:8181 opa/`) and each Spring Boot
service in its own terminal with `mvn -pl services/<name> -am spring-boot:run`. The default
Spring profile uses an in-memory H2 database. Set the gateway's `server.port` to `8090` so it
does not conflict with applications already using `8080`.

## Frontend

The React + TypeScript UI is a separate sibling project in `../self-service-portal-ui/`. The
backend repository's existing `frontend/` directory is not used by Compose.

```
npm ci
cp .env.example .env.local
npm run dev          # http://127.0.0.1:5174, /api is proxied to http://localhost:8090
```

Run those commands from `../self-service-portal-ui/`. Set `VITE_GATEWAY_URL` in `.env.local` to
point the UI at a different gateway.

The UI's sample identity picker is not authentication. OIDC can be enabled at the gateway, but
this standalone UI does not yet include an OIDC sign-in flow.

## The main flow

1. `POST /api/v1/requests` as `shraddha`. OPA checks the backup owner. OPA also says who L1 and L2 are for that person.
2. `GET /api/v1/requests?scope=approvals` as `sol_engg_lead` shows it. `POST /{id}/decision` approves it.
3. After L2 approves, the request service calls the local provisioning service. Its sample connector records a log entry, and the request becomes `ACTIVE`; audit and notification services record the result. No external system is provisioned by the sample connector.
4. `GET /api/v1/audit/verify` walks the hash chain.

## APIs

All paths are under `/api/v1` on the gateway.

| Area | Calls |
| --- | --- |
| Me | `GET /me` |
| Catalogue | `GET /catalogues`, `GET /catalogues/{id}`, `GET /catalogues/{id}/capabilities/{capId}`, `GET /catalogues/{id}/service-details`, `POST /catalogues`, `POST /catalogues/{id}/capabilities`, `PUT /catalogues/{id}/tools` |
| Requests | `POST /requests`, `GET /requests?scope=mine\|approvals\|decided`, `GET /requests/{id}`, `GET /requests/{id}/activity`, `POST /requests/{id}/decision`, `POST /requests/{id}/delegate`, `POST /requests/{id}/cancel` |
| Provisioning | `GET /provisioning/jobs?requestId=`, `POST /provisioning/jobs/{id}/retry`, `POST /provisioning/revocations` |
| Audit | `GET /audit`, `GET /audit/verify`, `GET /audit/export`, `GET /analytics/summary` |
| Notifications | `GET /notifications`, `POST /notifications/{id}/read` |

Errors always look like `{ "code": "...", "message": "..." }`. A policy refusal is `403` with the reasons from OPA.
If OPA cannot be reached the answer is `503`. The services never fall back to "allow".

## OPA

`opa/data.json` holds teams, approvers, super admins and which teams see which catalogue.
`opa/approval.rego` holds the rules. Run the tests with `opa test opa -v` and `opa check --strict opa`.
The Compose setup uses the official multi-architecture OPA 1.22.4 image so it runs natively on
both ARM64 and AMD64 hosts.

An approved OPA change is carried by a request with `opaPath` and `opaValue`. When the last
approval comes in, provisioning calls `PUT /v1/data/<opaPath>` on OPA. See the last example in `requests.http`.
This changes OPA's memory. To keep it after a restart, also commit the change to `opa/data.json`
(or serve OPA from a bundle server and have provisioning push there).

## Turn on SSO

Set `SPRING_PROFILES_ACTIVE=sso`, `OIDC_ISSUER_URI=<your identity provider issuer>` and `AUTH_ENABLED=true` on the gateway.
Every call then needs a valid bearer token, and `X-User` is taken from the `preferred_username` claim
(`AUTH_USER_CLAIM` changes the claim). Anything the browser sends as `X-User` is thrown away.
The other services trust the gateway, so do not publish their ports. Keep them on the private network.

## What is a stub or missing

Read this before going live.

- **Connectors only write a log line.** `provisioning-service/.../Connectors.java`. Put the real call to GitHub, Microsoft Graph, Atlassian or your cloud IAM in `grant` and `revoke`.
- **REST between services, not Kafka.** `EventPublisher` is the one place to change when you add Kafka.
- **Notifications are stored, not emailed.** Add a sender in `NotificationController`.
- **Database schema is created by Hibernate** (`ddl-auto: update`). Switch to Flyway before production.
- **Billing and cost, and team and role listing for Service details** are not built. Only services provided and tools and resources are.
- **`/me` returns the user id only.** Add role and menus from OPA when the UI needs them.
- **Seed data** in `catalog-service/.../SeedData.java` is sample data. Delete it when you load real catalogues.
- **Local sign-in is a development identity picker, not authentication.** Configure OIDC before exposing the portal beyond localhost.

## Import into GitHub

```
cd self-service-portal
git init -b main
git add .
git commit -m "Initial commit: self service portal microservices"
gh repo create <your-org>/self-service-portal --private --source . --push
```

Or create an empty repository on github.com and run the `git remote add origin ...` and `git push -u origin main` lines it shows.
The workflow in `.github/workflows/ci.yml` then builds, tests the services and the policies, and builds the images.
