import { test, expect } from './support/fixtures.js';

// TC-09 · FR-10 · Partición de equivalencia
// Guardar el monto de ahorro y activar/desactivar las opciones visibles de depósito e interés.
// Esperado: la vista refleja los cambios guardados y los mantiene al volver a iniciar sesión.
test('TC-09 la configuración de ahorro se mantiene al volver a entrar', async ({ app, page }) => {
  const account = await app.createAccount('tc09');
  await app.getIn();
  await app.addItem('income', 'Salario', 3000);
  await app.addItem('expense', 'Mercado', 400);

  // Partición 1: depósito y capitalización activos
  await app.typeInto(app.savingsValue, 5000);
  await app.setDeposit(true);
  await app.setCapitalization(true);
  await app.typeInto(app.interestValue, '3.50');
  await app.saveAndOpenStatistics();
  await page.reload();
  await app.relogin(account);

  expect(await app.numericValue(app.savingsValue)).toBe(5000);
  await expect(app.depositToggle).toBeChecked();
  await expect(app.capitalizationToggle).toBeChecked();
  expect(await app.numericValue(app.interestValue)).toBe(3.5);

  // Partición 2: depósito desactivado (la interfaz desactiva también la capitalización)
  await app.setDeposit(false);
  await expect(app.capitalizationToggle).not.toBeChecked();
  await expect(app.interestValue).toBeDisabled();
  await app.saveAndOpenStatistics();
  await page.reload();
  await app.relogin(account);

  await expect(app.depositToggle).not.toBeChecked();
  await expect(app.capitalizationToggle).not.toBeChecked();
});
