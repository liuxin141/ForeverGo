package app.gamenative.wow.ui

import android.content.Context
import android.os.Environment
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.gamenative.PrefManager
import app.gamenative.R
import app.gamenative.ui.component.UiModeLabels
import app.gamenative.wow.touch.TouchSettings
import app.gamenative.wow.touch.UiMode
import app.gamenative.wow.ui.theme.ForeverGoTheme
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowEnvironment

/** The five cards of "Play with" on a phone of 832 x 384 dp, where the cutout and the rail leave the cards 685 dp: "Contr…" and "Deskt…" on Dev 254. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w832dp-h384dp-land-xhdpi", shadows = [AllFilesAccess::class])
class PlayWithCardsTest {
    @get:Rule val rule = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before fun setUp() {
        PrefManager.init(context)
        ShadowEnvironment.setExternalStorageState(context.getExternalFilesDir(null), Environment.MEDIA_MOUNTED)
        TouchSettings.setVirtualPad(context, true)
    }

    @After fun tearDown() {
        TouchSettings.setUiMode(context, UiMode.AUTO)
        TouchSettings.setVirtualPad(context, false)
    }

    private fun noNameIsCut() {
        val launcher = LauncherController(context, TestScope()) {}
        // 21 dp of the page's own on each side.
        rule.setContent { ForeverGoTheme { Box(Modifier.width(727.dp)) { SettingsScreen(launcher, onBack = {}) } } }
        rule.onNodeWithText(context.getString(R.string.fw_controls)).performClick()
        val card = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        assertEquals(5, TouchSettings.uiModes(context).size)
        for (picked in TouchSettings.uiModes(context)) {
            rule.onNode(card and hasText(context.getString(UiModeLabels.getValue(picked)))).performClick()
            for (mode in TouchSettings.uiModes(context)) {
                val name = context.getString(UiModeLabels.getValue(mode))
                val layout = mutableListOf<TextLayoutResult>()
                rule.onNode(card and hasText(name)).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
                val shown = layout.single()
                assertFalse("$name is cut, $picked picked", shown.hasVisualOverflow || (0 until shown.lineCount).any(shown::isLineEllipsized))
            }
        }
    }

    @Test fun english() = noNameIsCut()

    @Test @Config(qualifiers = "+de") fun german() = noNameIsCut()

    @Test @Config(qualifiers = "+ru") fun russian() = noNameIsCut()

    @Test @Config(qualifiers = "+pt-rBR") fun portuguese() = noNameIsCut()

    @Test @Config(qualifiers = "+fr") fun french() = noNameIsCut()
}
