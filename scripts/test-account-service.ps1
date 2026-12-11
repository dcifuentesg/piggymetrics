# Suite de la capa de servicio de account-service en Windows (PowerShell), sin instalar Java ni Maven.
# Uso: .\scripts\test-account-service.ps1
$root = Split-Path -Parent $PSScriptRoot
docker run --rm `
	-v "${root}:/app" `
	-v piggymetrics-m2:/root/.m2 `
	-w /app maven:3.8.6-openjdk-8 `
	sh account-service/scripts/service-tier/run.sh @args
exit $LASTEXITCODE
