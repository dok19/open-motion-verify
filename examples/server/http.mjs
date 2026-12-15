import { createServer } from 'node:http';
import { timingSafeEqual } from 'node:crypto';
import { VerificationLedger } from '../../server/ledger.mjs';
import { hash, isUuid } from '../../server/verifier.mjs';

const limit = 6_000_000;

/** Local reference integration. Never bind this example to a public interface. */
export function localServer({ ledger, account, bearer }) {
  if (!isUuid(account) || typeof bearer !== 'string' || bearer.length < 24) throw new TypeError('Configure an account and bearer');
  const expected = Buffer.from(hash('Bearer ' + bearer), 'hex');
  return createServer({ requestTimeout: 15000, headersTimeout: 8000 }, async (req, res) => {
    const reply = (status, data) => {
      res.writeHead(status, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff' });
      res.end(JSON.stringify(data));
    };
    if (req.method !== 'POST' || req.url !== '/v1/evidence') return reply(404, { reason: 'not_found' });
    const actual = Buffer.from(hash(req.headers.authorization ?? ''), 'hex');
    if (!timingSafeEqual(actual, expected)) return reply(401, { reason: 'unauthorized' });
    if (req.headers['content-type']?.split(';')[0] !== 'application/json') return reply(415, { reason: 'json_required' });
    if (Number(req.headers['content-length']) > limit) {
      res.setHeader('Connection', 'close');
      return reply(413, { reason: 'body_too_large' });
    }
    let size = 0;
    const chunks = [];
    let envelope;
    try {
      for await (const chunk of req.iterator({ destroyOnReturn: false })) {
        size += chunk.length;
        if (size > limit) {
          res.setHeader('Connection', 'close');
          return reply(413, { reason: 'body_too_large' });
        }
        chunks.push(chunk);
      }
      envelope = JSON.parse(Buffer.concat(chunks).toString('utf8'));
    } catch {
      if (!res.destroyed) reply(400, { reason: 'invalid_json' });
      return;
    }
    try {
      const verdict = ledger.submit(account, envelope);
      reply(200, verdict);
    } catch {
      reply(503, { reason: 'temporary_failure' });
    }
  });
}

if (process.argv[1]?.endsWith('/http.mjs') || process.argv[1]?.endsWith('\\http.mjs')) {
  const account = process.env.OMV_ACCOUNT;
  const bearer = process.env.OMV_LOOPBACK_BEARER;
  const ledger = new VerificationLedger(process.env.OMV_LEDGER_PATH || 'reference.sqlite');
  if (process.argv[2] === 'approve' || process.argv[2] === 'revoke') {
    ledger.setApproval(account, process.argv[3], process.argv[2] === 'approve');
    ledger.close();
  } else {
    localServer({ ledger, account, bearer }).listen(17377, '127.0.0.1', () => console.log('OpenMotionVerify reference is listening on 127.0.0.1:17377'));
  }
}
