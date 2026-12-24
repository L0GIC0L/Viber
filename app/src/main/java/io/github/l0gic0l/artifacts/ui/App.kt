package io.github.l0gic0l.artifacts.ui

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.l0gic0l.artifacts.data.Artifact
import io.github.l0gic0l.artifacts.data.Repo
import io.github.l0gic0l.artifacts.data.UiPrefs
import io.github.l0gic0l.artifacts.ui.adaptive.Fold
import io.github.l0gic0l.artifacts.ui.adaptive.HingeSplit
import io.github.l0gic0l.artifacts.ui.adaptive.currentFold
import io.github.l0gic0l.artifacts.ui.adaptive.rememberFold
import io.github.l0gic0l.artifacts.ui.expressive.Badge
import io.github.l0gic0l.artifacts.ui.expressive.RollingText
import io.github.l0gic0l.artifacts.ui.expressive.ShapeBadge
import io.github.l0gic0l.artifacts.ui.expressive.TabPages
import io.github.l0gic0l.artifacts.ui.expressive.arriving
import io.github.l0gic0l.artifacts.ui.expressive.pressedStackShape
import io.github.l0gic0l.artifacts.ui.settings.SettingsScreen
import io.github.l0gic0l.artifacts.ui.theme.AppLook
import io.github.l0gic0l.artifacts.ui.theme.corner
import java.io.File
import java.time.Instant

/** The whole app in the look chosen in Settings. */
@Composable
fun App(vm: MainViewModel, fold: Fold = rememberFold()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val prefs by vm.look.collectAsStateWithLifecycle()
    AppLook(prefs, fold) {
        when {
            s.loadingSettings -> Surface(Modifier.fillMaxSize()) {}
            s.token.isBlank() -> TokenScreen(s, vm::saveToken)
            else -> {
                ConfirmUpdates(vm.confirm, vm::confirmShown)
                MainScreen(s, prefs, vm)
            }
        }
    }
}

// --- Sign in -------------------------------------------------------------------

@Composable
private fun TokenScreen(s: UiState, onSave: (String) -> Unit) {
    val context = LocalContext.current
    var token by rememberSaveable { mutableStateOf("") }
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    .widthIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ShapeBadge(AppIcons.Key, Badge.PUFFY, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer, size = 80.dp, active = s.validating)
                Text("Connect GitHub", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Paste a personal access token. A fine-grained token needs " +
                        "Repository access: All repositories, with Actions: Read and Metadata: Read. " +
                        "A classic token needs the repo scope.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("Token") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    isError = s.tokenError != null,
                    supportingText = if (s.tokenError != null) {
                        { Text(s.tokenError) }
                    } else null,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/settings/personal-access-tokens/new"))
                        )
                    }) { Text("Create token") }
                    Button(onClick = { onSave(token) }, enabled = token.isNotBlank() && !s.validating) {
                        if (s.validating) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text("Continue")
                        }
                    }
                }
            }
        }
    }
}

// --- Main: list/detail, side by side when unfolded ------------------------------------

@Composable
private fun MainScreen(s: UiState, prefs: UiPrefs, vm: MainViewModel) {
    var showSettings by rememberSaveable { mutableStateOf(false) }
    /** The page of Settings that is open, if any. */
    var settingsPage by rememberSaveable { mutableStateOf<String?>(null) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    // The lists keep their place while Settings are open.
    val places = rememberSaveableStateHolder()
    TabPages(if (showSettings) 1 else 0) { at ->
        places.SaveableStateProvider(at) {
            if (at == 0) {
                Repositories(s, vm, onSettings = { showSettings = true })
            } else {
                BackHandler { showSettings = false }
                SettingsScreen(
                    prefs = prefs,
                    change = vm::changeLook,
                    open = settingsPage,
                    onOpen = { settingsPage = it },
                    onAbout = { showAbout = true },
                    more = listOf(installPage(s, vm), accountPage(s, vm)),
                    onBack = { showSettings = false },
                )
            }
        }
    }
    if (showAbout) AboutDialog { showAbout = false }
}

@Composable
private fun Repositories(s: UiState, vm: MainViewModel, onSettings: () -> Unit) {
    val fold = currentFold()
    val detail: @Composable () -> Unit = {
        val repo = s.selected
        if (repo == null) EmptyDetail() else ArtifactPane(s, repo, vm, showBack = false)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val twoPane = maxWidth >= 600.dp
        when {
            twoPane && fold.halfOpen -> HingeSplit(
                fold.book, fold.hinge,
                first = { Box(it) { RepoPane(s, vm, onSettings) } },
                second = { Box(it) { detail() } },
            )
            // 50/50 keeps content off the Pixel Fold hinge.
            twoPane -> Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) { RepoPane(s, vm, onSettings) }
                VerticalDivider()
                Box(Modifier.weight(1f)) { detail() }
            }
            else -> {
                BackHandler(s.selected != null) { vm.select(null) }
                // A repository slides in over the list, and out again.
                val places = rememberSaveableStateHolder()
                TabPages(if (s.selected == null) 0 else 1) { at ->
                    // While it slides out nothing is selected any more, so what it last showed stays on show.
                    val last = remember { arrayOf(s) }
                    if (s.selected != null) last[0] = s
                    val repo = last[0].selected
                    if (at == 1 && repo != null) {
                        ArtifactPane(last[0], repo, vm, showBack = true)
                    } else {
                        places.SaveableStateProvider("list") { RepoPane(s, vm, onSettings) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RepoPane(s: UiState, vm: MainViewModel, onSettings: () -> Unit) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text("Repositories", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Settings") }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = s.loadingRepos,
            onRefresh = vm::loadRepos,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item {
                    OutlinedTextField(
                        value = s.query,
                        onValueChange = vm::setQuery,
                        placeholder = { Text("Search repositories") },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        trailingIcon = {
                            if (s.query.isNotEmpty()) {
                                IconButton(onClick = { vm.setQuery("") }) { Icon(Icons.Default.Clear, "Clear") }
                            }
                        },
                        singleLine = true,
                        shape = corner(28.dp),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    )
                }
                item {
                    Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            selected = s.hideEmpty,
                            onClick = { vm.setHideEmpty(!s.hideEmpty) },
                            label = { Text("Only with artifacts") },
                            leadingIcon = if (s.hideEmpty) {
                                { Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }
                            } else null,
                        )
                        Spacer(Modifier.width(12.dp))
                        if (s.scanning) {
                            Text(
                                "Scanning ${s.counts.size}/${s.repos.size}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (s.scanning) {
                        LinearProgressIndicator(
                            progress = { s.counts.size.toFloat() / s.repos.size },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        )
                    }
                }
                s.reposError?.let { item { ErrorCard(it, vm::loadRepos) } }
                if (s.repos.isNotEmpty() && s.query.isBlank()) {
                    item(key = "updates") { UpdatesCard(s.updates, vm::updateAll, vm::replace, vm::stopUpdating, Modifier.animateItem().padding(bottom = 10.dp)) }
                }
                itemsIndexed(s.visibleRepos, key = { _, repo -> repo.id }) { i, repo ->
                    RepoCard(repo, s.counts[repo.id], i, s.visibleRepos.size, selected = repo.id == s.selected?.id, Modifier.animateItem().arriving(i)) { vm.select(repo) }
                }
                if (!s.loadingRepos && !s.scanning && s.visibleRepos.isEmpty() && s.reposError == null) {
                    item {
                        Text(
                            if (s.hideEmpty) "No repositories with artifacts." else "No repositories.",
                            modifier = Modifier.padding(24.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** A repository in the stack. Its badge changes shape while it is pressed or open. */
@Composable
private fun RepoCard(repo: Repo, count: Int?, index: Int, total: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val container by animateColorAsState(if (selected) scheme.secondaryContainer else scheme.surfaceContainer, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "card")
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = pressedStackShape(index, total, pressed),
        color = container,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            ShapeBadge(
                Icons.Rounded.Folder, Badge.COOKIE,
                if (selected) scheme.primary else scheme.primaryContainer, if (selected) scheme.onPrimary else scheme.onPrimaryContainer,
                active = pressed || selected,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        repo.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (repo.isPrivate) {
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Default.Lock, "Private", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(
                    listOfNotNull(repo.owner.login, repo.pushedAt?.let { "pushed ${relative(it)}" }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            when (count) {
                null -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else -> Surface(
                    shape = corner(16.dp),
                    color = if (count > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    RollingText(
                        count.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (count > 0) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

// --- Artifacts -------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ArtifactPane(s: UiState, repo: Repo, vm: MainViewModel, showBack: Boolean) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text(repo.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    if (showBack) {
                        IconButton(onClick = { vm.select(null) }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                        }
                    }
                },
                actions = {
                    IconButton(onClick = vm::loadArtifacts) { Icon(Icons.Default.Refresh, "Refresh") }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = s.loadingArtifacts,
            onRefresh = vm::loadArtifacts,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                s.artifactsError?.let { item { ErrorCard(it, vm::loadArtifacts) } }
                itemsIndexed(s.artifacts, key = { _, artifact -> artifact.id }) { i, artifact ->
                    ArtifactCard(
                        artifact = artifact,
                        download = s.downloads[artifact.id],
                        onDownload = { vm.download(artifact) },
                        onCancel = { vm.cancelDownload(artifact.id) },
                        onInstall = vm::install,
                        modifier = Modifier.animateItem().arriving(i),
                    )
                }
                if (!s.loadingArtifacts && s.artifacts.isEmpty() && s.artifactsError == null) {
                    item {
                        Text(
                            "No artifacts in this repository.",
                            modifier = Modifier.padding(24.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtifactCard(
    artifact: Artifact,
    download: DownloadState?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onInstall: (File) -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    Surface(shape = corner(24.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ShapeBadge(
                    AppIcons.Package, Badge.PUFFY, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer,
                    size = 44.dp, active = download is DownloadState.Progress,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        artifact.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOfNotNull(
                            Formatter.formatShortFileSize(context, artifact.sizeInBytes),
                            artifact.createdAt?.let { relative(it) },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            artifact.workflowRun?.let { run ->
                val label = listOfNotNull(run.headBranch, run.headSha?.take(7)).joinToString(" @ ")
                if (label.isNotEmpty()) {
                    AssistChip(
                        onClick = {},
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(AppIcons.Branch, null, Modifier.size(18.dp)) },
                    )
                }
            }

            when {
                artifact.expired -> Text(
                    "Expired",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelLarge,
                )
                download is DownloadState.Progress -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        val fraction = if (download.total > 0) download.read.toFloat() / download.total else 0f
                        LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "${Formatter.formatShortFileSize(context, download.read)} of " +
                                Formatter.formatShortFileSize(context, download.total),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onCancel) { Icon(Icons.Default.Close, "Cancel") }
                }
                download is DownloadState.Ready -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    download.files.forEach { file ->
                        FilledTonalButton(onClick = { onInstall(file) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(AppIcons.InstallMobile, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Install ${file.name}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    TextButton(onClick = onDownload) { Text("Download again") }
                }
                else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (download is DownloadState.Failed) {
                        Text(download.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Button(onClick = onDownload, modifier = Modifier.fillMaxWidth()) {
                        Icon(AppIcons.Download, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (download is DownloadState.Failed) "Retry" else "Download & install")
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyDetail() {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ShapeBadge(AppIcons.Package, Badge.PUFFY, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer, size = 88.dp)
            Spacer(Modifier.height(12.dp))
            Text("Pick a repository", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ErrorCard(message: String, onRetry: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        shape = corner(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.width(12.dp))
            Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer)
            TextButton(onClick = onRetry) { Text("Retry") }
        }
    }
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    val links = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("About Artifacts") },
        text = { Text("Lists your GitHub repositories, shows what their Actions have built, and installs the APKs. Your token stays on this phone.") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = { TextButton(onClick = { runCatching { links.openUri("https://github.com/L0GIC0L/Viber") } }) { Text("Source code") } },
    )
}

private fun relative(iso: String): String = runCatching {
    DateUtils.getRelativeTimeSpanString(
        Instant.parse(iso).toEpochMilli(),
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS,
    ).toString()
}.getOrDefault(iso)
