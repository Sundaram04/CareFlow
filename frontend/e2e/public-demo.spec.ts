import { expect, test } from '@playwright/test';

const preview = process.env.CAREFLOW_PUBLIC_URL || process.env.CAREFLOW_PREVIEW_URL;

test('public Railway preview opens a completed fictional recovery with no write controls', async ({ page }) => {
  test.skip(!preview, 'Set CAREFLOW_PUBLIC_URL or CAREFLOW_PREVIEW_URL');
  await page.goto(preview!);
  await expect(page.getByRole('heading', { name: 'Eleanor Price' })).toBeVisible();
  await expect(page.getByText('Read-only sample', { exact: true })).toBeVisible();
  await expect(page.getByText('Assignment approved', { exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: /start private demo|simulat|approve|reply/i })).toHaveCount(0);
  await page.getByText('Demo East operations policy · v1 · Approval', { exact: true }).click();
  await expect(page.getByText(/Only an agency coordinator(?: or admin)? may approve/)).toBeVisible();
  await page.getByRole('button', { name: 'Open policy version' }).click();
  await expect(page.getByRole('heading', { name: 'Agency knowledge' })).toBeVisible();
  await expect(page.getByRole('button', { name: /activate|retire/i })).toHaveCount(0);
});
