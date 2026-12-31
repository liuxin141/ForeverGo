package app.gamenative.ui.screen.wow.auth

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class SignInLogTest {
    private val lines = mutableListOf<String>()
    private var time = 1_000L
    private val log = SignInLog({ time }) { lines += it }

    @Test
    fun noSecretFromAnAddressACookieOrAFormReachesTheLog() {
        val secrets = listOf("jdoe77", "example.org", "Hunter2pass", "482913", "ST-ticket-77", "cookie-value-9", "QueryName5", "frag-3", "0f8b1c2d3e4f")
        val addresses = listOf(
            "https://eu.account.battle.net/login/en-us/authenticator?app=ST-ticket-77&QueryName5&code=482913#frag-3",
            "https://eu.account.battle.net/login/authenticator/choose/482913?x=cookie-value-9",
            "https://eu.account.battle.net/login/0f8b1c2d3e4f/Hunter2pass/password?email=jdoe77@example.org",
            "https://accounts.google.com/jdoe77/482913?state=ST-ticket-77",
            "https://jdoe77:Hunter2pass@eu.account.battle.net/login/authenticator",
            "http://localhost:0/?ST=ST-ticket-77",
            "not an address 482913 Hunter2pass",
        )
        val cookies = "web.id=cookie-value-9; Hunter2pass; auth.permit.0f8b1c2d3e4f=x; bad name jdoe77@example.org=482913; 482913=1"
        val form = """{"codePage":true,"status":"Hunter2pass","redirects":"ST-ticket-77","approval":"jdoe77@example.org","selected":"482913",
            "methods":["sms","Hunter2pass","jdoe77@example.org"],"lengths":[6,"Hunter2pass",482913],"email":"jdoe77@example.org","code":"482913"}"""
        val state = SignInPageState.parse(form)!!
        for (address in addresses) {
            log.went(address, redirect = true)
            log.shown(address, cookies)
            log.loaded(address, state)
            log.called("482913", address)
            log.submitted()
            log.submittedFrom(state)
            log.failed(address, 500)
            log.shown(address, null)
            log.went(address)
            lines += BrowserAuthUrl.logPath(address)
            lines += BrowserAuthUrl.describe(address)
        }

        assertTrue(lines.size > 50)
        val output = lines.joinToString("\n")
        secrets.forEach { assertFalse("$it is in the log:\n$output", output.contains(it, ignoreCase = true)) }
    }

    @Test
    fun aRefusedCodeReadsAsOneStory() {
        val page = "https://eu.account.battle.net/login/en-us/authenticator?app=wow"
        log.shown(page, "JSESSIONID=a; web.id=b")
        log.loaded(page, SignInPageState.parse(state("""selected":"authenticator""", "[]"))!!)
        time += 12_300
        log.submitted()
        log.submittedFrom(SignInPageState.parse(state("""selected":"authenticator""", "[6]"))!!)
        time += 400
        log.went("https://eu.account.battle.net/login/en-us/password?app=wow", redirect = true)
        log.shown("https://eu.account.battle.net/login/en-us/password?app=wow", "JSESSIONID=c")

        assertEquals(
            listOf(
                "cookies at eu.account.battle.net/login/en-us/authenticator: new JSESSIONID,web.id, gone none",
                "eu.account.battle.net/login/en-us/authenticator shows the authenticator code field, HTTP 200, 0 redirects, methods authenticator,sms, approval flag false",
                "code page submitted 12.3 s after it was shown",
                "submitted by the player, code length 6 in 1 fields",
                "the submit led to eu.account.battle.net/login/en-us/password after 0.4 s",
                "the server redirected to eu.account.battle.net/login/en-us/password",
                "cookies at eu.account.battle.net/login/en-us/password: new none, gone web.id",
            ),
            lines,
        )
    }

    @Test
    fun thePagesOwnTimerIsNotThePlayer() {
        log.submittedFrom(SignInPageState.parse("""{"codePage":true,"ownTimer":true,"touched":true}""")!!)
        assertEquals("submitted by the page's own timer, code length 0 in 0 fields", lines.single())
    }

    @Test
    fun aRepeatedStatusCallIsWrittenOnce() {
        repeat(3) { log.called("GET", "https://eu.account.battle.net/login/authenticator/status?check-1$it") }
        log.called("GET", "https://eu.account.battle.net/login/en-us/authenticator/choose/sms")
        log.called("GET", "https://eu.account.battle.net/login/static/js/login/authenticator.4UYwe.js")
        assertEquals(
            listOf("the page called GET eu.account.battle.net/login/authenticator/status", "the page called GET eu.account.battle.net/login/en-us/authenticator/choose/sms"),
            lines,
        )
    }

    @Test
    fun aPageWithoutAnAnswerIsSkipped() {
        assertNull(SignInPageState.parse(null))
        assertNull(SignInPageState.parse("null"))
    }

    private fun state(selected: String, lengths: String) =
        """{"codePage":true,"status":200,"redirects":0,"touched":true,"ownTimer":false,"approval":"false","$selected","methods":["authenticator","sms"],"lengths":$lengths}"""
}
