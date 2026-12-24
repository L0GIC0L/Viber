package io.github.l0gic0l.artifacts.install

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import io.github.l0gic0l.artifacts.data.ApkId
import io.github.l0gic0l.artifacts.data.ReleaseAsset
import io.github.l0gic0l.artifacts.data.sha256
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/** An installed app whose latest release is newer. */
data class AppUpdate(
    val packageName: String,
    val label: String,
    val from: String,
    val to: String,
    val asset: ReleaseAsset,
    /** The installed copy is signed with another key, so it has to go before the release can be installed. */
    val otherKey: Boolean = false,
)

private val ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

/** The APKs among [assets] that run on a phone with these [abis], best first: one for its processor, then those for all. */
fun apksFor(assets: List<ReleaseAsset>, abis: List<String>): List<ReleaseAsset> =
    assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        .map { asset -> asset to ABIS.firstOrNull { asset.name.contains(it, ignoreCase = true) } }
        .filter { (_, abi) -> abi == null || abi in abis }
        .sortedBy { (_, abi) -> if (abi == null) abis.size else abis.indexOf(abi) }
        .map { it.first }

/** Updates installed apps one after another. An intent to an installer app, as in [Installer], would not tell when one is done. */
class Updater(private val context: Context) {
    private val packages = context.packageManager

    /** The update that [asset] is for an installed app, or null if the app is not installed or as new. */
    fun updateFor(id: ApkId, tag: String, asset: ReleaseAsset): AppUpdate? {
        val installed = try {
            packages.getPackageInfo(id.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        if (id.versionCode <= installed.longVersionCode) return null
        val label = installed.applicationInfo?.loadLabel(packages)?.toString() ?: id.packageName
        return AppUpdate(id.packageName, label, installed.versionName ?: "?", tag.removePrefix("v").removePrefix("V"), asset, otherKey(installed, id))
    }

    private fun otherKey(installed: PackageInfo, release: ApkId): Boolean {
        val signers = installed.signingInfo?.apkContentsSigners ?: return false
        return release.certificate != null && signers.none { sha256(it.toByteArray()) == release.certificate }
    }

    /** Uninstalls [packageName], which deletes its data. Android asks first, by [confirm]. Returns what went wrong, or null. */
    suspend fun uninstall(packageName: String, confirm: (Intent) -> Unit): String? =
        outcome("UNINSTALLED.$packageName", confirm) { packages.packageInstaller.uninstall(packageName, it) }

    /**
     * Installs [apk] over [packageName]. Android wants a yes the first time for each app: [confirm] gets the screen that
     * asks for it. Returns what went wrong, or null.
     */
    suspend fun install(apk: File, packageName: String, confirm: (Intent) -> Unit): String? {
        val installer = packages.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(packageName)
            setSize(apk.length())
            // Without a question where Android allows that: for apps that this one installed or updated before.
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = withContext(Dispatchers.IO) { installer.createSession(params) }
        try {
            withContext(Dispatchers.IO) {
                installer.openSession(id).use { session ->
                    session.openWrite("base.apk", 0, apk.length()).use { out ->
                        apk.inputStream().use { it.copyTo(out) }
                        session.fsync(out)
                    }
                }
            }
            return outcome("INSTALLED.$id", confirm) { result -> installer.openSession(id).use { it.commit(result) } }
        } finally {
            // Does nothing to a session that is done.
            runCatching { installer.abandonSession(id) }
        }
    }

    /** Starts something that Android reports on under [name], and waits for how it ends. */
    private suspend fun outcome(name: String, confirm: (Intent) -> Unit, start: (IntentSender) -> Unit): String? =
        suspendCancellableCoroutine { waiting ->
            val action = "${context.packageName}.$name"
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    if (!intent.hasExtra(PackageInstaller.EXTRA_STATUS)) return
                    val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                    if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                        IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)?.let(confirm)
                        return
                    }
                    context.unregisterReceiver(this)
                    if (waiting.isActive) waiting.resume(problem(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)))
                }
            }
            ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
            waiting.invokeOnCancellation { runCatching { context.unregisterReceiver(receiver) } }
            // Mutable, because Android adds the outcome to it.
            val result = PendingIntent.getBroadcast(
                context, 0, Intent(action).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            start(result.intentSender)
        }

    companion object {
        internal fun problem(status: Int, message: String?): String? = when {
            status == PackageInstaller.STATUS_SUCCESS -> null
            status == PackageInstaller.STATUS_FAILURE_ABORTED -> "Not confirmed"
            status == PackageInstaller.STATUS_FAILURE_STORAGE -> "Not enough free space"
            status == PackageInstaller.STATUS_FAILURE_CONFLICT || message.orEmpty().contains("UPDATE_INCOMPATIBLE") ->
                "The installed copy has another signature, as test builds do. Uninstall it, which deletes its data, then install the release."
            else -> message ?: "Android refused it"
        }
    }
}
