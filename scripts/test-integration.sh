#!/usr/bin/env bash
# Pruebas de integración (entrega 2): Gateway, Account Service y MongoDB reales en contenedores efímeros (Testcontainers).
# Uso: scripts/test-integration.sh [all|s3|s4|contract|faults|fe] [none|strip-prefix|gateway-timeout|wrong-db]
set -uo pipefail
cd "$(dirname "$0")/.."
SUITE=${1:-all}; DEFECT=${2:-none}
docker info >/dev/null || { echo "Docker no está corriendo"; exit 1; }
declare -A T=([s3]=S3AccountDatabaseIT [s4]=S4GatewayAccountIT [contract]='ContractConsumerGatewayIT,S4GatewayAccountIT#contrato*' [faults]=FaultInjectionIT [fe]=S1S2FrontEndIT)
[ "$SUITE" = all ] && SEL="s3 s4 contract faults fe" || SEL=$SUITE
mvn -B -pl account-service,gateway -am -DskipTests package || exit 1
rm -f account-service/target/integration-verdicts.txt
FAILED=0
for s in $SEL; do
  echo "== Suite $s (${T[$s]}) - defecto: $DEFECT =="
  mvn -B -pl account-service -P integration test "-Dtest=${T[$s]}" -DfailIfNoTests=false "-Ddefect=$DEFECT" || FAILED=$((FAILED+1))
done
echo "== Veredictos (defecto: $DEFECT) =="; cat account-service/target/integration-verdicts.txt 2>/dev/null
[ $FAILED -eq 0 ]
