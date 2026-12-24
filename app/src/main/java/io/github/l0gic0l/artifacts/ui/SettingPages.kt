package io.github.l0gic0l.artifacts.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.l0gic0l.artifacts.data.InstallerChoice
import io.github.l0gic0l.artifacts.install.Installer
import io.github.l0gic0l.artifacts.ui.settings.SettingPage
import io.github.l0gic0l.artifacts.ui.settings.settingGroup

/** What opens a downloaded APK, and the files kept from earlier downloads. */
@Composable
internal fun installPage(s: UiState, vm: MainViewModel): SettingPage {
    val context = LocalContext.current
    val hasAppManager = remember { Installer.isAppManagerInstalled(context) }
    val note = when (s.installer) {
        InstallerChoice.APP_MANAGER -> if (hasAppManager) "Hands the APK to App Manager" else "App Manager is not installed, so Android's picker opens instead"
        InstallerChoice.SYSTEM -> "Needs “Install unknown apps” allowed for this app"
        InstallerChoice.ASK -> "Android's app picker opens for each APK"
    }
    return SettingPage(
        "install", "Installing", "What opens an APK, and downloaded files", Icons.Rounded.InstallMobile, 158f,
        groups = listOf(
            settingGroup {
                pick("Install with", note, Icons.Rounded.InstallMobile, listOf("App Manager", "System", "Ask"), s.installer.ordinal) { vm.setInstaller(InstallerChoice.entries[it]) }
                action("Clear downloaded files", "Removes the APKs kept from earlier downloads", Icons.Rounded.DeleteSweep, vm::clearDownloads)
            },
        ),
    )
}

/** Which repositories are listed, and the GitHub account they come from. */
internal fun accountPage(s: UiState, vm: MainViewModel) = SettingPage(
    "account", "GitHub", "Signed in as ${s.user ?: "…"}", Icons.Rounded.AccountCircle, 68f,
    groups = listOf(
        settingGroup {
            toggle("Only with artifacts", "Hides repositories that have nothing to download", Icons.Rounded.FilterAlt, s.hideEmpty, set = vm::setHideEmpty)
            action("Sign out", "Removes the stored token", Icons.AutoMirrored.Rounded.Logout, vm::signOut)
        },
    ),
)
