#!/bin/sh
# Suite de la capa de datos de account-service (docs/pruebas-capa-datos.md). Se ejecuta DENTRO del
# contenedor maven:3.8.6-openjdk-8; desde el host usa scripts/test-account-db.sh (Linux/macOS) o
# scripts/test-account-db.ps1 (Windows).
#
# Uso: run.sh [--mutation]
#   sin opciones : pruebas + veredicto por caso + cobertura JaCoCo
#   --mutation   : además, PIT sobre DB-1 y mutantes manuales sobre DB-2 (consulta) y DB-4 (semilla)
set -u
cd "$(dirname "$0")/../../.."
MODULE=account-service
TARGET=$MODULE/target
VERDICTS=$TARGET/data-tier-verdicts.txt
LOG=/tmp/data-tier-maven.log
MUTATION=0
[ "${1:-}" = "--mutation" ] && MUTATION=1

fix_owner() {
	# En Linux el contenedor corre como root: devuelve target/ al usuario del host.
	if [ -n "${HOST_UID:-}" ]; then chown -R "$HOST_UID:${HOST_GID:-$HOST_UID}" "$TARGET" 2>/dev/null; fi
}
trap fix_owner EXIT

echo "==> Suite de la capa de datos (MongoDB 3.6.23 embebido)..."
rm -f "$VERDICTS"
mvn -B -pl "$MODULE" -Pdata-tier test >"$LOG" 2>&1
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
echo "==> Cobertura JaCoCo (clases del esquema, DB-1)"
CSV="$TARGET/site/jacoco/jacoco.csv"
if [ -f "$CSV" ]; then
	awk -F, 'NR > 1 && $2 == "com.piggymetrics.account.domain" && $3 != "User" {
		bt = $6 + $7; lt = $8 + $9; mt = $12 + $13;
		printf "%-11s ramas %s  líneas %d/%d  métodos %d/%d\n", $3,
			(bt == 0 ? "n/a (0 ramas)" : sprintf("%d/%d", $7, bt)), $9, lt, $13, mt }' "$CSV"
	echo "Reporte HTML: $TARGET/site/jacoco/index.html"
else
	echo "No se encontró $CSV"
fi

if [ "$MUTATION" -eq 1 ]; then
	echo
	echo "==> Mutación con PIT sobre DB-1 (Account, Item, Saving)..."
	mvn -B -pl "$MODULE" -Pdata-tier -DskipTests test-compile org.pitest:pitest-maven:mutationCoverage >"$LOG.pit" 2>&1 \
		|| { echo "PIT falló:"; tail -40 "$LOG.pit"; }
	XML="$TARGET/pit-reports/mutations.xml"
	if [ -f "$XML" ]; then
		total=$(grep -o '<mutation ' "$XML" | wc -l)
		killed=$(grep -o "status='KILLED'" "$XML" | wc -l)
		echo "Mutantes: $total | muertos: $killed | puntaje: $(awk -v k="$killed" -v t="$total" 'BEGIN{printf "%.1f%%", (t ? 100*k/t : 0)}')"
		echo "Sobrevivientes / sin cobertura:"
		sed -n "s/.*status='\(SURVIVED\|NO_COVERAGE\)'.*<mutatedClass>\([^<]*\)<\/mutatedClass><mutatedMethod>\([^<]*\)<\/mutatedMethod>.*<description>\([^<]*\)<\/description>.*/  \1  \2.\3 : \4/p" "$XML"
		echo "Reporte HTML: $TARGET/pit-reports/index.html"
	fi
	echo
	sh "$MODULE/scripts/data-tier/manual-mutants.sh"
fi

exit $STATUS
