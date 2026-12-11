# Pruebas de la capa de datos — account-service

Pruebas unitarias de la capa de datos de `account-service`, sin interacción con ningún otro servicio de PiggyMetrics (auth, statistics, notification, config, Eureka, gateway, RabbitMQ).

**Cómo ejecutarlas** (solo requiere Docker):

```bash
scripts/test-account-db.sh              # Linux / macOS
.\scripts\test-account-db.ps1           # Windows (PowerShell)
scripts/test-account-db.sh --mutation   # además, pruebas de mutación de la capa de datos (varios minutos)
```

El comando imprime un veredicto `PASS`/`FAIL` por caso de prueba y la cobertura por clase. Con `--mutation` también imprime el puntaje de mutación y los mutantes sobrevivientes.

| Archivo | Contenido |
|---|---|
| `src/test/java/com/piggymetrics/account/data/AccountDocumentMappingDbTest.java` | DB-1, casos DB-M-xx |
| `src/test/java/com/piggymetrics/account/data/FindByNameQueryDbTest.java` | DB-2, casos DB-Q-xx |
| `src/test/java/com/piggymetrics/account/data/AccountWriteByIdDbTest.java` | DB-3, casos DB-W-xx |
| `src/test/java/com/piggymetrics/account/data/DemoSeedScriptDbTest.java` | DB-4, casos DB-S-xx |
| `src/test/java/com/piggymetrics/account/data/support/` | base común, datos de prueba, anotación `@TestCaseId`, listener de veredictos |
| `src/test/resources/data-tier.properties` | MongoDB embebido 3.6.23, sin config server |
| `scripts/data-tier/run.sh`, `scripts/data-tier/manual-mutants.sh` | ejecución, cobertura y mutación (dentro del contenedor Maven) |

---

## 3.1 Componentes

La base de datos de account-service es MongoDB 3.6.23 (imagen `sqshq/piggymetrics-mongodb`, basada en `mongo:3`). MongoDB no tiene triggers ni stored procedures, y el proyecto no define validadores de esquema (`$jsonSchema`) ni índices propios. El comportamiento propio de la capa de datos está en cuatro componentes:

| ID | Componente | Dónde está | Por qué es un componente de datos |
|---|---|---|---|
| **DB-1** | Esquema del documento `accounts` | `domain/Account.java`, `Item.java`, `Saving.java` y su mapeo por Spring Data MongoDB | Define cómo se guarda cada campo: `_id`, tipos BSON, nulos, `_class`. Es el esquema real de la colección. |
| **DB-2** | Consulta `findByName` | `repository/AccountRepository.java` | Consulta derivada que Spring Data traduce a `{ "_id": name }`. Su semántica (igualdad exacta) es comportamiento propio. |
| **DB-3** | Escritura por clave primaria `_id` | `save` / `deleteById` de `AccountRepository` + restricción de unicidad de `_id` | `save` hace upsert por `_id`. La restricción de unicidad y el límite de 16 MiB por documento son restricciones del esquema que aplica el motor. |
| **DB-4** | Script de semilla | `mongodb/dump/account-service-dump.js` | Script que corre en la base (vía `init.sh`) y crea la cuenta `demo` con un upsert. |

Fuera de alcance: `mongodb/init.sh` (crea el usuario de Mongo y arranca `mongod`). Es infraestructura de contenedor en shell, no lógica de datos, y probarlo exige construir la imagen Docker.

---

## 3.2 Contratos

Fuentes: **[README]** README del proyecto · **[COM]** comentario o javadoc en el código · **[DOC-SD]** documentación de referencia de Spring Data MongoDB 2.0 · **[DOC-M]** manual de MongoDB 3.6 · **[CÓD]** solo el código.

Lo marcado como **SUPUESTO** sale solo del código o de lo observado en ejecución, no de una especificación.

### DB-1 Esquema del documento `accounts`

| Tipo | Contrato | Fuente |
|---|---|---|
| Pre | Se lee y escribe con el `MappingMongoConverter` por defecto, sin conversores personalizados. | [CÓD] **SUPUESTO** |
| Post | El documento se guarda en la colección `accounts`. | [CÓD] `@Document(collection = "accounts")` **SUPUESTO** |
| Post | `name` se guarda como `_id`; no existe un campo `name`. | [DOC-SD] mapeo de `@Id` |
| Post | Se agrega `_class` con el nombre de la clase Java. | [DOC-SD] type mapping |
| Post | `BigDecimal` se guarda como `String` (`toString()`), conservando valor y escala. | [DOC-SD] tabla de conversiones de tipos |
| Post | Los enums (`Currency`, `TimePeriod`) se guardan por nombre. | [DOC-SD] |
| Post | `Date` se guarda como BSON Date con precisión de milisegundo. | [DOC-M] tipo Date |
| Post | Los campos `null` no se escriben. | [DOC-SD] |
| Post | Las listas conservan orden y cardinalidad; una lista vacía se guarda como `[]`, distinta de `null`. | [DOC-M] orden de arrays; vacía vs. null **SUPUESTO** |
| Inv | Leer lo escrito devuelve una cuenta igual campo por campo. | [COM] javadoc `AccountService.findByName`: "Finds account by given name"; igualdad campo a campo **SUPUESTO** |
| Inv | La capa de datos **no** aplica `@NotNull` ni `@Length`: solo se validan en el controlador con `@Valid`. | [CÓD] **SUPUESTO** |
| Exc | Un valor de enum desconocido en la base (`"GBP"`, `"WEEK"`) hace fallar la lectura con `IllegalArgumentException`. | [CÓD] **SUPUESTO** |
| Exc | Un monto no numérico en la base (`"abc"`) hace fallar la lectura; causa raíz `NumberFormatException`. | **SUPUESTO** |
| Exc | Al leer se ignoran los campos desconocidos; sin `_class` se usa el tipo del repositorio. | [DOC-SD] |
| Exc | Los números Int32, Int64 y Double escritos por otros clientes (p. ej. la semilla) se leen como `BigDecimal`. | **SUPUESTO**, necesario para que `/accounts/demo` funcione [README] |

### DB-2 Consulta `findByName(String name)`

| Tipo | Contrato | Fuente |
|---|---|---|
| Pre | Ninguna sobre el argumento: puede ser `null` o vacío. `AccountServiceImpl` valida `hasLength` antes de llamar, pero el repositorio no. | [CÓD] **SUPUESTO** |
| Post | Devuelve la cuenta cuyo `_id` es igual al argumento, o `null` si no existe. | [COM] javadoc "Finds account by given name"; [DOC-SD] una consulta derivada con retorno de entidad única devuelve `null` si no hay resultado |
| Post | La comparación es exacta: distingue mayúsculas, acentos y espacios; no interpreta comodines ni expresiones regulares. | [DOC-SD] una propiedad simple genera igualdad; [DOC-M] comparación binaria sin collation |
| Inv | Devuelve a lo sumo un documento, porque `_id` es único. | [DOC-M] |
| Inv | La consulta no modifica datos. | **SUPUESTO** |
| Exc | `null` o `""` devuelven `null` sin excepción. | **SUPUESTO** (observado) |
| Exc | Un texto con operadores Mongo (`{"$ne": null}`) se trata como literal: no hay inyección. | [DOC-SD] los parámetros se enlazan como valores; **SUPUESTO** |

### DB-3 Escritura por clave primaria `_id`

| Tipo | Contrato | Fuente |
|---|---|---|
| Pre | Ninguna sobre el estado previo de la colección. | [CÓD] **SUPUESTO** |
| Post | `save` con un `name` que no existe inserta; con uno que existe reemplaza el documento **completo** (no fusiona campos). | [DOC-SD] `save` hace insert o update según el id |
| Post | `save` con `name = null` genera un `ObjectId` y lo asigna como `name`. | [DOC-SD] generación de id para `String` |
| Post | `deleteById` elimina el documento; con un id inexistente no hace nada ni lanza error. | **SUPUESTO** (el javadoc de Spring Data 2.0 no lo especifica) |
| Inv | Existe a lo sumo un documento por `name`. | [DOC-M] unicidad de `_id` |
| Inv | La última escritura gana: no hay bloqueo optimista (`Account` no tiene `@Version`). | [CÓD] **SUPUESTO** |
| Exc | Un documento mayor de 16 MiB (16 777 216 bytes) se rechaza y no cambia nada; uno de exactamente 16 MiB se acepta. | [DOC-M] límite de tamaño de documento BSON |
| Exc | El tipo de excepción depende del camino: con `name` → `DataIntegrityViolationException` (traducida por Spring); sin `name` → `BsonSerializationException` (sin traducir). | **SUPUESTO** (observado) |
| Exc | Insertar directamente un `_id` duplicado → `DuplicateKeyException` (error E11000). | [DOC-M] |

### DB-4 Script de semilla `account-service-dump.js`

| Tipo | Contrato | Fuente |
|---|---|---|
| Pre | La base `piggymetrics` es accesible con permiso `readWrite` (lo crea `init.sh`). | [CÓD] `init.sh` **SUPUESTO** |
| Post | Existe la cuenta `demo` con ingresos y gastos precargados. | [README] "Get demo account data (pre-filled incomes/expenses items, etc)"; [COM] "Creates pre-filled demo account" |
| Post | Tiene 7 gastos, 2 ingresos y la nota `"demo note"`. | [CÓD] **SUPUESTO** |
| Post | Es idempotente: ejecutarlo n veces deja un solo documento `demo` con el mismo contenido. | [CÓD] `upsert: true`, y `init.sh` lo reintenta en un bucle `until`; **SUPUESTO** |
| Post | No modifica otras cuentas. | **SUPUESTO** |
| Post | Si `demo` ya existía, lo reemplaza por completo (reset). | **SUPUESTO** |
| Post | `lastSeen` es la hora de ejecución. | [CÓD] `new Date()` **SUPUESTO** |
| Inv | La cuenta `demo` cumple las restricciones de `Account`/`Item`/`Saving` y se puede leer con el mapeo de DB-1. | **SUPUESTO**, necesario para que la UI la muestre [README] |
| Inv | Ningún monto es negativo. | **SUPUESTO** |
| Exc | Re-ejecución después de un fallo parcial (el reintento de `init.sh`) — cubierta por la idempotencia. | [CÓD] **SUPUESTO** |
| Exc | El script guarda los números como Double y no escribe `_class`; la aplicación debe tolerarlo. | **SUPUESTO** (observado) |

---

## 3.3 Diseño de pruebas

Los casos se derivaron de los contratos anteriores antes de implementarlos.

Técnicas usadas: **PE** partición de equivalencia · **AVL** análisis de valores límite · **TE** transición de estados · **TD** tabla de decisión · **EXC** comportamiento excepcional.

### Modelo de estados de DB-3 (una cuenta con nombre N)

```mermaid
stateDiagram-v2
    [*] --> S0
    S0: S0 · no existe
    S1: S1 · existe (v1)
    S2: S2 · existe (v2)
    S0 --> S1: T1 save(v1)
    S1 --> S2: T2 save(v2) reemplaza
    S1 --> S0: T3 delete
    S0 --> S0: T4 delete (no-op)
    S1 --> S1: T5 save(>16 MiB) rechazado
```

| Transición | Caso |
|---|---|
| T1 S0 → S1 | DB-W-01 |
| T2 S1 → S2 | DB-W-02 |
| T3 S1 → S0 | DB-W-03 |
| T4 S0 → S0 | DB-W-04 |
| T5 S1 → S1 | DB-W-05 |
| Secuencia S0 → S1 → S2 → S0 → S1 | DB-W-06 |

### Tabla de decisión de `save()` (DB-3)

| Condición / acción | R1 | R2 | R3 | R4 | R5 | R6 |
|---|---|---|---|---|---|---|
| C1 `name` es null | N | N | S | N | N | S |
| C2 ya existe un documento con ese `_id` | N | S | – | N | S | – |
| C3 tamaño BSON ≤ 16 MiB | S | S | S | N | N | N |
| Inserta | ✔ | | ✔ (id generado) | | | |
| Reemplaza | | ✔ | | | | |
| Excepción, sin cambios | | | | `DataIntegrityViolation` | `DataIntegrityViolation` | `BsonSerialization` |
| Caso | DB-W-01, DB-W-08 | DB-W-02 | DB-W-07 | DB-W-08 | DB-W-05 | DB-W-09 |

### Casos de prueba

| ID | Componente | Condición | Técnica | Entradas | Resultado esperado |
|---|---|---|---|---|---|
| DB-M-01 | DB-1 | Cuenta completa válida | PE | Cuenta `alice` con todos los campos | Se lee igual campo por campo; moneda e íconos iguales a los valores literales del fixture |
| DB-M-02 | DB-1 | Forma del documento guardado | PE | Cuenta `alice` completa | Claves exactas `_id, lastSeen, note, incomes, expenses, saving, _class`; sin `name`; `_class` = `Account` |
| DB-M-03 | DB-1 | Representación de `BigDecimal` | PE + AVL | `0`, `3.320`, `-0.01`, `12345678901234567890.123456789`, `1E-21` | Se guarda como `String` igual a `toString()` y se lee con el mismo valor y escala |
| DB-M-04 | DB-1 | Todos los valores de los enums | PE (exhaustiva) | 3 monedas × 5 periodos = 15 ítems | Se guardan por nombre y se leen iguales |
| DB-M-05 | DB-1 | Precisión de fechas | AVL | Época, época − 1 ms, `2026-01-15T10:30:00.123Z`, `9999-12-31T23:59:59.999Z` | Misma fecha al milisegundo |
| DB-M-06 | DB-1 | Campos nulos | PE | Cuenta con solo `name` y `saving` | El documento solo tiene `_id, saving, _class`; al leer los demás son `null` |
| DB-M-07 | DB-1 | Cardinalidad de listas | AVL | Listas de 0, 1 y 100 ítems | `[]` se lee vacía (no `null`); se conservan tamaño y orden |
| DB-M-08 | DB-1 | Largo de `note` vs. `@Length(max = 20000)` | AVL | 0, 20 000 y 20 001 caracteres | Las tres se guardan: la capa de datos no valida el largo |
| DB-M-09 | DB-1 | Números de otros clientes | PE | Int32 `1300`, Double `3.32`, Int64 `5000000000`, String `"10.50"` | Se leen como `BigDecimal` del mismo valor; `3.32` sin error binario |
| DB-M-10 | DB-1 | Enum desconocido en la base | EXC | `currency: "GBP"`, `period: "WEEK"` | `IllegalArgumentException` que menciona el valor |
| DB-M-11 | DB-1 | Documento ajeno | EXC | Sin `_class` y con `legacyField` | Se lee; el campo extra se ignora |
| DB-M-12 | DB-1 | Monto no numérico en la base | EXC | `amount: "abc"` | Excepción con causa raíz `NumberFormatException` |
| DB-M-13 | DB-1 | Booleanos de `Saving` (agregado tras la mutación) | PE | (deposit, capitalization) = (true, false) y (false, true) | Se guardan como BSON Boolean y se leen con el mismo valor |
| DB-Q-01 | DB-2 | Nombre existente | PE | `"demo"` (existen `demo`, `alice`, `a.b`) | Devuelve `demo` |
| DB-Q-02 | DB-2 | Nombre inexistente | PE | `"unknown"` | `null` |
| DB-Q-03 | DB-2 | Colección vacía | AVL (0 documentos) | `"demo"` sin documentos | `null` |
| DB-Q-04 | DB-2 | Mayúsculas | PE | `"Demo"`, `"DEMO"` | `null` |
| DB-Q-05 | DB-2 | Espacios | PE | `" demo"`, `"demo "`, `"de mo"` | `null` |
| DB-Q-06 | DB-2 | Caracteres especiales | PE + EXC | `"a.b"`, `"aXb"`, `".*"`, `"^d"`, `{"$ne": null}` | Solo `"a.b"` encuentra; el resto `null` |
| DB-Q-07 | DB-2 | Subcadenas y extensiones | AVL (largo ± 1) | `"dem"`, `"emo"`, `"demo1"` | `null` |
| DB-Q-08 | DB-2 | Argumentos inválidos | EXC | `null`, `""` | `null`, sin excepción |
| DB-Q-09 | DB-2 | Largo del nombre vs. `User.username @Length(3, 20)` | AVL | Largos 1, 2, 3, 20, 21 y 1000 | Todos se encuentran: la capa de datos no limita el largo |
| DB-Q-10 | DB-2 | Nombres no ASCII | PE | `"josé"`, `"数据"`, `"piggy🐷"`; consulta `"jose"` | Coincidencia exacta; `"jose"` → `null` |
| DB-Q-11 | DB-2 | Invariante: solo lectura | PE | Tres consultas | Documentos idénticos antes y después |
| DB-Q-12 | DB-2 | Selección entre muchos | PE | 50 cuentas; se consultan las posiciones 0, 1, 25, 48 y 49 | Devuelve el documento correcto, no el primero |
| DB-W-01 | DB-3 | T1 / R1 | TE + TD | `save(v1)` en S0 | 1 documento, igual a v1 |
| DB-W-02 | DB-3 | T2 / R2 | TE + TD | `save(v2)` en S1; v2 sin `note`, `incomes` ni `lastSeen` | 1 documento igual a v2; los campos ausentes desaparecen |
| DB-W-03 | DB-3 | T3 | TE | `deleteById` en S1 | 0 documentos; `existsById` = false |
| DB-W-04 | DB-3 | T4 | TE + EXC | `deleteById("ghost")`, `delete(ghost)` | Sin excepción; las otras cuentas siguen |
| DB-W-05 | DB-3 | T5 / R5 | TE + TD + EXC | `save` de 16 MiB + 1 KiB sobre una cuenta existente | `DataIntegrityViolationException`; v1 intacta |
| DB-W-06 | DB-3 | Ciclo completo | TE | S0 → S1 → S2 → S0 → S1 | Sin residuos de v2 al recrear |
| DB-W-07 | DB-3 | R3 | TD | Dos `save` con `name = null` | `name` = ObjectId hexadecimal de 24 caracteres, distinto en cada uno; 2 documentos |
| DB-W-08 | DB-3 | R1 / R4 en el borde | AVL + TD | Documentos de exactamente 16 777 216 y 16 777 217 bytes | El primero se guarda; el segundo lanza `DataIntegrityViolationException` y no se guarda |
| DB-W-09 | DB-3 | R6 | TD + EXC | `name = null` y 16 MiB + 1 KiB | `BsonSerializationException`; 0 documentos |
| DB-W-10 | DB-3 | Invariante de unicidad | PE | 3 `save` con el mismo `name` | 1 documento con la última versión |
| DB-W-11 | DB-3 | Actualización perdida | EXC | Dos copias de `alice`; A cambia la nota, B cambia los ingresos | Queda B entera; el cambio de A se pierde sin error |
| DB-W-12 | DB-3 | Restricción `_id` | EXC | `insert` de un `_id` existente (Spring y driver) | `DuplicateKeyException` / E11000; sigue 1 documento |
| DB-S-01 | DB-4 | Base vacía | PE | Ejecutar el script una vez | 1 documento `demo` con 7 gastos, 2 ingresos, ahorro y nota |
| DB-S-02 | DB-4 | Idempotencia | TE | Ejecutar 3 veces | 1 documento, mismo contenido salvo `lastSeen` |
| DB-S-03 | DB-4 | Otras cuentas | PE | `alice` y `bob` existentes | Quedan idénticas; 3 documentos |
| DB-S-04 | DB-4 | Reset de `demo` modificado | TE + EXC | `demo` con nota cambiada, sin gastos y con `legacyField` | Nota y gastos restaurados; `legacyField` eliminado |
| DB-S-05 | DB-4 | `lastSeen` | PE | Ejecutar entre t0 y t1 | t0 − 1 s ≤ `lastSeen` ≤ t1 + 1 s |
| DB-S-06 | DB-4 | Restricciones del dominio | PE | Validar `demo` con Bean Validation | 0 violaciones |
| DB-S-07 | DB-4 | Tipos escritos por el script | PE + EXC | Ejecutar el script | Montos guardados como Double, booleanos como Boolean y moneda como String, sin `_class`; todos los montos se leen como `BigDecimal` ≥ 0 |

---

## 3.4 Aislamiento

### Dependencias y dobles

| Dependencia real | Componentes | Doble usado | Tipo |
|---|---|---|---|
| Servidor MongoDB `account-mongodb` (3.6.23, con autenticación, en Docker) | DB-1 … DB-4 | MongoDB 3.6.23 embebido (flapdoodle 2.0.3): mismo motor, sin autenticación, en un puerto aleatorio, datos efímeros | **Fake** (implementación real y ligera) |
| Shell `mongo` que ejecuta la semilla desde `init.sh` | DB-4 | Comando de servidor `eval`, que ejecuta el mismo archivo `.js` sin cambios | **Fake** (otro intérprete del mismo JS) |
| Config server (`http://config:8888`) | todos | Desactivado (`spring.cloud.config.enabled=false`); los valores vienen de `application.yml` y `data-tier.properties` de prueba | **Stub** de configuración |
| auth-service, statistics-service (Feign), Eureka, RabbitMQ, Hystrix, OAuth2 | ninguno de los cuatro | No se cargan: `@DataMongoTest` solo levanta la porción de Mongo del contexto | No hace falta doble |

No se usan mocks: las pruebas verifican estado (lo que quedó guardado) y no interacciones.

### Control del no determinismo

- **Reloj:**
  - DB-1 a DB-3 no leen el reloj: todas las fechas son instantes fijos (`AccountFixtures.FIXED_LAST_SEEN`).
  - DB-4 usa el reloj del servidor (`new Date()` en el script). Se verifica que `lastSeen` caiga en la ventana [t0 − 1 s, t1 + 1 s] alrededor de la ejecución, no un valor exacto.
- **Valores aleatorios:**
  - El `ObjectId` generado en DB-W-07 se verifica por formato (24 caracteres hexadecimales, `ObjectId.isValid`) y por unicidad, no por valor.
  - El puerto aleatorio de mongod no afecta ningún resultado.
- **Orden de ejecución:**
  - Cada prueba empieza con la colección eliminada (`@Before` en `AbstractAccountDataTierTest`) y no deja estado del que dependa otra.
  - Las cuatro clases comparten un único contexto y un único mongod, pero no comparten datos.
  - Se verificó corriendo la suite en orden alfabético y en orden inverso (`-Dsurefire.runOrder=reversealphabetical`), con el mismo resultado.

### Supuestos que hacen los dobles sobre las dependencias reales

1. **Mismo comportamiento del motor:** el mongod embebido se comporta igual que el de producción en mapeo de tipos, unicidad de `_id`, límite de 16 MiB y comparación de strings. Se justifica porque es la misma versión (3.6.23) con el motor de almacenamiento por defecto (WiredTiger).
2. **La autenticación no cambia la semántica:** controla quién accede, no el resultado de las operaciones.
3. **`eval` equivale a la shell `mongo`:** usa el mismo intérprete JavaScript del servidor y la misma API `db.accounts.update(...)`. En ambos los números JS se guardan como Double.
   - Diferencia conocida: `print` escribe en el log del servidor en lugar de la salida estándar.
   - `eval` está obsoleto y se eliminó en MongoDB 4.2. Si se actualiza la base, hay que ejecutar la semilla con la shell, por ejemplo con Testcontainers.
4. **Mismas librerías que producción:** el driver Java y Spring Data son exactamente los mismos jar que en producción (no son dobles).

---

## 3.5 Implementación y ejecución

- **Frameworks:** JUnit 4.12, Spring Boot Test (`@DataMongoTest`), AssertJ, flapdoodle embedded MongoDB, Bean Validation (Hibernate Validator) y JaCoCo. Son los mismos que ya usa el módulo.
- **Identificación de cada caso:** cada prueba lleva `@TestCaseId("DB-x-nn")`. `VerdictListener`, registrado en el perfil Maven `data-tier`, imprime `PASS`/`FAIL`/`SKIP` por caso y lo guarda en `target/data-tier-verdicts.txt`.
- **Aisladas:** colección vacía al empezar cada prueba y sin otros servicios (ver 3.4).
- **Repetibles:** datos y fechas fijos; base efímera; mismo resultado en cualquier orden.
- **Autoverificables:** toda prueba termina en aserciones; ninguna requiere revisar la salida a mano.
- **Un solo comando:** `scripts/test-account-db.sh` (o `.ps1`) ejecuta esta suite en un contenedor `maven:3.8.6-openjdk-8` e imprime el veredicto por caso y la cobertura. La suite de la capa de servicio tiene su propio comando, `scripts/test-account-service.sh` (ver `pruebas-capa-servicio.md`).
- **Duración:** unos 25 segundos después de la primera descarga de dependencias.

Resultado de la última ejecución: **44 casos, 44 PASS, 0 FAIL**.

El módulo completo (`mvn -pl account-service test`) también pasa: 58 pruebas, 0 fallos. Son estas 44 más las 14 originales del proyecto.

Cambios hechos al proyecto para soportarlo:
- `account-service/pom.xml`: flapdoodle 1.50.3 → 2.0.3, que es la versión que gestiona Spring Boot 2.0.3 y la necesaria para MongoDB 3.6. También se agregó el perfil `data-tier` (listener y PIT).
- `.gitattributes`: los `.sh` quedan con finales de línea LF, para que funcionen al clonar en Windows.

---

## 3.6 Adecuación

### Cobertura de ramas (JaCoCo)

| Componente | Clases | Ramas | Líneas | Métodos |
|---|---|---|---|---|
| DB-1 | `Account` | n/a (0 ramas) | 19/19 | 13/13 |
| DB-1 | `Item` | n/a (0 ramas) | 16/16 | 11/11 |
| DB-1 | `Saving` | n/a (0 ramas) | 16/16 | 11/11 |
| DB-1 | `Currency` | n/a (0 ramas) | 3/3 | 4/5 |
| DB-1 | `TimePeriod` | n/a (0 ramas) | 2/2 | 3/4 |
| DB-2 | `AccountRepository.findByName` | no medible | — | — |
| DB-3 | `save` / `deleteById` (de `CrudRepository`) | no medible | — | — |
| DB-4 | `account-service-dump.js` | 0 ramas; 3/3 sentencias | — | — |

**Por qué la cobertura de ramas no aplica:**
- **DB-1:** las clases del esquema son getters y setters, sin ninguna decisión. Lo que hace el mapeo vive en `MappingMongoConverter`, que es código de Spring y no se instrumenta.
- **DB-2 y DB-3:** `AccountRepository` es una interfaz sin bytecode propio. Spring Data genera la implementación en tiempo de ejecución como proxy, y el motor de Mongo ejecuta la consulta.
- **DB-4:** no hay herramienta de cobertura para JavaScript ejecutado dentro de Mongo. El script tiene 3 sentencias (`print`, `update`, `print`) sin ramas, y todas se ejecutan en cada caso DB-S.

Por eso la adecuación se mide principalmente con mutación (abajo) y con la cobertura de las condiciones de los contratos: cada partición, cada valor límite, cada transición T1–T5 y cada regla R1–R6 tiene al menos un caso (ver 3.3).

**Partes sin ejecutar:**
- `Currency.valueOf(String)` y `TimePeriod.valueOf(String)`: Spring convierte los enums con el método genérico `Enum.valueOf(Class, String)`, no con el `valueOf` que el compilador genera en cada enum. No es lógica del proyecto.
- `User` (excluida del reporte): no se persiste. Es solo el cuerpo de la petición de registro.

### Pruebas de mutación

Se aplicaron a tres componentes:

| Componente | Herramienta | Operadores |
|---|---|---|
| DB-1 | PIT 1.4.11 sobre `Account`, `Item` y `Saving` | Operadores por defecto: retornos nulos, vacíos y booleanos |
| DB-2 | Mutantes manuales (`manual-mutants.sh`) | Se reemplaza la semántica de `findByName` con `@Query`: operador relacional, regex, predicado eliminado, campo cambiado, OR con constante |
| DB-4 | Mutantes manuales (`manual-mutants.sh`) | Sobre una copia del `.js`: opción de upsert, filtro, operación, `_id`, elementos, tipos, valores |

Cada mutante se evalúa con la suite de su componente. PIT muta bytecode de Java, así que no puede mutar una interfaz sin implementación (DB-2) ni un archivo JavaScript (DB-4); por eso esos dos usan operadores definidos a mano.

| Componente | Mutantes | Ronda 1 (muertos) | Ronda 2, tras reforzar (muertos) | Equivalentes | Puntaje final |
|---|---|---|---|---|---|
| DB-1 (PIT) | 18 | 12 → 66,7 % | 18 → **100 %** | 0 | 100 % |
| DB-2 (consulta) | 10 | 9 | 9 | 1 (QM09) | 9/9 no equivalentes = **100 %** |
| DB-4 (semilla) | 12 | 10 | 11 | 0 | 11/12 = **91,7 %** |

#### Mutantes sobrevivientes y análisis

**DB-1, ronda 1. Seis sobrevivientes:**
- `Saving.getDeposit` y `Saving.getCapitalization`, cada uno con retorno reemplazado por `true` y por `false`.
- `Saving.getCurrency` reemplazado por `null`.
- `Item.getIcon` reemplazado por `""`.

Todos sobrevivieron por un defecto del oráculo, no del código. `assertSameContent` obtiene el valor esperado y el leído con **el mismo getter**, así que un getter mutado devuelve el mismo valor falso en ambos lados y la comparación pasa. Los demás getters sí murieron, porque algún caso los compara con un valor literal o con el documento crudo (por ejemplo, DB-M-03 para los montos). Además, el fixture solo usaba `deposit = true` y `capitalization = false`, así que el mutante que devuelve la constante de ese mismo valor no se distinguía.

**DB-2, QM09 `{ 'name': ?0 }`. Equivalente:** el `QueryMapper` de Spring traduce la propiedad `name` a `_id` porque es el `@Id` de `Account`. La consulta resultante es idéntica a la original, así que ninguna prueba puede matarlo.

**DB-4, SM11 (interés 3.32 → 3.33). Sobreviviente aceptado:** el contrato de la semilla ([README], [COM]) exige una cuenta "precargada", no valores concretos. Matarlo exigiría fijar cada número del script en la prueba. Eso sería una prueba de cambio (falla ante cualquier edición legítima de los datos de demo) y no verificaría ningún contrato.

**DB-4, SM12 (`"deposit": true` → `"deposit": "yes"`). Sobrevivió en la ronda 1:** Spring convierte el String `"yes"` en `true` al leer, así que comparar el objeto leído no detecta que en la base quedó un tipo incorrecto. Como otros clientes podrían leer la colección directamente, eso viola el esquema de DB-1.

#### Pruebas reforzadas a partir de la mutación

| Caso | Cambio | Mutantes que ahora mueren |
|---|---|---|
| DB-M-01 | Se agregaron aserciones contra valores literales del fixture (moneda `USD`, íconos `meal`, `tourism`, `wallet`), independientes de los getters | `Saving.getCurrency` → null, `Item.getIcon` → "" |
| DB-M-13 (nuevo) | Partición de los dos valores booleanos: (true, false) y (false, true), verificados en el documento crudo y en el objeto leído | los 4 mutantes de `getDeposit` y `getCapitalization` |
| DB-S-07 | Se verifica el tipo BSON crudo de `deposit`, `capitalization` y `currency` en el documento de la semilla | SM12 |

Lección para el resto de la suite: comparar dos objetos con los mismos accesores no sirve como oráculo cuando lo que se prueba son esos accesores. Al menos un caso por campo tiene que comparar contra un valor literal o contra el documento crudo.

### Hallazgos de calidad

Las pruebas documentan seis comportamientos de la capa de datos que conviene corregir o, al menos, conocer:

1. **Validación no aplicada en la capa de datos** (DB-M-08, DB-Q-09): `@NotNull` y `@Length` solo se validan en el controlador. Cualquier escritura que no pase por `PUT /accounts/current` puede guardar datos inválidos. Registrar un `ValidatingMongoEventListener` lo cerraría.
2. **Actualizaciones perdidas** (DB-W-11): sin `@Version`, dos escrituras concurrentes sobre la misma cuenta se pisan sin error. `AccountServiceImpl.saveChanges` hace "leer–modificar–guardar", así que está expuesto.
3. **Excepciones inconsistentes por el límite de 16 MiB** (DB-W-05, DB-W-09): según exista o no el `name`, el error llega traducido por Spring (`DataIntegrityViolationException`) o crudo del driver (`BsonSerializationException`). Quien maneje errores de acceso a datos no captura el segundo caso.
4. **Cuentas sin nombre** (DB-W-07): `save` con `name = null` no falla, sino que crea una cuenta con un ObjectId aleatorio como nombre.
5. **Esquema inconsistente entre la app y la semilla** (DB-S-07, DB-M-09): la app guarda los montos como String (`"3.320"`) y la semilla como Double (`5900.0`). Funciona porque Spring convierte al leer, pero la colección mezcla dos representaciones del mismo campo y la demo se lee con escala 1 (`5900.0`).
6. **Datos corruptos impiden leer la cuenta** (DB-M-10, DB-M-12): un enum desconocido o un monto no numérico hacen fallar toda la lectura de esa cuenta, no solo el campo afectado.
