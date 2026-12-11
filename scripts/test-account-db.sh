#!/bin/sh
# Suite de la capa de datos de account-service, con un solo comando y sin instalar Java ni Maven.
# Uso: scripts/test-account-db.sh [--mutation]
set -e
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
docker run --rm \
	-v "$ROOT":/app \
	-v piggymetrics-m2:/root/.m2 \
	-v piggymetrics-embedmongo:/root/.embedmongo \
	-e HOST_UID="$(id -u)" -e HOST_GID="$(id -g)" \
	-w /app maven:3.8.6-openjdk-8 \
	sh account-service/scripts/data-tier/run.sh "$@"
