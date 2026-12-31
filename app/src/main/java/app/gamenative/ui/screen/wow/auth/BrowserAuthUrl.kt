package app.gamenative.ui.screen.wow.auth

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/** URL boundary for Battle.net's browser challenge. Never include a rejected URL in an error. */
internal object BrowserAuthUrl {
    private const val MAX_URL_LENGTH = 16_384
    private const val MAX_TICKET_LENGTH = 2_048
    private val PAGE_NAME = Regex("[a-z][a-z_-]{0,19}")
    private val LOCALE = Regex("[a-z]{2}(-[a-z]{2})?", RegexOption.IGNORE_CASE)
    private val navigationDomains = listOf("battle.net", "blizzard.com", "battlenet.com.cn", "blizzard.cn")

    // NetEase runs China's Battle.net sign-in. account.battlenet.com.cn/login/ posts to /login/signin/ntes and the
    // main frame is redirected to NetEase's account OAuth page (oauth.g.mkey.163.com). Allowed for China only.
    private val chinaAuthDomains = listOf("163.com", "netease.com")

    // Exact HTTPS auth hosts for Battle.net's third-party sign-in providers (Google, Apple, Discord, Facebook,
    // Microsoft/Xbox, Nintendo, PlayStation, Steam). Exact host match only — never wildcard subdomains.
    private val thirdPartyAuthHosts = setOf(
        // Google (including cross-domain SetSID cookie sync and account prompts)
        "accounts.google.com",
        "accounts.youtube.com",
        "gds.google.com",
        // Apple
        "appleid.apple.com",
        "idmsa.apple.com",
        // Discord
        "discord.com",
        // Facebook
        "facebook.com",
        "www.facebook.com",
        "m.facebook.com",
        // Xbox / Microsoft
        "login.live.com",
        "login.microsoftonline.com",
        "account.live.com",
        // Nintendo
        "accounts.nintendo.com",
        // PlayStation
        "ca.account.sony.com",
        "my.account.sony.com",
        "auth.api.sonyentertainmentnetwork.com",
        // Steam
        "steamcommunity.com",
        "login.steampowered.com",
    )

    // Global regions open *.battle.net; China opens account.battlenet.com.cn.
    fun isInitialUrl(value: String): Boolean = httpsHost(value)?.let { host ->
        belongsTo(host, "battle.net") || belongsTo(host, "battlenet.com.cn")
    } == true

    fun isBlizzardUrl(value: String): Boolean = httpsHost(value)?.let { host ->
        navigationDomains.any { belongsTo(host, it) }
    } == true

    /** A China login starts under battlenet.com.cn; only then may the page hand over to NetEase's account hosts. */
    fun isChinaLogin(value: String): Boolean = httpsHost(value)?.let { host ->
        belongsTo(host, "battlenet.com.cn") || belongsTo(host, "blizzard.cn")
    } == true

    fun isNavigationUrl(value: String, china: Boolean = false): Boolean = httpsHost(value)?.let { host ->
        navigationDomains.any { belongsTo(host, it) } ||
            (china && chinaAuthDomains.any { belongsTo(host, it) }) ||
            host in thirdPartyAuthHosts
    } == true

    /** Whether [address] is Battle.net's login [step] page (`/login/authenticator`, `/login/en-us/password`, ...). */
    fun isLoginStep(address: String, step: String): Boolean {
        val segments = loginPath(address)
        return segments.size in 2..3 && segments.last() == step
    }

    /** The email page has no name of its own: it is `/login` or `/login/en-us`. */
    fun isEmailOrPasswordStep(address: String): Boolean {
        val segments = loginPath(address)
        return segments.size == 1 || (segments.size == 2 && LOCALE.matches(segments.last())) || isLoginStep(address, "password")
    }

    private fun loginPath(address: String): List<String> {
        if (!isBlizzardUrl(address)) return emptyList()
        return parse(address)?.path.orEmpty().split('/').filter { it.isNotEmpty() }.takeIf { it.firstOrNull() == "login" }.orEmpty()
    }

    fun isCodeStep(address: String) = isLoginStep(address, "authenticator") || isLoginStep(address, "email-otp")

    /** A call below the authenticator step, such as `/login/authenticator/choose/sms` or `/login/en-us/authenticator/status`. */
    fun isCodeCall(address: String) = isBlizzardUrl(address) && parse(address)?.path.orEmpty().split('/').let { "login" in it && "authenticator" in it.dropLast(1) }

    /** Host and path for the log. Outside Battle.net's own page names, a part of the path can be an ID or a token. */
    fun logPath(address: String): String {
        val uri = parse(address) ?: return "an unreadable address"
        val blizzard = isBlizzardUrl(address)
        val path = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }.take(6).joinToString("") { "/" + if (blizzard && PAGE_NAME.matches(it)) it else "*" }
        return uri.host.orEmpty().lowercase(Locale.ROOT) + path.ifEmpty { "/" }
    }

    /** Only the main-frame callback may call this. Other URLs, including lookalike hosts, return null. */
    fun ticket(value: String): ByteArray? {
        val uri = parse(value) ?: return null
        if (!uri.scheme.equals("http", ignoreCase = true) || !uri.host.equals("localhost", ignoreCase = true) ||
            uri.port != 0 || uri.rawUserInfo != null || uri.rawFragment != null || uri.rawPath !in listOf("", "/")
        ) return null
        val query = uri.rawQuery ?: return null
        if (';' in query) return null
        // Battle.net can add parameters next to the ticket, so others are ignored. Exactly one parameter may be named
        // ST, spelled that way: a second or an encoded one (%53T) is ambiguous between decoders and is refused.
        val tickets = try {
            query.split('&').filter { URLDecoder.decode(it.substringBefore('='), StandardCharsets.UTF_8.name()) == "ST" }
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (tickets.size != 1 || !tickets.single().startsWith("ST=")) return null
        val decoded = try {
            URLDecoder.decode(tickets.single().substring(3), StandardCharsets.UTF_8.name())
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (decoded.isEmpty() || decoded.length > MAX_TICKET_LENGTH || decoded.any { it.code !in 33..126 }) return null
        return decoded.toByteArray(StandardCharsets.US_ASCII)
    }

    /**
     * The shape of an address the dialog refused, for BrowserLogin.log: its scheme, host, port, whether it has a path,
     * and whether it has a query. Never values, names or path segments, which can carry tickets or account details.
     */
    fun describe(value: String): String {
        val uri = try {
            URI(value.take(MAX_URL_LENGTH))
        } catch (_: Exception) {
            return "unparsable address (${value.substringBefore(':').take(16).filter { it.isLetterOrDigit() || it in "+-." }}:)"
        }
        if (uri.isOpaque) return "${uri.scheme}: address"
        val path = if (uri.rawPath.isNullOrEmpty() || uri.rawPath == "/") "no path" else "a path"
        return "${uri.scheme}://${uri.host?.lowercase(Locale.ROOT)}${if (uri.port >= 0) ":" + uri.port else ""}, $path, " +
            (if (uri.rawQuery.isNullOrEmpty()) "no query" else "a query") +
            (if (uri.rawFragment != null) ", a fragment" else "")
    }

    /** The dialog shows the site's origin only. The path and query can contain sign-in credentials. */
    fun displayOrigin(value: String): String? = httpsHost(value)?.let { "https://$it" }

    private fun httpsHost(value: String): String? {
        val uri = parse(value) ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.rawUserInfo != null || uri.port !in listOf(-1, 443)) return null
        return uri.host?.lowercase(Locale.ROOT)
    }

    private fun belongsTo(host: String, domain: String): Boolean = host == domain || host.endsWith(".$domain")

    private fun parse(value: String): URI? {
        if (value.length > MAX_URL_LENGTH || value.any { it.code <= 32 || it.code >= 127 }) return null
        return try {
            URI(value).takeUnless { it.isOpaque }
        } catch (_: Exception) {
            null
        }
    }
}
