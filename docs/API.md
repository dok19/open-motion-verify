# API and evidence format

## Android

Package `kr.motion.verify`

| API | Behavior |
|---|---|
| `AndroidMotion(context)` | Foreground location collector using Android LocationManager. Also implements MotionVerify |
| `startSession(sport[, accountId, summitCatalog])` | Starts one session. Omit account for local-only metrics. Set a catalog only for opted-in hiking |
| `onReady`, `onError` | Foreground start success or failure. Set before starting |
| `pauseSession()`, `resumeSession()`, `stopSession()` | Main-thread session operations after ready. Pauses reset the observation baseline |
| `getSessionMetrics()`, `getVerificationStatus()` | Current values. Null measurements indicate unavailable signals |
| `subscribeMetrics`, `subscribeVerificationEvents` | Main-thread Android events with an AutoCloseable subscription |
| `exportSessionSummary()` | In-memory metrics and windows. For signed upload use the outbox envelope |
| `onEvidence`, `EvidenceOutbox.pending/sync/discard` | Sign and persist completed summaries. Use worker threads for outbox I/O |
| `Fusion.accept(Window)` | Direct evaluator entry point for independent sensor adapters. Use one thread per session |
| `TrailIndex`, `Supplemental.readSteps` | Optional local trail lookup and opt-in Android 14+ Health Connect reads. Add the Health Connect permission in the host manifest if using it |
| `ActivityModel`, `LiteRtCandidate` | Extension points for a host model. No model weights shipped |

Model a window in seconds, meters, hPa and m/s. The client reports VERIFIED, PENDING, EXCLUDED or PAUSED with a reason. Confidence numbers are rule labels. They carry no measured probability.

## Signed envelope

Provide JSON with `payload` (exact UTF-8 JSON string), `key` (base64 DER SubjectPublicKeyInfo), `sig` (base64 ASN.1 DER ECDSA signature) and optional `fingerprint` (SHA-256 DER hex). The signature algorithm is SHA256withECDSA with a P-256 key. Proof version 1 has `id`, `account`, `sport`, `began`, `endedAt`, `elapsed`, `segments` and optional `observations`. Clock fields are Unix milliseconds; elapsed is seconds. The receiver enforces known keys, numeric ranges, elapsed consistency and a 90-day submission window.

Each segment has mandatory `t` (seconds), `d` (distance in meters), `gain` (claimed valid climb), `status`, `kind` and `mock`. Optional `a`/ `va` are horizontal/vertical accuracy, `z` the elevation, `msl` its reference, `p` pressure, `rms` acceleration RMS, `steps` and `beats` motion counts, `gyro` RMS angular speed, `speed` reported speed and `ar` a corroborating activity label when an external adapter provides it. Observations include `peak` (catalog ID), `index` (zero-based window), `distance` (to a known point) and `at` (milliseconds). The verifier requires that these fall in separate validated windows with MSL altitude. Host and server need independently configured matching catalogs. By default no point is enabled.

## Server

Import `VerificationLedger` from `server/ledger.mjs`. Construct it with a SQLite path and optional `{ points: [{ id, height }], rules }`. Call `setApproval(account, fingerprint, true)` through trusted operator logic. Call `submit(account, envelope)` with the account from authenticated server context. Close the ledger on shutdown.

| State | Meaning |
|---|---|
| accepted | At least one eligible window passed. The response contains recomputed meters, seconds, ascent and any proximity events |
| held | Enrollment required, missing evidence, unsupported sport or ambiguity. Read `reason` and the aggregate `reasons` |
| rejected | Failed policy, malformed/altered evidence, wrong account, revoked key, conflicting ID, replay or overlapping intervals |
| duplicate | The signed submission was already accepted. It carries the same authoritative aggregates. Credit a host system only once using the account and session ID |

Apply application-side limits and store only the fields you need. The SQLite reference commits approval and deduplication state separately from any host payouts. Integrate those effects using your own idempotent transaction. Server-side summit rules validate consistent client-derived proximity to trusted points; they do not reconstruct a GNSS path.
