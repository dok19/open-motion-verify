// Local sample only. It grants approval exclusively to an ephemeral synthetic key.
import { readFile } from 'node:fs/promises';
import { VerificationLedger } from '../../server/ledger.mjs';
import { openProof } from '../../server/verifier.mjs';
import { alpha, points, sample, signer } from '../../fixtures/synthetic.mjs';

const ledger = new VerificationLedger(':memory:', { points });
try {
  const path = process.argv[2];
  const now = Date.now();
  if (path) {
    // Select a trusted account independently. Do not copy it from a submitted payload.
    const account = process.argv[3] ?? alpha;
    const bytes = await readFile(path);
    if (bytes.length > 6_000_000) throw new Error('Evidence file too large');
    const envelope = JSON.parse(bytes.toString('utf8'));
    console.log(JSON.stringify(ledger.submit(account, envelope, now), null, 2));
  } else {
    const envelope = signer()(sample({ end: now - 3000 }));
    console.log('Synthetic demo evidence');
    console.log(ledger.submit(alpha, envelope, now).state);
    ledger.setApproval(alpha, openProof(envelope, alpha, now).fingerprint, true);
    console.log(ledger.submit(alpha, envelope, now));
    console.log(ledger.submit(alpha, envelope, now).state);
  }
} finally {
  ledger.close();
}
