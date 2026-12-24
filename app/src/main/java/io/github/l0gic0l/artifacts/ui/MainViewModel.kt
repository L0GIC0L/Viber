package io.github.l0gic0l.artifacts.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.l0gic0l.artifacts.data.Artifact
import io.github.l0gic0l.artifacts.data.GitHubApi
import io.github.l0gic0l.artifacts.data.GitHubException
import io.github.l0gic0l.artifacts.data.InstallerChoice
import io.github.l0gic0l.artifacts.data.LookStore
import io.github.l0gic0l.artifacts.data.Repo
import io.github.l0gic0l.artifacts.data.SettingsStore
import io.github.l0gic0l.artifacts.data.UiPrefs
import io.github.l0gic0l.artifacts.install.AppUpdate
import io.github.l0gic0l.artifacts.install.Installer
import io.github.l0gic0l.artifacts.install.Updater
import io.github.l0gic0l.artifacts.install.apksFor
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

sealed interface DownloadState {
    data class Progress(val read: Long, val total: Long) : DownloadState
    data class Ready(val files: List<File>) : DownloadState
    data class Failed(val message: String) : DownloadState
}

data class UiState(
    val loadingSettings: Boolean = true,
    val token: String = "",
    val validating: Boolean = false,
    val tokenError: String? = null,
    val user: String? = null,
    val installer: InstallerChoice = InstallerChoice.APP_MANAGER,
    val hideEmpty: Boolean = true,
    val repos: List<Repo> = emptyList(),
    val counts: Map<Long, Int> = emptyMap(),
    val loadingRepos: Boolean = false,
    val reposError: String? = null,
    val query: String = "",
    val selected: Repo? = null,
    val artifacts: List<Artifact> = emptyList(),
    val loadingArtifacts: Boolean = false,
    val artifactsError: String? = null,
    val downloads: Map<Long, DownloadState> = emptyMap(),
    val updates: Updates = Updates(),
) {
    val visibleRepos: List<Repo>
        get() = repos.filter { r ->
            (query.isBlank() || r.fullName.contains(query.trim(), ignoreCase = true)) &&
                (!hideEmpty || (counts[r.id] ?: 0) > 0)
        }
    val scanning: Boolean get() = repos.isNotEmpty() && counts.size < repos.size
}

class MainViewModel(private val app: Application) : AndroidViewModel(app) {
    private val store = SettingsStore(app)
    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    private val lookStore = LookStore(app.getSharedPreferences("look", Context.MODE_PRIVATE))
    private val _look = MutableStateFlow(lookStore.load())

    /** The look and motion chosen in Settings. */
    val look = _look.asStateFlow()

    fun changeLook(change: UiPrefs.() -> UiPrefs) = lookStore.save(_look.updateAndGet { it.change() })

    private var api: GitHubApi? = null
    private var reposJob: Job? = null
    private var artifactsJob: Job? = null
    private var updatesJob: Job? = null
    private val updater = Updater(app)
    private val _confirm = MutableStateFlow<Intent?>(null)

    /** Android's question about an update that waits to be shown. */
    val confirm = _confirm.asStateFlow()
    private val downloadJobs = mutableMapOf<Long, Job>()
    private val cacheRoot get() = File(app.cacheDir, "artifacts")

    init {
        viewModelScope.launch {
            val s = store.load()
            _state.update {
                it.copy(loadingSettings = false, token = s.token, installer = s.installer, hideEmpty = s.hideEmpty)
            }
            if (s.token.isNotBlank()) {
                api = GitHubApi(s.token)
                loadRepos()
            }
        }
    }

    // --- Account -----------------------------------------------------------

    fun saveToken(raw: String) {
        val token = raw.trim()
        if (token.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(validating = true, tokenError = null) }
            try {
                val candidate = GitHubApi(token)
                val user = candidate.me()
                store.setToken(token)
                api = candidate
                _state.update { it.copy(validating = false, token = token, user = user.login) }
                loadRepos()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(validating = false, tokenError = e.friendly()) }
            }
        }
    }

    fun signOut() {
        reposJob?.cancel()
        artifactsJob?.cancel()
        updatesJob?.cancel()
        _confirm.value = null
        downloadJobs.values.forEach { it.cancel() }
        downloadJobs.clear()
        api = null
        viewModelScope.launch { store.setToken("") }
        _state.update { UiState(loadingSettings = false, installer = it.installer, hideEmpty = it.hideEmpty) }
    }

    // --- Settings ------------------------------------------------------------

    fun setInstaller(choice: InstallerChoice) {
        _state.update { it.copy(installer = choice) }
        viewModelScope.launch { store.setInstaller(choice) }
    }

    fun setHideEmpty(value: Boolean) {
        _state.update { it.copy(hideEmpty = value) }
        viewModelScope.launch { store.setHideEmpty(value) }
    }

    fun setQuery(value: String) = _state.update { it.copy(query = value) }

    fun clearDownloads() {
        downloadJobs.values.forEach { it.cancel() }
        downloadJobs.clear()
        viewModelScope.launch(Dispatchers.IO) { cacheRoot.deleteRecursively() }
        _state.update { it.copy(downloads = emptyMap()) }
    }

    // --- Repos -----------------------------------------------------------------

    fun loadRepos() {
        val api = api ?: return
        reposJob?.cancel()
        reposJob = viewModelScope.launch {
            _state.update { it.copy(loadingRepos = true, reposError = null) }
            try {
                if (_state.value.user == null) {
                    runCatching { api.me() }.onSuccess { u -> _state.update { it.copy(user = u.login) } }
                }
                val repos = api.repos()
                _state.update { it.copy(repos = repos, counts = emptyMap(), loadingRepos = false) }
                checkUpdates(repos)

                // Count artifacts per repo so empty repos can be hidden.
                val gate = Semaphore(8)
                coroutineScope {
                    repos.forEach { repo ->
                        launch {
                            val count = gate.withPermit {
                                try {
                                    api.artifacts(repo.fullName, perPage = 1).totalCount
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    0 // Actions disabled or no access.
                                }
                            }
                            _state.update { it.copy(counts = it.counts + (repo.id to count)) }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadingRepos = false, reposError = e.friendly()) }
            }
        }
    }

    // --- Updates -----------------------------------------------------------------

    /** Looks for installed apps whose repo has a newer release. */
    private fun checkUpdates(repos: List<Repo>) {
        val api = api ?: return
        if (_state.value.updates.running != null) return
        updatesJob?.cancel()
        updatesJob = viewModelScope.launch {
            setUpdates { it.copy(checking = true) }
            val gate = Semaphore(8)
            val found = coroutineScope {
                repos.map { repo -> async { gate.withPermit { updatesIn(api, repo) } } }.awaitAll()
            }.flatten().groupBy { it.packageName }.map { it.value.first() }.sortedBy { it.label.lowercase() }
            setUpdates { it.copy(checking = false, available = found, problems = emptyMap()) }
        }
    }

    private suspend fun updatesIn(api: GitHubApi, repo: Repo): List<AppUpdate> = try {
        val release = api.latestRelease(repo.fullName)
        apksFor(release?.assets.orEmpty(), Build.SUPPORTED_ABIS.toList())
            .mapNotNull { asset -> updater.updateFor(api.apkId(asset), release!!.tag, asset) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList() // No access, or a file that is not an APK.
    }

    // This app comes last, because Android closes it to update it.
    fun updateAll() = update(_state.value.updates.ready.sortedBy { it.packageName == app.packageName })

    /** Uninstalls the copy with another key, and its data, and installs the release. */
    fun replace(update: AppUpdate) = update(listOf(update))

    private fun update(all: List<AppUpdate>) {
        val api = api ?: return
        if (_state.value.updates.running != null || all.isEmpty()) return
        updatesJob?.cancel()
        updatesJob = viewModelScope.launch {
            val dir = File(app.cacheDir, "updates")
            setUpdates { it.copy(checking = false, problems = emptyMap()) }
            try {
                all.forEachIndexed { i, update ->
                    val step = Updates.Running(update.label, i + 1, all.size, 0f)
                    setUpdates { it.copy(running = step) }
                    var uninstalled = false
                    val problem = try {
                        val apk = withContext(Dispatchers.IO) {
                            dir.deleteRecursively()
                            dir.mkdirs()
                            File(dir, "${update.asset.id}.apk")
                        }
                        var lastReported = 0L
                        api.download(update.asset.url, apk, GitHubApi.FILE) { read, _ ->
                            if (read - lastReported >= 256 * 1024) {
                                lastReported = read
                                setUpdates { it.copy(running = step.copy(fraction = read.toFloat() / update.asset.size)) }
                            }
                        }
                        setUpdates { it.copy(running = step.copy(fraction = null)) }
                        // Only now, so that a failed download costs nothing.
                        val kept = if (update.otherKey) updater.uninstall(update.packageName) { _confirm.value = it } else null
                        if (update.otherKey && kept == null) {
                            uninstalled = true
                            setUpdates { u -> u.copy(available = u.available.map { if (it == update) it.copy(otherKey = false) else it }) }
                        }
                        kept ?: updater.install(apk, update.packageName) { _confirm.value = it }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        e.friendly()
                    }
                    setUpdates {
                        if (problem == null) it.copy(available = it.available.filter { a -> a.packageName != update.packageName })
                        else it.copy(problems = it.problems + (update.label to if (uninstalled) "$problem. The old copy is uninstalled; Update all installs the release." else problem))
                    }
                }
            } finally {
                _confirm.value = null
                setUpdates { it.copy(running = null) }
                dir.deleteRecursively()
            }
        }
    }

    fun stopUpdating() {
        updatesJob?.cancel()
    }

    fun confirmShown() {
        _confirm.value = null
    }

    private fun setUpdates(change: (Updates) -> Updates) = _state.update { it.copy(updates = change(it.updates)) }

    fun select(repo: Repo?) {
        artifactsJob?.cancel()
        _state.update { it.copy(selected = repo, artifacts = emptyList(), artifactsError = null) }
        if (repo != null) loadArtifacts()
    }

    fun loadArtifacts() {
        val api = api ?: return
        val repo = _state.value.selected ?: return
        artifactsJob?.cancel()
        artifactsJob = viewModelScope.launch {
            _state.update { it.copy(loadingArtifacts = true, artifactsError = null) }
            try {
                val list = api.artifacts(repo.fullName).artifacts
                // Re-attach files from earlier downloads.
                val cached = withContext(Dispatchers.IO) {
                    list.associate { a -> a.id to Installer.cached(File(cacheRoot, a.id.toString())) }
                        .filterValues { it.isNotEmpty() }
                }
                _state.update { s ->
                    val downloads = s.downloads.toMutableMap()
                    cached.forEach { (id, files) ->
                        if (downloads[id] !is DownloadState.Progress) downloads[id] = DownloadState.Ready(files)
                    }
                    s.copy(artifacts = list, loadingArtifacts = false, downloads = downloads)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadingArtifacts = false, artifactsError = e.friendly()) }
            }
        }
    }

    // --- Download & install ------------------------------------------------------

    fun download(artifact: Artifact) {
        val api = api ?: return
        if (downloadJobs[artifact.id]?.isActive == true) return
        downloadJobs[artifact.id] = viewModelScope.launch {
            setDownload(artifact.id, DownloadState.Progress(0, artifact.sizeInBytes))
            try {
                val dir = File(cacheRoot, artifact.id.toString())
                val files = withContext(Dispatchers.IO) {
                    dir.deleteRecursively()
                    dir.mkdirs()
                    val zip = File(dir, "artifact.zip.part")
                    var lastReported = 0L
                    api.download(artifact.downloadUrl, zip) { read, total ->
                        if (read - lastReported >= 256 * 1024 || read == total) {
                            lastReported = read
                            val size = if (total > 0) total else artifact.sizeInBytes
                            setDownload(artifact.id, DownloadState.Progress(read, size))
                        }
                    }
                    Installer.extract(zip, dir).also { zip.delete() }
                }
                if (files.isEmpty()) {
                    setDownload(artifact.id, DownloadState.Failed("No APK found in this artifact"))
                } else {
                    setDownload(artifact.id, DownloadState.Ready(files))
                    if (files.size == 1) install(files.first())
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(downloads = it.downloads - artifact.id) }
                throw e
            } catch (e: Exception) {
                setDownload(artifact.id, DownloadState.Failed(e.friendly()))
            }
        }
    }

    fun cancelDownload(id: Long) {
        downloadJobs.remove(id)?.cancel()
        _state.update { it.copy(downloads = it.downloads - id) }
    }

    fun install(file: File) {
        val error = Installer.install(app, file, _state.value.installer)
        if (error != null) Toast.makeText(app, error, Toast.LENGTH_LONG).show()
    }

    private fun setDownload(id: Long, value: DownloadState) =
        _state.update { it.copy(downloads = it.downloads + (id to value)) }
}

private fun Throwable.friendly(): String = when (this) {
    is GitHubException -> when (code) {
        401 -> "GitHub rejected the token (401). Check it hasn't expired."
        403 -> "Access denied (403). The token needs Actions: read, or the rate limit was hit."
        404 -> "Not found (404). The token may not cover this repository."
        410 -> "This artifact has expired (410)."
        else -> "GitHub error $code"
    }
    is IOException -> "Network error: ${message ?: javaClass.simpleName}"
    else -> message ?: javaClass.simpleName
}
