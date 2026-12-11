#!/bin/sh
# Suite de la capa de servicio de account-service (AccountServiceImpl con mocks), con un solo comando y sin instalar Java ni Maven.
# Uso: scripts/test-account-service.sh
set -e
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
docker run --rm \
	-v "$ROOT":/app \
	-v piggymetrics-m2:/root/.m2 \
	-e HOST_UID="$(id -u)" -e HOST_GID="$(id -g)" \
	-w /app maven:3.8.6-openjdk-8 \
	sh account-service/scripts/service-tier/run.sh "$@"
