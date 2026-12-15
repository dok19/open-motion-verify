import { createHash, createPublicKey, verify } from 'node:crypto';

const day = 86_400_000;
const sportPolicy = {
  HIKING: { speed: 3.6, cadence: 0.55, grade: 0.75 },
  RUNNING: { speed: 8, cadence: 1.6, grade: 0.42 }
};
const kinds = new Set('RUN WALK HIKE STAIRS FLAT CAR MOTORCYCLE BICYCLE ELEVATOR ESCALATOR CABLE_CAR REST POOR_GPS JUMP UNCERTAIN'.split(' '));
const statuses = new Set(['VERIFIED', 'PENDING', 'EXCLUDED', 'PAUSED']);
const activities = new Set(['RUNNING', 'WALKING', 'ON_FOOT', 'STILL', 'IN_VEHICLE', 'ON_BICYCLE']);
const segmentRanges = {
  t: [0.2, day / 1000], d: [0, 2000], gain: [0, 100], a: [0, 1e6],
  z: [-10000, 100000], va: [0, 1e6], p: [200, 1300], steps: [0, 20000],
  rms: [0, 1000], beats: [0, 20000], gyro: [0, 100], speed: [0, 500]
};
const validZoneId = id => typeof id === 'string' && /^[a-zA-Z0-9_-]{1,64}$/.test(id);
export const isUuid = id => typeof id === 'string' && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(id);
const inRange = (value, min, max) => Number.isFinite(value) && value >= min && value <= max;
export const hash = data => createHash('sha256').update(data).digest('hex');

class InvalidEvidence extends Error {}
function check(ok, reason = 'invalid_evidence') {
  if (!ok) throw new InvalidEvidence(reason);
}
function shape(object, keys) {
  check(object && typeof object === 'object' && !Array.isArray(object) &&
    Object.keys(object).every(key => keys.includes(key)));
}
function decode(value, maxLength) {
  check(typeof value === 'string' && value.length <= maxLength && /^[A-Za-z0-9+/]+={0,2}$/.test(value), 'invalid_signature');
  const bytes = Buffer.from(value, 'base64');
  check(bytes.toString('base64') === value, 'invalid_signature');
  return bytes;
}
function validateSegment(window) {
  shape(window, [...Object.keys(segmentRanges), 'ar', 'mock', 'msl', 'status', 'kind']);
  for (const [key, bounds] of Object.entries(segmentRanges)) {
    if (['t', 'd', 'gain'].includes(key) || window[key] !== undefined) check(inRange(window[key], ...bounds));
  }
  check(typeof window.mock === 'boolean' && (window.msl === undefined || typeof window.msl === 'boolean'));
  check(window.ar === undefined || activities.has(window.ar));
  check(window.steps === undefined || Number.isInteger(window.steps));
  check(window.beats === undefined || Number.isInteger(window.beats));
  check(statuses.has(window.status) && kinds.has(window.kind));
}
function validateProof(proof, account, now) {
  shape(proof, ['version', 'id', 'account', 'sport', 'began', 'endedAt', 'elapsed', 'segments', 'observations']);
  check(proof.version === 1 && isUuid(proof.id));
  check(isUuid(account) && proof.account === account, 'account_mismatch');
  check(['HIKING', 'RUNNING', 'WALKING', 'CYCLING'].includes(proof.sport), 'unsupported_sport');
  check(Number.isSafeInteger(proof.began) && Number.isSafeInteger(proof.endedAt) &&
    inRange(proof.began, now - 90 * day, now + 30000) &&
    inRange(proof.endedAt, proof.began, Math.min(now + 30000, proof.began + day)), 'session_time');
  check(inRange(proof.elapsed, 0, day / 1000) && proof.began + proof.elapsed * 1000 <= proof.endedAt + 3000, 'session_time');
  check(Array.isArray(proof.segments) && proof.segments.length <= 13000);
  proof.segments.forEach(validateSegment);
  const elapsed = proof.segments.reduce((total, window) => total + window.t, 0);
  check(Math.abs(elapsed - proof.elapsed) <= 0.1, 'elapsed_mismatch');
  const observations = proof.observations ?? [];
  check(Array.isArray(observations) && observations.length <= proof.segments.length);
  for (const row of observations) {
    shape(row, ['peak', 'index', 'distance', 'at']);
    check(validZoneId(row.peak) && Number.isInteger(row.index) && inRange(row.index, 0, proof.segments.length - 1) &&
      inRange(row.distance, 0, 250.01) && Number.isSafeInteger(row.at));
  }
}

export function openProof(envelope, account, now = Date.now()) {
  shape(envelope, ['payload', 'sig', 'key', 'fingerprint']);
  const { payload, sig, key } = envelope;
  check(typeof payload === 'string' && Buffer.byteLength(payload) <= 5_000_000);
  let publicKey;
  try {
    publicKey = createPublicKey({ key: decode(key, 180), format: 'der', type: 'spki' });
  } catch {
    throw new InvalidEvidence('invalid_signature');
  }
  const der = publicKey.export({ type: 'spki', format: 'der' });
  const fingerprint = hash(der);
  check(envelope.fingerprint === undefined || envelope.fingerprint === fingerprint, 'fingerprint_mismatch');
  check(publicKey.asymmetricKeyType === 'ec' && publicKey.asymmetricKeyDetails?.namedCurve === 'prime256v1' &&
    verify('sha256', Buffer.from(payload), publicKey, decode(sig, 140)), 'invalid_signature');
  let proof;
  try { proof = JSON.parse(payload); } catch { throw new InvalidEvidence('invalid_evidence'); }
  validateProof(proof, account, now);
  const capture = proof.segments.map(window => [
    ...Object.keys(segmentRanges).map(key => window[key] ?? null),
    window.mock, window.msl ?? null, window.ar ?? null
  ]);
  return { proof, fingerprint, digest: hash(payload), capture: hash(JSON.stringify([proof.began, capture])) };
}

export const summitDefaults = Object.freeze({
  radius: 40, accuracy: 12, vertical: 12, tolerance: 65, fixes: 3,
  seconds: 600, ascent: 100, meters: 500, visitRadius: 250, visitTolerance: 150
});
export function summitPolicy({ points = [], rules = {} } = {}) {
  const rule = { ...summitDefaults, ...rules };
  const catalog = new Map();
  if (!Array.isArray(points) || points.length > 128 ||
      !inRange(rule.accuracy, 1, 25) || !inRange(rule.vertical, 1, 12) ||
      !inRange(rule.visitRadius, 1, 250) || !inRange(rule.visitTolerance, 1, 150) ||
      !inRange(rule.radius, 1, rule.visitRadius) || !inRange(rule.tolerance, 1, rule.visitTolerance) ||
      !Number.isInteger(rule.fixes) || !inRange(rule.fixes, 3, 10) ||
      !inRange(rule.seconds, 1, 86400) || !inRange(rule.ascent, 1, 50000) || !inRange(rule.meters, 1, 500000)) {
    throw new TypeError('Invalid summit policy');
  }
  for (const { id, height } of points) {
    if (!validZoneId(id) || catalog.has(id) || !inRange(height, -600, 9200)) throw new TypeError('Invalid summit point');
    catalog.set(id, height);
  }
  return { catalog, rule };
}

function classify(window, policy) {
  if (window.mock || window.kind === 'JUMP') return ['rejected', 'mock_or_jump'];
  if (window.status === 'PAUSED') return ['paused', 'stationary'];
  if (window.ar === 'IN_VEHICLE' || window.ar === 'ON_BICYCLE' ||
      ['CAR', 'MOTORCYCLE', 'BICYCLE', 'ELEVATOR', 'CABLE_CAR'].includes(window.kind)) {
    return [window.status === 'PENDING' ? 'held' : 'rejected', 'transport_signal'];
  }
  if (!policy) return ['held', 'sport_preview'];
  const { t, d, a, rms, beats, steps, gyro, ar, speed } = window;
  if (!inRange(t, 2, 20) || !inRange(a, 0, 25) || !inRange(d, Math.max(2, a * .35), t * policy.speed)) return ['held', 'location_quality'];
  if ((speed ?? 0) > policy.speed) return ['held', 'speed_conflict'];
  if (!inRange(rms, .38, 8.5) || !inRange(beats / t, .45, 4) || (gyro ?? 0) >= 4) return ['held', 'missing_motion'];
  if (steps === undefined ? !['RUNNING', 'WALKING', 'ON_FOOT'].includes(ar) : !inRange(steps / t, policy.cadence, 4.5)) return ['held', 'missing_stride'];
  if (policy === sportPolicy.RUNNING && window.kind !== 'RUN') return ['held', 'running_cadence'];
  if (window.status !== 'VERIFIED' || !['HIKE', 'WALK', 'RUN', 'FLAT'].includes(window.kind)) return ['held', 'client_held'];
  return ['accepted', 'corroborated_motion'];
}

function matchesCloseObservations(rows, required) {
  return rows.find((row, index) => {
    const oldest = rows[index - required + 1];
    return oldest && inRange(row.at - oldest.at, (required - 1) * 6000, 90000);
  });
}
function summitObservations(proof, eligibility, metrics, configuration) {
  const { catalog, rule } = configuration;
  if (proof.sport !== 'HIKING' || metrics.up < rule.ascent ||
      metrics.seconds < rule.seconds || metrics.meters < rule.meters) return [];
  const usable = new Map();
  let previousIndex = -1;
  let previousTime = 0;
  for (const row of proof.observations ?? []) {
    const height = catalog.get(row.peak);
    const elapsed = eligibility.get(row.index);
    if (height === undefined || elapsed === undefined || row.index <= previousIndex || row.at <= previousTime ||
        row.at < proof.began + elapsed * 1000 - 3000 || row.at > proof.endedAt + 1000 ||
        row.at > proof.endedAt - (proof.elapsed - elapsed) * 1000 + 3000) continue;
    const delta = Math.abs(proof.segments[row.index].z - height);
    if (row.distance > rule.visitRadius || delta >= rule.visitTolerance) continue;
    previousIndex = row.index;
    previousTime = row.at;
    const rows = usable.get(row.peak) ?? [];
    rows.push({ at: row.at, real: row.distance <= rule.radius && delta < rule.tolerance });
    usable.set(row.peak, rows);
  }
  if (usable.size !== 1) return [];
  const [[peak, rows]] = usable;
  const real = matchesCloseObservations(rows.filter(row => row.real), rule.fixes);
  const visit = matchesCloseObservations(rows, 2);
  return real || visit ? [{ peak, kind: real ? 'summit' : 'visit', at: (real ?? visit).at }] : [];
}

export function judge(proof, configuration = summitPolicy()) {
  const metrics = { seconds: 0, meters: 0, up: 0, held: 0, excluded: 0 };
  const reasons = {};
  const eligible = new Map();
  const policy = Object.hasOwn(sportPolicy, proof.sport) ? sportPolicy[proof.sport] : null;
  const { rule } = configuration;
  let elapsed = 0;
  let base;
  let previous;
  let pressureBucket = 0;
  for (const [index, window] of proof.segments.entries()) {
    const { t, d, z, va, a, p, gain } = window;
    elapsed += t;
    const [decision, reason] = classify(window, policy);
    reasons[reason] = (reasons[reason] ?? 0) + 1;
    if (decision !== 'accepted') {
      if (decision === 'held') metrics.held++;
      if (decision === 'rejected') metrics.excluded++;
      previous = base = undefined;
      pressureBucket = 0;
      continue;
    }
    metrics.seconds += t;
    metrics.meters += d;
    const validAltitude = inRange(z, -600, 9200) && inRange(va, 0, 12);
    if (validAltitude && a <= rule.accuracy && va <= rule.vertical && window.msl) eligible.set(index, elapsed);
    if (previous && previous.msl !== window.msl) base = undefined;
    const dz = inRange(p, 280, 1100) && inRange(previous?.p, 280, 1100) ?
      44330 * (1 - Math.pow(p / previous.p, .190295)) : undefined;
    const maxGain = Math.min(t * 1.15, d * policy.grade + 1);
    if (dz !== undefined && Math.abs(dz) <= t * 5) {
      pressureBucket += dz;
      if (Math.abs(pressureBucket) >= 1.8) {
        if (gain > 0 && gain <= maxGain && Math.abs(gain - pressureBucket) < .12 &&
            Math.abs(dz) <= d * policy.grade && (!validAltitude || base === undefined || z - base >= -3)) metrics.up += gain;
        pressureBucket = 0;
        base = validAltitude ? z : undefined;
      }
    } else {
      pressureBucket = 0;
      if (previous && validAltitude && base !== undefined && va <= 6 && Math.abs(z - base) >= Math.max(5, va * 1.2)) {
        if (gain > 0 && gain <= maxGain && Math.abs(gain - (z - base)) < .12) metrics.up += gain;
        base = z;
      }
    }
    if (base === undefined && validAltitude) base = z;
    previous = window;
  }
  const state = metrics.seconds > 0 ? 'accepted' : metrics.excluded > 0 && metrics.held === 0 ? 'rejected' : 'held';
  const reason = state === 'accepted' ? 'evidence_verified' : state === 'rejected' ? 'invalid_motion' :
    !policy ? 'sport_preview' : 'insufficient_evidence';
  return { state, reason, reasons, metrics, observations: summitObservations(proof, eligible, metrics, configuration) };
}

export function evaluate(envelope, account, { now = Date.now(), configuration = summitPolicy() } = {}) {
  try {
    const evidence = openProof(envelope, account, now);
    return { evidence, verdict: judge(evidence.proof, configuration) };
  } catch (error) {
    if (error instanceof InvalidEvidence) return { verdict: { state: 'rejected', reason: error.message } };
    throw error;
  }
}
