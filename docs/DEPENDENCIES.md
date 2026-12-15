# Dependencies and distribution

## Runtime and test dependencies

| Component | Role | Source and terms |
|---|---|---|
| Kotlin standard library 2.2.21 | Android runtime; resolved by Gradle. The demo APK contains Kotlin runtime classes | [Kotlin Apache-2.0 license and notices](https://github.com/JetBrains/kotlin/blob/v2.2.21/license/README.md) |
| Android platform APIs | Device APIs and SDK compile stubs | [Android SDK terms](https://developer.android.com/studio/terms). Android SDK files and system images are provisioned independently |
| Node.js 24+ | Built-in HTTP, crypto, test runner and SQLite bindings | [Node.js license and notices](https://github.com/nodejs/node/blob/v24.x/LICENSE). Binaries ship from upstream |
| JUnit 4.13.2 | Unit tests only | [EPL-1.0](https://github.com/junit-team/junit4/blob/r4.13.2/LICENSE-junit.txt) |
| Hamcrest Core 1.3 | Transitive JUnit matcher support, tests only | [BSD-3-Clause artifact metadata](https://repo.maven.apache.org/maven2/org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.pom) |

## Build and workflow tooling

Gradle 8.14.3, Android Gradle Plugin 8.13.2 and the Kotlin Gradle plugin 2.2.21 are resolved at build time. The wrapper scripts/JAR are included and licensed under [Apache-2.0](https://github.com/gradle/gradle/blob/v8.14.3/LICENSE). The Android Gradle Plugin is part of the [Android tools build system](https://android.googlesource.com/platform/tools/base/) and its toolchain dependencies are kept out of the release binaries. GitHub's checkout, setup-node, setup-java and upload-artifact actions are pinned to reviewed official repository tags. They run on CI and are not shipped as dependencies.

Android core and demo use LocationManager; the released binaries contain no Google Play Services or Play Integrity library. Kotlin library notices are included with release assets. Source under this repository's Apache-2.0 applies to Studio Genie authored code and the wrapper retains its original license. Third-party components retain their terms.
