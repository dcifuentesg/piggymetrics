import { expect } from '@playwright/test';
import { VALID_PASSWORD, uniqueUsername } from '../support/data.js';

/**
 * La interfaz descarta en silencio cualquier guardado que llegue menos de 1 800 ms después del anterior
 * (main.js:316, `jsonDataSave = debounce(jsonDataSave, 1800)`, hallazgo H-06). Una persona necesita
 * más tiempo que eso entre una acción y otra; la automatización no. Para verificar la funcionalidad
 * (y no ese defecto, que tiene su propia prueba) las acciones que guardan respetan esa ventana.
 */
export const SAVE_WINDOW_MS = 1800;

/**
 * Page Object de la interfaz web de PiggyMetrics (sección 4.1).
 *
 * Reúne las acciones y localizadores de las cuatro pantallas: acceso (login/registro),
 * bienvenida ("Get in" / "Log out"), configuración (ingresos, gastos, ahorros) y estadísticas.
 *
 * La interfaz es antigua y casi no tiene etiquetas accesibles, así que se usan los id estables del HTML.
 *
 * Mensajes del sistema: la interfaz informa errores con alert(). Playwright descarta los diálogos
 * automáticamente si nadie los escucha, así que aquí se registran todos y se aceptan; las pruebas
 * los usan como oráculo (ver hallazgo H-02).
 */
export class PiggyMetricsApp {
  constructor(page) {
    this.page = page;
    this.dialogs = [];
    this.pageErrors = [];
    page.on('dialog', async (dialog) => {
      this.dialogs.push(dialog.message());
      await dialog.accept();
    });
    page.on('pageerror', (error) => this.pageErrors.push(error.message));
    this.lastSaveAt = 0;
    this.pacing = true;
    page.on('request', (request) => {
      if (request.method() === 'PUT' && request.url().endsWith('/accounts/current')) this.lastSaveAt = Date.now();
    });

    // Pantalla de acceso
    this.loginInput = page.locator('#frontloginform');
    this.passwordInput = page.locator('#frontpasswordform');
    this.loginCube = page.locator('#cube');
    this.infoButton = page.locator('#info');
    this.demoButton = page.getByRole('button', { name: 'Demo account' });
    this.createAccountLink = page.getByRole('link', { name: 'create new account' });
    this.registrationUser = page.locator('#backloginform');
    this.registrationPassword = page.locator('#backpasswordform');
    this.registerButton = page.locator('button.regbutton');
    this.mailForm = page.locator('#mailform');
    this.mailInput = page.locator('#backmailform');
    this.subscribeButton = page.getByRole('button', { name: 'Subscribe to notifications' });
    this.skipMailLink = page.locator('#skipmail a');

    // Pantalla de bienvenida
    this.greetingName = page.locator('#lefttitle');
    this.getInButton = page.locator('#plus');
    this.logoutButton = page.locator('#minus');

    // Pantalla de configuración
    // El contenedor #settingspage mide 0×0 (sus hijos tienen posición absoluta) y Playwright lo
    // considera oculto; la columna de ahorros sí tiene tamaño y solo existe en esta pantalla.
    this.settingsPage = page.locator('#settingspage #savings');
    this.incomesColumn = page.locator('#incomes');
    this.expensesColumn = page.locator('#expenses');
    this.savingsColumn = page.locator('#savings');
    this.incomeItems = page.locator('#incomeslider .incomeitem');
    this.expenseItems = page.locator('#expenseslider .expenseitem');
    this.itemModal = page.locator('#add-modal');
    this.modalValue = page.locator('.modalvalue');
    this.modalTitle = page.locator('.modaltitle');
    this.modalSave = page.locator('.modal-save');
    this.modalClose = page.locator('#add-modal .modal-close');
    this.savingsValue = page.locator('#savingsvalue');
    this.interestValue = page.locator('#percentvalue');
    // Los checkbox reales están ocultos (display: none); lo que la persona ve y pulsa es su interruptor.
    this.depositToggle = page.locator('#deposit');
    this.capitalizationToggle = page.locator('#capitalization');
    this.depositSwitch = page.locator('#deposit + label.button');
    this.capitalizationSwitch = page.locator('#capitalization + label.button');
    this.saveButton = page.locator('#savebutton');
    this.backToGreeting = page.locator('#logoclickplace');

    // Pantalla de estadísticas
    // La interfaz alterna entre la estructura de gastos (visible por defecto) y la de ingresos (al pasar
    // el cursor); ambas están en la página, así que se leen sin exigir que estén a la vista.
    this.incomesSummary = page.locator('#incomes-lines-container .lines-title');
    this.expensesSummary = page.locator('#expenses-lines-container .lines-title');
    this.spareValue = page.locator('#outer-circle-value');
  }

  // ------------------------------------------------------------------ acceso

  async open() {
    await this.page.goto('/');
    await expect(this.loginInput).toBeVisible();
  }

  async openDemo() {
    await this.infoButton.click();
    await this.demoButton.click();
    await this.expectGreetingFor('demo');
  }

  /**
   * Inicia sesión como lo hace una persona: escribe el usuario, presiona Enter y escribe la contraseña.
   *
   * Tras el Enter la interfaz gira el formulario (animación 3D) y pone el foco en el campo de contraseña,
   * que Playwright no siempre considera visible (hallazgo H-03). Por eso la contraseña se escribe con el
   * teclado sobre el elemento enfocado, igual que una persona, sin localizarlo por visibilidad.
   */
  async login(username, password) {
    await this.loginInput.fill(username);
    await this.loginInput.press('Enter');
    await expect(this.loginCube).toHaveClass(/flippedform/);
    await expect(this.passwordInput).toBeFocused();
    await this.page.keyboard.type(password);
    await this.page.keyboard.press('Enter');
  }

  async expectGreetingFor(username) {
    await expect(this.greetingName).toBeVisible();
    await expect(this.greetingName).toContainText(username);
    await expect(this.getInButton).toBeVisible();
  }

  async expectLoginScreen() {
    await expect(this.loginInput).toBeVisible();
    await expect(this.greetingName).toBeHidden();
  }

  // ------------------------------------------------------------------ registro

  async openRegistration() {
    await this.createAccountLink.click();
    await expect(this.registrationUser).toBeVisible();
  }

  /**
   * Envía el formulario de registro y espera la respuesta visible: el formulario de correo (éxito)
   * o un mensaje del sistema (rechazo). Devuelve { ok, message }.
   */
  async submitRegistration(username, password) {
    const dialogsBefore = this.dialogs.length;
    await this.registrationUser.fill(username);
    await this.registrationPassword.fill(password);
    await this.registerButton.click();
    await expect
      .poll(async () => this.dialogs.length > dialogsBefore || (await this.mailForm.isVisible()), {
        message: 'el registro debe mostrar el formulario de correo o un mensaje',
      })
      .toBe(true);
    const message = this.dialogs.length > dialogsBefore ? this.dialogs[this.dialogs.length - 1] : null;
    return { ok: message === null, message };
  }

  async skipEmail() {
    await this.skipMailLink.click();
  }

  async subscribeEmail(email) {
    await this.mailInput.fill(email);
    await this.subscribeButton.click();
  }

  /** Crea una cuenta nueva con usuario único, omite el correo y deja la sesión en la bienvenida. */
  async createAccount(prefix = 'e2e') {
    const credentials = { username: uniqueUsername(prefix), password: VALID_PASSWORD };
    await this.openRegistration();
    const result = await this.submitRegistration(credentials.username, credentials.password);
    expect(result.message, 'mensaje inesperado al registrar').toBeNull();
    await this.skipEmail();
    await this.expectGreetingFor(credentials.username);
    return credentials;
  }

  // ------------------------------------------------------------------ navegación con sesión

  async getIn() {
    await this.getInButton.click();
    await expect(this.settingsPage).toBeVisible();
  }

  async goBackToGreeting() {
    await this.backToGreeting.click();
    await expect(this.logoutButton).toBeVisible();
  }

  async logout() {
    if (await this.settingsPage.isVisible()) {
      await this.goBackToGreeting();
    }
    await this.logoutButton.click();
    await this.expectLoginScreen();
  }

  /** Cierra sesión, vuelve a entrar y abre la configuración: comprueba lo que el servidor guardó. */
  async relogin({ username, password }) {
    await this.logout();
    await this.login(username, password);
    await this.expectGreetingFor(username);
    await this.getIn();
  }

  // ------------------------------------------------------------------ ingresos y gastos

  /** Ritmo de una persona: no dispara otro guardado dentro de la ventana en que la interfaz lo descartaría. */
  async respectSaveWindow() {
    if (!this.pacing) return;
    const remaining = this.lastSaveAt + SAVE_WINDOW_MS + 100 - Date.now();
    if (remaining > 0) await this.page.waitForTimeout(remaining);
  }

  /** Espera la respuesta del guardado automático (PUT accounts/current) que dispara una acción. */
  waitForAccountSave() {
    return this.page.waitForResponse(
      (r) => r.url().endsWith('/accounts/current') && r.request().method() === 'PUT',
    );
  }

  async openItemModal(kind) {
    const column = kind === 'income' ? this.incomesColumn : this.expensesColumn;
    await column.locator(`.${kind}s-sprite-title`).click();
    await expect(this.itemModal).toHaveClass(/modal-show/);
  }

  async fillItemModal(title, amount) {
    await this.modalValue.click();
    await this.modalValue.press('ControlOrMeta+a');
    await this.modalValue.pressSequentially(String(amount));
    await this.modalTitle.fill(title);
  }

  /** Añade un ingreso o gasto válido y espera a que el servidor lo guarde. */
  async addItem(kind, title, amount) {
    await this.openItemModal(kind);
    await this.fillItemModal(title, amount);
    await this.respectSaveWindow();
    const saved = this.waitForAccountSave();
    await this.modalSave.click();
    expect((await saved).ok(), 'el servidor debe aceptar el guardado').toBe(true);
    await expect(this.itemModal).not.toHaveClass(/modal-show/);
    await expect(this.items(kind).filter({ hasText: title })).toBeVisible();
  }

  items(kind) {
    return kind === 'income' ? this.incomeItems : this.expenseItems;
  }

  // ------------------------------------------------------------------ ahorros

  /** Escribe un monto tecla por tecla, como una persona; el control decide qué caracteres acepta. */
  async typeInto(field, text) {
    await field.click();
    await field.press('ControlOrMeta+a');
    await field.press('Backspace');
    await field.pressSequentially(String(text));
    await field.press('Tab');
  }

  /** Valor numérico que muestra un control de monto (sin separadores de miles ni el signo %). */
  async numericValue(field) {
    const shown = await field.inputValue();
    return Number(shown.replace(/[\s%]/g, ''));
  }

  async setDeposit(checked) {
    if ((await this.depositToggle.isChecked()) !== checked) {
      await this.depositSwitch.click();
    }
    await expect(this.depositToggle).toBeChecked({ checked });
  }

  async setCapitalization(checked) {
    if ((await this.capitalizationToggle.isChecked()) !== checked) {
      await this.capitalizationSwitch.click();
    }
    await expect(this.capitalizationToggle).toBeChecked({ checked });
  }

  /** Botón "Save" de la configuración: guarda y abre las estadísticas. */
  async saveAndOpenStatistics() {
    await this.respectSaveWindow();
    const saved = this.waitForAccountSave();
    await this.saveButton.click();
    expect((await saved).ok(), 'el servidor debe aceptar el guardado').toBe(true);
  }

  /** Total mensual que muestra el panel de estadísticas, p. ej. "Incomes structure (1 000/Month)". */
  async monthlyTotal(summary) {
    await expect(summary).toContainText('/Month');
    const text = await summary.textContent();
    const match = text.match(/\(([^/]*)\//);
    // El paréntesis trae monto y moneda, p. ej. "(1 000 USD /Month)": se conservan solo los dígitos.
    const digits = match ? match[1].replace(/[^\d.-]/g, '') : '';
    return { text: text.trim().replace(/\s+/g, ' '), value: digits === '' ? NaN : Number(digits) };
  }

  /** "Spare" (ingresos − gastos por mes) que muestra el círculo principal de las estadísticas. */
  async spareMonthly() {
    await expect(this.spareValue).toBeVisible();
    await expect(this.spareValue).not.toHaveText('');
    const text = (await this.spareValue.textContent()).trim();
    return { text, value: Number(text.replace(/\s/g, '')) };
  }
}
