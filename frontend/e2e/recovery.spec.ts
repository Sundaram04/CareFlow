import { expect, test } from '@playwright/test';

test('coordinator recovers a cancelled shift after reviewing simulated replies and policy', async ({ page }) => {
  await page.goto('/');
  await page.getByRole('button', { name: 'Start private demo' }).click();
  await page.getByRole('button', { name: 'Schedule', exact: true }).click();
  const shift = page.getByRole('row', { name: /Eleanor Price/ });
  await shift.getByRole('button', { name: 'Simulate cancel' }).click();
  await expect(page.getByRole('heading', { name: 'Eleanor Price' })).toBeVisible();
  await expect(page.locator('.candidate').filter({ hasText: 'Taylor Reed' })).toContainText('Missing required skill');
  await page.getByRole('button', { name: 'Start demo outreach' }).click();

  const jordan = page.locator('.candidate').filter({ hasText: 'Jordan Lee' });
  const sam = page.locator('.candidate').filter({ hasText: 'Sam Rivera' });
  await sam.getByRole('button', { name: 'Reply' }).click();
  await page.getByLabel('Reply text').fill("Sorry, I can't take this shift.");
  await page.getByRole('button', { name: 'Send demo reply' }).click();
  await expect(sam.getByText('Declined', { exact: true })).toBeVisible();
  await jordan.getByRole('button', { name: 'Reply' }).click();
  await page.getByLabel('Reply text').fill('Yes, I can cover this shift.');
  await page.getByRole('button', { name: 'Send demo reply' }).click();
  await expect(jordan.getByText('Accepted', { exact: true })).toBeVisible();
  await expect(page.getByText(/operations policy · v1 · Approval/)).toBeVisible();
  await page.reload();
  await page.getByRole('button', { name: 'Recovery cases', exact: false }).first().click();
  await jordan.getByRole('button', { name: 'Approve' }).click();
  await expect(page.getByText('Replacement approved.', { exact: true })).toBeVisible();
  await expect(page.getByText('Assignment approved', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Schedule', exact: true }).click();
  await expect(shift).toContainText('Jordan Lee');
  await expect(shift).toContainText('Covered');
});
