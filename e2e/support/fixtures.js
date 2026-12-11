import { test as base, expect } from '@playwright/test';
import { PiggyMetricsApp } from '../pages/PiggyMetricsApp.js';

/**
 * Fixture `app`: abre la página inicial con un navegador limpio (sin sesión previa) y entrega el Page Object.
 *
 * Si el gateway no responde, el caso se omite como INCONCLUSO (sección 4.2) en lugar de fallar.
 * Al terminar adjunta como evidencia los mensajes del sistema (alert) que aparecieron.
 */
export const test = base.extend({
  app: async ({ page, request }, use, testInfo) => {
    const reachable = await request
      .get('/')
      .then((response) => response.ok())
      .catch(() => false);
    testInfo.skip(!reachable, `INCONCLUSO: el sistema no responde en ${testInfo.project.use.baseURL}`);

    const app = new PiggyMetricsApp(page);
    await app.open();
    await use(app);

    if (app.dialogs.length > 0) {
      await testInfo.attach('mensajes-del-sistema.txt', {
        body: app.dialogs.map((m, i) => `${i + 1}. ${m}`).join('\n'),
        contentType: 'text/plain',
      });
    }
  },
});

export { expect };
