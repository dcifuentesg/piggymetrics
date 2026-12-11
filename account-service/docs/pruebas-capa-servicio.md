# Pruebas unitarias de la capa de servicio — AccountServiceImpl

Complementa las secciones 2.3 (selección), la tabla de casos AS-01 a AS-06 y la sección 5.3 (aislamiento) del informe. Aquí se documenta cómo se implementó cada caso, el resultado de la ejecución y los hallazgos.

**Cómo ejecutarlas** (solo requiere Docker; no usa MongoDB ni otros servicios):

```bash
scripts/test-account-service.sh        # Linux / macOS
.\scripts\test-account-service.ps1     # Windows (PowerShell)
```

La suite de la capa de datos se ejecuta aparte con `scripts/test-account-db.sh` (ver `pruebas-capa-datos.md`).

| Archivo | Contenido |
|---|---|
| `src/test/java/com/piggymetrics/account/service/AccountServiceImplUnitTest.java` | Casos del diseño, AS-01 a AS-06 |
| `src/test/java/com/piggymetrics/account/service/AccountServiceImplFindingsTest.java` | Casos AS-H01 a AS-H08, que respaldan los hallazgos |

---

## Implementación de los casos del diseño

Se ejecuta la clase real `AccountServiceImpl` (`@InjectMocks`). `AccountRepository`, `AuthServiceClient` y `StatisticsServiceClient` son mocks (`@Mock`).

El runner es `MockitoJUnitRunner.StrictStubs`, que hace fallar la prueba si se configura una respuesta que el servicio nunca usa. Así el escenario de cada caso es exactamente el que se declara.

No se levanta Spring, MongoDB ni otros servicios. Cada caso lleva `@TestCaseId("AS-xx")`, y el comando imprime un veredicto por caso.

| ID | Cómo se verifica el resultado esperado |
|---|---|
| AS-01 | Devuelve **la misma instancia** que entrega el mock (`isSameAs`). El repositorio se consulta exactamente con `"ana"`, sin otras llamadas. auth y statistics no se usan. |
| AS-02 | `findByName("")` lanza `IllegalArgumentException`. **Ninguno** de los tres mocks recibe llamadas. |
| AS-03 | Ahorro con valores literales: monto 0, interés 0, moneda `USD`, `deposit = false`, `capitalization = false`. `name = "ana"` y `lastSeen` dentro de la ventana de la llamada. Orden verificado con `InOrder`: buscar → `authClient.createUser(user)` → `repository.save`. La cuenta guardada es la misma que se devuelve. statistics no se usa. |
| AS-04 | `IllegalArgumentException` con un mensaje que incluye `"ana"`. Nunca se llama a `createUser` ni a `save`. |
| AS-05 | Nota, ingresos, gastos y ahorro son los del objeto de actualización. `lastSeen` (antes `2020-01-01`) queda dentro de la ventana de la llamada. Orden: buscar → `save(cuenta)` → `updateStatistics("ana", cuenta)`, sin otras llamadas. auth no se usa. |
| AS-06 | `IllegalArgumentException` con un mensaje que incluye `"ana"`. Nunca se llama a `save` ni a `updateStatistics`. |

**Control del reloj:** `AccountServiceImpl` usa `new Date()` directamente y no recibe un reloj inyectable (ver hallazgo H9). Por eso, en AS-03 y AS-05 `lastSeen` se verifica dentro de la ventana [antes, después] de la llamada, no contra un valor exacto.

**Sugerencia para la tabla del informe:** el orden de las llamadas (verificar → crear usuario → guardar, y guardar → actualizar estadísticas) se verifica en AS-03 y AS-05, pero no aparece en la columna "Resultado esperado". Como la sección 2.3 justifica la selección del componente justamente por "errores en el orden o en la ejecución de estas acciones", conviene agregarlo a esa columna.

## Resultado de la ejecución

| Suite | Casos | PASS | FAIL |
|---|---|---|---|
| Diseño (AS-01 a AS-06) | 6 | 6 | 0 |
| Hallazgos (AS-H01 a AS-H08) | 8 | 8 | 0 |

**Cobertura (JaCoCo):** `AccountServiceImpl` queda con 31/31 líneas y 4/4 métodos. La cobertura de ramas no aplica, porque la clase no tiene ningún `if`: sus tres decisiones (`hasLength`, `isNull`, `notNull`) están dentro de `org.springframework.util.Assert`. En su lugar, cada una de esas decisiones se ejecutó con sus dos resultados:

| Decisión | Pasa | Falla |
|---|---|---|
| `hasLength` en `findByName` | AS-01 | AS-02 |
| `isNull` en `create` | AS-03 | AS-04 |
| `notNull` en `saveChanges` | AS-05 | AS-06 |

---

## Hallazgos

Los casos **AS-Hxx** son pruebas de caracterización: documentan el comportamiento **actual**, no el deseado. Si se corrige un defecto, la prueba correspondiente debe cambiar junto con el código.

### Defectos y riesgos en `AccountServiceImpl`

| # | Hallazgo | Evidencia | Severidad |
|---|---|---|---|
| H1 | **La creación no es atómica entre servicios.** `create` llama a `authClient.createUser` **antes** de `repository.save`. Si el guardado falla (por ejemplo, MongoDB no disponible), el usuario ya existe en auth-service, pero no tiene cuenta. No hay compensación, y reintentar el registro con el mismo nombre fallaría en auth-service. | AS-H04 | Alta |
| H2 | **La creación no es segura ante concurrencia.** `create` verifica que la cuenta no exista y después la guarda, en dos pasos no atómicos. Dos registros simultáneos con el mismo nombre pueden pasar los dos la verificación. Como `save` hace upsert, el segundo sobrescribe al primero sin error. | Análisis del código + DB-W-10 de la capa de datos (la última escritura gana) | Media |
| H3 | **Las estadísticas pueden quedar desactualizadas.** `saveChanges` guarda la cuenta y luego llama a statistics-service. Si esa llamada falla, la excepción llega al cliente aunque los cambios ya quedaron guardados. En producción, el fallback de Hystrix (`StatisticsServiceClientFallback`) solo registra el error, así que las estadísticas se desincronizan en silencio. | AS-H06 | Media |
| H4 | **`create` no valida al usuario.** Con `username = null` no falla: busca `null`, crea el usuario en auth y guarda una cuenta sin nombre. Según DB-W-07 de la capa de datos, esa cuenta queda con un ObjectId aleatorio como nombre. Hoy lo evita el `@Valid` del controlador, pero el servicio no lo garantiza por sí mismo. | AS-H03 | Media |
| H5 | **`findByName` acepta nombres en blanco.** `Assert.hasLength` deja pasar `"   "`, que llega al repositorio. `Assert.hasText` lo rechazaría. | AS-H02 | Baja |
| H6 | **Cuenta inexistente → `null`.** `findByName` con un nombre válido que no existe devuelve `null`, y el controlador responde 200 con cuerpo vacío en lugar de 404. | AS-H01 | Baja |
| H7 | **Una actualización nula produce HTTP 500.** `saveChanges(name, null)` lanza `NullPointerException`, no `IllegalArgumentException`. `ErrorHandler` solo traduce `IllegalArgumentException` a 400, así que el cliente recibe un 500. | AS-H07 | Baja |

### Comportamientos correctos que vale la pena dejar fijados

| # | Comportamiento | Evidencia |
|---|---|---|
| H8a | Si auth-service falla al crear el usuario, no se guarda ninguna cuenta: no quedan cuentas sin usuario. | AS-H05 |
| H8b | `saveChanges` ignora `name` y `lastSeen` del objeto recibido: el cliente no puede renombrar la cuenta ni fijar su propio `lastSeen`. | AS-H08 |

### Sobre la prueba existente `AccountServiceTest` y el diseño de casos

| # | Hallazgo |
|---|---|
| H9 | **Problema de testabilidad:** `AccountServiceImpl` llama a `new Date()` directamente. Inyectar un `java.time.Clock` permitiría verificar `lastSeen` con un valor exacto en lugar de una ventana de tiempo. |
| H10 | **La prueba original configura el servicio real, no un mock.** `AccountServiceTest` escribe `when(accountService.findByName(...)).thenReturn(...)`, pero `accountService` es la clase real (`@InjectMocks`). Funciona por casualidad: la llamada real invoca `repository.findByName` y Mockito aplica la respuesta a esa última llamada a un mock. La prueba es engañosa y se rompería si `findByName` hiciera otra llamada antes. Lo correcto es `when(repository.findByName(...))`. |
| H11 | **La prueba original no cubre la cuenta duplicada.** No tiene un caso equivalente a AS-04, así que la verificación "la cuenta ya existe" (`Assert.isNull` en `create`) se puede eliminar sin que falle ninguna prueba. Una ejecución exploratoria de PIT lo confirmó: es el único mutante que sobrevive a la prueba original con los operadores por defecto. AS-04 lo detecta. |
| H12 | **La prueba original no verifica efectos ausentes.** `shouldFailWhenNoAccountsExistedWithGivenName` solo espera la excepción; no comprueba que no se llame a `save` ni a `updateStatistics`. AS-06 sí lo hace. |
| H13 | **Particiones que no están en la tabla del diseño:** nombre válido pero inexistente en `findByName` (AS-H01), nombre `null` o en blanco (AS-H02) y fallos de las dependencias (AS-H04, AS-H05, AS-H06). Se sugiere agregarlos a la tabla como AS-07 en adelante, con la técnica "partición de equivalencia inválida / caso excepcional". |
