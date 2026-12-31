package app.gamenative.ui.screen.wow.auth

import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import app.gamenative.wow.ui.theme.ForeverGoTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** Walks the real sign-in dialog through Battle.net's steps and checks the one line above the page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w892dp-h412dp-land-420dpi")
class SignInNoteTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var web: WebView

    @Before
    fun open() {
        compose.setContent { ForeverGoTheme { BattleNetWebDialog("$SITE/login", onTicket = {}, onCancel = {}, onError = {}) } }
        compose.waitForIdle()
        web = findWebView(ShadowDialog.getLatestDialog().window!!.decorView)!!
    }

    @Test
    fun theHintShowsOnTheEmailAndPasswordStepsOnly() {
        expect(HINT)
        show("/login/en-us")
        expect(HINT)
        show("/login/en-us/password")
        expect(HINT)
        show("/login/en-us/authenticator")
        expect(null)
        show("/login/en-us/email-otp")
        expect(null)
    }

    @Test
    fun beingSentBackReplacesTheHintUntilTheCodeStepShowsAgain() {
        show("/login/en-us/authenticator")
        sendCode()
        show("/login/en-us/password")
        expect(SENT_BACK)
        show("/login/en-us")
        expect(SENT_BACK)
        show("/login/en-us/authenticator")
        expect(null)
    }

    @Test
    fun theAutomaticReloadKeepsTheSentBackText() {
        show("/login/en-us/authenticator")
        sendCode()
        repeat(4) { show("/login/en-us/password") }
        show("/login")
        show("/login/en-us")
        show("/login/en-us/password")
        expect(SENT_BACK)
    }

    private fun show(path: String) {
        compose.runOnUiThread { web.webViewClient.onPageStarted(web, SITE + path, null) }
        compose.waitForIdle()
    }

    private fun sendCode() {
        web.webViewClient.shouldInterceptRequest(web, object : WebResourceRequest {
            override fun getUrl() = Uri.parse("$SITE/login/authenticator")
            override fun isForMainFrame() = true
            override fun isRedirect() = false
            override fun hasGesture() = false
            override fun getMethod() = "POST"
            override fun getRequestHeaders() = emptyMap<String, String>()
        })
    }

    private fun expect(text: String?) = listOf(HINT, SENT_BACK).forEach { compose.onAllNodesWithText(it).assertCountEquals(if (it == text) 1 else 0) }

    private fun findWebView(view: View): WebView? = when (view) {
        is WebView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findWebView(view.getChildAt(it)) }
        else -> null
    }

    private companion object {
        const val SITE = "https://eu.account.battle.net"
        const val HINT = "Using a code from the Battle.net app? Open that app first and wait until it is signed in."
        const val SENT_BACK = "Battle.net sent you back. Enter your password again and use a new code, or choose SMS."
    }
}
