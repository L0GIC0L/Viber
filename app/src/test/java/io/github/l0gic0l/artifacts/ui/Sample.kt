package io.github.l0gic0l.artifacts.ui

import io.github.l0gic0l.artifacts.data.Artifact
import io.github.l0gic0l.artifacts.data.Owner
import io.github.l0gic0l.artifacts.data.ReleaseAsset
import io.github.l0gic0l.artifacts.data.Repo
import io.github.l0gic0l.artifacts.data.WorkflowRun
import io.github.l0gic0l.artifacts.install.AppUpdate
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit

private fun ago(hours: Long) = Instant.now().minus(hours, ChronoUnit.HOURS).toString()

private fun repo(id: Long, name: String, hours: Long, private: Boolean = false) = Repo(id, name, "octocat/$name", Owner("octocat"), private, pushedAt = ago(hours))

private fun artifact(id: Long, name: String, megabytes: Long, hours: Long, sha: String, expired: Boolean = false) =
    Artifact(id, name, megabytes * 1_000_000, "https://example.invalid/$id", expired, ago(hours), WorkflowRun(id, "main", sha))

/** Made-up repositories and artifacts, as after signing in and opening none of them. */
val sampleState = UiState(
    loadingSettings = false, token = "sample", user = "octocat",
    repos = listOf(repo(1, "weather-app", 2), repo(2, "notes", 26, private = true), repo(3, "chess", 50), repo(4, "radar", 200)),
    counts = mapOf(1L to 4, 2L to 12, 3L to 1, 4L to 7),
)

/** [sampleState] with the first repository open: one artifact each to download, on its way, ready, failed and expired. */
val sampleOpen = sampleState.copy(
    selected = sampleState.repos.first(),
    artifacts = listOf(
        artifact(11, "weather-apk", 12, 2, "a1b2c3d4e5"), artifact(12, "weather-debug", 24, 3, "b2c3d4e5f6"),
        artifact(13, "weather-beta", 12, 27, "c3d4e5f6a7"), artifact(14, "lint-report", 1, 28, "d4e5f6a7b8"), artifact(15, "weather-old", 11, 2400, "e5f6a7b8c9", expired = true),
    ),
    downloads = mapOf(
        12L to DownloadState.Progress(9_000_000, 24_000_000), 13L to DownloadState.Ready(listOf(File("weather-beta.apk"))),
        14L to DownloadState.Failed("No APK found in this artifact"),
    ),
)

private fun update(name: String, from: String, to: String, otherKey: Boolean = false) =
    AppUpdate("com.example.$name", name, from, to, ReleaseAsset(1, "$name.apk", 12_000_000, "https://example.invalid/$name"), otherKey)

/** Two installed apps have a newer release. */
val sampleUpdates = sampleState.copy(updates = Updates(available = listOf(update("Notes", "1.0", "1.1"), update("Weather", "2.3", "2.4"))))

/** One of them is signed with another key. */
val sampleBlocked = sampleState.copy(updates = Updates(available = listOf(update("Notes", "1.0", "1.1"), update("Weather", "2.3", "2.4", otherKey = true))))

/** Shows [state] without asking GitHub. */
@Suppress("UNCHECKED_CAST")
fun MainViewModel.show(state: UiState) {
    val field = MainViewModel::class.java.getDeclaredField("_state").apply { isAccessible = true }
    (field.get(this) as MutableStateFlow<UiState>).value = state
}
