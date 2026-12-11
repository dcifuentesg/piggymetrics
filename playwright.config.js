import { defineConfig, devices } from '@playwright/test';

/**
 * Entregable 03 — pruebas de sistema de PiggyMetrics desde la interfaz web (caja negra).
 * Requiere el sistema levantado: docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d
 */
export default defineConfig({
  testDir: './e2e',
  // Los casos comparten un único sistema desplegado: se ejecutan uno a la vez, en orden.
  fullyParallel: false,
  workers: 1,
  retries: 0,
  timeout: 90_000,
  expect: { timeout: 15_000 },
  reporter: [['list'], ['html', { open: 'never' }]],
  use: {
    baseURL: process.env.BASE_URL || 'http://localhost',
    // La interfaz está diseñada para un ancho fijo de 1150 px (meta viewport).
    viewport: { width: 1280, height: 860 },
    screenshot: 'on',
    trace: 'retain-on-failure',
    video: 'retain-on-failure',
  },
  projects: [
    { name: 'chromium', use: { ...devices['Desktop Chrome'], viewport: { width: 1280, height: 860 } } },
  ],
});
