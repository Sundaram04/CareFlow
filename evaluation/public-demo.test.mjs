import assert from 'node:assert/strict';
import { test } from 'node:test';

const origin = new URL(process.env.CAREFLOW_PUBLIC_URL || process.env.CAREFLOW_PREVIEW_URL || 'http://localhost:18089');
if (process.env.CAREFLOW_PUBLIC_URL) {
  assert.equal(origin.protocol, 'https:');
  assert.ok(origin.hostname.endsWith('.up.railway.app'), 'Expected a Railway-generated domain');
}

const request = (path, options) => fetch(new URL(path, origin), { redirect: 'error', ...options });

test('public site and health endpoint respond', async () => {
  const index = await request('/');
  assert.equal(index.status, 200);
  assert.match(await index.text(), /<title>CareFlow/);
  const health = await request('/healthz');
  assert.equal(health.status, 200);
  assert.equal((await health.json()).status, 'UP');
});

test('viewer can inspect a completed fictional recovery and its approved policy', async () => {
  const response = await request('/api/v1/demo/state');
  assert.equal(response.status, 200);
  assert.equal(response.headers.get('set-cookie'), null);
  const state = await response.json();
  assert.equal(state.writable, false);
  assert.equal(state.demoAvailable, false);
  const shift = state.shifts.find(item => item.clientName === 'Eleanor Price');
  assert.equal(shift.status, 'ASSIGNED');
  assert.equal(shift.caregiverName, 'Jordan Lee');
  const recovery = state.cases.find(item => item.shiftId === shift.id);
  assert.equal(recovery.status, 'ASSIGNED');
  for (const type of ['SHIFT_CANCELLED', 'OFFER_DELIVERED', 'REPLY_RECORDED', 'ASSIGNMENT_APPROVED']) {
    assert.ok(recovery.events.some(event => event.type === type), 'Missing event: ' + type);
  }
  assert.ok(recovery.citations.some(citation => citation.section === 'Approval'
    && state.policies.some(policy => policy.id === citation.documentId && policy.status === 'ACTIVE')));
  assert.ok(state.cases.some(item => item.status === 'ESCALATED'));
});

test('public route rejects writes and withholds private API routes', async () => {
  const state = await (await request('/api/v1/demo/state')).json();
  const shift = state.shifts[0];
  const recovery = state.cases[0];
  for (const path of ['/api/v1/demo/start', '/api/v1/demo/state', '/api/v1/shifts/' + shift.id + '/cancel',
    '/api/v1/cases/' + recovery?.id + '/approve', '/api/v1/policies']) {
    assert.equal((await request(path, { method: 'POST' })).status, 403, path);
  }
  assert.equal((await request('/api/v1/policies/search?question=test')).status, 404);
  assert.equal((await request('/actuator/metrics')).status, 404);
});
