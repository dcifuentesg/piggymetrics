import { test, expect } from './support/fixtures.js';

// TC-05 · FR-04, FR-06 · Transición de estados
// sesión cerrada → sesión iniciada → cuenta visible → cierre de sesión → sesión cerrada
// Esperado: la pantalla de acceso vuelve a estar visible y la cuenta deja de mostrarse.
test('TC-05 cerrar sesión vuelve a la pantalla de acceso', async ({ app, page }) => {
  const account = await app.createAccount('tc05');
  await app.logout();                                  // estado inicial: sesión cerrada

  await app.login(account.username, account.password); // → sesión iniciada
  await app.expectGreetingFor(account.username);
  await app.getIn();                                   // → cuenta visible
  await expect(app.settingsPage).toBeVisible();

  await app.logout();                                  // → cierre de sesión
  await app.expectLoginScreen();
  await expect(app.settingsPage).toBeHidden();

  await page.reload();                                 // la sesión sigue cerrada al recargar
  await app.expectLoginScreen();
});
