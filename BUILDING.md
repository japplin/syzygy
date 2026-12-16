# Build and test Syzygy

Run all commands from the repository root. The Gradle wrapper pins the Gradle
version and verifies the distribution checksum.

## Set up the checkout

1. Use **JDK 21**. Run `./gradlew --version` to check the JVM Gradle uses.
2. Install **Android SDK Platform 37**. Set `ANDROID_HOME` or add
   `sdk.dir=/absolute/path/to/your/sdk` to the ignored `local.properties`.
3. For device tests or installation, start an emulator or connect a device
   running **API 26 or newer**. Check the connection with `adb devices`.

The [version catalog](gradle/libs.versions.toml) pins Kotlin, Compose, Metro,
AppState Transform, and the test dependencies. The libraries target Android
and JVM. The [sample](sample/build.gradle.kts) is an Android application.

## Check the library and sample

```sh
./gradlew :syzygy:jvmTest :syzygy-projection:jvmTest :sample:testDebugUnitTest :sample:assembleDebug
```

These tasks run without a device.

| Task | Coverage or output |
| --- | --- |
| `:syzygy:jvmTest` | Factory and key behavior, retention, cleanup order and failures, AppState Transform, and Molecule |
| `:syzygy-projection:jvmTest` | Renderer lookup, graph replacement, transition rules, and Back dispatch in headless Compose |
| `:sample:testDebugUnitTest` | Visit stack and presenter state, including the Home timer |
| `:sample:assembleDebug` | `sample/build/outputs/apk/debug/sample-debug.apk` |

To inspect local test results, open `build/reports/tests/<task>/index.html`
under the corresponding module, such as
`syzygy-projection/build/reports/tests/jvmTest/index.html`.

## Run the Android sample

```sh
./gradlew :sample:installDebug
```

Launch **Syzygy** and follow the [Rename walkthrough](docs/sample.html).

1. From Home, open Profile and then Settings. Screen changes crossfade.
2. Tap Rename, type a draft, then press Back. Settings keeps the original name.
3. Open Rename again, enter Grace, and save. Back returns to Profile, then Home.
4. Home greets Grace and its timer restarts. The name lives in the app-scoped
   repository for the lifetime of the process.

## Check Android behavior

```sh
./gradlew :sample:connectedDebugAndroidTest
```

[MainActivityTest](sample/src/androidTest/kotlin/syzygy/sample/MainActivityTest.kt)
checks input and Back during a crossfade, dismissal, Activity recreation with
an open draft, and saving a new name.
[ProjectionLifetimeTest](sample/src/androidTest/kotlin/syzygy/sample/ProjectionLifetimeTest.kt)
checks that an outgoing rendering keeps its graph until the exit completes,
including when two visits return the same object.

To compile the instrumentation APK without a device, run
`./gradlew :sample:assembleDebugAndroidTest`.

## Preview the documentation

Open [docs/index.html](docs/index.html) directly in a browser. The guide,
API reference, and sample are static HTML. Search, example tabs, and syntax
highlighting run locally in [site.js](docs/site.js).

To check the site over HTTP with Python 3, run the following command and
open [the local preview](http://127.0.0.1:8000/).

```sh
python3 -m http.server 8000 --bind 127.0.0.1 --directory docs
```

When changing a public declaration, update [the reference](docs/api.html)
and its entry in the search catalog in [site.js](docs/site.js). Keep page
links relative so they also work under the GitHub Pages project path.
