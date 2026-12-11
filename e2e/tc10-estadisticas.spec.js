import { test, expect } from './support/fixtures.js';

// TC-10 · FR-07, FR-08, FR-12 · Escenario encadenado 1
// Crear cuenta, añadir ingreso y gasto, guardar y abrir el panel de estadísticas.
// Esperado: el flujo termina sin error y el panel muestra resultados coherentes con las entradas.
//
// Oráculo: ingreso de 1 000 USD/mes y gasto de 300 USD/mes en una cuenta en USD →
// el panel debe mostrar "Incomes structure (1 000/Month)", "Expenses structure (300/Month)"
// y un ahorro disponible ("Spare") de 700 por mes.
test('TC-10 las estadísticas reflejan los ingresos y gastos registrados', async ({ app }) => {
  await app.createAccount('tc10');
  await app.getIn();
  await app.addItem('income', 'Salario', 1000);
  await app.addItem('expense', 'Arriendo', 300);

  await app.saveAndOpenStatistics();

  const incomes = await app.monthlyTotal(app.incomesSummary);
  const expenses = await app.monthlyTotal(app.expensesSummary);
  const spare = await app.spareMonthly();
  test.info().annotations.push({ type: 'panel', description: `${incomes.text} | ${expenses.text} | Spare ${spare.text}` });

  expect(app.dialogs, 'el flujo no debe mostrar errores').toEqual([]);
  expect(app.pageErrors, 'sin errores de JavaScript').toEqual([]);
  expect(incomes.value, `ingresos mostrados: "${incomes.text}"`).toBe(1000);
  expect(expenses.value, `gastos mostrados: "${expenses.text}"`).toBe(300);
  expect(spare.value, `ahorro disponible mostrado: "${spare.text}"`).toBe(700);
});
