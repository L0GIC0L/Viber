package io.github.l0gic0l.artifacts.ui

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import io.github.l0gic0l.artifacts.data.AccentColor
import io.github.l0gic0l.artifacts.data.Corners
import io.github.l0gic0l.artifacts.data.InstallerChoice
import io.github.l0gic0l.artifacts.data.PaletteStyle
import io.github.l0gic0l.artifacts.data.ThemeMode
import io.github.l0gic0l.artifacts.data.UiPrefs
import io.github.l0gic0l.artifacts.ui.adaptive.Fold
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The whole app on made-up repositories. With -Proborazzi.test.record=true it leaves pictures in src/test/screenshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class AppTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var model: MainViewModel

    private fun newModel() = MainViewModel(compose.activity.application)

    private fun open(prefs: UiPrefs = UiPrefs(theme = ThemeMode.LIGHT, dynamicColor = false), fold: Fold = Fold(), state: UiState? = sampleState) {
        model = newModel()
        model.changeLook { prefs }
        compose.setContent { App(model, fold) }
        // The stored settings come first, or they would replace the made-up state.
        compose.waitUntil(20_000) { shadowOf(Looper.getMainLooper()).idle(); !model.state.value.loadingSettings }
        if (state != null) model.show(state)
        compose.waitForIdle()
    }

    private fun go(text: String) {
        compose.onAllNodesWithText(text).onFirst().performClick()
        compose.waitForIdle()
    }

    private fun settings() {
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitForIdle()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun picture(name: String) = captureScreenRoboImage("src/test/screenshots/$name.png")

    private fun tour(name: String, prefs: UiPrefs) {
        open(prefs)
        picture("$name-list")
        model.show(sampleOpen)
        compose.waitForIdle()
        picture("$name-detail")
        model.show(sampleState)
        compose.waitForIdle()
        settings()
        picture("$name-settings")
        go("Look")
        picture("$name-look")
    }

    @Test fun light() = tour("light", UiPrefs(theme = ThemeMode.LIGHT, dynamicColor = false))

    @Test fun dark() = tour("dark", UiPrefs(theme = ThemeMode.DARK, dynamicColor = false))

    @Test fun another() = tour("another", UiPrefs(theme = ThemeMode.DARK, dynamicColor = false, pureBlack = true, accent = AccentColor.TEAL, palette = PaletteStyle.PLAYFUL, corners = Corners.SHARP))

    @Test
    fun withoutATokenItAsksForOne() {
        open(state = null)
        compose.onNodeWithText("Connect GitHub").assertIsDisplayed()
        picture("light-token")
    }

    @Test
    fun aRepositoryOpensAndBackReturnsToTheList() {
        open()
        go("notes")
        assertEquals("notes", model.state.value.selected?.name)
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        back()
        assertNull(model.state.value.selected)
        compose.onNodeWithText("Repositories").assertIsDisplayed()
        compose.onNodeWithText("weather-app").assertIsDisplayed()
    }

    @Test
    fun updatesAreOfferedFollowedAndExplained() {
        open()
        compose.onNodeWithText("Your apps are up to date").assertIsDisplayed()
        compose.onNodeWithText("Update all").assertDoesNotExist()
        model.show(sampleUpdates)
        compose.waitForIdle()
        compose.onNodeWithText("2 updates").assertIsDisplayed()
        compose.onNodeWithText("Notes 1.1, Weather 2.4").assertIsDisplayed()
        compose.onNodeWithText("Update all").assertIsDisplayed()
        picture("light-updates")
        val updates = sampleUpdates.updates
        model.show(sampleState.copy(updates = updates.copy(running = Updates.Running("Weather", 2, 2, 0.4f))))
        compose.waitForIdle()
        compose.onNodeWithText("2 of 2 · downloading").assertIsDisplayed()
        compose.onNodeWithText("Update all").assertDoesNotExist()
        picture("light-updating")
        model.show(sampleState.copy(updates = updates.copy(available = updates.available.take(1), problems = mapOf("Notes" to "Not confirmed"))))
        compose.waitForIdle()
        compose.onNodeWithText("Notes: Not confirmed").assertIsDisplayed()
        compose.onNodeWithText("Update all").assertIsDisplayed()
    }

    @Test
    fun aTestBuildIsReplacedOnlyAfterAWarning() {
        open()
        model.show(sampleBlocked)
        compose.waitForIdle()
        assertEquals(listOf("Notes"), model.state.value.updates.ready.map { it.label })
        compose.onNodeWithText("Update all").assertIsDisplayed()
        compose.onNodeWithText("1 update").assertIsDisplayed()
        picture("light-blocked")
        go("Uninstall and install release")
        compose.onNodeWithText("Delete Weather's data?").assertIsDisplayed()
        picture("light-replace")
        go("Cancel")
        model.show(sampleState.copy(updates = Updates(available = sampleBlocked.updates.blocked)))
        compose.waitForIdle()
        compose.onNodeWithText("1 app to replace").assertIsDisplayed()
        compose.onNodeWithText("Update all").assertDoesNotExist()
        compose.onNodeWithText("Delete Weather's data?").assertDoesNotExist()
        assertNull(model.state.value.updates.running)
    }

    @Test
    fun settingsChangeTheLookAndAreKept() {
        open()
        settings()
        go("Look")
        compose.onNodeWithText("Dark").performScrollTo().performClick()
        compose.onNodeWithText("Sharp").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(ThemeMode.DARK, model.look.value.theme)
        assertEquals(Corners.SHARP, model.look.value.corners)
        // As after the app was closed.
        assertEquals(model.look.value, newModel().look.value)
    }

    @Test
    fun accentsWaitForDynamicColorToGoOff() {
        open(UiPrefs(theme = ThemeMode.LIGHT))
        settings()
        go("Look")
        compose.onNodeWithContentDescription("Teal").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Dynamic color").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Teal").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(AccentColor.TEAL, model.look.value.accent)
    }

    @Test
    fun theSearchFindsTheInstaller() {
        open()
        settings()
        go("Search settings")
        compose.onNode(hasSetTextAction()).performTextInput("install with")
        go("System")
        assertEquals(InstallerChoice.SYSTEM, model.state.value.installer)
        picture("light-search")
    }

    @Test
    fun signingOutAsksForATokenAgain() {
        open()
        settings()
        go("Installing")
        picture("light-install")
        back()
        go("GitHub")
        go("Only with artifacts")
        assertFalse(model.state.value.hideEmpty)
        go("Sign out")
        compose.onNodeWithText("Connect GitHub").assertIsDisplayed()
    }

    @Test
    fun resetKeepsTheAccount() {
        open()
        settings()
        go("About and reset")
        go("Reset settings")
        compose.onNodeWithText("Reset").performClick()
        compose.waitForIdle()
        assertEquals(UiPrefs(), model.look.value)
        assertEquals("octocat", model.state.value.user)
    }

    @Test
    fun backGoesThroughSettingsToTheList() {
        open()
        settings()
        go("Motion")
        picture("light-motion")
        back()
        compose.onNodeWithText("Search settings").assertIsDisplayed()
        back()
        compose.onNodeWithText("Repositories").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w841dp-h701dp-xhdpi")
    fun theListAndTheRepositoryLieOnEitherSideOfTheHinge() {
        // 841 dp at two pixels each, with a hinge of 20 pixels.
        val hinge = Rect(831f, 0f, 851f, 1402f)
        open(fold = Fold(book = true, hinge = hinge), state = sampleOpen)
        val left = compose.onNodeWithText("notes").fetchSemanticsNode().boundsInWindow
        val right = compose.onNodeWithText("weather-apk").fetchSemanticsNode().boundsInWindow
        assertTrue("$left", left.right <= hinge.left)
        assertTrue("$right", right.left >= hinge.right)
        picture("open-list")
    }

    @Test
    @Config(qualifiers = "w701dp-h841dp-xhdpi")
    fun settingsKeepClearOfAHingeAcross() {
        val hinge = Rect(0f, 831f, 1402f, 851f)
        open(fold = Fold(tabletop = true, hinge = hinge))
        settings()
        go("Look")
        val rows = compose.onAllNodes(hasScrollAction()).fetchSemanticsNodes().maxOf { it.boundsInWindow.top }
        assertTrue("$rows", rows >= hinge.bottom)
        picture("tabletop-look")
    }
}
