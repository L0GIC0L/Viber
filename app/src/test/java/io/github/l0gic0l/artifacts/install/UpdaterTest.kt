package io.github.l0gic0l.artifacts.install

import android.app.Application
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.Signature
import android.content.pm.SigningInfo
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
import org.robolectric.shadow.api.Shadow
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class UpdaterTest {
    private val app = RuntimeEnvironment.getApplication()
    private val updater = Updater(app)
    private val asset = ReleaseAsset(1, "notes-1.1.apk", 10, "https://example.invalid")

    private fun installed(code: Long, signature: Signature = Signature("aabb")) = shadowOf(app.packageManager).installPackage(
        PackageInfo().apply {
            packageName = "com.example.notes"
            versionName = "1.0"
            longVersionCode = code
            signingInfo = Shadow.newInstanceOf(SigningInfo::class.java).also { shadowOf(it).setSignatures(arrayOf(signature)) }
            @Suppress("DEPRECATION")
            signatures = arrayOf(signature)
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

    @Test
    fun takesTheApkForThisProcessor() {
        fun names(vararg abis: String) = apksFor(
            listOf("a-x86_64.apk", "a-universal.apk", "a-arm64-v8a.apk", "a-x86.apk", "notes.md").map { asset.copy(name = it) }, abis.toList(),
        ).map { it.name }
        assertEquals(listOf("a-arm64-v8a.apk", "a-universal.apk"), names("arm64-v8a", "armeabi-v7a"))
        assertEquals(listOf("a-x86_64.apk", "a-x86.apk", "a-universal.apk"), names("x86_64", "x86"))
        assertEquals(listOf("a-universal.apk"), names("armeabi-v7a"))
    }

    @Test
    fun aCopyWithAnotherKeyIsNoticed() {
        fun sha256(s: Signature) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
        val mine = Signature("aabb")
        installed(4, mine)
        assertEquals(false, updater.updateFor(ApkId("com.example.notes", 5, sha256(mine)), "v1.1", asset)?.otherKey)
        assertEquals(true, updater.updateFor(ApkId("com.example.notes", 5, sha256(Signature("ccdd"))), "v1.1", asset)?.otherKey)
        assertEquals(false, updater.updateFor(ApkId("com.example.notes", 5), "v1.1", asset)?.otherKey)
    }

    /** Runs an install, and answers as Android does with [statuses], one after another. */
    private fun install(vararg statuses: Pair<Int, String?>) = run(statuses) { confirm ->
        updater.install(File(app.cacheDir, "a.apk").apply { writeText("apk") }, "com.example.notes", confirm)
    }

    @Test
    fun asksAndThenWaitsForTheUninstall() {
        val statuses = arrayOf<Pair<Int, String?>>(PackageInstaller.STATUS_PENDING_USER_ACTION to null, PackageInstaller.STATUS_SUCCESS to null)
        assertEquals(null to 1, run(statuses) { updater.uninstall("com.example.notes", it) })
    }

    private fun run(statuses: Array<out Pair<Int, String?>>, start: suspend ((Intent) -> Unit) -> String?): Pair<String?, Int> {
        var asked = 0
        val outcome = CoroutineScope(Dispatchers.Main).async { start { asked++ } }
        fun receivers() = shadowOf(app).registeredReceivers.mapNotNull { r -> r.intentFilter.actionsIterator()?.asSequence()?.firstOrNull { ".artifacts." in it && "INSTALLED." in it } }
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
