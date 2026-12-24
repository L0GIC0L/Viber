package io.github.l0gic0l.artifacts.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.l0gic0l.artifacts.install.AppUpdate
import io.github.l0gic0l.artifacts.ui.expressive.Badge
import io.github.l0gic0l.artifacts.ui.expressive.ShapeBadge
import io.github.l0gic0l.artifacts.ui.theme.corner
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull

/** Installed apps with a newer release, and the run that updates them. */
data class Updates(
    val checking: Boolean = false,
    val available: List<AppUpdate> = emptyList(),
    val running: Running? = null,
    /** What kept an app from being updated, by its name. */
    val problems: Map<String, String> = emptyMap(),
) {
    /** [fraction] of the download, or null while Android installs. */
    data class Running(val label: String, val index: Int, val count: Int, val fraction: Float?)
}

@Composable
internal fun UpdatesCard(updates: Updates, onUpdateAll: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val running = updates.running
    val count = updates.available.size
    val pending = running != null || count > 0
    Surface(shape = corner(24.dp), color = if (pending) scheme.secondaryContainer else scheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ShapeBadge(
                    if (pending || updates.checking) AppIcons.InstallMobile else Icons.Default.Check, Badge.PUFFY,
                    if (pending) scheme.primary else scheme.primaryContainer, if (pending) scheme.onPrimary else scheme.onPrimaryContainer,
                    active = running != null || updates.checking,
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            running != null -> "Updating ${running.label}"
                            count == 1 -> "1 update"
                            count > 1 -> "$count updates"
                            updates.checking -> "Checking for updates"
                            else -> "Your apps are up to date"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        when {
                            running != null -> "${running.index} of ${running.count} · ${if (running.fraction == null) "installing" else "downloading"}"
                            count > 0 -> updates.available.joinToString { "${it.label} ${it.to}" }
                            else -> "Compares installed apps with their latest releases"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                if (running != null) IconButton(onClick = onCancel) { Icon(Icons.Default.Close, "Stop updating") }
            }
            if (running != null) {
                if (running.fraction != null) {
                    LinearProgressIndicator(progress = { running.fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            updates.problems.forEach { (label, problem) ->
                Text("$label: $problem", style = MaterialTheme.typography.bodySmall, color = scheme.error)
            }
            if (running == null && count > 0) {
                Button(onClick = onUpdateAll, modifier = Modifier.fillMaxWidth()) {
                    Icon(AppIcons.Download, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Update all")
                }
            }
        }
    }
}

/** Opens Android's question about an update once the app is in front, since Android ignores that from the background. */
@Composable
internal fun ConfirmUpdates(confirm: StateFlow<Intent?>, onShown: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(confirm, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            confirm.filterNotNull().collect {
                onShown()
                context.startActivity(it)
            }
        }
    }
}
