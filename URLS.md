# Portal URLs (local)

Every address the portal has when it runs locally with Docker Compose (see "Run the whole
application" in [README.md](README.md)). Everything is plain `http://` and bound to `localhost` (127.0.0.1):
there is no HTTPS locally.

## At a glance

| What | URL | Notes |
| --- | --- | --- |
| Portal UI | [http://localhost:5174](http://localhost:5174) | `npm run dev` in `self-service-portal-ui` |
| BFF (all APIs) | [http://localhost:8090](http://localhost:8090) | The only backend port the browser uses |
| Swagger UI (all services) | [http://localhost:8090/swagger-ui.html](http://localhost:8090/swagger-ui.html) | Pick a service in the top-right list |
| BFF health | [http://localhost:8090/actuator/health](http://localhost:8090/actuator/health) | |
| Kafka broker | `localhost:9092` | Not HTTP; for Kafka clients |
| SonarQube (optional) | [http://localhost:9000](http://localhost:9000) | `docker compose --profile sonar up -d sonarqube` |
| H2 consoles (optional) | [http://localhost:18081/h2-console](http://localhost:18081/h2-console) to [http://localhost:18085/h2-console](http://localhost:18085/h2-console) | See [H2 consoles](#h2-database-consoles-optional) |

OPA (port `8181`) and the five services (ports `8081`–`8085`) run only on the Compose network. The browser and
`curl` reach them through the BFF.

## Calling the APIs

Locally there is no sign-in: every API call needs the person in the `X-User` header. Clicking an
API link below opens it in the browser, which cannot send that header, so it answers
`401 NO_USER`. To call an API, use Swagger's "Try it out" (fill in `X-User`) or `curl`. The UI,
Swagger, OpenAPI, actuator, H2 and SonarQube links work from the browser as they are.

```sh
curl -H 'X-User: shraddha' http://localhost:8090/api/v1/me
```

Sample people: `shraddha` (employee), `manpreet` (her L1 approver), `amit` (L2 approver) and
`super_admin_1` / `super_admin_2` (super admins). [requests.http](requests.http) has ready-made
calls.

## Swagger / OpenAPI

| Service | Swagger UI entry | OpenAPI document |
| --- | --- | --- |
| BFF | [http://localhost:8090/swagger-ui.html](http://localhost:8090/swagger-ui.html) | [http://localhost:8090/v3/api-docs](http://localhost:8090/v3/api-docs) |
| catalog-service | same page, pick `catalog-service` | [http://localhost:8090/docs/catalog-service](http://localhost:8090/docs/catalog-service) |
| request-service | same page, pick `request-service` | [http://localhost:8090/docs/request-service](http://localhost:8090/docs/request-service) |
| provisioning-service | same page, pick `provisioning-service` | [http://localhost:8090/docs/provisioning-service](http://localhost:8090/docs/provisioning-service) |
| audit-service | same page, pick `audit-service` | [http://localhost:8090/docs/audit-service](http://localhost:8090/docs/audit-service) |
| notification-service | same page, pick `notification-service` | [http://localhost:8090/docs/notification-service](http://localhost:8090/docs/notification-service) |

"Try it out" calls go through the BFF; fill in `X-User`.

## Actuator

BFF (published on port 8090):

| Endpoint | URL |
| --- | --- |
| Index | [http://localhost:8090/actuator](http://localhost:8090/actuator) |
| Health | [http://localhost:8090/actuator/health](http://localhost:8090/actuator/health) |
| Liveness | [http://localhost:8090/actuator/health/liveness](http://localhost:8090/actuator/health/liveness) |
| Readiness | [http://localhost:8090/actuator/health/readiness](http://localhost:8090/actuator/health/readiness) |
| Info | [http://localhost:8090/actuator/info](http://localhost:8090/actuator/info) |
| Metrics | [http://localhost:8090/actuator/metrics](http://localhost:8090/actuator/metrics) |
| Prometheus | [http://localhost:8090/actuator/prometheus](http://localhost:8090/actuator/prometheus) |

Each service exposes the same endpoints (`health`, `liveness`, `readiness`, `info`, `metrics`,
`prometheus`) on its own port. Those ports are not published by default. With the H2-console overlay
running they are reachable on the host as well:

| Service | Container port | Host URL with the overlay |
| --- | --- | --- |
| catalog-service | 8081 | [http://localhost:18081/actuator/health](http://localhost:18081/actuator/health) |
| request-service | 8082 | [http://localhost:18082/actuator/health](http://localhost:18082/actuator/health) |
| provisioning-service | 8083 | [http://localhost:18083/actuator/health](http://localhost:18083/actuator/health) |
| audit-service | 8084 | [http://localhost:18084/actuator/health](http://localhost:18084/actuator/health) |
| notification-service | 8085 | [http://localhost:18085/actuator/health](http://localhost:18085/actuator/health) |

## API endpoints

All of these go through the BFF on port 8090. The BFF answers the `/api/v1/me`, `/api/v1/directory` and
`/api/v1/bff/...` calls itself and forwards the rest to the service shown. Replace `{id}` with a real id,
for example `REQ-1001` or `app_engg_catalogue`.

### BFF (self-service-portal)

| Method | URL | What it does |
| --- | --- | --- |
| GET | [http://localhost:8090/api/v1/me](http://localhost:8090/api/v1/me) | Your profile: role, menus, approvers (from OPA) |
| GET | [http://localhost:8090/api/v1/directory](http://localhost:8090/api/v1/directory) | Everyone in the portal (sign-in list), with leavers marked, and the teams |
| GET | [http://localhost:8090/api/v1/bff/dashboard](http://localhost:8090/api/v1/bff/dashboard) | Dashboard: catalogues, your requests, approvals, notifications |
| GET | [http://localhost:8090/api/v1/bff/catalogues](http://localhost:8090/api/v1/bff/catalogues) | Catalogues you can see |
| GET | [http://localhost:8090/api/v1/bff/catalogues/{id}/details](http://localhost:8090/api/v1/bff/catalogues/%7Bid%7D/details) | Catalogue details with team and tools |
| GET | [http://localhost:8090/api/v1/bff/requests/{id}](http://localhost:8090/api/v1/bff/requests/%7Bid%7D) | Request screen: the request, its activity, provisioning jobs and approvers |
| GET | [http://localhost:8090/api/v1/bff/audit](http://localhost:8090/api/v1/bff/audit) | Your own slice of the audit trail |
| GET | [http://localhost:8090/api/v1/bff/opa](http://localhost:8090/api/v1/bff/opa) | OPA data (super admins only) |
| PUT | [http://localhost:8090/api/v1/bff/availability/{target}](http://localhost:8090/api/v1/bff/availability/%7Btarget%7D) | Mark an approver away or available |

### Catalogue (catalog-service)

| Method | URL | What it does |
| --- | --- | --- |
| GET | [http://localhost:8090/api/v1/catalogues](http://localhost:8090/api/v1/catalogues) | List catalogues |
| GET | [http://localhost:8090/api/v1/catalogues/{id}](http://localhost:8090/api/v1/catalogues/%7Bid%7D) | One catalogue |
| GET | [http://localhost:8090/api/v1/catalogues/{id}/capabilities/{capId}](http://localhost:8090/api/v1/catalogues/%7Bid%7D/capabilities/%7BcapId%7D) | One capability |
| GET | [http://localhost:8090/api/v1/catalogues/{id}/service-details](http://localhost:8090/api/v1/catalogues/%7Bid%7D/service-details) | Service details |
| GET | [http://localhost:8090/api/v1/catalogues/{id}/billing](http://localhost:8090/api/v1/catalogues/%7Bid%7D/billing) | Billing |
| POST | [http://localhost:8090/api/v1/catalogues](http://localhost:8090/api/v1/catalogues) | Create a catalogue |
| POST | [http://localhost:8090/api/v1/catalogues/{id}/capabilities](http://localhost:8090/api/v1/catalogues/%7Bid%7D/capabilities) | Add a capability |
| PUT | [http://localhost:8090/api/v1/catalogues/{id}/tools](http://localhost:8090/api/v1/catalogues/%7Bid%7D/tools) | Replace the tool list |

### Requests (request-service)

| Method | URL | What it does |
| --- | --- | --- |
| POST | [http://localhost:8090/api/v1/requests](http://localhost:8090/api/v1/requests) | Raise a request |
| GET | [http://localhost:8090/api/v1/requests?scope=mine](http://localhost:8090/api/v1/requests?scope=mine) | List requests. `scope`: `mine`, `approvals`, `decided`, `involved`, `all` (super admins) |
| GET | [http://localhost:8090/api/v1/requests/{id}](http://localhost:8090/api/v1/requests/%7Bid%7D) | One request |
| GET | [http://localhost:8090/api/v1/requests/{id}/activity](http://localhost:8090/api/v1/requests/%7Bid%7D/activity) | Its audit trail |
| POST | [http://localhost:8090/api/v1/requests/{id}/decision](http://localhost:8090/api/v1/requests/%7Bid%7D/decision) | Approve or reject |
| POST | [http://localhost:8090/api/v1/requests/{id}/delegate](http://localhost:8090/api/v1/requests/%7Bid%7D/delegate) | Delegate your approval |
| POST | [http://localhost:8090/api/v1/requests/{id}/cancel](http://localhost:8090/api/v1/requests/%7Bid%7D/cancel) | Cancel your request |

### Provisioning (provisioning-service)

| Method | URL | What it does |
| --- | --- | --- |
| GET | [http://localhost:8090/api/v1/provisioning/jobs?requestId={id}](http://localhost:8090/api/v1/provisioning/jobs?requestId=%7Bid%7D) | Jobs for a request |
| POST | [http://localhost:8090/api/v1/provisioning/jobs/{id}/retry](http://localhost:8090/api/v1/provisioning/jobs/%7Bid%7D/retry) | Retry a failed job |
| POST | [http://localhost:8090/api/v1/provisioning/revocations](http://localhost:8090/api/v1/provisioning/revocations) | Revoke access |

### Audit and analytics (audit-service, admins only)

| Method | URL | What it does |
| --- | --- | --- |
| GET | [http://localhost:8090/api/v1/audit](http://localhost:8090/api/v1/audit) | Search. Optional `actor`, `requestId`, `from`, `to` (ISO date-time) |
| GET | [http://localhost:8090/api/v1/audit/verify](http://localhost:8090/api/v1/audit/verify) | Check the audit chain is intact |
| GET | [http://localhost:8090/api/v1/audit/export](http://localhost:8090/api/v1/audit/export) | Download as CSV |
| GET | [http://localhost:8090/api/v1/analytics/summary](http://localhost:8090/api/v1/analytics/summary) | Summary figures |

Other people get `403`. They see their own entries through `/api/v1/bff/audit`.

### Notifications (notification-service)

| Method | URL | What it does |
| --- | --- | --- |
| GET | [http://localhost:8090/api/v1/notifications](http://localhost:8090/api/v1/notifications) | Your notifications |
| POST | [http://localhost:8090/api/v1/notifications/{id}/read](http://localhost:8090/api/v1/notifications/%7Bid%7D/read) | Mark one as read |

### Internal (service-to-service only)

The BFF forwards these only with the shared `X-Internal-Token`; otherwise it answers `404`.

| Method | URL | Used by |
| --- | --- | --- |
| GET | [http://localhost:8090/api/v1/catalogues/internal/{id}](http://localhost:8090/api/v1/catalogues/internal/%7Bid%7D) | request-service, reading a catalogue |
| GET | [http://localhost:8090/internal/audit?requestId={id}](http://localhost:8090/internal/audit?requestId=%7Bid%7D) | request-service, reading a request's history |
| POST | [http://localhost:8090/api/v1/requests/internal/reroute](http://localhost:8090/api/v1/requests/internal/reroute) | BFF, after an approver's availability changes (re-asks OPA who approves) |

## H2 database consoles (optional)

Start the stack with the overlay (this resets the in-memory data):

```sh
docker compose -f docker-compose.yml -f docker-compose.h2-console.yml up --build -d
```

| Service | Console | JDBC URL |
| --- | --- | --- |
| catalog-service | [http://localhost:18081/h2-console](http://localhost:18081/h2-console) | `jdbc:h2:mem:catalog;DB_CLOSE_DELAY=-1` |
| request-service | [http://localhost:18082/h2-console](http://localhost:18082/h2-console) | `jdbc:h2:mem:requests;DB_CLOSE_DELAY=-1` |
| provisioning-service | [http://localhost:18083/h2-console](http://localhost:18083/h2-console) | `jdbc:h2:mem:provisioning;DB_CLOSE_DELAY=-1` |
| audit-service | [http://localhost:18084/h2-console](http://localhost:18084/h2-console) | `jdbc:h2:mem:audit;DB_CLOSE_DELAY=-1` |
| notification-service | [http://localhost:18085/h2-console](http://localhost:18085/h2-console) | `jdbc:h2:mem:notification;DB_CLOSE_DELAY=-1` |

User `sa`, empty password. The service's own Swagger UI is also reachable there, for example
[http://localhost:18081/swagger-ui.html.](http://localhost:18081/swagger-ui.html.)

## Inside the Compose network

What the containers use to reach each other (not reachable from the host):

| Service | Address |
| --- | --- |
| BFF | `http://bff:8080` |
| catalog-service | `http://catalog-service:8081` |
| request-service | `http://request-service:8082` |
| provisioning-service | `http://provisioning-service:8083` |
| audit-service | `http://audit-service:8084` |
| notification-service | `http://notification-service:8085` |
| OPA | `http://opa:8181` |
| Kafka | `kafka:19092` |
