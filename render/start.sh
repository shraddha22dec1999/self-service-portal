#!/bin/bash
# Starts OPA, the five services, the BFF and nginx in one container. If any of them stops, the
# others are stopped too and the container exits, so the platform restarts it.
set -euo pipefail

: "${PORTAL_ACCESS_USERNAME:?PORTAL_ACCESS_USERNAME is required}"
: "${PORTAL_ACCESS_PASSWORD:?PORTAL_ACCESS_PASSWORD is required}"

# Shared secret for service-to-BFF /internal calls. Nothing outside the container needs it.
export INTERNAL_TOKEN="${INTERNAL_TOKEN:-$(head -c 32 /dev/urandom | od -An -tx1 | tr -d ' \n')}"
# There is no Kafka broker in this image: audit, notifications and automatic provisioning are off.
export KAFKA_ENABLED="${KAFKA_ENABLED:-false}"
# Every Spring app listens on its default port, on loopback only.
export SERVER_ADDRESS=127.0.0.1

# Six JVMs share the container's memory. Override JAVA_HEAP / JAVA_EXTRA_OPTS if the plan has more.
JAVA_OPTS=(-Xms16m "-Xmx${JAVA_HEAP:-96m}" -Xss256k -XX:MaxMetaspaceSize=128m
  -XX:ReservedCodeCacheSize=24m -XX:MaxDirectMemorySize=16m -XX:+UseSerialGC
  -XX:TieredStopAtLevel=1 -XX:CICompilerCount=1 -XX:ActiveProcessorCount=1
  -Dspring.jmx.enabled=false)
# shellcheck disable=SC2206
JAVA_OPTS+=(${JAVA_EXTRA_OPTS:-})

pids=()
stop_all() {
  trap - TERM INT
  kill "${pids[@]}" 2>/dev/null || true
  wait "${pids[@]}" 2>/dev/null || true
}
trap 'stop_all; exit 0' TERM INT

opa run --server --addr=127.0.0.1:8181 --log-level=error /policies &
pids+=($!)

# Ports: catalog 8081, request 8082, provisioning 8083, audit 8084, notification 8085, BFF 8080.
apps=(catalog-service request-service provisioning-service audit-service notification-service self-service-portal)
ports=(8081 8082 8083 8084 8085 8080)
for i in "${!apps[@]}"; do
  java "${JAVA_OPTS[@]}" -jar "/app/${apps[$i]}.jar" &
  pids+=($!)
done

htpasswd -bcB /tmp/htpasswd "$PORTAL_ACCESS_USERNAME" "$PORTAL_ACCESS_PASSWORD" 2>/dev/null
envsubst '$PORT' < /etc/portal/nginx.conf.template > /tmp/nginx.conf
nginx -e /dev/stderr -c /tmp/nginx.conf -g 'daemon off;' &
pids+=($!)

# /healthz turns green once every app reports ready.
(
  for i in "${!ports[@]}"; do
    until wget -q -O /dev/null "http://127.0.0.1:${ports[$i]}/actuator/health/readiness" 2>/dev/null; do sleep 3; done
    echo "start-portal: ${apps[$i]} ready"
  done
  touch /tmp/portal-ready
  echo "start-portal: all services ready"
) &

set +e
wait -n "${pids[@]}"
status=$?
echo "start-portal: a process exited with status $status; stopping the rest" >&2
stop_all
exit "$status"
