# Syzygy

<img src="docs/assets/syzygy-logo.svg" align="right" width="128" alt="A solar eclipse seen from Earth.">

When you navigate away from Home, its timer should stop immediately. Its UI
still needs its dependencies until the crossfade ends. Syzygy lets the
presenter stop, keeps the outgoing UI's graph open through its last frame,
and lets the next screen start right away.

A **Syzygy** is a composable scope that aligns the lifetimes of a dependency
graph, presentation, UI, and any [additional participating dimensions](#extending-the-alignment).
In astronomy, a *syzygy* ([SIZ-uh-jee][pronunciation]) is the alignment
of three or more celestial bodies.

[Get started][guide] · [API reference][api] · [Sample walkthrough][sample] · [Build and test](BUILDING.md)

## Three trees. One Syzygy.

Each of the three built-in dimensions forms a tree. **One dependency graph
instance defines the boundary of a Syzygy.** Its lifetime aligns with a
region of the presentation tree and a region of the UI tree. Those regions
can have different shapes and sizes.

For example, a search feature might live inside a signed-in session.
Read down the columns to follow the nesting. Each row describes one Syzygy.

| Dependency graph | Presentation region | UI region |
| --- | --- | --- |
| `AppGraph` · `AppScope` | Observe the session and choose what to present | App theme and scaffold |
| ↳ `LoggedInGraph` · `LoggedInScope` | Load the user and observe the inbox | Navigation rail and account menu |
| &emsp;↳ `SearchGraph` · `FeatureScope` | Manage the query, apply filters, and load results | Search bar, filter projection, and results projection |

The search presenter can call several composables. Its UI can use several
projections, each with its own composables. Extracting a filter presenter or
a results projection leaves them in the same Syzygy. Create a child Syzygy
when a part of the feature needs its own graph lifetime.

Two open searches can both use `FeatureScope`. Each search has its own
Syzygy and its own graph instance.

## Create a Syzygy

Call `syzygy` in a composable presenter. The call establishes the alignment
and returns the result of the block. In the [shared sample](sample/shared), the
Home presenter returns plain Kotlin state.

```kotlin
import androidx.compose.runtime.Composable
import syzygy.syzygy

@Composable
fun presentHome(
    entry: NavEntry<Destination>,
    factory: HomeGraph.Factory,
): HomeState = syzygy(entry, factory::create) { graph ->
    graph.presenter.present(entry)
}
```

Here `entry` identifies one visit to Home.
The timer ticks every second. The presenter recomposes with the same graph.

- **`key`** defaults to `Unit`. Changing it starts a new Syzygy and resets
  its descendants and ordinary Compose `remember` values.
- **`createGraph`** runs once for each new Syzygy. The factory transfers ownership
  of the graph. A different factory or captured input alone leaves the graph intact.
- **`content`** receives the graph and returns presenter state directly. The
  state can be nullable. Returning `Unit` throws `IllegalStateException` because
  the block could recompose without updating its caller.

The app owns navigation. The sample uses a [visit stack][navigator] to decide
which presenter runs and a distinct key for each visit.

## Choose a module

Core aligns the dependency graph and presentation trees. The projection
module extends that alignment to the UI tree. Both support Compose Multiplatform
on Android, iOS, desktop JVM, and the web (WebAssembly).
Choose one setup for each module in this checkout.

| Gradle setup | What it provides |
| --- | --- |
| `plugins { id("syzygy") }` | Core, projections, and `@ContributesProjection` bindings for Metro |
| `implementation(project(":syzygy"))` | `syzygy` for graph lifetimes and the optional `AlignmentStrategy` extension point |
| `implementation(project(":syzygy-projection"))` | Core, handwritten projections, transitions, and Back handling |

The sample uses Metro to build graphs and AppState Transform to run presenters.
You can also provide your own graph factories or run presenters with Molecule.

## Contribute a projection

In a module using Kotlin Compose and Metro, add the [Syzygy Gradle plugin][compiler]
to the existing `plugins` block.

```kotlin
plugins {
    id("syzygy")
}
```

The plugin adds `syzygy-projection`, which includes core, and configures
the matching compiler extension. This checkout supplies the plugin through
Gradle’s included builds. You can also
[use the checkout from another build](BUILDING.md#try-the-plugin-from-another-build).

Annotate a top-level composable in the scope that owns its UI. The state
stays plain Kotlin.

```kotlin
@ContributesProjection(ProfileScope::class)
@Composable
fun ProfileScreen(state: ProfileState, modifier: Modifier = Modifier) {
    Text(state.displayName, modifier)
}
```

The state is required. Omit the modifier for UI such as a dialog. For graph
dependencies, declare Kotlin context parameters such as
`context(imageLoader: ImageLoader)`. Metro supplies them when the projection
first renders. The function can be private. A sealed state gets an entry
for each concrete subtype. All type arguments of a generic subtype share one entry.
Each concrete state and its enclosing classes must be accessible to the
generated graph. Use `public` or `@PublishedApi internal` for keys shared
across modules. Plain `internal` works within one module.

Projection lookup uses the exact runtime class. An enum entry with its own
method override can have a separate class. Move that logic to the enum
or wrap it in a state class so all entries use the same projection key.

You can also implement `Projection<T>` by hand. A graph exposes
`Map<KClass<*>, Lazy<Projection<*>>>`. Presentation checks the keys, and the UI
initializes only the entries it renders.

## Two compositions, one shared host

With projections, the application creates one `ProjectionHost` for the tree.
The [root graph factory][graphs] binds it into the dependency graph. All
child registries share that host. The UI uses it to render the root.

**Presentation** runs in its own composition. The [sample][presentation] starts
a `RunnableTransformScope` in the app’s coroutine scope. Once it’s running,
`launchTransform` computes the first `AppUiState` before returning.

```kotlin
val presentation: State<AppUiState> = transforms.launchTransform {
    syzygy(createGraph = createGraph) { graph ->
        graph.presenter.present()
    }
}
```

**Rendering** runs in a separate [Compose UI composition][app] on each platform.
Read the latest state and render it through the same host.

```kotlin
host.Project(presentation.value)
```

A graph that provides renderers implements `ProjectionRegistry`. Its map includes
inherited bindings and uses the exact output class for lookup.
The registry automatically associates a renderable result with its graph.
Presenters only work with their own state and callbacks.

### Follow the Rename dialog

1. [SettingsPresenter][presenters] starts a child Syzygy when the user opens
   Rename. Its `RenameGraph` supplies the presenter that owns the draft.
2. [SettingsState][states] has a field named `rename: RenameState?`. The parent
   passes through the child's actual state instance.
3. [SettingsProjection][projections] renders it with the Rename graph's projection.
   The text field and both buttons share the dialog's lifetime. Dismissing
   the dialog ends the edit while Settings stays open.

```kotlin
if (LocalProjectionActive.current) output.rename?.let { Project(it) }
```

Use `host.Project(state)` at the root and `Project(child)` inside a renderer.
Both accept an optional `Modifier` and return `Unit`.

Sibling Syzygies with the same projection parent must return distinct
instances of projected state. Equal values are fine. If two siblings return
the same object, Syzygy reports the conflict when presentation applies the
update, even before the UI renders. A parent can still forward its child's
instance. See [renderer selection][ownership] for examples.

Kotlin can rebox a value class when you store it in a typed property. If
the parent has no local renderer for that class, Syzygy can find a unique
equal child in its branch. Use a regular data class when multiple children
can produce equal values or the parent also renders that type.

Changing the producing graph gives the projection fresh `remember` values
and effects. Ordinary updates from the same graph keep that UI state.

## Align Back with a graph

The [sample navigator][navigator] implements `BackStrategy`. It offers an action
for the current visit, or `null` at Home. The action checks the captured entry
when it runs so a late event cannot pop a newer visit.

```kotlin
override fun backAction(): (() -> Unit)? {
    if (!canPop) return null
    val entry = current
    return { pop(from = entry) }
}
```

Add `BackAlignment` to a `ProjectionRegistry` and expose the same scoped
dependency the presenters use. Both interfaces live in `syzygy.projection`.

```kotlin
interface AppGraph : ProjectionRegistry, BackAlignment {
    override val backStrategy: Navigator<Destination>
    // Other graph bindings
}
```

`Project` connects active renderings to Compose’s navigation event dispatcher.
The [Rename graph][graphs] supplies its own `RenameSession` as the strategy.
The first Back dismisses the draft. The next reaches the app navigator and
pops Settings. A graph can omit `BackAlignment` or return `null` from its
strategy to let an ancestor handle Back. [See the complete example][back].

## When a graph closes

The UI takes a hold before initializing a lazy projection and releases it
when Compose disposes the rendering or abandons the attempt. Each child
keeps its parent open through cleanup. Once a retired graph has no remaining
holds, Syzygy closes it.

- Metro's experimental `SuspendCloseableGraph` runs suspending cleanup
  independently of the presenter job.
- `AutoCloseable` runs synchronous cleanup on the caller that releases the
  last reference. During Compose disposal, a failure goes to the composition’s
  coroutine exception handler or prints a stack trace if no handler is installed.
- Graphs without cleanup need neither interface.

During a transition, use `LocalProjectionActive.current` to disable controls
on outgoing UI. Outgoing projections and their descendants automatically stop handling Back.

[Graph lifetime and cleanup][cleanup] · [Transitions][transitions] · [Back handling][back] · [Testing presenters][testing]

## Extending the alignment

An application can add dimensions that follow the same graph boundaries.
For example, tracing could give the `AppScope` Syzygy a root span, the
`LoggedInScope` Syzygy a session span, and each `FeatureScope` Syzygy its
own child span. Changing the query updates the current search. Opening a
second search creates a separate graph and span.

Projections use the same extension point available to your app.
`ProjectionRegistry` implements `AlignmentStrategy` to extend the alignment
to the UI. See [Extending the alignment][extensions] for a tracing example
that preserves projections and leaves the `syzygy` call unchanged.

## Run it locally

The [sample](sample/shared/src/commonMain/kotlin/syzygy/sample) shares its graphs,
presenters, projections, and transitions across all four platforms. Open
Profile, then Settings, rename Ada to Grace, and go back to Home.

| Platform | Run from the repository root |
| --- | --- |
| Desktop JVM with [Compose Hot Reload](BUILDING.md#compose-hot-reload) | `./gradlew :sample:shared:hotRunDesktop --auto` |
| Desktop JVM | `./gradlew :sample:shared:run` |
| WebAssembly | `./gradlew :sample:shared:wasmJsBrowserDevelopmentRun` |
| Android | `./gradlew :sample:installDebug`, then open Syzygy |
| iOS | Open [Syzygy.xcodeproj](sample/iosApp/Syzygy.xcodeproj) in Xcode, select an iPhone simulator, and press Run |

See [BUILDING.md](BUILDING.md) for prerequisites, platform entry points, and tests.
Open [docs/index.html](docs/index.html) in a browser to read the docs offline.

<details>
<summary>Watch the constellations align</summary>

![Three groups of stars align along a meteor's path.](docs/assets/syzygy-alignment.webp)

Animation inspired by Hubble's view of NGC 5728.
[ESA/Hubble, A. Riess et al., J. Greene][galaxy-reference]

</details>

## License

Copyright 2026 Jacob Applin

Syzygy is licensed under the [Apache License, Version 2.0](LICENSE).

[guide]: https://japplin.github.io/syzygy/guide.html
[compiler]: https://japplin.github.io/syzygy/guide.html#compiler
[api]: https://japplin.github.io/syzygy/api.html
[sample]: https://japplin.github.io/syzygy/sample.html
[ownership]: https://japplin.github.io/syzygy/guide.html#ownership
[cleanup]: https://japplin.github.io/syzygy/guide.html#lifetime
[extensions]: https://japplin.github.io/syzygy/guide.html#extensions
[transitions]: https://japplin.github.io/syzygy/guide.html#transitions
[back]: https://japplin.github.io/syzygy/guide.html#back
[testing]: https://japplin.github.io/syzygy/guide.html#testing
[app]: sample/shared/src/commonMain/kotlin/syzygy/sample/SampleApp.kt
[graphs]: sample/shared/src/commonMain/kotlin/syzygy/sample/Graphs.kt
[navigator]: sample/shared/src/commonMain/kotlin/syzygy/sample/Navigator.kt
[presentation]: sample/shared/src/commonMain/kotlin/syzygy/sample/AppPresentation.kt
[presenters]: sample/shared/src/commonMain/kotlin/syzygy/sample/Presenters.kt
[projections]: sample/shared/src/commonMain/kotlin/syzygy/sample/Projections.kt
[states]: sample/shared/src/commonMain/kotlin/syzygy/sample/States.kt
[pronunciation]: https://media.merriam-webster.com/audio/prons/en/us/mp3/s/syzygy01.mp3 "Hear Syzygy pronounced by Merriam-Webster"
[galaxy-reference]: https://esahubble.org/images/potw2139a/
