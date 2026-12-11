import { test, expect } from './support/fixtures.js';

// H-02 · Revisión del hallazgo (no es un caso del diseño TC-01..TC-11)
// El informe reportaba que al registrar un usuario existente "no se presenta un mensaje claro".
// La aplicación sí lo informa, pero con un alert() del navegador; Playwright descarta esos diálogos
// automáticamente si la prueba no los escucha, por eso la automatización original no lo vio y quedó
// esperando la siguiente pantalla hasta el timeout.
test('H-02 registrar un usuario existente muestra un mensaje y no avanza', async ({ app }) => {
  const account = await app.createAccount('h02');
  await app.logout();
  await app.openRegistration();

  const result = await app.submitRegistration(account.username, account.password);

  expect(result.ok).toBe(false);
  expect(result.message).toBe('Sorry, account with the same name already exists.');
  await expect(app.mailForm).toBeHidden();
  await expect(app.registrationUser).toBeVisible();
});
