package io.github.l0gic0l.artifacts.install

import android.app.Application
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.os.Looper
import io.github.l0gic0l.artifacts.data.ApkId
import io.github.l0gic0l.artifacts.data.ReleaseAsset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class UpdaterTest {
    private val app = RuntimeEnvironment.getApplication()
    private val updater = Updater(app)
    private val asset = ReleaseAsset(1, "notes-1.1.apk", 10, "https://example.invalid")

    private fun installed(code: Long) = shadowOf(app.packageManager).installPackage(
        PackageInfo().apply {
            packageName = "com.example.notes"
            versionName = "1.0"
            longVersionCode = code
            applicationInfo = ApplicationInfo().apply { packageName = "com.example.notes"; name = "Notes"; nonLocalizedLabel = "Notes" }
        },
    )

    @Test
    fun onlyANewerReleaseOfAnInstalledAppIsAnUpdate() {
        val released = ApkId("com.example.notes", 5)
        assertNull(updater.updateFor(released, "v1.1", asset))
        installed(5)
        assertNull(updater.updateFor(released, "v1.1", asset))
        installed(6)
        assertNull(updater.updateFor(released, "v1.1", asset))
        installed(4)
        assertEquals(AppUpdate("com.example.notes", "Notes", "1.0", "1.1", asset), updater.updateFor(released, "v1.1", asset))
    }

    /** Runs an install, and answers as Android does with [statuses], one after another. */
    private fun install(vararg statuses: Pair<Int, String?>): Pair<String?, Int> {
        val apk = File(app.cacheDir, "a.apk").apply { writeText("apk") }
        var asked = 0
        val outcome = CoroutineScope(Dispatchers.Main).async { updater.install(apk, "com.example.notes") { asked++ } }
        fun receivers() = shadowOf(app).registeredReceivers.mapNotNull { r -> r.intentFilter.actionsIterator()?.asSequence()?.firstOrNull { "INSTALLED" in it } }
        val until = System.currentTimeMillis() + 10_000
        while (receivers().isEmpty() && System.currentTimeMillis() < until) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
        @Suppress("OPT_IN_USAGE")
        if (outcome.isCompleted) outcome.getCompleted()
        val action = receivers().single()
        statuses.forEach { (status, message) ->
            assertFalse(outcome.isCompleted)
            app.sendBroadcast(
                Intent(action).setPackage(app.packageName)
                    .putExtra(PackageInstaller.EXTRA_STATUS, status).putExtra(PackageInstaller.EXTRA_STATUS_MESSAGE, message)
                    .putExtra(Intent.EXTRA_INTENT, Intent("confirm")),
            )
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertTrue(outcome.isCompleted)
        assertTrue(receivers().isEmpty())
        @Suppress("OPT_IN_USAGE")
        return outcome.getCompleted() to asked
    }

    @Test
    fun asksAndThenWaitsForTheInstall() =
        assertEquals(null to 1, install(PackageInstaller.STATUS_PENDING_USER_ACTION to null, PackageInstaller.STATUS_SUCCESS to null))

    @Test
    fun saysThatAnotherSignatureIsInTheWay() {
        val (problem, _) = install(PackageInstaller.STATUS_FAILURE_CONFLICT to "INSTALL_FAILED_UPDATE_INCOMPATIBLE")
        assertTrue("$problem", "another signature" in problem.orEmpty())
    }

    @Test
    fun aRefusalIsNotAnError() = assertEquals("Not confirmed" to 1, install(PackageInstaller.STATUS_PENDING_USER_ACTION to null, PackageInstaller.STATUS_FAILURE_ABORTED to null))
}
