import { test, expect } from './support/fixtures.js';

// TC-01 · FR-01 · Flujo de navegación
// Abrir la página inicial, mostrar la opción de demostración y seleccionar "Demo account".
// Esperado: se ve la cuenta demo y sus secciones principales, sin error.
test('TC-01 la cuenta demo muestra ingresos, gastos y ahorros', async ({ app }) => {
  await app.openDemo();
  await app.getIn();

  await expect(app.incomesColumn).toBeVisible();
  await expect(app.expensesColumn).toBeVisible();
  await expect(app.savingsColumn).toBeVisible();
  await expect(app.incomeItems.first()).toBeVisible();
  await expect(app.expenseItems.first()).toBeVisible();
  expect(await app.numericValue(app.savingsValue), 'monto de ahorro de la demo').toBeGreaterThan(0);

  expect(app.dialogs, 'la demo no debe mostrar mensajes de error').toEqual([]);
  expect(app.pageErrors, 'la interfaz no debe tener errores de JavaScript').toEqual([]);
});
