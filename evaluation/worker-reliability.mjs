import assert from 'node:assert/strict';
import { spawn, spawnSync } from 'node:child_process';
import { once } from 'node:events';
import { createInterface } from 'node:readline';
import { setTimeout as wait } from 'node:timers/promises';

const origin = new URL(process.env.CAREFLOW_URL || 'http://localhost:18088');
assert.ok(/^careflow-drill-[a-z0-9-]+$/.test(process.env.COMPOSE_PROJECT_NAME || ''),
  'Set COMPOSE_PROJECT_NAME to a fresh careflow-drill-* test project');
assert.ok(['localhost', '127.0.0.1'].includes(origin.hostname), 'The drill only supports a loopback Compose deployment');
const psql = ['exec', '-T', 'db', 'psql', '-XqAt', '-U', 'careflow', '-d', 'careflow', '-v', 'ON_ERROR_STOP=1'];

function compose(...args) {
  const result = spawnSync('docker', ['compose', ...args], { encoding: 'utf8', timeout: 60_000 });
  if (result.error) throw result.error;
  assert.equal(result.status, 0, result.stderr);
  return result.stdout.trim();
}

const sql = command => compose(...psql, '-c', command);
const apiProbe = path => compose('exec', '-T', 'api', 'curl', '-sS', '--max-time', '3', '-o', '/dev/null',
  '-w', '%{http_code}', `http://localhost:8080/actuator/${path}`);
const workerProbe = () => compose('exec', '-T', 'worker', 'curl', '-sS', '--max-time', '3', '-o', '/dev/null',
  '-w', '%{http_code}', 'http://localhost:8080/actuator/health/worker');

async function until(check, description) {
  for (let attempt = 0; attempt < 60; attempt++) {
    const result = await check();
    if (result) return result;
    await wait(400);
  }
  assert.fail(description);
}

function createSession() {
  let cookie;
  let csrf;
  const call = async (path, method = 'GET') => {
    const response = await fetch(new URL(`/api/v1${path}`, origin), {
      method, signal: AbortSignal.timeout(8_000),
      headers: { ...(cookie && { Cookie: cookie }), ...(csrf && { 'X-CSRF-TOKEN': csrf }) },
    });
    const result = await response.json();
    assert.equal(response.status, 200, JSON.stringify(result));
    cookie = response.headers.getSetCookie()[0]?.split(';')[0] || cookie;
    csrf = result.csrfToken || csrf;
    call.requestId = response.headers.get('x-request-id');
    return result;
  };
  return call;
}

async function openCase() {
  const call = createSession();
  await call('/demo/state');
  const state = await call('/demo/start', 'POST');
  const shift = state.shifts.find(item => item.clientName === 'Eleanor Price');
  const cancelled = await call(`/shifts/${shift.id}/cancel`, 'POST');
  const id = cancelled.cases.find(item => item.shiftId === shift.id).id;
  assert.match(id, /^[0-9a-f-]{36}$/);
  return { id, enqueue: async () => {
    await call(`/cases/${id}/outreach`, 'POST');
    assert.match(call.requestId, /^[0-9a-f-]{36}$/);
    assert.equal(sql(`SELECT correlation_id FROM workflow_job WHERE case_id='${id}'`), call.requestId);
  } };
}

function jobState(id) {
  return sql(`SELECT state || ':' || attempts FROM workflow_job WHERE case_id='${id}'`);
}

function deliveries(id) {
  return sql(`SELECT (SELECT count(*) FROM outreach_offer WHERE case_id='${id}'),
      (SELECT count(*) FROM simulated_delivery d JOIN outreach_offer o ON o.id=d.offer_id WHERE o.case_id='${id}'),
      (SELECT count(*) FROM audit_event WHERE case_id='${id}' AND type='OFFER_DELIVERED')`);
}

assert.equal(apiProbe('health/liveness'), '200');
assert.equal(apiProbe('health/readiness'), '200');
assert.equal(apiProbe('health/worker'), '503', 'The split API has scheduling disabled');
assert.equal(apiProbe('metrics'), '403');
assert.equal((await fetch(new URL('/actuator/metrics', origin))).status, 404);
if (process.env.CARE_METRICS_TOKEN) {
  // Pass only the environment variable name through Compose, keeping the token out of process arguments.
  const status = compose('exec', '-T', 'worker', 'sh', '-ec',
    'curl -fsS -H "Authorization: Bearer $CARE_METRICS_TOKEN" http://localhost:8080/actuator/metrics/careflow.jobs.queued');
  assert.equal(JSON.parse(status).name, 'careflow.jobs.queued');
}

const recovery = await openCase();
compose('stop', 'worker');
let blocker;
let blockerExited;
async function unlockOffers() {
  if (!blocker) return;
  blocker.stdin.end('ROLLBACK;\n\\q\n');
  blocker = undefined;
  await blockerExited;
}
try {
  await recovery.enqueue();
  assert.equal(jobState(recovery.id), 'QUEUED:0');
  blocker = spawn('docker', ['compose', ...psql], { stdio: ['pipe', 'pipe', 'inherit'] });
  blockerExited = once(blocker, 'exit');
  let locked = false;
  const lines = createInterface({ input: blocker.stdout });
  lines.on('line', line => { if (line === 'LOCK_READY') locked = true; });
  blocker.stdin.write(`BEGIN;
    SELECT id FROM outreach_offer WHERE case_id='${recovery.id}' FOR NO KEY UPDATE;
    \\echo LOCK_READY\n`);
  await until(() => locked, 'The test connection must lock the fictional offers');
  compose('start', 'worker');
  const waitingOnOffer = () => sql(`SELECT pid || ':' || xact_start FROM pg_stat_activity
      WHERE wait_event_type='Lock' AND query LIKE 'UPDATE outreach_offer SET status=%'`);
  const firstAttempt = await until(waitingOnOffer, 'The worker must reach the offer update after inserting a delivery inside its transaction');
  await until(() => waitingOnOffer() !== firstAttempt, 'The blocked transaction must time out while the test still holds the lock');
  await until(() => workerProbe() === '503', 'A failed worker poll must make its readiness fail');
  assert.equal(jobState(recovery.id), 'QUEUED:0', 'An expired transaction must leave the job attempt unspent');
  await until(waitingOnOffer, 'The worker must retry the interrupted transaction without charging the job');
  compose('kill', '-s', 'SIGKILL', 'worker');
  // PostgreSQL may only observe the closed client connection after leaving the lock wait.
  await unlockOffers();
  await until(() => !waitingOnOffer(),
  'PostgreSQL must close the killed worker transaction');
  assert.equal(jobState(recovery.id), 'QUEUED:0');
  assert.match(deliveries(recovery.id), /^[1-9]\d*\|0\|0$/);
} finally {
  await unlockOffers();
  compose('start', 'worker');
}
await until(() => jobState(recovery.id) === 'DONE:1', 'The interrupted job must commit after restart');
const [offers, delivered, audit] = deliveries(recovery.id).split('|');
assert.equal(delivered, offers);
assert.equal(audit, offers);
console.log('In-flight SIGKILL rolled back partial delivery and the worker resumed exactly once.');

compose('stop', 'db');
try {
  assert.equal(apiProbe('health/liveness'), '200');
  assert.equal(apiProbe('health/readiness'), '503');
  assert.equal((await fetch(new URL('/healthz', origin))).status, 503);
} finally {
  compose('start', 'db');
}
await until(() => apiProbe('health/readiness') === '200', 'API readiness must recover without restarting the API');
await until(() => workerProbe() === '200', 'Worker readiness must recover after PostgreSQL restarts');
assert.equal(jobState(recovery.id), 'DONE:1');
assert.equal(deliveries(recovery.id), `${offers}|${offers}|${offers}`);
console.log('PostgreSQL outage changed readiness, and both application processes recovered in place.');

const poison = await openCase();
const neighbor = await openCase();
sql(`CREATE FUNCTION careflow_drill_reject_delivery() RETURNS trigger LANGUAGE plpgsql AS $$
      BEGIN
        IF EXISTS (SELECT FROM outreach_offer WHERE id=NEW.offer_id AND case_id='${poison.id}') THEN
          RAISE check_violation USING MESSAGE='fictional delivery failure';
        END IF;
        RETURN NEW;
      END; $$;
    CREATE TRIGGER careflow_drill_reject_delivery BEFORE INSERT ON simulated_delivery
      FOR EACH ROW EXECUTE FUNCTION careflow_drill_reject_delivery();`);
compose('up', '-d', '--no-deps', '--no-build', '--scale', 'worker=2', '--wait', 'worker');
try {
  await Promise.all([poison.enqueue(), neighbor.enqueue()]);
  await until(() => jobState(poison.id) === 'FAILED:3', 'The failing job must exhaust exactly three attempts');
  await until(() => jobState(neighbor.id) === 'DONE:1', 'The healthy neighbor must complete once');
  assert.equal(sql(`SELECT string_agg(type, ',' ORDER BY id) FROM audit_event WHERE case_id='${poison.id}'
      AND type IN ('DELIVERY_RETRY','DELIVERY_FAILED')`), 'DELIVERY_RETRY,DELIVERY_RETRY,DELIVERY_FAILED');
  assert.equal(sql(`SELECT status FROM recovery_case WHERE id='${poison.id}'`), 'NEEDS_REVIEW');
  assert.match(deliveries(poison.id), /^[1-9]\d*\|0\|0$/);
  const [total, markers, events] = deliveries(neighbor.id).split('|');
  assert.equal(markers, total);
  assert.equal(events, total);
  console.log('Two workers exhausted the poison job once and committed the neighboring job once.');
} finally {
  sql('DROP TRIGGER careflow_drill_reject_delivery ON simulated_delivery; DROP FUNCTION careflow_drill_reject_delivery();');
  compose('up', '-d', '--no-deps', '--no-build', '--scale', 'worker=1', 'worker');
}
