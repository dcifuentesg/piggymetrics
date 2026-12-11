import { test, expect } from './support/fixtures.js';
import { VALID_PASSWORD, uniqueUsername, usernameOfLength } from './support/data.js';

// TC-03 · FR-03 · Valores límite
// Intentar registrar con usuario de 2 caracteres y, por separado, con contraseña de 5.
// Esperado: el sistema informa la regla y no crea una cuenta ni permite continuar.
const RULE = 'Username must be at least 3 characters and password - at least 6';

const cases = [
  { name: 'usuario de 2 caracteres', username: () => usernameOfLength(2), password: VALID_PASSWORD },
  { name: 'contraseña de 5 caracteres', username: () => uniqueUsername('tc03'), password: 'clav5' },
];

for (const c of cases) {
  test(`TC-03 registro rechazado: ${c.name}`, async ({ app }) => {
    const username = c.username();
    await app.openRegistration();

    const result = await app.submitRegistration(username, c.password);

    expect(result.ok).toBe(false);
    expect(result.message).toContain(RULE);
    await expect(app.mailForm, 'no debe avanzar a la pantalla de correo').toBeHidden();
    await expect(app.registrationUser, 'sigue en el formulario de registro').toBeVisible();
  });
}
