// All coordinates, sensor windows, accounts and key pairs in these fixtures are synthetic.
import { generateKeyPairSync, randomUUID, sign } from 'node:crypto';
export const alpha = '11111111-1111-4111-8111-111111111111';
export const beta = '22222222-2222-4222-8222-222222222222';
export const points = [{ id: 'test_ridge', height: 1100 }];
export const NOW = Date.UTC(2026, 0, 15, 12);
export function signer() {
  const pair = generateKeyPairSync('ec', { namedCurve: 'prime256v1' });
  const key = pair.publicKey.export({ type: 'spki', format: 'der' }).toString('base64');
  return proof => {
    const payload = JSON.stringify(proof);
    return { payload, key, sig: sign('sha256', Buffer.from(payload), pair.privateKey).toString('base64') };
  };
}
export function sample({ account = alpha, sport = 'HIKING', end = NOW - 3000, count = 90, summit = true, patch } = {}) {
  const t = 8;
  const segments = Array.from({ length: count }, (_, i) => ({
    t, d: sport === 'RUNNING' ? 34 : 12, a: 4, va: 3,
    z: 1100 - 2.5 * (count - 1 - i), msl: true,
    p: 1010 * (1 - 2.5 / 44330) ** (i / .190295), gain: i ? 2.5 : 0,
    steps: sport === 'RUNNING' ? 21 : 13, rms: 1.15, gyro: .32, beats: 13,
    mock: false, status: 'VERIFIED', kind: sport === 'RUNNING' ? 'RUN' : 'HIKE',
    ...patch
  }));
  const proof = {
    id: randomUUID(), version: 1, account, sport, began: end - count * t * 1000, endedAt: end,
    elapsed: count * t, segments
  };
  if (summit && count >= 3) {
    proof.observations = [2, 1, 0].map(i => ({ peak: 'test_ridge', distance: 4 + i * 6, at: end - 8000 * i, index: count - i - 1 }));
  }
  return proof;
}
