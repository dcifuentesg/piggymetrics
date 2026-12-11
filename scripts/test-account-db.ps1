# Suite de la capa de datos de account-service en Windows (PowerShell), sin instalar Java ni Maven.
# Uso: .\scripts\test-account-db.ps1 [--mutation]
$root = Split-Path -Parent $PSScriptRoot
docker run --rm `
	-v "${root}:/app" `
	-v piggymetrics-m2:/root/.m2 `
	-v piggymetrics-embedmongo:/root/.embedmongo `
	-w /app maven:3.8.6-openjdk-8 `
	sh account-service/scripts/data-tier/run.sh @args
exit $LASTEXITCODE
