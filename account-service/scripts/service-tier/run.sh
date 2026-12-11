#!/bin/sh
# Suite unitaria de la capa de servicio de account-service: AccountServiceImpl con mocks
# (docs/pruebas-capa-servicio.md). Se ejecuta DENTRO del contenedor maven:3.8.6-openjdk-8; desde el host
# usa scripts/test-account-service.sh (Linux/macOS) o scripts/test-account-service.ps1 (Windows).
set -u
cd "$(dirname "$0")/../../.."
MODULE=account-service
TARGET=$MODULE/target
VERDICTS=$TARGET/service-tier-verdicts.txt
LOG=/tmp/service-tier-maven.log

fix_owner() {
	# En Linux el contenedor corre como root: devuelve target/ al usuario del host.
	if [ -n "${HOST_UID:-}" ]; then chown -R "$HOST_UID:${HOST_GID:-$HOST_UID}" "$TARGET" 2>/dev/null; fi
}
trap fix_owner EXIT

echo "==> Suite de la capa de servicio (AccountServiceImpl con mocks)..."
rm -f "$VERDICTS"
mvn -B -pl "$MODULE" -Pservice-tier test >"$LOG" 2>&1
STATUS=$?

if [ ! -f "$VERDICTS" ]; then
	echo "No se generaron veredictos: Maven falló antes de correr las pruebas. Últimas líneas del log:"
	tail -40 "$LOG"
	exit 1
fi

echo
echo "==> Veredicto por caso de prueba"
printf '%-4s  %-9s  %s\n' "RES" "CASO" "PRUEBA"
sort -k2 "$VERDICTS"
PASS=$(grep -c '^PASS' "$VERDICTS")
FAIL=$(grep -c '^FAIL' "$VERDICTS")
echo "Total: $((PASS + FAIL)) | PASS: $PASS | FAIL: $FAIL"

if [ "$FAIL" -gt 0 ]; then
	echo
	echo "==> Detalle de fallos"
	grep -h -A6 -E '<<< (FAILURE|ERROR)' "$TARGET"/surefire-reports/*.txt | head -60
fi

echo
echo "==> Cobertura JaCoCo"
CSV="$TARGET/site/jacoco/jacoco.csv"
if [ -f "$CSV" ]; then
	awk -F, 'NR > 1 && $3 == "AccountServiceImpl" {
		bt = $6 + $7; lt = $8 + $9; mt = $12 + $13;
		printf "%-19s ramas %s  líneas %d/%d  métodos %d/%d\n", $3,
			(bt == 0 ? "n/a (0 ramas)" : sprintf("%d/%d", $7, bt)), $9, lt, $13, mt }' "$CSV"
	echo "Reporte HTML: $TARGET/site/jacoco/index.html"
else
	echo "No se encontró $CSV"
fi

exit $STATUS
