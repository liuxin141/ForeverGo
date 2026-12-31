package app.gamenative.wow.ui

import android.content.Context
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.gamenative.PrefManager
import app.gamenative.wow.FishingMode
import app.gamenative.wow.touch.TouchSettings
import app.gamenative.wow.touch.UiMode
import app.gamenative.wow.ui.theme.ForeverGoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

private const val BOX = "I understand the risk and take responsibility"

/** The fishing mode's switch: on only with the box ticked, off at once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w891dp-h411dp-land-xhdpi")
class FishingOptInTest {
    @get:Rule
    val rule = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val row get() = rule.onNode(hasContentDescription("Fishing mode") and hasClickAction())
    private val warning get() = rule.onNodeWithText("This may break Blizzard's terms. We are not sure. You use it at your own risk.")
    private fun button(label: String) = rule.onNode(hasText(label) and hasClickAction())

    @Before
    fun setUp() {
        PrefManager.init(context)
        FishingMode.setWanted(context, false)
    }

    private fun show() = rule.setContent { ForeverGoTheme { Column(Modifier.verticalScroll(rememberScrollState())) { ControlsPane {} } } }

    @Test
    fun staysOffUnlessTheBoxIsTicked() {
        show()
        row.performScrollTo().performClick()
        warning.assertExists()
        button("Cancel").performClick()
        warning.assertDoesNotExist()
        assertFalse(FishingMode.wanted(context))

        row.performClick()
        button("Turn on").assertIsNotEnabled().performClick()
        assertFalse("not without the tick", FishingMode.wanted(context))
        button(BOX).performClick()
        button("Cancel").performClick()
        row.assertIsOff()
        assertFalse(FishingMode.wanted(context))

        // Back leaves it off too, and each time the box starts unticked.
        row.performClick()
        button(BOX).assertIsOff().performClick()
        rule.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        warning.assertDoesNotExist()
        assertFalse(FishingMode.wanted(context))

        row.performClick()
        warning.assertExists()
        button(BOX).assertIsOff().performClick()
        button("Turn on").performClick()
        row.assertIsOn()
        assertTrue(FishingMode.wanted(context))
    }

    @Test
    fun theStartSwitchIsOnThePageAndNeedsTheMode() {
        val start = rule.onNode(hasText("Start game in fishing mode") and hasClickAction())
        var page by mutableStateOf(true)
        rule.setContent { ForeverGoTheme { if (page) FishingPage {} } }
        start.assertIsNotEnabled().performClick()
        assertFalse(FishingMode.startsGame(context))

        rule.runOnIdle { page = false; FishingMode.setWanted(context, true) }
        rule.runOnIdle { page = true }
        start.assertIsOff().performClick().assertIsOn()
        assertTrue(FishingMode.startsGame(context))
        FishingMode.setWanted(context, false)
        assertFalse(FishingMode.startsGame(context))
    }

    @Test
    fun oneSwitchForEachModeAndTheirRowsOpenTheirPages() {
        val opened = mutableListOf<SettingsPage>()
        rule.setContent { ForeverGoTheme { Column(Modifier.verticalScroll(rememberScrollState())) { ControlsPane { opened += it } } } }
        rule.onAllNodes(hasText("Fishing mode") or hasContentDescription("Fishing mode")).assertCountEquals(2)
        rule.onNode(hasText("Fishing mode") and hasClickAction()).performScrollTo().performClick()
        rule.onNode(hasText("Virtual pad") and hasClickAction()).performScrollTo().performClick()
        assertEquals(listOf(SettingsPage.FISHING, SettingsPage.VIRTUAL_PAD), opened)
        warning.assertDoesNotExist()
        assertFalse(FishingMode.wanted(context))
    }

    @Test
    fun theVirtualPadIsAChoiceOnlyWhileItsSwitchIsOn() {
        fun card(name: String) = rule.onAllNodes(hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        val switch = rule.onNode(hasContentDescription("Virtual pad") and hasClickAction())
        show()
        listOf("Auto", "Touch", "Controller", "Desktop").forEach { card(it).assertCountEquals(1) }
        card("Virtual pad").assertCountEquals(0)

        switch.performScrollTo().assertIsOff().performClick().assertIsOn()
        warning.assertDoesNotExist()
        card("Virtual pad").assertCountEquals(1)[0].performScrollTo().performClick().assertIsSelected()
        assertEquals(UiMode.VIRTUAL_PAD, TouchSettings.uiMode(context))

        switch.performScrollTo().performClick().assertIsOff()
        card("Virtual pad").assertCountEquals(0)
        card("Auto")[0].assertIsSelected()
        TouchSettings.setVirtualPad(context, true)
        assertEquals("not remembered", UiMode.AUTO, TouchSettings.uiMode(context))
        TouchSettings.setVirtualPad(context, false)
    }

    @Test
    fun offAsksNothingAndAnOldChoiceStays() {
        FishingMode.setWanted(context, true)
        show()
        row.performScrollTo().assertIsOn().performClick()
        warning.assertDoesNotExist()
        row.assertIsOff()
        assertFalse(FishingMode.wanted(context))
    }
}
