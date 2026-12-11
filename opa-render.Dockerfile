FROM openpolicyagent/opa:1.22.4 AS opa

FROM nginx:1.28-alpine
RUN apk add --no-cache apache2-utils bash
COPY --from=opa /opa /usr/local/bin/opa
COPY opa/*.rego opa/data.json /policies/
COPY opa/render-nginx.conf.template /etc/nginx/render-nginx.conf.template
COPY opa/render-entrypoint.sh /usr/local/bin/render-entrypoint
RUN chmod +x /usr/local/bin/render-entrypoint
EXPOSE 10000
ENTRYPOINT ["/usr/local/bin/render-entrypoint"]
