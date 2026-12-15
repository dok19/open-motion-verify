# Installation and quick start

## Gradle

Install JDK 17, Android platform 36 and Android build tools 35.0.0. Set `ANDROID_HOME` or use Android Studio. The wrapper downloads Gradle 8.14.3 and verifies its SHA-256 digest.

```sh
./gradlew :sdk:android:testDebugUnitTest :sdk:android:assembleRelease :examples:android:assembleDebug
npm test
```

On Windows use `gradlew.bat`. Prebuilt files are attached to the GitHub release when published. Verify the AAR with `sha256sum -c SHA256SUMS.txt` when all assets are present, or compare `Get-FileHash` with the corresponding line. The library AAR uses Kotlin and needs Kotlin stdlib 2.2.21 or a compatible version in your app. It has no Google Play Services or Play Integrity runtime dependency. Source consumers may include `:sdk:android` as a Gradle project.

## Android permissions and lifecycle

1. Request fine and coarse location together from a visible Activity. Require precise location for the recorder. Activity recognition permission grants access to supported step sensors. Sensor requests can be denied or unsupported and produce missing signals. Request notification permission on Android 13+ for the status notification.
2. Construct `AndroidMotion(context)`, set `onReady`, attach subscribers and call `startSession(Sport.HIKING)`. Wait for `onReady` before enabling pause or stop. Manage your Activity subscriptions with the lifecycle. Call session controls on the main thread.
3. For signing, supply your authenticated user's pseudonymous UUID in `startSession`. Read `onEvidence` on completion. On a worker thread, the host can call `EvidenceOutbox(context).sync(accountUuid)` on reconnect and map server accepted, duplicate, held and rejected to `Delivery`. Only accepted or duplicate clears the queue. Use `discard` for an abandoned report. Use the SDK outbox from a single app process.
4. For the demo APK, install it, grant permissions and tap **Start hike**. Finish, then use **Export latest signed evidence**. The sample APK stores only finished summaries and never calls a server.

```kotlin
val motion = AndroidMotion(this)
motion.onReady = { finishButton.isEnabled = true }
motion.onEvidence = { report ->
    report.onSuccess { showQueued(it.sessionId) }
        .onFailure { showStorageFailure() }
}
motion.startSession(Sport.HIKING, signedInAccountUuid)
```

## Reference integration

`npm run demo` generates a synthetic envelope and runs it through approval, validation and duplicate handling. To inspect an exported APK proof, run `node examples/server/demo.mjs /path/to/report.json`. The sample uses the demo account and holds an unapproved key.

`node examples/server/http.mjs` runs a loopback-only development endpoint at 127.0.0.1:17377. Configure `OMV_ACCOUNT` with the authenticated test account UUID, `OMV_LOOPBACK_BEARER` with a newly created random value of at least 24 characters and optionally `OMV_LEDGER_PATH` with a dev SQLite file. The server has no public enrollment route. Review the device fingerprint using a channel you trust, then call `node examples/server/http.mjs approve FINGERPRINT` in the same test environment. Submit a JSON envelope to `POST /v1/evidence` with a Bearer authorization header. Use `revoke` to revoke a key. The demo APK exports through the document picker, so send the resulting file from your terminal or implement an authenticated transport in your app.

Integrators configure TLS, account authentication, device enrollment, retention, rate limits and retry scheduling in their own service. A capture stays signed across retries. [API and protocol](API.md).
