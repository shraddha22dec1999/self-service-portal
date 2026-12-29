# Self Service Portal: BFF

This repository is the **backend for frontend (BFF)** of the self service access portal. It is the
only entry point: the React UI calls only the BFF. The microservices read from each other through
the BFF and send everything else (audit, notifications, provisioning) as events on Kafka. It also
holds the OPA policies and the local Compose stack.

Each microservice is its own repository, checked out next to this one:

| Repository | Port | What it does |
| --- | --- | --- |
| `self-service-portal` (this one) | 8090 on host (`8080` in Compose) | BFF. Checks the SSO token, sets `X-User`, routes to the services, serves screen-shaped aggregates, guards `/internal` |
| `../catalog-service` | 8081 | Catalogues, capability cards and options, Service details (services provided, tools and resources) |
| `../request-service` | 8082 | Requests, approval chain (L1, L2), delegation, cancel, escalation, hands approved requests to provisioning |
| `../provisioning-service` | 8083 | Gives and removes access through connectors, expiry job, publishes approved OPA changes |
| `../audit-service` | 8084 | Append-only hash-chained log, verify, CSV export, counts |
| `../notification-service` | 8085 | Stores notifications per person |
| `../people-service` | 8086 | HR and joiner register, publishes team membership to OPA |
| `../portal-common` | library | Error format, OPA client, BFF client, Kafka event contract and publisher. Installed into Maven, used by every service |
| `../self-service-portal-ui` | 5174 | React UI, one module per microservice |
| `opa` (in this repo) | 8181 | Policies in `opa/` (`approval.rego`, `hierarchy.rego`, `profile.rego`, `data.json`) |
| `kafka` (Compose) | 9092 on host (`kafka:19092` in Compose) | Event bus between the services (single-node, KRaft) |

Java 21, Spring Boot 3.3, Spring Cloud Gateway, Spring for Apache Kafka, Kafka 3.9, PostgreSQL 16,
OPA 1.22.4.

```
Browser ──> BFF ──> catalog / request / provisioning / audit / notification / people
             ▲                     │
             └─── /internal ───────┘   service-to-service reads go back through the BFF
                                       (request -> catalog, request -> audit activity)

Kafka (events, JSON, at least once; consumers drop duplicates by eventId):
  portal.audit                    every service + BFF  ──> audit-service
  portal.audit                    people-service       ──> audit-service
  portal.notifications            request, provisioning ──> notification-service
  portal.provisioning.requested   request-service      ──> provisioning-service
  portal.provisioning.completed   provisioning-service ──> request-service (PROVISIONING -> ACTIVE / FAILED)
  <topic>.DLT                     messages that still fail after 5 retries
services ──> OPA (policy decisions, called directly)
BFF ──> OPA (profile: role, menus, approvers; admin and billing checks; availability)
```

### Service-to-service calls

Services find each other through one setting, `BFF_URL`. Internal endpoints live under
`/internal/...` (and `/api/v1/catalogues/internal/...`). The BFF forwards those only when the
call carries the shared secret `X-Internal-Token` (`INTERNAL_TOKEN`, the same value on the BFF and
every service). Without it the answer is `404`. The BFF removes caller-supplied credentials and
adds its server-side token when forwarding to a service.

Writes between services are Kafka events, not HTTP calls. The topics and payloads are in
`../portal-common` (`events` package and its README). Events are sent after the database commit,
so a rolled-back change never produces one. To watch them locally:

```sh
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:19092 --topic portal.audit --from-beginning
```

## Run the whole application

You need Docker Desktop running and every repository checked out side by side (see the layout
under "Run the backend").

1. **Open the backend repo.** This is the BFF; it holds the Compose file for every service.
   ```sh
   cd ~/Downloads/self-service-portal
   ```

2. **Build and start every backend service.** That's OPA, Kafka, the BFF, and the catalog, request,
   provisioning, audit and notification services. Use the same command again after changing any
   service's code.
   ```sh
   docker compose up --build -d --remove-orphans
   ```

3. **Check they are all up.** Every service should say `Up`.
   ```sh
   docker compose ps
   ```

4. **Check the BFF answers.** It's ready when this returns your role and menus. The first start
   can take about a minute.
   ```sh
   curl -H 'X-User: shraddha' http://localhost:8090/api/v1/me
   ```

5. **Open the UI repo.**
   ```sh
   cd ~/Downloads/self-service-portal-ui
   ```

6. **Install UI dependencies.** You only need this the first time, or after `package.json` changes.
   ```sh
   npm ci
   ```

7. **Start the UI.** Leave this terminal open.
   ```sh
   npm run dev
   ```

8. **Open the portal** at http://127.0.0.1:5174 and pick a person on the sign-in screen.

9. **Stop everything when you're done.**
   - UI: press `Ctrl+C` in the terminal from step 7.
   - Backend:
     ```sh
     cd ~/Downloads/self-service-portal && docker compose down
     ```

**If something looks wrong:**

- **Old menus or catalogues:** OPA is using old policies. Run `docker compose up -d --force-recreate`
  in `self-service-portal`.
- **"Found another Vite dev process":** the UI is already running. Just open http://127.0.0.1:5174.
- **Data disappeared after a restart:** check that the PostgreSQL `postgres-data` volume is still
  present. Avoid `docker compose down -v` when you want to keep PostgreSQL data.

## Run the backend

You need Docker and every repository checked out side by side:

```
Downloads/
  self-service-portal/      <- this repository (BFF)
  portal-common/
  catalog-service/  request-service/  provisioning-service/  audit-service/  notification-service/  people-service/
  self-service-portal-ui/
```

```
docker compose up --build -d
```

Compose builds each service from its sibling folder (with `../portal-common` as an extra build
context), and starts OPA, the BFF and the services. The BFF is available at http://localhost:8090
(set `BFF_PORT` to use another host port). Set `INTERNAL_TOKEN` to override the local
development token.

The Compose stack uses a separate PostgreSQL database for each service, stored in the
`postgres-data` Docker volume. The volume survives container restarts and `docker compose down`;
`docker compose down -v` removes it and permanently deletes the stored data. PostgreSQL is bound
to localhost on port 5432 by default; override `POSTGRES_PORT` if that port is in use. Set
`DB_USER` and `DB_PASSWORD` to override the local development credentials. The BFF is bound to
localhost on port 8090 rather than 8080 to avoid conflicts with common local development servers.
OPA and the individual services remain on the private Compose network.

The first PostgreSQL startup creates the service databases and initializes the tables. The local
Compose stack seeds the four sample catalogues, three request lifecycle examples, and their audit
history when the corresponding databases are empty. Set `DEMO_DATA_ENABLED=false` to disable those
local demo seeds. Existing database records are never replaced by the seeders.

### Render free demo (reduced functionality)

`render.yaml` defines the UI, BFF, six Java services, an authenticated OPA proxy and one free
PostgreSQL database on Render. It uses the `main` branch in each repository.
All public UI and API routes are protected by generated HTTP Basic credentials or a generated
service token; the sample `X-User` picker is still only a demo identity, not SSO.

Render's free plan allows one database, so the six services share it, each in its own schema
(`DB_SCHEMA`: catalog, requests, provisioning, audit, notification, people). Render deletes free databases
30 days after they are created unless they are upgraded; after that the services cannot start until
a new database is attached.

The free plan cannot host the Kafka broker used by the full application. The Blueprint therefore
disables Kafka publishing/listeners. The provisioning hand-over goes over HTTP instead
(`PORTAL_EVENTS_HTTP_TARGETS`: the request service POSTs to provisioning's
`/internal/events/portal.provisioning.requested`, and provisioning POSTs the outcome back), so approved
requests, joiners and leavers still complete. Audit events and notifications are unavailable. OPA
runtime changes are transient and reset when the OPA service sleeps or restarts. This is for test
data only, not production.

To deploy, connect the eight GitHub repositories to Render, create a Blueprint from this repository
and select `render.yaml`. Render generates the Basic Auth and service secrets; keep them in Render
and do not paste them into chat. Everything is in Singapore so the services and database stay in one
Render region. Free instances have limited shared monthly hours and may take about a minute to wake
after inactivity.

### Inspect PostgreSQL

The database is bound to localhost on port 5432. For example, inspect catalogues with:

```
docker compose exec postgres psql -U portal -d catalog
```

Other service databases are named `requests`, `provisioning`, `audit`, and `notification`.

The backend's local mode has no SSO. The standalone React UI sends its selected sample identity as
`X-User`; this mode is for local development only and is not suitable for a shared or production
deployment. The Product sample employees are Shraddha (`shraddha`), Aman (`aman`), Deepesh
(`deepesh`) and Shreya (`shreya`). Manpreet (`manpreet`) is their L1 approver and Amit (`amit`) is
their L2 approver. Team membership and approval roles come from `opa/data.json`.

Without Docker: install the shared library once with `mvn install` in `../portal-common`, start
OPA (`opa run --server --addr=0.0.0.0:8181 opa/`), Kafka on `localhost:9092` (for example
`docker compose up -d kafka`), the BFF with `mvn spring-boot:run` here, and
each service with `mvn spring-boot:run` in its own folder. The defaults already point the services
at the BFF on `http://localhost:8080` and the BFF at the services on ports 8081 to 8085. The
services connect to PostgreSQL on `localhost:5432` by default. Start the Compose `postgres` service
first so it creates the service databases.

## API docs, health and code quality

**Swagger UI:** http://127.0.0.1:8090/swagger-ui.html. One page for the whole portal: pick `bff` or
a service in the list at the top right. Each service publishes its own OpenAPI document
(`/v3/api-docs`, springdoc); the BFF serves them at `/docs/<service>` so the browser never needs
the services' ports. "Try it out" calls go through the BFF, the same way the UI's calls do. In
local mode, fill in `X-User`. `/internal` endpoints are not listed because the BFF blocks them.
Swagger is off under the `sso` profile; set `SWAGGER_ENABLED=false` on the services in production.

**Actuator**, on every service and the BFF:

| Endpoint | What |
| --- | --- |
| `/actuator/health` | Overall status with details: database, disk, and `kafka` (broker reachable, cluster id) |
| `/actuator/health/liveness`, `/actuator/health/readiness` | Probes. Compose healthchecks use readiness, and the BFF starts once every service is ready |
| `/actuator/info` | Build version and time, Java and OS |
| `/actuator/metrics`, `/actuator/prometheus` | Micrometer metrics (HTTP, JVM, Kafka consumer/producer, DB pool), tagged `application=<name>` |

From the host only the BFF's are reachable (http://127.0.0.1:8090/actuator/health). For a service, run:
`docker compose exec request-service curl -s localhost:8082/actuator/health`. Under the `sso` profile
the BFF exposes only `health` and `info`, and shows health details only to signed-in users.
The Kafka health check is not part of readiness: events are best effort, so a broker outage does
not take a service out of rotation.

**SonarQube** (static analysis and test coverage via JaCoCo):

```sh
docker compose --profile sonar up -d sonarqube   # http://127.0.0.1:9000, admin / admin, then change it
# My Account > Security > Generate a "Global Analysis" token, then:
SONAR_TOKEN=squ_... ./sonar-scan.sh               # every repository, UI included
SONAR_TOKEN=squ_... ./sonar-scan.sh request-service
```

`sonar-scan.sh` needs only Docker: Maven and the scanner run in containers on the Compose network.
SonarQube needs about 2 GB of memory. If Docker Desktop has 8 GB or less, stop the portal stack
while scanning (`docker compose stop`), or SonarQube's search engine may be killed mid-scan.
In CI, each repository runs the analysis after its tests when it has a `SONAR_TOKEN` secret and a
`SONAR_HOST_URL` variable (Settings > Secrets and variables > Actions). Without them the step is
skipped. Coverage is low today: most services have only a few unit tests.

## Frontend

The React + TypeScript UI is a separate sibling project in `../self-service-portal-ui/`. It is
organised in one module per microservice and calls only the BFF.

```
npm ci
cp .env.example .env.local
npm run dev          # http://127.0.0.1:5174, /api is proxied to http://localhost:8090
```

Run those commands from `../self-service-portal-ui/`. Set `VITE_GATEWAY_URL` in `.env.local` to
point the UI at a different BFF.

The UI's sample identity picker is not authentication. OIDC can be enabled at the BFF, but
this standalone UI does not yet include an OIDC sign-in flow.

## The main flow

1. `POST /api/v1/requests` as `shraddha`. OPA checks the backup owner. OPA also says who L1 and L2 are for that person.
2. `GET /api/v1/requests?scope=approvals` as `manpreet` shows it. `POST /{id}/decision` approves it.
3. After L2 approves, the request service calls the local provisioning service. Its sample connector records a log entry, and the request becomes `ACTIVE`; audit and notification services record the result. No external system is provisioned by the sample connector.
4. `GET /api/v1/audit/verify` walks the hash chain.

## Joiners and leavers

Both are cards in the Identity & Access catalogue. Only managers (L1 or L2) and platform admins can raise them, and
they go through the normal L1 and L2 approval. Each takes a date: once approved, the request waits as `SCHEDULED`
until that date, or runs straight away if the date is today. When it has run, the request is `COMPLETED`.

- **Onboard a joiner**: name, job title, team and start date. Provisioning adds them to OPA's `people` and to the
  team's members, so they appear in the sign-in list (`GET /api/v1/directory`), and gives them accounts and mailbox,
  baseline groups and MFA.
- **Offboard a leaver**: the employee and their last working day. Provisioning adds them to `platform.leavers`
  (OPA no longer treats them as an employee or an approver), takes them off their teams and revokes every access
  grant they hold (those requests become `REVOKED`). The request service cancels their open requests, moves
  approvals waiting for them to the next approver and tells their L1 manager. A leaver who is signed in is signed out.

## APIs

All paths are under `/api/v1` on the BFF.

| Area | Calls |
| --- | --- |
| Me (BFF) | `GET /me`: id plus the OPA profile (role, teams, L1/L2 approvers, menus, away, billing) |
| Aggregates (BFF) | `GET /bff/catalogues` (catalogues with their cards), `GET /bff/dashboard` (catalogues, my requests, my approvals, my notifications, generation time), `GET /bff/catalogues/{id}/details` (service details, team and roles, integration references, billing if OPA allows), `GET /bff/requests/{id}` (request, audit activity, provisioning jobs, catalogue, requester teams), `GET /bff/audit` (everything for super admins, otherwise only entries about you), `GET /bff/opa` (OPA data, needs the `opa` menu), `PUT /bff/availability/{user}` (`{"away": true}`; approvers for themselves, super admins for any approver; reroutes pending steps) |
| Catalogue | `GET /catalogues`, `GET /catalogues/{id}`, `GET /catalogues/{id}/capabilities/{capId}`, `GET /catalogues/{id}/service-details`, `GET /catalogues/{id}/billing`, `POST /catalogues`, `POST /catalogues/{id}/capabilities`, `PUT /catalogues/{id}/tools`, `PUT /catalogues/{id}/integrations` |
| Requests | `POST /requests`, `GET /requests?scope=mine\|approvals\|decided\|involved\|all`, `GET /requests/{id}`, `GET /requests/{id}/activity`, `POST /requests/{id}/decision`, `POST /requests/{id}/delegate`, `POST /requests/{id}/cancel` |
| Provisioning | `GET /provisioning/jobs?requestId=`, `POST /provisioning/jobs/{id}/retry`, `POST /provisioning/revocations` |
| Audit (super admins only) | `GET /audit`, `GET /audit/verify`, `GET /audit/export`, `GET /analytics/summary`. Other users use `GET /bff/audit` |
| Notifications | `GET /notifications`, `POST /notifications/{id}/read` |

Errors always look like `{ "code": "...", "message": "..." }`. A policy refusal is `403` with the reasons from OPA.
If OPA cannot be reached the answer is `503`. The services never fall back to "allow".

## OPA

`opa/data.json` holds teams, approvers, super admins and which teams see which catalogue.
`opa/approval.rego` holds the rules. `opa/profile.rego` works out each person's role (super admin, L2, L1 or employee), the menus that role gets (`nav` in `data.json`) and whether they see billing (`platform.billing`). Run the tests with `opa test opa -v` and `opa check --strict opa`.
The Compose setup uses the official multi-architecture OPA 1.22.4 image so it runs natively on
both ARM64 and AMD64 hosts.

An approved OPA change is carried by a request with `opaPath` and `opaValue`. When the last
approval comes in, provisioning calls `PUT /v1/data/<opaPath>` on OPA. See the last example in `requests.http`.
This changes OPA's memory. To keep it after a restart, also commit the change to `opa/data.json`
(or serve OPA from a bundle server and have provisioning push there).

## Turn on SSO

Set `SPRING_PROFILES_ACTIVE=sso`, `OIDC_ISSUER_URI=<your identity provider issuer>`, `AUTH_ENABLED=true` and a strong
`INTERNAL_TOKEN` on the BFF (the `sso` profile refuses to start without one), and the same `INTERNAL_TOKEN` on every service.
Every call then needs a valid bearer token, and `X-User` is taken from the `preferred_username` claim
(`AUTH_USER_CLAIM` changes the claim). Anything the browser sends as `X-User` is thrown away.
The other services trust the BFF, so do not publish their ports. Keep them on the private network.

## What is a stub or missing

Read this before going live.

- **External connectors are not configured.** GitHub, Atlassian and cloud operations still use sample connectors. AD group operations update the local PostgreSQL inventory only; they do not call Active Directory, Intune, the workbook or PeopleHub. Replace the local directory adapter with a configured provider before using it for real access.
- **Kafka is a single local broker with no auth.** In production use a managed cluster with TLS/SASL (`spring.kafka.*` settings), set `portal.kafka.replication-factor` to 3, and watch the `.DLT` topics.
- **Events are sent after commit, not through an outbox.** If the broker is down at that moment an audit entry or notification is lost (logged as a warning). The provisioning hand-over is re-sent until it gets a result, so it is not lost.
- **A revocation does not change the request status.** Provisioning publishes `REVOKED`, but requests have no revoked status yet; add one and handle it in `RequestService.onProvisioningCompleted`.
- **Services do not check `X-Internal-Token` themselves.** Only the BFF does. They rely on not being reachable from outside the private network.
- **Notifications are stored, not emailed.** Add a sender in `NotificationEventListener`.
- **Swagger and actuator are open in local mode.** Before production, set `SWAGGER_ENABLED=false`, keep the services' ports private, and scrape `/actuator/prometheus` from inside the network only.
- **Database schema is created by Hibernate** (`ddl-auto: update`). Switch to Flyway before production.
- **Billing data must be configured** before relying on catalogue cost summaries.
- **Local sign-in is a development identity picker, not authentication.** Configure OIDC before exposing the portal beyond localhost.

## Repositories and CI

Each repository has its own `.github/workflows/ci.yml`. The service workflows check out
`<owner>/portal-common` next to the service and install it before building, so create the
`portal-common` repository under the same GitHub owner as the services. This repository's workflow
builds and tests the BFF, checks and tests the policies, and builds the BFF image.
