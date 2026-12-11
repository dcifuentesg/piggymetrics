#!/bin/sh
# Pruebas de mutación manuales (operadores definidos a mano) para dos componentes que PIT no puede mutar:
#   DB-2  la consulta findByName  -> se reemplaza su semántica con @Query (operadores sobre el predicado)
#   DB-4  el script de semilla .js -> se muta una copia y se pasa con -Dseed.script
# Cada mutante se evalúa con la suite de su componente. Se ejecuta desde run.sh --mutation.
set -u
cd "$(dirname "$0")/../../.."
MODULE=account-service
REPO_FILE=$MODULE/src/main/java/com/piggymetrics/account/repository/AccountRepository.java
SEED=mongodb/dump/account-service-dump.js
OUT=$MODULE/target/manual-mutation
VERDICTS=$MODULE/target/data-tier-verdicts.txt
mkdir -p "$OUT"
RESULTS=$OUT/results.txt
: >"$RESULTS"
cp "$REPO_FILE" "$OUT/AccountRepository.java.orig"
restore() { cp "$OUT/AccountRepository.java.orig" "$REPO_FILE"; }
trap restore EXIT INT TERM

# $1 id, $2 descripción, $3 clase de prueba, $4.. argumentos extra para Maven
evaluate() {
	id=$1; desc=$2; test_class=$3; shift 3
	rm -f "$VERDICTS"
	mvn -B -o -pl "$MODULE" -Pdata-tier -Djacoco.skip=true -Dtest="$test_class" "$@" test >"$OUT/$id.log" 2>&1
	if [ ! -f "$VERDICTS" ]; then
		verdict="NO VIABLE (no compila o no arranca)"
	else
		killers=$(grep '^FAIL' "$VERDICTS" | awk '{print $2}' | sort -u | tr '\n' ' ')
		if [ -n "$killers" ]; then verdict="MUERTO por: $killers"; else verdict="SOBREVIVE"; fi
	fi
	printf '%-5s | %-58s | %s\n' "$id" "$desc" "$verdict" | tee -a "$RESULTS"
}

query_mutant() { # $1 id, $2 descripción, $3 consulta JSON (comillas simples)
	cat >"$REPO_FILE" <<EOF
package com.piggymetrics.account.repository;

import com.piggymetrics.account.domain.Account;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface AccountRepository extends CrudRepository<Account, String> {

	@Query("$3")
	Account findByName(String name);

}
EOF
	evaluate "$1" "$2" FindByNameQueryDbTest
	restore
}

seed_mutant() { # $1 id, $2 descripción, $3 expresión perl aplicada al script completo
	perl -0pe "$3" "$SEED" >"$OUT/$1.js"
	if cmp -s "$SEED" "$OUT/$1.js"; then
		printf '%-5s | %-58s | %s\n' "$1" "$2" "ERROR: la mutación no cambió el script" | tee -a "$RESULTS"
		return
	fi
	evaluate "$1" "$2" DemoSeedScriptDbTest "-Dseed.script=$(pwd)/$OUT/$1.js"
}

echo "==> Mutantes de la consulta findByName (DB-2), suite FindByNameQueryDbTest"
query_mutant QM01 "igualdad -> \$regex (coincidencia parcial)"         "{ '_id': { '\$regex': ?0 } }"
query_mutant QM02 "igualdad -> \$regex sin mayúsculas/minúsculas"       "{ '_id': { '\$regex': ?0, '\$options': 'i' } }"
query_mutant QM03 "igualdad -> \$ne"                                    "{ '_id': { '\$ne': ?0 } }"
query_mutant QM04 "igualdad -> \$gte"                                   "{ '_id': { '\$gte': ?0 } }"
query_mutant QM05 "igualdad -> \$lte"                                   "{ '_id': { '\$lte': ?0 } }"
query_mutant QM06 "igualdad -> \$gt"                                    "{ '_id': { '\$gt': ?0 } }"
query_mutant QM07 "igualdad -> \$lt"                                    "{ '_id': { '\$lt': ?0 } }"
query_mutant QM08 "predicado eliminado ({})"                            "{ }"
query_mutant QM09 "campo _id -> name"                                   "{ 'name': ?0 }"
query_mutant QM10 "predicado OR con valor fijo 'demo'"                  "{ '\$or': [ { '_id': ?0 }, { '_id': 'demo' } ] }"

echo
echo "==> Mutantes del script de semilla (DB-4), suite DemoSeedScriptDbTest"
seed_mutant SM01 "upsert: true -> false"                       's/upsert: true/upsert: false/'
seed_mutant SM02 "filtro { _id: demo } -> {} (todas)"          's/\{ "_id": "demo" \},/{ },/'
seed_mutant SM03 "update -> insert"                            's/db\.accounts\.update\(/db.accounts.insert(/'
seed_mutant SM04 "_id del documento demo -> Demo"              's/(\{\n\s*)"_id": "demo",/$1"_id": "Demo",/'
seed_mutant SM05 "elimina el gasto Gym"                        's/,\s*\{\s*"amount": 700[^}]*\}//'
seed_mutant SM06 "moneda EUR -> GBP (fuera del enum)"          's/"currency": "EUR"/"currency": "GBP"/'
seed_mutant SM07 "título de 25 caracteres (máx. 20)"           's/"title": "Scholarship"/"title": "Scholarship for students"/'
seed_mutant SM08 "elimina lastSeen"                            's/\s*"lastSeen": new Date\(\),//'
seed_mutant SM09 "elimina la nota"                             's/\s*"note": "demo note",//'
seed_mutant SM10 "monto 1300 -> -1300 (signo)"                 's/"amount": 1300,/"amount": -1300,/'
seed_mutant SM11 "interés 3.32 -> 3.33 (valor)"                's/"interest": 3\.32/"interest": 3.33/'
seed_mutant SM12 "deposit true -> \"yes\" (tipo)"              's/"deposit": true/"deposit": "yes"/'

echo
killed=$(grep -c 'MUERTO' "$RESULTS")
survived=$(grep -c 'SOBREVIVE' "$RESULTS")
for prefix in QM SM; do
	k=$(grep "^$prefix" "$RESULTS" | grep -c 'MUERTO')
	t=$(grep "^$prefix" "$RESULTS" | grep -c -E 'MUERTO|SOBREVIVE')
	echo "$prefix: $k/$t muertos"
done
echo "Total mutantes manuales: muertos $killed, sobreviven $survived. Detalle: $RESULTS"
