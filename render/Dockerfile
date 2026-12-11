# The whole portal in one image, for the Render demo: UI (nginx), BFF, the five services and OPA.
# Only nginx is published (on $PORT); everything else listens on 127.0.0.1 inside the container.
#
# Build from the root of this repository. The other repositories are cloned from GitHub at GIT_REF:
#   docker build -f render/Dockerfile -t ssp-render .
# To build from local checkouts instead, override the source stages:
#   docker build -f render/Dockerfile -t ssp-render \
#     --build-context portal-common=../portal-common \
#     --build-context catalog-service=../catalog-service \
#     --build-context request-service=../request-service \
#     --build-context provisioning-service=../provisioning-service \
#     --build-context audit-service=../audit-service \
#     --build-context notification-service=../notification-service \
#     --build-context self-service-portal-ui=../self-service-portal-ui .

ARG GIT_REF=feature/updateSelfServicePortal
ARG GIT_BASE=https://github.com/shraddha22dec1999

FROM alpine:3.22 AS clone
ARG GIT_REF
ARG GIT_BASE
RUN apk add --no-cache git
RUN for repo in portal-common catalog-service request-service provisioning-service audit-service \
        notification-service self-service-portal-ui; do \
        git clone -q --depth 1 --branch "$GIT_REF" "$GIT_BASE/$repo.git" "/src/$repo" || exit 1; \
    done

FROM scratch AS portal-common
COPY --from=clone /src/portal-common /
FROM scratch AS catalog-service
COPY --from=clone /src/catalog-service /
FROM scratch AS request-service
COPY --from=clone /src/request-service /
FROM scratch AS provisioning-service
COPY --from=clone /src/provisioning-service /
FROM scratch AS audit-service
COPY --from=clone /src/audit-service /
FROM scratch AS notification-service
COPY --from=clone /src/notification-service /
FROM scratch AS self-service-portal-ui
COPY --from=clone /src/self-service-portal-ui /

FROM maven:3.9-eclipse-temurin-21 AS java
WORKDIR /build
COPY --from=portal-common pom.xml portal-common/pom.xml
COPY --from=portal-common src portal-common/src
RUN mvn -B -q -f portal-common/pom.xml -DskipTests install
COPY --from=catalog-service pom.xml catalog-service/pom.xml
COPY --from=catalog-service src catalog-service/src
COPY --from=request-service pom.xml request-service/pom.xml
COPY --from=request-service src request-service/src
COPY --from=provisioning-service pom.xml provisioning-service/pom.xml
COPY --from=provisioning-service src provisioning-service/src
COPY --from=audit-service pom.xml audit-service/pom.xml
COPY --from=audit-service src audit-service/src
COPY --from=notification-service pom.xml notification-service/pom.xml
COPY --from=notification-service src notification-service/src
COPY pom.xml self-service-portal/pom.xml
COPY src self-service-portal/src
RUN mkdir /jars && for app in catalog-service request-service provisioning-service audit-service \
        notification-service self-service-portal; do \
        mvn -B -q -f "$app/pom.xml" -DskipTests package && cp "$app/target/$app.jar" /jars/ || exit 1; \
    done

FROM node:22-alpine AS ui
WORKDIR /ui
COPY --from=self-service-portal-ui package.json package-lock.json ./
RUN npm ci
COPY --from=self-service-portal-ui index.html vite.config.ts tsconfig.json tsconfig.app.json tsconfig.node.json ./
COPY --from=self-service-portal-ui src src
ENV VITE_DEMO_LIMITED=true
RUN npm run build

FROM openpolicyagent/opa:1.22.4-static AS opa

FROM eclipse-temurin:21-jre-alpine
RUN apk add --no-cache bash nginx apache2-utils gettext \
    && adduser -D -H -u 1001 app
COPY --from=opa /opa /usr/local/bin/opa
COPY opa/*.rego opa/data.json /policies/
COPY --from=java /jars /app/
COPY --from=ui /ui/dist /usr/share/portal-ui
COPY render/nginx.conf.template /etc/portal/nginx.conf.template
COPY render/start.sh /usr/local/bin/start-portal
RUN chmod +x /usr/local/bin/start-portal
USER app
ENV PORT=10000
EXPOSE 10000
ENTRYPOINT ["/usr/local/bin/start-portal"]
