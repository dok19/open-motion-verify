# Beta validation

## Automated scope

- The 22 Kotlin cases from the previous Android library (13 fusion and 9 extensions) exercise sensor windows, pauses, jumps, barometric drift, slopes and candidate vehicle and lift classifications.
- The standalone Node suite has 26 cases for hiking, running, preview sports, missing signals, vehicle/lift exclusions, simulated location, invalid elevation, corrupted signatures, account/key binding, signed summit evidence, ID and capture replay, persistence and real TCP reconnect with synthetic motion.
- The original app's 17 server tests also include app-specific passport, social, competition, reward and live-update features. The standalone suite covers relevant verification behaviors without importing those services.
- Android instrumentation exercises foreground lifecycle, real Android Keystore signing and an app-private queue on an API 36 emulator. It simulates a transport failure and duplicate acknowledgement. Phone sensors and users are not the source of synthetic fixtures.

## Local release rehearsal

Windows x64, JDK 17, Android SDK 36 and Gradle 8.14.3. Kotlin 22/22 and Node 26/26 passed. A fresh Git clone rebuilt the AAR with the same SHA-256 as the original build. The API 36 emulator returned a signed sensor summary that the Node verifier opened successfully. The emulator checked recording controls and local queue behavior. The sample contained one window without a verified real route.

## Field validation plan

| Track | Procedure |
|---|---|
| Galaxy S24 and S10 5G | Record installed Android version, precise permission, step/pressure capabilities, location quality, lock screen, reboot, power saver, process restart and offline behaviors |
| Hiking, running, walking | Sample multiple paces and terrain on repeatable safe routes. Annotate start/end, pauses and signal gaps. Compare distance and ascent with a surveyed route where available |
| Negative classifications | Collect consenting observations from normal trips on public roads, a lift and a cable car. Record signal quality and label modes by time interval |
| Summit and visit | Independently verify the survey point, MSL conventions and authorized approach. Exercise near-miss trails and indoor neighbors without seeking unsafe routes |
| Replay and security | Test revoked keys, multiple accounts, reinstalls, offline holds, tampered records and lost replies on actual target devices |
| Evaluation | Track false accepts and false rejects by mode and device with sample counts and uncertainty. Separate participants and routes between tuning and held-out evaluation |

Galaxy devices, real hikes, measured GPS/elevation errors and classifier performance have yet to be field tested for this release. Passing synthetic cases does not measure accuracy.
