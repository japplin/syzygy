# Build and test Syzygy

Run all commands from the repository root. The Gradle wrapper pins the Gradle
version and verifies the distribution checksum.

## Set up the checkout

1. Use **JDK 21**. Run `./gradlew --version` to check the JVM Gradle uses.
2. Install **Android SDK Platform 37.1**. Set `ANDROID_HOME` or add
   `sdk.dir=/absolute/path/to/your/sdk` to the ignored `local.properties`.
3. For Android installation and instrumented tests, use a device or emulator
   running API 26 or newer. Check the connection with `adb devices`.
4. For iOS, use an Apple silicon Mac with Xcode, the iOS SDK and an iOS
   simulator runtime installed. The sample targets iOS 18.5 and later.
5. For the web, use a browser with WebAssembly garbage collection (WasmGC).
   Gradle downloads the web build tools and Chromium for browser tests as needed.

The [version catalog](gradle/libs.versions.toml) pins Kotlin, Compose, Metro,
AppState Transform, and the test dependencies. Both libraries target Android,
desktop JVM, iOS devices (`iosArm64`), Apple silicon simulators
(`iosSimulatorArm64`), and browsers (`wasmJs`).

## Run the sample

The [shared module](sample/shared) contains the graphs, presenters, and Compose
UI in [commonMain](sample/shared/src/commonMain/kotlin/syzygy/sample).
Each platform starts one presentation and renders its state in a separate
UI composition.

### Desktop

Run `./gradlew :sample:shared:run`. The [desktop launcher](sample/shared/src/desktopMain/kotlin/syzygy/sample/Main.kt)
opens a window. Compose routes Escape to the same navigation event dispatcher
as the on-screen Back button.

#### Compose Hot Reload

To reload shared Kotlin code on save, run the desktop sample from the repository root.

```sh
./gradlew :sample:shared:hotRunDesktop --auto
```

Gradle still uses JDK 21. The bundled [Compose Hot Reload plugin](https://github.com/JetBrains/compose-hot-reload#set-up-your-project)
downloads and caches JetBrains Runtime for the app on the first run if needed.
For manual reloads, omit `--auto` and run `./gradlew :sample:shared:reload` in a second terminal.
If you use the optional Compose MCP inspector, start it before the app. Starting
it mid-session can cause the first manual reload to miss an edit.

To check both compositions, open Profile → Settings → Rename and type a draft.
Change the dialog title in [Projections.kt](sample/shared/src/commonMain/kotlin/syzygy/sample/Projections.kt)
and save. Then change `displayName = name` to `displayName = "User $name"` in
`SettingsPresenter` in [Presenters.kt](sample/shared/src/commonMain/kotlin/syzygy/sample/Presenters.kt).
The title and the name behind the dialog should update while the draft stays open.
Undo both edits and save the draft to finish the check.

Syzygy refreshes the root presentation after each successful reload. Existing graphs
keep their dependencies. Restart the sample to try changes to graph construction
or Metro bindings. Changing a Syzygy key still starts a fresh branch.

### WebAssembly

Run `./gradlew :sample:shared:wasmJsBrowserDevelopmentRun`. The
[browser launcher](sample/shared/src/wasmJsMain/kotlin/syzygy/sample/Main.kt)
mounts the shared UI in a Compose viewport. Use the on-screen **Back** button
to navigate within the sample. Browser history stays independent of the visit stack.

To preview the production bundle, serve the distribution over HTTP and open
[the local sample](http://127.0.0.1:8000/).

```sh
./gradlew :sample:shared:wasmJsBrowserDistribution
python3 -m http.server 8000 --bind 127.0.0.1 --directory sample/shared/build/dist/wasmJs/productionExecutable
```

### Android

Run `./gradlew :sample:installDebug` and open **Syzygy**.
[SyzygyApplication](sample/src/main/kotlin/syzygy/sample/App.kt) keeps the
presentation alive across Activity recreation. The Activity renders the shared
content. `Project` connects graph strategies to its system Back dispatcher.

### iOS

Open [Syzygy.xcodeproj](sample/iosApp/Syzygy.xcodeproj) in Xcode and run
the **Syzygy** scheme on an iPhone simulator. The build phase invokes
`:sample:iosApp:embedAndSignAppleFrameworkForXcode` using the Gradle wrapper.
For a physical device, select your development team in Signing & Capabilities
and use a unique bundle identifier.

The [UIKit scene](sample/iosApp/Syzygy/App.swift) calls the framework’s
[MainViewController()](sample/iosApp/src/iosMain/kotlin/syzygy/sample/ios/MainViewController.kt).
This is the only sample entry point exposed to Swift. The
[shared Kotlin implementation](sample/shared/src/iosMain/kotlin/syzygy/sample/MainViewController.kt)
creates the Compose view controller and owns the presentation.

### Try the Rename flow

1. Open Profile, then Settings. Screen changes crossfade.
2. Choose Rename, enter a draft, then cancel. Settings keeps the original name.
3. Reopen Rename, enter Grace, and save. Back returns to Profile, then Home.
4. Home greets Grace and its timer restarts. Restarting the app resets the
   in-memory repository.

The [walkthrough](docs/sample.html) explains what each Syzygy owns.

## Check the library and sample

The [GitHub Actions workflow](.github/workflows/check.yml) runs the suites below
on pull requests and pushes to `main`. The separate [consumer build](integration-tests)
also serves as a working example of plugin setup outside this checkout.

```sh
./gradlew :syzygy:jvmTest :syzygy-projection:jvmTest :syzygy-compiler:test :syzygy-gradle-plugin:check :sample:shared:desktopTest :sample:shared:testAndroidHostTest :sample:assembleDebug
./gradlew -p integration-tests test --configuration-cache
```

These tasks run without a device.

| Task | Coverage or output |
| --- | --- |
| `:syzygy:jvmTest` | Factory and key behavior, retention, cleanup order and failures, AppState Transform, and Molecule |
| `:syzygy-projection:jvmTest` | Renderer lookup, graph replacement, transition rules, and Back strategies with nested graphs and independent dispatchers |
| `:syzygy-compiler:test` | Compile two features with same-named projections and a consuming graph separately, render generated projections, and check invalid signatures |
| `:syzygy-gradle-plugin:check` | Validate the Gradle plugin |
| `-p integration-tests test` | Check automatic dependencies and render a multiplatform feature from a separate JVM build without AppState Transform |
| `:sample:shared:desktopTest` | Shared navigation and presentation tests plus the Compose Rename flow |
| `:sample:shared:testAndroidHostTest` | Shared navigation and presentation tests on the Android host |
| `:sample:assembleDebug` | `sample/build/outputs/apk/debug/sample-debug.apk` |

Run the desktop UI class by itself to check that it works without any preceding
presentation tests. The test clock drives both compositions.

```sh
./gradlew :sample:shared:desktopTest --tests '*SampleUiTest*' --rerun
```

The two library modules track Kotlin binary API dumps under `api/`. On a Mac
with all targets available, check the Android, JVM, iOS and Wasm declarations
against the checked-in baselines.

```sh
./gradlew :syzygy:checkKotlinAbi :syzygy-projection:checkKotlinAbi
```

For an intentional API revision, use the corresponding `updateKotlinAbi`
tasks and review the dump diff. Keep the runtime contract tests as well.
For example, a change to the handling of `Unit` could leave signatures unchanged.

Run the shared suites on the Android host, in Chromium, or on the iOS simulator.
Desktop, web, and iOS run the same [Compose UI tests](sample/shared/src/skikoTest/kotlin/syzygy/sample/SampleUiTest.kt)
and [lifetime tests](sample/shared/src/skikoTest/kotlin/syzygy/sample/SampleAppLifetimeTest.kt).
They check that a failed first render and normal removal both cancel the presentation.

```sh
./gradlew :syzygy:testAndroidHostTest :syzygy-projection:testAndroidHostTest
./gradlew :syzygy:wasmJsBrowserTest :syzygy-projection:wasmJsBrowserTest :sample:shared:wasmJsBrowserTest
./gradlew :syzygy:iosSimulatorArm64Test :syzygy-projection:iosSimulatorArm64Test :sample:shared:iosSimulatorArm64Test
```

Verify the compiler plugin across modules with the
[multiplatform consumer](integration-tests/app). Its app graph discovers a projection
from the [feature module](integration-tests/feature). The test checks that the
projection receives its modifier and reuses its injected dependency across renders.

```sh
./gradlew -p integration-tests :app:wasmJsBrowserTest --configuration-cache
./gradlew -p integration-tests :app:compileKotlinIosArm64 :app:iosSimulatorArm64Test --configuration-cache
```

To inspect local test results, open `build/reports/tests/<task>/index.html`
under the corresponding module, such as
`syzygy-projection/build/reports/tests/jvmTest/index.html`.

Run the [consumer build](integration-tests) twice to check configuration
cache reuse. To inspect exact lookup cost at 10, 100, and 1,000 active
registrations, run the following JVM test. It reports median times for
in-memory lookup and checks that exact matches never call model equality or
hashing. A second test counts comparisons and hashes when replacing an entire
set of producers with equal outputs. Timings vary by machine and exclude
Compose rendering.

```sh
./gradlew :syzygy-projection:jvmTest --tests '*ProjectionRegistrationsTest*' --rerun --info
```

## Syzygy Gradle plugin

The compiler extension depends on Kotlin and Metro compiler internals. This
checkout tests Kotlin **2.5.0**, Metro **1.6.1** and Compose Multiplatform **1.13.0**.
The libraries request Compose Runtime **1.13.1**. The standalone JVM consumer
renders generated projections with that version. The desktop sample and JVM
tests that use AppState Transform **1.0.0-alpha05** resolve **1.14.0-alpha03**.
Forcing the older runtime onto those classpaths can break Transform's saveable
state calls.

When changing the [version catalog](gradle/libs.versions.toml), run both the
compiler fixtures and the separate consumer tests. Check the resolved versions
with Gradle's dependency report.

```sh
./gradlew -p integration-tests :dependencyInsight --configuration testRuntimeClasspath --dependency androidx.compose.runtime:runtime-desktop --single-path
./gradlew :sample:shared:dependencyInsight --configuration desktopRuntimeClasspath --dependency androidx.compose.runtime:runtime-desktop --single-path
```

In modules that declare `@ContributesProjection` functions, apply the Syzygy
plugin alongside Kotlin Compose and Metro. See the
[shared sample build](sample/shared/build.gradle.kts) for the multiplatform configuration.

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
