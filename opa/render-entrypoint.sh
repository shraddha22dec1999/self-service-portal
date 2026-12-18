#!/bin/bash
set -u

: "${OPA_AUTH_USERNAME:?OPA_AUTH_USERNAME is required}"
: "${OPA_AUTH_PASSWORD:?OPA_AUTH_PASSWORD is required}"

htpasswd -Bbc /etc/nginx/.htpasswd "$OPA_AUTH_USERNAME" "$OPA_AUTH_PASSWORD"
cp /etc/nginx/render-nginx.conf.template /etc/nginx/conf.d/default.conf

/usr/local/bin/opa run --server --addr=127.0.0.1:8181 --log-level=info /policies &
opa_pid=$!
nginx -g 'daemon off;' &
nginx_pid=$!

cleanup() {
    kill "$opa_pid" "$nginx_pid" 2>/dev/null || true
    wait "$opa_pid" "$nginx_pid" 2>/dev/null || true
}

trap 'cleanup; exit 0' TERM INT
wait -n "$opa_pid" "$nginx_pid"
status=$?
cleanup
exit "$status"
