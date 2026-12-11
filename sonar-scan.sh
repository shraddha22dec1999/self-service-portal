#!/usr/bin/env bash
# Runs the tests with coverage (JaCoCo) and sends the results of every repository to SonarQube.
# Needs only Docker: Maven and the Sonar scanner run in containers on the Compose network.
#
#   docker compose --profile sonar up -d sonarqube        # once; then create a token in the UI
#   SONAR_TOKEN=squ_... ./sonar-scan.sh                    # everything
#   SONAR_TOKEN=squ_... ./sonar-scan.sh request-service    # only the repositories named
#
# The repositories must be checked out next to this one. Results: http://127.0.0.1:9000
set -euo pipefail

: "${SONAR_TOKEN:?Create a token in SonarQube (My Account > Security) and set SONAR_TOKEN}"
here="$(cd "$(dirname "$0")" && pwd)"
root="$(dirname "$here")"
network="${SONAR_NETWORK:-self-service-portal_default}"
host="${SONAR_HOST_URL:-http://sonarqube:9000}"

all=(portal-common catalog-service request-service provisioning-service audit-service notification-service
     self-service-portal self-service-portal-ui)
repos=("$@")
[ ${#repos[@]} -eq 0 ] && repos=("${all[@]}")

for repo in "${repos[@]}"; do
  [ -d "$root/$repo" ] || { echo "Skipping $repo: not found in $root" >&2; continue; }
  echo "=== $repo"
  if [ "$repo" = "self-service-portal-ui" ]; then
    docker run --rm --network "$network" -v "$root/$repo":/usr/src \
      -e SONAR_HOST_URL="$host" -e SONAR_TOKEN \
      sonarsource/sonar-scanner-cli:12.5.0.4351_8.5.0
  else
    # Every service builds against portal-common: install the current sources first.
    docker run --rm --network "$network" -v "$root":/w -v ssp-m2:/root/.m2 -w "/w/$repo" \
      -e SONAR_TOKEN -e SONAR_HOST_URL="$host" \
      maven:3.9-eclipse-temurin-21 bash -c "
        set -e
        mvn -B -q -f /w/portal-common/pom.xml -DskipTests install
        mvn -B verify sonar:sonar -Dsonar.host.url=\"\$SONAR_HOST_URL\" -Dsonar.token=\"\$SONAR_TOKEN\""
  fi
done
echo "Done. Open ${SONAR_PUBLIC_URL:-http://127.0.0.1:9000}"
