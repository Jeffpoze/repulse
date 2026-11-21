# Toolchain

Pinned on 2026-11-21 and verified to resolve from Google Maven, Maven Central and services.gradle.org.

| Component | Version | Notes |
|---|---|---|
| JDK | Temurin 17 | `actions/setup-java` |
| Gradle | 8.14.3 | Wrapper JAR SHA-256 `7d3a4ac4…6172` matches Gradle's published checksum; the distribution SHA-256 is pinned in `gradle-wrapper.properties` |
| Android Gradle Plugin | 8.13.2 | Last 8.x line. AGP 9 changes how Kotlin is integrated; migrate deliberately in its own change. |
| Kotlin / Compose compiler | 2.2.21 | The Compose compiler ships with Kotlin |
| KSP | 2.2.21-2.0.4 | Used by Room |
| compileSdk / targetSdk | 36 / 36 | Build Tools 36.0.0 installed with `sdkmanager` in CI |
| Phone minSdk | 30 (Android 11) | |
| Watch minSdk | 33 (Wear OS 4) | |
| Compose BOM | 2025.11.01 | |
| Wear Compose | 1.5.6 | |
| Room | 2.8.4 | Schema exported to `core/database/schemas/` |
| Coroutines / Serialization | 1.10.2 / 1.9.0 | |

GitHub Actions are pinned to full commit SHAs: checkout v5.0.0, setup-java v5.0.0, upload-artifact v5.0.0, gradle/actions v5.0.0 and android-emulator-runner v2.35.0.

## Not done yet

- **Gradle dependency verification** (`gradle/verification-metadata.xml`) and **dependency locks**. Generate them in CI with `--write-verification-metadata sha256` and `--write-locks`, review them, and commit them.
- **Room schema JSON.** Room writes `core/database/schemas/…/1.json` during the CI build. Commit it from a build output before the first data-bearing release, then add migration tests for each later version.
- **Branch protection on `main`** (required checks and review) has to be set in the repository settings by the owner.
- **Device OS versions** haven't been confirmed yet. Record the Pixel 9, Galaxy phone and Galaxy Watch Ultra versions in `docs/DEVICE-QA.md`.
