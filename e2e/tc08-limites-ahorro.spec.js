import { test, expect } from './support/fixtures.js';

// TC-08 · FR-11 · Valores límite
// Monto de ahorro 0, 1, 999999999 y 1000000000; interés 0.00, 0.01, 99.99 y 100.00.
// Esperado: los valores dentro de límites se aceptan y guardan; los que los exceden se rechazan
// o se marcan como inválidos. (Límites supuestos desde los controles: monto 0–999999999, interés 0.00–99.99.)
test.describe('TC-08 límites de ahorro e interés', () => {
  let account;

  test.beforeEach(async ({ app }) => {
    account = await app.createAccount('tc08');
    await app.getIn();
    await app.setDeposit(true); // el interés solo se habilita con depósito activo
  });

  for (const amount of [0, 1, 999999999]) {
    test(`monto ${amount} (dentro del rango) se acepta`, async ({ app }) => {
      await app.typeInto(app.savingsValue, amount);
      expect(await app.numericValue(app.savingsValue)).toBe(amount);
    });
  }

  test('monto 1000000000 (fuera del rango) no se acepta', async ({ app }) => {
    await app.typeInto(app.savingsValue, 1000000000);
    const shown = await app.numericValue(app.savingsValue);
    expect(shown, `valor mostrado: ${shown}`).toBeLessThanOrEqual(999999999);
  });

  for (const interest of ['0.00', '0.01', '99.99']) {
    test(`interés ${interest} (dentro del rango) se acepta`, async ({ app }) => {
      await app.typeInto(app.interestValue, interest);
      expect(await app.numericValue(app.interestValue)).toBe(Number(interest));
    });
  }

  test('interés 100.00 (fuera del rango) no se acepta', async ({ app }) => {
    await app.typeInto(app.interestValue, '100.00');
    const shown = await app.numericValue(app.interestValue);
    expect(shown, `valor mostrado: ${shown}`).toBeLessThanOrEqual(99.99);
  });

  test('los máximos 999999999 y 99.99 se guardan', async ({ app }) => {
    // El botón Save exige al menos un ingreso y un gasto.
    await app.addItem('income', 'Salario', 1000);
    await app.addItem('expense', 'Comida', 100);
    await app.typeInto(app.savingsValue, 999999999);
    await app.typeInto(app.interestValue, '99.99');

    await app.saveAndOpenStatistics();
    await app.page.reload();
    await app.relogin(account);

    expect(await app.numericValue(app.savingsValue)).toBe(999999999);
    expect(await app.numericValue(app.interestValue)).toBe(99.99);
  });
});
