import { test, expect } from './support/fixtures.js';
import { SAVE_WINDOW_MS } from './pages/PiggyMetricsApp.js';

// H-06 · Evidencia del hallazgo (no es un caso del diseño TC-01..TC-11)
// La interfaz descarta en silencio un guardado que llega menos de 1 800 ms después del anterior
// (main.js:316). Si la persona añade un segundo ítem dentro de esa ventana, este se ve en pantalla
// pero no llega al servidor y desaparece al volver a entrar.
//
// Resultado esperado (FR-07, FR-08): ambos ítems se conservan.
// Se marca como falla esperada: mientras el defecto exista, este caso "falla como se espera";
// si alguien lo corrige, Playwright avisará que la prueba empezó a pasar.
test('H-06 dos ítems añadidos seguidos se conservan al volver a entrar', async ({ app }) => {
  test.fail(true, 'Defecto conocido H-06: el segundo guardado dentro de 1 800 ms se descarta');
  app.pacing = false;

  const account = await app.createAccount('h06');
  await app.getIn();
  await app.addItem('income', 'Salario', 1000);

  // Segundo ítem inmediatamente después, como alguien que trabaja rápido o usa el teclado.
  await app.openItemModal('expense');
  await app.fillItemModal('Arriendo', 300);
  const elapsed = Date.now() - app.lastSaveAt;
  await app.modalSave.click();
  await expect(app.expenseItems.filter({ hasText: 'Arriendo' })).toBeVisible();
  test.info().annotations.push({ type: 'ms desde el guardado anterior', description: String(elapsed) });
  expect(elapsed, 'precondición: el segundo ítem se añade dentro de la ventana').toBeLessThan(SAVE_WINDOW_MS);

  await app.relogin(account);
  await expect(app.incomeItems).toHaveCount(1);
  await expect(app.expenseItems, 'el gasto añadido debe seguir guardado').toHaveCount(1);
});
