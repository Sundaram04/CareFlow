import assert from 'node:assert/strict';
import { test } from 'node:test';

const origin = process.env.CAREFLOW_URL || 'http://localhost:18089';

test('interactive Railway proxy serves the demo and protects private endpoints and writes', async () => {
  const site = await fetch(`${origin}/`);
  assert.equal(site.status, 200);
  assert.match(await site.text(), /<title>CareFlow/);

  const health = await fetch(`${origin}/healthz`);
  assert.equal(health.status, 200);
  assert.equal((await health.json()).status, 'UP');

  const response = await fetch(`${origin}/api/v1/demo/state`);
  assert.equal(response.status, 200);
  const viewer = await response.json();
  assert.equal(viewer.writable, false);
  assert.equal(viewer.demoAvailable, true);
  const session = response.headers.getSetCookie()[0].split(';')[0];
  const noCsrf = await fetch(`${origin}/api/v1/demo/start`, {
    method: 'POST', headers: { Cookie: session },
  });
  assert.equal(noCsrf.status, 403);

  const metrics = await fetch(`${origin}/actuator/metrics`);
  assert.equal(metrics.status, 404);
});
