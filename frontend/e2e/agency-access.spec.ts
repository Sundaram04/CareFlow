import { expect, test } from '@playwright/test';

test('agency admin invites a coordinator into their workspace and revokes the separate session', async ({ page, browser }) => {
  await page.goto('/');
  await page.getByRole('button', { name: 'Start private demo' }).click();
  await page.getByLabel('Preview demo role').selectOption({ label: 'Agency Admin · Demo Agency Admin' });
  await expect(page.getByRole('heading', { name: 'Agency access' })).toBeVisible();
  await page.getByLabel('Display name').fill('Alex Review');
  await page.getByLabel('Username').fill('alex-review');
  await page.getByRole('button', { name: 'Create invitation' }).click();
  const link = page.getByLabel('Invitation link');
  await expect(link).toBeVisible();

  const context = await browser.newContext();
  try {
    const invited = await context.newPage();
    await invited.goto(await link.inputValue());
    await expect(invited.getByRole('heading', { name: 'Accept workspace invitation' })).toBeVisible();
    await invited.getByLabel('Password').fill('demo-test-password-2026');
    await invited.getByRole('button', { name: 'Accept invitation' }).click();
    await expect(invited.getByText('Alex Review', { exact: true })).toBeVisible();
    await expect(invited.getByLabel('Preview demo role')).toHaveCount(0);
    await expect(invited.getByRole('button', { name: 'Agency access' })).toHaveCount(0);

    await page.getByRole('button', { name: 'Refresh data' }).click();
    await page.getByRole('button', { name: 'Knowledge base' }).click();
    await page.getByRole('button', { name: 'Agency access' }).click();
    const member = page.locator('.access-list').first().getByRole('listitem').filter({ hasText: 'Alex Review' });
    await member.getByRole('button', { name: 'Revoke access' }).click();
    await expect(member).toContainText('revoked');
    await invited.getByRole('button', { name: 'Refresh data' }).click();
    await expect(invited.getByText('Demo Viewer', { exact: true })).toBeVisible();
  } finally {
    await context.close();
  }
});
