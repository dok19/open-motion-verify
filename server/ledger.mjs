import { DatabaseSync } from 'node:sqlite';
import { evaluate, isUuid, summitPolicy } from './verifier.mjs';

const fingerprintPattern = /^[a-f0-9]{64}$/;

/** Call from a backend that resolves account identity independently of request JSON. */
export class VerificationLedger {
  #db;
  #policy;

  constructor(filename = ':memory:', summit = {}) {
    this.#db = new DatabaseSync(filename);
    this.#policy = summitPolicy(summit);
    this.#db.exec(`
      PRAGMA busy_timeout=4000;
      CREATE TABLE IF NOT EXISTS devices(
        account TEXT NOT NULL, fingerprint TEXT NOT NULL, allowed INTEGER NOT NULL,
        PRIMARY KEY(account, fingerprint)
      );
      CREATE TABLE IF NOT EXISTS submissions(
        account TEXT NOT NULL, id TEXT NOT NULL, fingerprint TEXT NOT NULL,
        digest TEXT NOT NULL, capture TEXT NOT NULL, began INTEGER NOT NULL,
        ended INTEGER NOT NULL, result TEXT NOT NULL,
        PRIMARY KEY(account, id), UNIQUE(fingerprint, capture)
      );
      CREATE INDEX IF NOT EXISTS intervals ON submissions(account, began, ended);
    `);
  }

  setApproval(account, fingerprint, allowed) {
    if (!isUuid(account) || typeof fingerprint !== 'string' || !fingerprintPattern.test(fingerprint) ||
        typeof allowed !== 'boolean') throw new TypeError('Invalid approval input');
    this.#db.prepare(`INSERT INTO devices VALUES(?, ?, ?)
      ON CONFLICT(account, fingerprint) DO UPDATE SET allowed=excluded.allowed`).run(account, fingerprint, +allowed);
  }

  submit(account, envelope, now = Date.now()) {
    const { evidence, verdict } = evaluate(envelope, account, { now, configuration: this.#policy });
    if (!evidence) return verdict;
    const { proof, fingerprint, digest, capture } = evidence;
    this.#db.exec('BEGIN IMMEDIATE');
    try {
      const response = this.#settle({ account, proof, fingerprint, digest, capture, verdict });
      this.#db.exec('COMMIT');
      return response;
    } catch (error) {
      this.#db.exec('ROLLBACK');
      throw error;
    }
  }

  #settle({ account, proof, fingerprint, digest, capture, verdict }) {
    const prior = this.#db.prepare('SELECT digest, fingerprint, result FROM submissions WHERE account=? AND id=?')
      .get(account, proof.id);
    if (prior) {
      if (prior.digest !== digest || prior.fingerprint !== fingerprint) return { state: 'rejected', reason: 'session_conflict' };
      return { ...JSON.parse(prior.result), state: 'duplicate', reason: 'already_accepted' };
    }
    const device = this.#db.prepare('SELECT allowed FROM devices WHERE account=? AND fingerprint=?').get(account, fingerprint);
    if (!device) return { state: 'held', reason: 'device_approval_required', fingerprint };
    if (!device.allowed) return { state: 'rejected', reason: 'device_revoked' };
    if (verdict.state !== 'accepted') return verdict;
    if (this.#db.prepare('SELECT 1 FROM submissions WHERE fingerprint=? AND capture=?').get(fingerprint, capture)) {
      return { state: 'rejected', reason: 'capture_replayed' };
    }
    if (this.#db.prepare('SELECT 1 FROM submissions WHERE account=? AND began<? AND ended>?')
      .get(account, proof.endedAt, proof.began)) return { state: 'rejected', reason: 'overlapping_session' };
    this.#db.prepare('INSERT INTO submissions VALUES(?, ?, ?, ?, ?, ?, ?, ?)')
      .run(account, proof.id, fingerprint, digest, capture, proof.began, proof.endedAt, JSON.stringify(verdict));
    return verdict;
  }

  close() { this.#db.close(); }
}
