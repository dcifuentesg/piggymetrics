import { test, expect } from './support/fixtures.js';

// TC-07 · FR-08, FR-09 · Partición de equivalencia (gasto válido / inválido)
// Añadir un gasto con título y valor válidos; luego intentar un valor cero y, por separado, un título vacío.
// Esperado: el gasto válido se guarda; la entrada incompleta o en cero no se incorpora y la interfaz
// indica el problema.
test('TC-07 solo se guarda el gasto válido', async ({ app }) => {
  const account = await app.createAccount('tc07');
  await app.getIn();

  // Partición válida
  await app.addItem('expense', 'Arriendo', 800);
  await expect(app.expenseItems).toHaveCount(1);

  // Partición inválida: valor cero
  await app.openItemModal('expense');
  await app.fillItemModal('Cero', 0);
  await app.modalSave.click();
  await expect(app.modalValue, 'el valor se marca con error').toHaveClass(/modalvalueerror/);
  await expect(app.itemModal, 'la ventana sigue abierta').toHaveClass(/modal-show/);
  await app.modalClose.click();
  await expect(app.expenseItems).toHaveCount(1);

  // Partición inválida: título vacío
  await app.openItemModal('expense');
  await app.fillItemModal('', 150);
  await app.modalSave.click();
  await expect(app.modalTitle, 'el título se marca con error').toHaveClass(/modaltitleerror/);
  await expect(app.itemModal).toHaveClass(/modal-show/);
  await app.modalClose.click();
  await expect(app.expenseItems).toHaveCount(1);

  // Lo guardado en el servidor: solo el gasto válido
  await app.relogin(account);
  await expect(app.expenseItems).toHaveCount(1);
  await expect(app.expenseItems.first()).toContainText('Arriendo');
});
