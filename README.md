# Syzygy

<img src="docs/assets/syzygy-logo.svg" align="right" width="128" alt="A solar eclipse seen from Earth.">

In astronomy, a *syzygy* ([SIZ-uh-jee][pronunciation]) is the alignment
of three or more celestial bodies.

A **Syzygy** is a composable scope that aligns the lifetimes of a dependency
graph, presentation, UI, and any [additional participating dimensions](#extending-the-alignment).

[Get started][guide] · [API reference][api] · [Android walkthrough][sample] · [Build and test](BUILDING.md)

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
and returns the result of the block. In the [Android sample](sample), the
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
- **`content`** receives the graph and returns any result. A parent presenter
  can include a child's result directly in its state.

The app owns navigation. The sample uses a [visit stack][navigator] to decide
which presenter runs and a distinct key for each visit.

## Choose a module

Core aligns the dependency graph and presentation trees. The projection
module extends that alignment to the UI tree. Both target Android and JVM.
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
first renders. A sealed state gets an entry for each concrete subtype.

You can also implement `Projection<T>` by hand. A graph exposes
`Map<KClass<*>, Lazy<Projection<*>>>`. Presentation checks the keys, and the UI
initializes only the entries it renders.

## Two compositions, one shared host

With projections, the application creates one `ProjectionHost` for the tree.
The [root graph factory][graphs] binds it into the dependency graph. All
child registries share that host. The Activity uses it to render the root.

**Presentation** runs in its own composition. The [sample's transform][presentation]
receives the root factory and publishes a `State<AppUiState?>`.

```kotlin
transform<AppUiState?>(initialValue = null, scope = scope, dispatcher = dispatcher) {
    syzygy(createGraph = createGraph) { graph ->
        graph.presenter.present()
    }
}
```

**Rendering** runs in the [Activity's UI composition][app].

```kotlin
setContent {
    AndroidBackHost {
        val state by presentation
        state?.let { app.projectionHost.Project(it) }
    }
}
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
if (LocalProjectionActive.current) output.rename?.let { rename ->
    BackOverlay(order = 0, onBackPress = rename.onDismiss) {
        Project(rename)
    }
}
```

Use `host.Project(state)` at the root and `Project(child)` inside a renderer.
Both accept an optional `Modifier` and return `Unit`.

Sibling Syzygies with the same projection parent must return distinct
instances of projected state. Equal values are fine. If two siblings return
the same object, Syzygy reports the conflict when presentation applies the
update, even before the UI renders. A parent can still forward its child's
instance. See [renderer selection][ownership] for examples.

Changing the producing graph gives the projection fresh `remember` values
and effects. Ordinary updates from the same graph keep that UI state.

## When a graph closes

The three lifetimes can end at different times. When you navigate from Home
to Profile, the Home presenter leaves composition and its timer stops. Home
is still visible during the crossfade, so its UI keeps `HomeGraph` open
until Compose disposes that rendering. Profile can start immediately.

Each child also keeps its parent open through cleanup. Once a retired graph
has no remaining holds, Syzygy closes it.

- Metro's experimental `SuspendCloseableGraph` runs suspending cleanup
  independently of the presenter job.
- `AutoCloseable` runs synchronous cleanup on the caller that releases the
  last reference.
- Graphs without cleanup need neither interface.

During a transition, use `LocalProjectionActive.current` to disable controls
on outgoing UI. Back scopes and overlays skip outgoing branches automatically.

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

With JDK 21 and Android SDK Platform 37.1 configured, run the JVM suites, sample
unit tests, and debug build from the repository root.

```sh
./gradlew :syzygy:jvmTest :syzygy-projection:jvmTest :syzygy-compiler:test :sample:testDebugUnitTest :sample:assembleDebug
```

See [BUILDING.md](BUILDING.md) for device tests and installation.
Open [docs/index.html](docs/index.html) in a browser to read the docs offline.

<details>
<summary>Watch the constellations align</summary>

![Three groups of stars align along a meteor's path.](docs/assets/syzygy-alignment.webp)

Animation inspired by Hubble's view of NGC 5728.
[ESA/Hubble, A. Riess et al., J. Greene][galaxy-reference]

</details>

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
[app]: sample/src/main/kotlin/syzygy/sample/App.kt
[graphs]: sample/src/main/kotlin/syzygy/sample/Graphs.kt
[navigator]: sample/src/main/kotlin/syzygy/sample/Navigator.kt
[presentation]: sample/src/main/kotlin/syzygy/sample/AppPresentation.kt
[presenters]: sample/src/main/kotlin/syzygy/sample/Presenters.kt
[projections]: sample/src/main/kotlin/syzygy/sample/Projections.kt
[states]: sample/src/main/kotlin/syzygy/sample/States.kt
[pronunciation]: https://media.merriam-webster.com/audio/prons/en/us/mp3/s/syzygy01.mp3 "Hear Syzygy pronounced by Merriam-Webster"
[galaxy-reference]: https://esahubble.org/images/potw2139a/
