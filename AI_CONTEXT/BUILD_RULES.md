# Build Rules & Verification

## Repository & Gradle Configuration
- **Root project name**: `IronVow` (`settings.gradle.kts`, includes `:app`).
- **AGP / Kotlin / Compose**: AGP `9.1.1`, Kotlin `2.4.21`, KSP `2.3.14`, Compose BOM `2026.06.01`, `compileSdk = 37`, `targetSdk = 37`, `minSdk = 24`, Java 11 compatibility (`gradle/libs.versions.toml`, `app/build.gradle.kts`).
- **Versioning (`gradle.properties` + `app/build.gradle.kts`)**:
  - `app.versionMajor=1`, `app.versionMinor=3`, `app.versionPatch=0`, `app.versionStage=catacombs`.
  - CI overrides via `-PciBuildNumber` and `-PciVersionPatch`.
- **Gradle properties (`gradle.properties`)**:
  - `org.gradle.jvmargs=-Xmx4g -Dfile.encoding=UTF-8`, `org.gradle.parallel=true`, `org.gradle.caching=true`, `org.gradle.configuration-cache=true`, `kotlin.compiler.execution.strategy=in-process`.

## Protected Files (DO NOT MODIFY WITHOUT EXPLICIT USER REQUEST)
- `app/build.gradle.kts` `signingConfigs` (`debugConfig` using `${rootDir}/debug.keystore`, `release`) and `buildTypes.debug/release` `signingConfig` assignments.
- Keystore files / `.gitignore` persistent signing setup (`debug.keystore.base64` / `debug.keystore`).

## AndroidManifest & Assets Requirements
- OpenGL ES 3.0 required (`android:glEsVersion="0x00030000"`, `android:required="true"`).
- Permissions: `VIBRATE`, `INTERNET`, `REQUEST_INSTALL_PACKAGES` (with `FileProvider` `update_file_paths`).
- Single portrait `MainActivity` (`configChanges` handles orientation/screenSize/keyboardHidden).
- New Kotlin files under `app/src/main/java/com/example/...` are automatically picked up by the standard `:app` Android source set; packages must match folder paths.

## CI/CD (`.github/workflows/build-apk.yml`)
- Runs on `push`, `pull_request` (`main`/`master`), `workflow_dispatch` on `ubuntu-latest` with JDK 21 + Android SDK + Gradle Wrapper.
- Executes `./gradlew :app:assembleDebug -PciBuildNumber=... -PciVersionPatch=... --build-cache --no-daemon --stacktrace`.
- Output APK: `app/build/outputs/apk/debug/app-debug.apk` (published on non-PR runs as `IronVow-v<version>.apk`).

## Container / Sandbox Constraints & Local Checks
- **CRITICAL**: This execution container does **not** have JDK, Android SDK, or Gradle runtime available, so `./gradlew :app:assembleDebug`, `:app:testDebugUnitTest`, and `:app:lintDebug` cannot run locally inside the sandbox.
- Always run available local verification (`compile_applet` + `lint_applet`, where `lint` runs `tsc --noEmit && node scripts/check-kotlin.mjs`):
  - `check-kotlin.mjs` verifies bracket/string balance, `kotlin.math.*` imports (including receiver-dot extension calls such as `roundToInt`, `roundToLong`, `pow`), common GL/NIO imports, unresolved PascalCase symbols, named argument names, `game/` vs `gl/` import isolation, `R.string.*` existence, Float literal defaults (`f` suffix), duplicate class-body `val`/`var` declarations, singleton/typed receiver member resolution, and Android XML tag balance across all `.kt` and `.xml` files.
- Never claim Gradle or APK build passed if `./gradlew` could not execute; always report static checks vs unverified Gradle/runtime steps separately.
