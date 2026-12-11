import { test } from './support/fixtures.js';
test('diag', async ({ app, page }) => {
  page.on('request', r => { if (r.url().includes('/accounts') || r.url().includes('/statistics')) console.log('REQ', r.method(), r.url()); });
  page.on('response', r => { if (r.url().includes('/accounts')) console.log('RES', r.status(), r.request().method(), r.url()); });
  await app.createAccount('diag');
  await app.getIn();
  console.log('-- add income'); await app.addItem('income', 'Salario', 1000);
  console.log('-- add expense'); await app.addItem('expense', 'Arriendo', 300);
  console.log('-- click save'); await app.saveButton.click();
  await page.waitForTimeout(3000);
  console.log('flipped:', await page.locator('#lastlogoflipper').evaluate(e => e.classList.contains('flippedcard')), 'errors:', app.pageErrors, app.dialogs);
});
