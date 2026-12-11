import { test, expect } from './support/fixtures.js';
import { VALID_PASSWORD, usernameOfLength } from './support/data.js';

// TC-02 · FR-02 · Valores límite
// Registrar una cuenta con usuario de 3 caracteres y contraseña de 6 (los mínimos). Identificador único.
// Esperado: el registro avanza a la pantalla de correo y permite continuar al inicio de cuenta.
test('TC-02 registro con usuario de 3 caracteres y contraseña de 6', async ({ app }) => {
  await app.openRegistration();

  // Un nombre de 3 caracteres puede existir de una ejecución anterior: se reintenta con otro.
  let username;
  let result;
  for (let attempt = 1; attempt <= 5; attempt++) {
    username = usernameOfLength(3);
    result = await app.submitRegistration(username, VALID_PASSWORD);
    if (result.ok || !/already exists/i.test(result.message)) break;
  }
  test.info().annotations.push({ type: 'usuario', description: username });

  expect(result.message, 'el registro no debe mostrar mensajes').toBeNull();
  await expect(app.mailForm).toBeVisible();

  await app.skipEmail();
  await app.expectGreetingFor(username);
});
