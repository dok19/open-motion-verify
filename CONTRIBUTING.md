# Contributing

Open an issue with the expected behavior, device or emulator version, permission state and a synthetic reproduction. Include only data you have permission to publish. Report security findings privately by following [SECURITY.md](SECURITY.md).

Build the Android project with JDK 17 and SDK 36, then run `./gradlew :sdk:android:testDebugUnitTest` and `npm test`. When a rule changes, include both positive and negative synthetic examples and explain the expected effect on real users. Mark field observations separately.

Keep the public API and proof schema backward compatible where possible. Discuss breaking protocol changes before implementation. Contributions are accepted under the repository's Apache-2.0 license.
