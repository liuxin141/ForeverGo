package app.gamenative.ui.screen.wow.auth

import android.os.SystemClock
import java.util.Locale
import org.json.JSONObject

/**
 * What Battle.net's sign-in page does, for BrowserLogin.log while Debug Log is on. It gets whole addresses and cookies, so every
 * line is built here from fixed words, numbers, page paths and cookie names. Never write another part of what it is given.
 */
internal class SignInLog(private val now: () -> Long = SystemClock::elapsedRealtime, private val write: (String) -> Unit) {
    private var cookies: Set<String>? = null
    private var shownAt = 0L
    private var submittedAt = 0L
    private var background = ""

    /** The main page is on its way to [address]; [redirect] when the server sent it there. */
    @Synchronized
    fun went(address: String, redirect: Boolean = false) {
        val ticket = BrowserAuthUrl.ticket(address)?.fill(0) != null
        val path = if (ticket) "the end of the sign-in" else BrowserAuthUrl.logPath(address)
        if (submittedAt > 0) write("the submit led to $path after ${seconds(submittedAt)}")
        submittedAt = 0
        if (redirect) write("the server redirected to $path")
    }

    /** The page at [address] is now on the screen. */
    @Synchronized
    fun shown(address: String, cookieHeader: String?) {
        shownAt = now()
        background = ""
        cookies(BrowserAuthUrl.logPath(address), cookieHeader)
    }

    @Synchronized
    fun cookies(at: String, header: String?) {
        val names = cookieNames(header).toSet()
        val before = cookies.orEmpty()
        if (names == cookies) return
        cookies = names
        write("cookies at $at: new ${list(names - before)}, gone ${list(before - names)}")
    }

    @Synchronized
    fun loaded(address: String, state: SignInPageState) = with(state) {
        write("${BrowserAuthUrl.logPath(address)} shows ${step(address)}, HTTP ${status ?: "unknown"}, $redirects redirects, methods ${list(methods)}, approval flag $approval")
    }

    /** A code page's form is sent. The page is asked for its [SignInPageState] after this. */
    @Synchronized
    fun submitted() {
        submittedAt = now()
        write("code page submitted ${if (shownAt > 0) seconds(shownAt) else "an unknown time"} after it was shown")
    }

    @Synchronized
    fun submittedFrom(state: SignInPageState) {
        if (!state.codePage) return write("the code page was gone before its form could be read")
        val by = when {
            state.ownTimer -> "by the page's own timer"
            state.touched -> "by the player"
            else -> "by the player or the page's script: no timer form, no touch in the last seconds"
        }
        write("submitted $by, code length ${state.lengths.sum()} in ${state.lengths.size} fields")
    }

    /** The page's own calls between page loads, such as a change of method. One it repeats is written once. */
    @Synchronized
    fun called(method: String, address: String) {
        if (!BrowserAuthUrl.isCodeCall(address)) return
        val call = "${if (method == "POST") "POST" else "GET"} ${BrowserAuthUrl.logPath(address)}"
        if (call == background) return
        background = call
        write("the page called $call")
    }

    @Synchronized
    fun failed(address: String, status: Int) {
        if (BrowserAuthUrl.isBlizzardUrl(address)) write("HTTP $status from ${BrowserAuthUrl.logPath(address)}")
    }

    private fun seconds(since: Long) = String.format(Locale.ROOT, "%.1f s", (now() - since) / 1000.0)

    private fun list(names: Collection<String>) = names.joinToString(",").ifEmpty { "none" }

    companion object {
        private val COOKIE_NAME = Regex("[A-Za-z0-9_.-]{1,60}")
        private val COOKIE_ID = Regex("[0-9A-Fa-f]{8,}|[0-9]{4,}")

        /** A cookie without a name is only a value, and Battle.net puts an ID of the device in some names. */
        fun cookieNames(header: String?) = header.orEmpty().split(';').map { it.trim() }.filter { it.isNotEmpty() }.map {
            val name = it.substringBefore('=', "").trim()
            if (COOKIE_NAME.matches(name)) COOKIE_ID.replace(name, "[id]") else "[unnamed]"
        }
    }
}

/** What [SCRIPT] read from the page. Anything but the words, numbers and flags expected here is dropped. */
internal data class SignInPageState(
    val codePage: Boolean,
    val status: Int?,
    val redirects: Int,
    val touched: Boolean,
    val ownTimer: Boolean,
    val approval: String,
    val selected: String?,
    val methods: List<String>,
    val lengths: List<Int>,
) {
    fun step(address: String) = when {
        BrowserAuthUrl.isLoginStep(address, "password") -> "the password step"
        !BrowserAuthUrl.isCodeStep(address) -> "another step"
        ownTimer -> "a code step that submits itself"
        selected == "push_button" -> "the approval wait"
        selected == "sms" -> "the SMS code field"
        selected == "authenticator" -> "the authenticator code field"
        lengths.isNotEmpty() -> "a code field"
        methods.isNotEmpty() -> "the method chooser"
        else -> "an unknown code step"
    }

    companion object {
        private val METHODS = setOf("authenticator", "sms", "push_button", "other")
        private val FLAGS = setOf("true", "false", "missing", "other")

        /**
         * Only reads: the page keeps no trace of it. Text fields are counted on a code page alone, and only by their length.
         * It runs in the page, so the page could answer anything: [parse] checks every field.
         */
        val SCRIPT = """
            (function () {
              var known = ['authenticator', 'sms', 'push_button'];
              var method = function (o) { return known.indexOf(o.value) < 0 ? 'other' : o.value; };
              var options = [].slice.call(document.querySelectorAll('#choose-challenge option'));
              var flag = document.body ? document.body.getAttribute('data-hasPushButtonAuthenticator') : null;
              var code = /^\/login\/([a-z-]+\/)?(authenticator|email-otp)\/?$/.test(location.pathname);
              var fields = code ? [].slice.call(document.querySelectorAll('form input')).filter(function (i) {
                return ['text', 'tel', 'number', 'password'].indexOf(i.type) >= 0;
              }) : [];
              var entry = performance.getEntriesByType('navigation')[0] || {};
              return {
                codePage: code,
                status: entry.responseStatus || 0,
                redirects: entry.redirectCount || 0,
                touched: !!(navigator.userActivation && navigator.userActivation.isActive),
                ownTimer: !!document.querySelector('#auto-submit-form'),
                approval: flag === null ? 'missing' : flag === 'true' || flag === 'false' ? flag : 'other',
                selected: options.filter(function (o) { return o.selected; }).map(method)[0] || '',
                methods: options.map(method),
                lengths: fields.map(function (i) { return i.value.length; })
              };
            })()
        """.trimIndent()

        fun parse(result: String?): SignInPageState? = runCatching {
            val json = JSONObject(result.orEmpty())
            val methods = json.optJSONArray("methods")
            val lengths = json.optJSONArray("lengths")
            SignInPageState(
                codePage = json.optBoolean("codePage"),
                status = json.optInt("status").takeIf { it in 100..599 },
                redirects = json.optInt("redirects").coerceIn(0, 99),
                touched = json.optBoolean("touched"),
                ownTimer = json.optBoolean("ownTimer"),
                approval = json.optString("approval").takeIf { it in FLAGS } ?: "other",
                selected = json.optString("selected").takeIf { it in METHODS },
                methods = (0 until minOf(methods?.length() ?: 0, 10)).map { i -> methods!!.optString(i).takeIf { it in METHODS } ?: "other" },
                lengths = (0 until minOf(lengths?.length() ?: 0, 20)).map { i -> lengths!!.optInt(i).coerceIn(0, 999) },
            )
        }.getOrNull()
    }
}
