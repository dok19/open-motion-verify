# Pre-release review

The independent repository was assembled from the MotionVerify Kotlin SDK and tests, plus adapted proof and server rules. The original service repositories and their history were excluded. The only expected binary in Git is the upstream Gradle Wrapper. Its SHA-256 was checked against the [official release checksum](https://services.gradle.org/distributions/gradle-8.14.3-wrapper.jar.sha256).

The release scan inspects each reachable Git tree and its blobs for excluded paths, binary content and common secret patterns. It also checks staged content before the initial commit. The scope was reviewed for application businesses and assets, deployment settings, credentials, proprietary services, user identities, private signing keys, databases and raw routes. The scanner is a screening step alongside source and binary inspection. A debug signing certificate in the sample APK authenticates the sample package only; its private key is excluded.

The Node verifier uses built-in modules and no npm dependency tree. The Android core uses platform APIs and Kotlin stdlib. JUnit and Hamcrest are test-only. The distribution includes the Apache license and attribution. See [dependency and notice review](DEPENDENCIES.md).

The main residual risk is that an approved device may submit coherent but false sensor evidence. Review enrollment and revocations, retention and access before using this prototype for rewards or official claims. The reference endpoint binds to loopback and derives the subject from authenticated context. CI runs with read-only repository permissions and immutable action references. Use GitHub's available secret scanning, push protection and private vulnerability reporting according to repository settings.

Public GitHub repository search and exact-owner endpoint lookup found no matching open-motion-verify repository before publication. This was a name availability screen. Trademark clearance is jurisdiction-specific and was outside the scope of this limited search.
