# Pruebas de integración (entrega 2): Gateway, Account Service y MongoDB reales en contenedores efímeros (Testcontainers).
# Uso, desde la raíz del repo en PowerShell (Docker Desktop abierto):
#     powershell -ExecutionPolicy Bypass -File scripts\test-integration.ps1                    # todas las suites
#     powershell -ExecutionPolicy Bypass -File scripts\test-integration.ps1 -Suite s3          # una suite: s3 | s4 | contract | faults | fe
#     powershell -ExecutionPolicy Bypass -File scripts\test-integration.ps1 -Defect wrong-db   # con un defecto inyectado
# Defectos: strip-prefix | gateway-timeout | wrong-db
param(
    [string]$Suite = "all",
    [string]$Defect = "none"
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

# --- Maven: el del sistema o uno local en .tools\
$mvn = (Get-Command mvn -ErrorAction SilentlyContinue).Source
if (-not $mvn) {
    $ver = "3.9.9"
    $tools = Join-Path $root ".tools"
    $mhome = Join-Path $tools "apache-maven-$ver"
    if (-not (Test-Path $mhome)) {
        Write-Host "Maven no encontrado; descargando Maven $ver en .tools\ ..."
        New-Item -ItemType Directory -Force -Path $tools | Out-Null
        $zip = Join-Path $tools "maven.zip"
        [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
        Invoke-WebRequest "https://archive.apache.org/dist/maven/maven-3/$ver/binaries/apache-maven-$ver-bin.zip" -OutFile $zip
        Expand-Archive $zip -DestinationPath $tools -Force
        Remove-Item $zip
    }
    $mvn = Join-Path $mhome "bin\mvn.cmd"
}
docker info --format "{{.ServerVersion}}" | Out-Null
# Docker Desktop reciente expone el motor Linux en la tuberia dockerDesktopLinuxEngine; la tuberia por defecto
# (docker_engine) responde 500 a Testcontainers. Se usa la del contexto activo si existe.
if (-not $env:DOCKER_HOST -and (Test-Path "\\.\pipe\dockerDesktopLinuxEngine")) {
    $env:DOCKER_HOST = "npipe:////./pipe/dockerDesktopLinuxEngine"
}
$env:DOCKER_API_VERSION = "1.44"
Write-Host "DOCKER_HOST=$env:DOCKER_HOST"
if ($LASTEXITCODE -ne 0) { throw "Docker no está corriendo. Abre Docker Desktop y vuelve a intentar." }

$suites = @{
    "s3"       = "S3AccountDatabaseIT";
    "s4"       = "S4GatewayAccountIT";
    "contract" = "ContractConsumerGatewayIT,S4GatewayAccountIT#contrato*";
    "faults"   = "FaultInjectionIT";
    "fe"       = "S1S2FrontEndIT"
}
if ($Suite -eq "all") { $selected = @("s3", "s4", "contract", "faults", "fe") } else { $selected = @($Suite) }

Write-Host "`n== Compilando account-service y gateway (los .jar de sus imagenes) =="
& $mvn -B -pl account-service,gateway -am -DskipTests package
if ($LASTEXITCODE -ne 0) { throw "Fallo la compilacion" }

$verdicts = "account-service\target\integration-verdicts.txt"
if (Test-Path $verdicts) { Remove-Item $verdicts }
$failed = 0
foreach ($s in $selected) {
    Write-Host "`n== Suite $s ($($suites[$s])) - defecto: $Defect =="
    & $mvn -B -pl account-service -P integration test "-Dtest=$($suites[$s])" "-DfailIfNoTests=false" "-Ddefect=$Defect"
    if ($LASTEXITCODE -ne 0) { $failed++ }
}

Write-Host "`n== Veredictos por caso de prueba (defecto: $Defect) =="
if (Test-Path $verdicts) { Get-Content $verdicts }
if ($failed -gt 0) { Write-Host "`n$failed suite(s) con fallas"; exit 1 }
