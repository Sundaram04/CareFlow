import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: './e2e',
  use: { baseURL: process.env.CAREFLOW_URL || 'http://localhost:18088', trace: 'retain-on-failure' },
  reporter: 'list',
});
