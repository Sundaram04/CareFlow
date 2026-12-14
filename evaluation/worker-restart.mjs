import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { setTimeout as wait } from 'node:timers/promises';

const origin = process.env.CAREFLOW_URL || 'http://localhost:18088';
let cookie;
let token;

async function request(path, method = 'GET', body) {
  const response = await fetch(origin + '/api/v1' + path, {
    method,
    headers: {
      ...(cookie && { Cookie: cookie }),
      ...(token && { 'X-CSRF-TOKEN': token }),
      ...(body && { 'Content-Type': 'application/json' }),
    },
    body: body && JSON.stringify(body),
  });
  if (response.headers.has('set-cookie')) cookie = response.headers.getSetCookie()[0].split(';')[0];
  const result = await response.json();
  assert.equal(response.status, 200, JSON.stringify(result));
  token = result.csrfToken || token;
  return result;
}

function worker(operation) {
  const result = spawnSync('docker', ['compose', operation, 'worker'], { stdio: 'inherit' });
  if (result.error) throw result.error;
  assert.equal(result.status, 0, 'Compose failed to ' + operation + ' the worker');
}

async function openCase(shift) {
  const state = await request('/shifts/' + shift.id + '/cancel', 'POST');
  return state.cases.find(item => item.shiftId === shift.id);
}

await request('/demo/state');
const initial = await request('/demo/start', 'POST');
worker('stop');
try {
  const queued = await openCase(initial.shifts.find(shift => shift.clientName === 'Eleanor Price'));
  const outreach = await request('/cases/' + queued.id + '/outreach', 'POST');
  assert.ok(outreach.cases.find(item => item.id === queued.id).offers.every(offer => offer.status === 'QUEUED'));
  const expiring = await openCase(initial.shifts.find(shift => shift.clientName === 'Arthur Williams'));
  await request('/cases/' + expiring.id + '/deadline', 'POST', { deadlineAt: new Date(Date.now() + 2500).toISOString() });
  await wait(2750);
  const offline = await request('/demo/state');
  assert.equal(offline.cases.find(item => item.id === expiring.id).status, 'OPEN');
  worker('start');
  let recovered;
  for (let attempt = 0; attempt < 60; attempt++) {
    const state = await request('/demo/state');
    const delivery = state.cases.find(item => item.id === queued.id);
    const overdue = state.cases.find(item => item.id === expiring.id);
    if (delivery.offers.some(offer => offer.status === 'DELIVERED') && overdue.status === 'ESCALATED') {
      recovered = { delivery, overdue };
      break;
    }
    await wait(500);
  }
  assert.ok(recovered, 'Queued delivery and overdue escalation must resume after restart');
  assert.ok(recovered.delivery.offers.every(offer => offer.status === 'DELIVERED'));
  assert.equal(recovered.delivery.events.filter(event => event.type === 'OFFER_DELIVERED').length, recovered.delivery.offers.length);
  assert.equal(recovered.overdue.events.filter(event => event.type === 'CASE_ESCALATED').length, 1);
  console.log('Worker resumed queued offers exactly once and escalated an overdue case after restart.');
} finally {
  worker('start');
}
