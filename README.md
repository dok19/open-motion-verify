# OpenMotionVerify

**Physical activity verification for Android apps**

OpenMotionVerify combines GPS, barometric pressure and motion sensors to assess hiking and running windows. It can sign a compact sensor summary with Android Keystore and send it through an app-controlled offline queue. The Node.js reference verifier checks the evidence again and deduplicates accepted submissions.

[한국어](README.ko.md) · [Install](docs/INSTALL.md) · [API](docs/API.md) · [Tests](docs/TEST-REPORT.md) · [Roadmap](ROADMAP.md)

## Install and record

Get the AAR and checksum from [GitHub Releases](https://github.com/dok19/open-motion-verify/releases) or depend on the Android source module. Use Android 10 or later, compile SDK 36 and JDK 17 for this release.

```kotlin
// app/build.gradle.kts
dependencies {
    implementation(files("libs/OpenMotionVerify-0.1.0-beta.aar"))
}
```

```kotlin
val motion = AndroidMotion(this)
val subscription = motion.subscribeMetrics { metrics ->
    render(metrics.validDistance, metrics.validUp, metrics.status)
}
motion.onReady = { showRecordingControls() }
// Call from a visible Activity after precise location permission is granted.
motion.startSession(Sport.HIKING)
// Use pauseSession, resumeSession or stopSession from the recording controls.
// Close the subscription when the UI is destroyed.
```

For signing, pass a UUID from your authentication system as the second argument. The finished session produces an app-private queue entry. The sample APK records and exports this format using the Android document picker. Run `npm run demo` with Node.js 24 to see a synthetic proof enter approval, become accepted and return as a duplicate on replay.

## Architecture

```mermaid
flowchart LR
    GPS["Android GPS and sensors"] --> Fusion["Kotlin activity and altitude rules"]
    Fusion --> UI["Local metrics and reasons"]
    Fusion --> Sign["Android Keystore signature"]
    Sign --> Queue["App-private outbox"]
    Queue --> Auth["Host app transport and auth"]
    Auth --> Judge["Signature, evidence and policy checks"]
    Judge --> Record["Approval and deduplication ledger"]
```

| Capability | Beta behavior |
|---|---|
| Hiking and running | Implemented with per-sport speed, cadence and corroboration |
| Walking and cycling | Preview classifications. Server holds these sports for policy work |
| GPS, altitude, steps and motion | Accuracy, steps, accelerometer, pressure and optional gyroscope. Missing signals can cause a hold |
| Vehicle and lift signals | Rule-based candidates. Android location and sensor data can hold uncertain high-speed cases. Explicit vehicle labels can be supplied to the pure evaluator. Cable car decisions depend on context and optional trail geometry |
| Signed evidence | P-256 with device approval. A signature binds packet contents to a key. Device integrity and activity authenticity have separate threat models |
| Offline sync | Durable completed-proof queue with integrator-controlled retries. In-progress recordings can be lost on Android process termination |
| Summit proximity | Opt-in hiking with a host-provided surveyed point catalog. Android 14+ mean sea level elevation, independent windows and server rule checks |
| Network and privacy | The AAR performs no network requests and emits no raw GPS route. Timestamps, summit IDs, distances and motion summaries still require privacy controls |
| Google Play | Core and demo run without Google Play Services. Play Integrity and Fused Location are outside this release |

## Project and evidence

Studio Genie extracted the activity evaluator and Android sensor collection from MountainMate. MountainMate and an isolated RunMate staging build used the earlier MotionVerify code. Their use of this independent beta package has yet to be measured.

The verification engine is a set of explainable rules. The automated tests use synthetic inputs. See [validation results and field test plan](docs/TEST-REPORT.md) for the test scope.

[Apache-2.0](LICENSE) · [Contributing](CONTRIBUTING.md) · [Security reports](SECURITY.md)
