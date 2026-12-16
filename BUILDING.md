# Build and test Syzygy

Run all commands from the repository root. The Gradle wrapper pins the Gradle
version and verifies the distribution checksum.

## Set up the checkout

1. Use **JDK 21**. Run `./gradlew --version` to check the JVM Gradle uses.
2. Install **Android SDK Platform 37.1**. Set `ANDROID_HOME` or add
   `sdk.dir=/absolute/path/to/your/sdk` to the ignored `local.properties`.
3. For device tests or installation, start an emulator or connect a device
   running **API 26 or newer**. Check the connection with `adb devices`.

The [version catalog](gradle/libs.versions.toml) pins Kotlin, Compose, Metro,
AppState Transform, and the test dependencies. The libraries target Android
and JVM. The [sample](sample/build.gradle.kts) is an Android application.

## Check the library and sample

```sh
./gradlew :syzygy:jvmTest :syzygy-projection:jvmTest :syzygy-compiler:test :syzygy-gradle-plugin:check :sample:testDebugUnitTest :sample:assembleDebug
./gradlew -p integration-tests test --configuration-cache
```

These tasks run without a device.

| Task | Coverage or output |
| --- | --- |
| `:syzygy:jvmTest` | Factory and key behavior, retention, cleanup order and failures, AppState Transform, and Molecule |
| `:syzygy-projection:jvmTest` | Renderer lookup, graph replacement, transition rules, and Back dispatch in headless Compose |
| `:syzygy-compiler:test` | Compile two features with same-named projections and a consuming graph separately, render generated projections, and check invalid signatures |
| `:syzygy-gradle-plugin:check` | Validate the Gradle plugin |
| `-p integration-tests test` | Consume the plugin from a separate JVM build with a multiplatform feature, check automatic dependencies and run generated bindings |
| `:sample:testDebugUnitTest` | Visit stack and presenter state, including the Home timer |
| `:sample:assembleDebug` | `sample/build/outputs/apk/debug/sample-debug.apk` |

To inspect local test results, open `build/reports/tests/<task>/index.html`
under the corresponding module, such as
`syzygy-projection/build/reports/tests/jvmTest/index.html`.

Run the [consumer build](integration-tests) twice to check configuration
cache reuse. To inspect exact lookup cost at 10, 100, and 1,000 active
registrations, run the following JVM test. It reports median times for
in-memory lookup and checks that the model's equality and hash functions
are never called. Timings vary by machine and exclude Compose rendering.

```sh
./gradlew :syzygy-projection:jvmTest --tests '*ProjectionRegistrationsTest*' --rerun --info
```

## Syzygy Gradle plugin

In modules that declare `@ContributesProjection` functions, apply the Syzygy
plugin alongside Kotlin Compose and Metro. See the
[sample build](sample/build.gradle.kts) for the full Android configuration.

```kotlin
plugins {
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.metro)
    id("syzygy")
}
```

The plugin adds `syzygy-projection` to `implementation` on Android and JVM
or `commonMainImplementation` in Kotlin Multiplatform. The projection runtime
includes core, so you can remove explicit `implementation` entries for
both `syzygy` and `syzygy-projection`.

The plugin loads the matching compiler extension and schedules it before
Metro merges the graph. Remove any manual Syzygy compiler dependency and
ordering flag. Downstream graphs discover contributions through Metro’s
scope hints. Modules that only consume those bindings can depend on
`syzygy-projection` directly.

The [settings file](settings.gradle.kts) includes the
[Gradle plugin](syzygy-gradle-plugin) and resolves its runtime and compiler
dependencies from this checkout. They share a version in the catalog. Run
`./gradlew :syzygy-gradle-plugin:validatePlugins :sample:assembleDebug`
to validate the plugin and compile the sample with it.

### Try the plugin from another build

With Syzygy checked out in a sibling directory, add both included builds
to the consuming project's `settings.gradle.kts`. If you already have a
`pluginManagement` block, add the plugin build inside it.

```kotlin
pluginManagement {
    includeBuild("../syzygy/syzygy-gradle-plugin")
}
includeBuild("../syzygy")
```

Add `id("syzygy")` to the module’s `plugins` block. Gradle resolves the plugin,
compiler, and runtime from the checkout. Use the Kotlin and Metro versions
in the [version catalog](gradle/libs.versions.toml) for compiler compatibility.

### Migrate handwritten projections

Add a `Modifier` parameter to `Projection.project`
and wrap map values in `lazy { ... }` or `lazyOf(existingProjection)`. Metro
can supply the lazy map using existing `@ContributesIntoMap` contributions.
Remove a handwritten contribution when replacing it with an annotated function.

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
including when two visits return the same object. It also interrupts a
crossfade with a third visit and checks that Back reaches the current visit.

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
