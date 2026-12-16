package syzygy.sample

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoSet
import dev.zacsweers.metro.Inject
import syzygy.projection.BackOverlay
import syzygy.projection.BackScope
import syzygy.projection.ContributesProjection
import syzygy.projection.LocalProjectionActive
import syzygy.projection.Project
import syzygy.projection.ProjectionTransition
import syzygy.projection.projectionTransition

@ContributesIntoSet(AppScope::class)
@Inject
class AppScreenTransition : ProjectionTransition<AppUiState> by projectionTransition<AppUiState>(
    transform = { old, new ->
        if (old.entry !== new.entry) fadeIn() togetherWith fadeOut() else null
    },
)

@ContributesProjection(AppScope::class)
@Composable
fun AppProjection(output: AppUiState, modifier: Modifier = Modifier) {
    BackScope(onBackPress = output.onBack) {
        Project(output.screen, modifier)
    }
}

@ContributesProjection(HomeScope::class)
@Composable
fun HomeProjection(output: HomeState, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(output.greeting, style = MaterialTheme.typography.headlineMedium)
        Text("On this screen for ${output.secondsOnScreen}s")
        Button(onClick = output.onOpenProfile, enabled = LocalProjectionActive.current) {
            Text("Open Profile")
        }
    }
}

@ContributesProjection(ProfileScope::class)
@Composable
fun ProfileProjection(output: ProfileState, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Profile of ${output.displayName}", style = MaterialTheme.typography.headlineMedium)
        Text("Viewed ${output.screenViews} time(s) in this visit")
        Button(onClick = output.onOpenSettings, enabled = LocalProjectionActive.current) {
            Text("Open Settings")
        }
    }
}

@ContributesProjection(SettingsScope::class)
@Composable
fun SettingsProjection(output: SettingsState, modifier: Modifier = Modifier) {
    val active = LocalProjectionActive.current
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium)
        Text(output.displayName)
        Button(onClick = output.onOpenRename, enabled = active) { Text("Rename") }
    }
    if (active) output.rename?.let { rename ->
        BackOverlay(order = 0, onBackPress = rename.onDismiss) {
            Project(rename)
        }
    }
}

@ContributesProjection(RenameScope::class)
@Composable
fun RenameProjection(output: RenameState) {
    AlertDialog(
        onDismissRequest = output.onDismiss,
        title = { Text("Rename profile") },
        text = {
            OutlinedTextField(
                state = output.draft,
                label = { Text("Name") },
                lineLimits = TextFieldLineLimits.SingleLine,
            )
        },
        confirmButton = {
            TextButton(onClick = output.onSave, enabled = output.draft.text.isNotBlank()) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = output.onDismiss) { Text("Cancel") }
        },
    )
}
