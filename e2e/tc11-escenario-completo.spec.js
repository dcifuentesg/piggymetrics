import { test, expect } from './support/fixtures.js';
import { VALID_PASSWORD, testEmail, uniqueUsername } from './support/data.js';

// TC-11 · FR-02, FR-06, FR-09, FR-10, FR-12 · Escenario encadenado 2
// Registrar cuenta, omitir o ingresar correo de notificaciones, configurar ahorros, cerrar sesión y volver a entrar.
// Esperado: la cuenta vuelve a estar disponible y conserva los datos guardados; cualquier fallo
// externo se registra con evidencia.
for (const email of ['omitir', 'ingresar']) {
  test(`TC-11 escenario completo (${email} correo)`, async ({ app, page }) => {
    const account = { username: uniqueUsername('tc11'), password: VALID_PASSWORD };

    // Registro (FR-02) y correo de notificaciones
    await app.openRegistration();
    const result = await app.submitRegistration(account.username, account.password);
    expect(result.message).toBeNull();
    if (email === 'omitir') {
      await app.skipEmail();
    } else {
      await app.subscribeEmail(testEmail(account.username));
    }
    await app.expectGreetingFor(account.username);

    // Datos financieros (FR-09: un ítem inválido no se agrega) y ahorros (FR-10)
    await app.getIn();
    await app.addItem('income', 'Salario', 2000);
    await app.addItem('expense', 'Transporte', 150);
    await app.openItemModal('expense');
    await app.fillItemModal('Invalido', 0);
    await app.modalSave.click();
    await expect(app.modalValue).toHaveClass(/modalvalueerror/);
    await app.modalClose.click();
    await app.typeInto(app.savingsValue, 1200);
    await app.setDeposit(true);
    await app.saveAndOpenStatistics();

    // Estadísticas (FR-12): se registran como evidencia y se verifican en TC-10
    const incomes = await app.monthlyTotal(app.incomesSummary);
    test.info().annotations.push({ type: 'panel', description: incomes.text });

    // Cierre de sesión (FR-06) y vuelta a entrar: los datos se conservan
    await page.reload();
    await app.relogin(account);
    await expect(app.incomeItems).toHaveCount(1);
    await expect(app.incomeItems.first()).toContainText('Salario');
    await expect(app.expenseItems).toHaveCount(1);
    await expect(app.expenseItems.first()).toContainText('Transporte');
    expect(await app.numericValue(app.savingsValue)).toBe(1200);
    await expect(app.depositToggle).toBeChecked();
    expect(app.dialogs, 'sin mensajes de error en todo el recorrido').toEqual([]);
  });
}
