import { test, expect } from './support/fixtures.js';

// TC-06 · FR-07 · Partición de equivalencia (ingreso válido)
// En una cuenta nueva, añadir un ingreso con título no vacío y valor válido; guardar.
// Esperado: el ingreso aparece en la sección correspondiente y continúa visible al volver a entrar.
test('TC-06 un ingreso válido se guarda y persiste al volver a entrar', async ({ app }) => {
  const account = await app.createAccount('tc06');
  await app.getIn();
  await expect(app.incomeItems).toHaveCount(0);

  await app.addItem('income', 'Salario', 2500);

  await expect(app.incomeItems).toHaveCount(1);
  await expect(app.incomeItems.first()).toContainText('Salario');
  await expect(app.incomeItems.first()).toContainText('2 500');

  await app.relogin(account);
  await expect(app.incomeItems).toHaveCount(1);
  await expect(app.incomeItems.first()).toContainText('Salario');
  await expect(app.incomeItems.first()).toContainText('2 500');
});
