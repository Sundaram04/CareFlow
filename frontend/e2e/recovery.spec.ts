import { expect, test } from '@playwright/test';

test('caregivers respond to their own offers and the coordinator approves the replacement', async ({ page }) => {
  await page.goto('/');
  await page.getByRole('button', { name: 'Start private demo' }).click();
  await page.getByRole('button', { name: 'Schedule', exact: true }).click();
  const shift = page.getByRole('row', { name: /Eleanor Price/ });
  await shift.getByRole('button', { name: 'Simulate cancel' }).click();
  await expect(page.getByRole('heading', { name: 'Eleanor Price' })).toBeVisible();
  await expect(page.locator('.candidate').filter({ hasText: 'Taylor Reed' })).toContainText('Missing required skill');
  await page.getByRole('button', { name: 'Start demo outreach' }).click();

  const personas = page.getByLabel('Preview demo role');
  await personas.selectOption({ label: 'Caregiver · Sam Rivera' });
  await expect(page.getByRole('heading', { name: 'My offers' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Recovery cases' })).toHaveCount(0);
  await page.getByRole('button', { name: 'Reply', exact: true }).click();
  await page.getByLabel('Reply text').fill("Sorry, I can't take this shift.");
  await page.getByRole('button', { name: 'Send demo reply' }).click();
  await expect(page.getByText('Declined', { exact: true })).toBeVisible();
  await personas.selectOption({ label: 'Caregiver · Jordan Lee' });
  await expect(page.getByText('Declined', { exact: true })).toHaveCount(0);
  await page.getByRole('button', { name: 'Reply', exact: true }).click();
  await page.getByLabel('Reply text').fill('Yes, I can cover this shift.');
  await page.route('**/api/v1/offers/*/respond', async route => {
    const response = await route.fetch();
    expect(response.status()).toBe(200);
    await route.abort();
  }, { times: 1 });
  await page.getByRole('button', { name: 'Send demo reply' }).click();
  await expect(page.getByRole('alert')).toBeVisible();
  await page.getByRole('button', { name: 'Send demo reply' }).click();
  await expect(page.getByText('Accepted', { exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Approve', exact: true })).toHaveCount(0);
  await personas.selectOption({ label: 'Coordinator · Demo Coordinator' });
  const jordan = page.locator('.candidate').filter({ hasText: 'Jordan Lee' });
  await expect(jordan.getByText('Accepted', { exact: true })).toBeVisible();
  await expect(page.getByText('Reply recorded', { exact: true })).toHaveCount(2);
  await expect(page.getByText(/operations policy.*v1.*Approval/)).toBeVisible();
  await page.reload();
  await page.getByRole('button', { name: 'Recovery cases', exact: false }).first().click();
  await jordan.getByRole('button', { name: 'Approve' }).click();
  await expect(page.getByText('Replacement approved.', { exact: true })).toBeVisible();
  await expect(page.getByText('Assignment approved', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Schedule', exact: true }).click();
  await expect(shift).toContainText('Jordan Lee');
  await expect(shift).toContainText('Covered');
});
