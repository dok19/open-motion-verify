import test from 'node:test';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { mkdtempSync, rmSync, rmdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { evaluate, openProof, summitPolicy } from '../server/verifier.mjs';
import { VerificationLedger } from '../server/ledger.mjs';
import { localServer } from '../examples/server/http.mjs';
import { alpha, beta, points, NOW, sample, signer } from '../fixtures/synthetic.mjs';

const configuration = summitPolicy({ points });
const sign = signer();
const proof = options => sample(options);
const evaluateSample = value => evaluate(sign(value), value.account, { now: NOW, configuration }).verdict;
function ledgerTest(name, body) {
  test(name, () => {
    const ledger = new VerificationLedger(':memory:', { points });
    try { body(ledger); } finally { ledger.close(); }
  });
}
function approve(ledger, envelope, account = alpha) {
  const fingerprint = openProof(envelope, account, NOW).fingerprint;
  ledger.setApproval(account, fingerprint, true);
  return fingerprint;
}

test('synthetic hike verifies in the absence of Google Play services', () => {
  const result = evaluateSample(proof());
  assert.equal(result.state, 'accepted');
  assert.equal(result.metrics.meters, 1080);
  assert.equal(result.metrics.up, 222.5);
  assert.equal(result.observations[0].kind, 'summit');
});
test('synthetic running uses the running speed envelope', () => {
  const result = evaluateSample(proof({ sport: 'RUNNING' }));
  assert.equal(result.state, 'accepted');
  assert.equal(result.metrics.meters, 3060);
  assert.deepEqual(result.observations, []);
});
for (const sport of ['WALKING', 'CYCLING']) {
  test(sport + ' is a preview and earns no verified distance', () => {
    const result = evaluateSample(proof({ sport }));
    assert.equal(result.state, 'held');
    assert.equal(result.reason, 'sport_preview');
    assert.equal(result.metrics.meters, 0);
  });
}
for (const [kind, ar] of [['CAR', 'IN_VEHICLE'], ['CABLE_CAR', undefined], ['ELEVATOR', undefined]]) {
  test(kind + ' signals prevent activity credit', () => {
    const result = evaluateSample(proof({ patch: { kind, ar, status: 'EXCLUDED' } }));
    assert.equal(result.state, 'rejected');
    assert.equal(result.metrics.excluded, 90);
  });
}
test('unknown trail lifts remain pending', () => {
  assert.equal(evaluateSample(proof({ patch: { kind: 'CABLE_CAR', status: 'PENDING' } })).state, 'held');
});
test('mock positions override reported verified status', () => {
  const result = evaluateSample(proof({ patch: { mock: true } }));
  assert.equal(result.state, 'rejected');
  assert.equal(result.reasons.mock_or_jump, 90);
});
test('GPS loss or poor horizontal accuracy remains held', () => {
  for (const a of [undefined, 48]) {
    const result = evaluateSample(proof({ patch: { a } }));
    assert.equal(result.state, 'held');
    assert.equal(result.reasons.location_quality, 90);
  }
});
test('unsupported altitude and inflated barometric gain earn no ascent', () => {
  const result = evaluateSample(proof({ patch: { gain: 88, z: 99999, va: 200, p: 1200 } }));
  assert.equal(result.metrics.up, 0);
  assert.deepEqual(result.observations, []);
});
test('missing accelerometer/stride evidence remains held', () => {
  for (const patch of [{ rms: undefined }, { steps: undefined }]) {
    const result = evaluateSample(proof({ patch }));
    assert.equal(result.state, 'held');
    assert.equal(result.metrics.up, 0);
  }
});
test('a gap resets ascent and prevents carry-over', () => {
  const sample = proof();
  sample.segments[1].a = 75;
  assert.equal(evaluateSample(sample).metrics.up, 217.5);
});
test('coverage is bounded by signed elapsed time', () => {
  const sample = proof();
  sample.elapsed--;
  assert.equal(evaluateSample(sample).reason, 'elapsed_mismatch');
});
test('a signature fails after changing a payload byte', () => {
  const envelope = sign(proof());
  envelope.payload = envelope.payload.replace('"gain":2.5', '"gain":9.9');
  assert.equal(evaluate(envelope, alpha, { now: NOW }).verdict.reason, 'invalid_signature');
});
test('device public key substitution fails verification', () => {
  const envelope = sign(proof());
  envelope.key = signer()(proof()).key;
  assert.equal(evaluate(envelope, alpha, { now: NOW }).verdict.reason, 'invalid_signature');
});
test('the authenticated account is bound to the signed account', () => {
  assert.equal(evaluate(sign(proof()), beta, { now: NOW }).verdict.reason, 'account_mismatch');
});
test('unknown JSON properties including raw coordinates are rejected', () => {
  const sample = proof();
  sample.track = [[0, 0]];
  assert.equal(evaluateSample(sample).reason, 'invalid_evidence');
});
test('ground truth cannot be inferred from latitude-free MSL or location accuracy gaps', () => {
  for (const patch of [{ msl: false }, { va: 20 }, { a: 18 }]) {
    assert.deepEqual(evaluateSample(proof({ patch })).observations, []);
  }
});
test('summit and visit use different target radii and observation counts', () => {
  const sample = proof();
  sample.observations.pop();
  assert.equal(evaluateSample(sample).observations[0].kind, 'visit');
  sample.observations[1].index = sample.observations[0].index;
  assert.deepEqual(evaluateSample(sample).observations, []);
});
test('configured points and physically plausible observation clocks are required', () => {
  const sample = proof();
  assert.deepEqual(evaluate(sign(sample), alpha, { now: NOW }).verdict.observations, []);
  sample.observations[0].at -= 180000;
  sample.observations[1].at -= 180000;
  assert.deepEqual(evaluateSample(sample).observations, []);
});
ledgerTest('approval, idempotent retransmission, and conflicting IDs', ledger => {
  const sample = proof();
  const envelope = sign(sample);
  assert.equal(ledger.submit(alpha, envelope, NOW).state, 'held');
  approve(ledger, envelope);
  assert.equal(ledger.submit(alpha, envelope, NOW).state, 'accepted');
  const retry = ledger.submit(alpha, sign(sample), NOW);
  assert.equal(retry.state, 'duplicate');
  assert.equal(retry.metrics.meters, 1080);
  sample.segments[0].d++;
  assert.equal(ledger.submit(alpha, sign(sample), NOW).reason, 'session_conflict');
});
ledgerTest('copying captured evidence to another ID and reordered JSON is rejected', ledger => {
  const sample = proof();
  const original = sign(sample);
  approve(ledger, original);
  assert.equal(ledger.submit(alpha, original, NOW).state, 'accepted');
  sample.id = randomUUID();
  sample.segments = sample.segments.map(window => Object.fromEntries(Object.entries(window).reverse()));
  assert.equal(ledger.submit(alpha, sign(sample), NOW).reason, 'capture_replayed');
});
ledgerTest('overlapping sessions do not credit twice and revocation blocks fresh evidence', ledger => {
  const first = sign(proof());
  const fp = approve(ledger, first);
  assert.equal(ledger.submit(alpha, first, NOW).state, 'accepted');
  assert.equal(ledger.submit(alpha, sign(proof({ end: NOW - 8000 })), NOW).reason, 'overlapping_session');
  ledger.setApproval(alpha, fp, false);
  assert.equal(ledger.submit(alpha, sign(proof({ end: NOW - 9_000_000 })), NOW).reason, 'device_revoked');
});
test('durable ledger deduplicates after closing and reopening', () => {
  const folder = mkdtempSync(join(tmpdir(), 'openmotionverify-test-'));
  const file = join(folder, 'reference.sqlite');
  const envelope = sign(proof());
  try {
    const first = new VerificationLedger(file);
    try {
      approve(first, envelope);
      assert.equal(first.submit(alpha, envelope, NOW).state, 'accepted');
    } finally { first.close(); }
    const second = new VerificationLedger(file);
    try { assert.equal(second.submit(alpha, envelope, NOW).state, 'duplicate'); }
    finally { second.close(); }
  } finally {
    rmSync(file, { force: true });
    rmdirSync(folder);
  }
});
test('closed TCP listener, reconnect, and lost acknowledgement are handled with the same envelope', async () => {
  const ledger = new VerificationLedger();
  const envelope = sign(proof({ end: Date.now() - 3000 }));
  ledger.setApproval(alpha, openProof(envelope, alpha).fingerprint, true);
  const bearer = randomUUID();
  const server = localServer({ ledger, account: alpha, bearer });
  const close = () => new Promise((resolve, reject) => server.close(error => error ? reject(error) : resolve()));
  const listen = port => new Promise(resolve => server.listen(port, '127.0.0.1', resolve));
  try {
    await listen(0);
    const { port } = server.address();
    const send = (token = bearer) => fetch('http://127.0.0.1:' + port + '/v1/evidence', {
      method: 'POST', headers: { authorization: 'Bearer ' + token, 'content-type': 'application/json', connection: 'close' },
      body: JSON.stringify(envelope)
    });
    assert.equal((await send('unauthenticated')).status, 401);
    assert.equal((await (await send()).json()).state, 'accepted');
    await close();
    await assert.rejects(send());
    await listen(port);
    assert.equal((await (await send()).json()).state, 'duplicate');
  } finally {
    if (server.listening) await close();
    ledger.close();
  }
});
