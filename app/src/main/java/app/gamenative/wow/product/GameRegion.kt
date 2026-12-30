package app.gamenative.wow.product

import android.content.Context

/**
 * Battle.net regions the game can play in. The code is the `.build.info` Branch (which also picks the CDN and
 * files); the portal is the Config.wtf login server. Taiwan logs in through the Korean portal: there is no
 * tw.actual.battle.net, so a "TW" portal fails with BLZ51901016 (#35).
 *
 * China (CN) uses the separate NetEase-run Battle.net ecosystem: its CDN is NetEase's and its login host is
 * cn.actual.battlenet.com.cn. Like every other region it ships an ARM64 client (`Wow-arm64.exe`), which avoids
 * the x86_64-on-arm64ec FEX crash on ARM phones.
 */
enum class GameRegion(val code: String, val label: String, val portal: String = code.uppercase()) {
    US("us", "Americas"),
    EU("eu", "Europe"),
    KR("kr", "Korea"),
    TW("tw", "Taiwan", portal = "KR"),
    CN("cn", "China", portal = "CN"),
    ;

    companion object {
        fun fromCode(code: String?): GameRegion? = entries.firstOrNull { it.code.equals(code, ignoreCase = true) }
    }
}

/** The client architecture installed for [region]: ARM64 for every region, including China. */
@Suppress("UNUSED_PARAMETER")
fun clientArch(region: String): String = "arm64"

/**
 * The region the player picked, saved in SharedPreferences. Until one is picked ([chosen] null) the
 * app keeps using each install's own region and leaves a hand-edited portal alone.
 */
object GameRegions {
    private const val PREFS = "wow_settings"
    private const val KEY = "region"

    @Volatile
    var chosen: GameRegion? = null

    /** True once [chosen] came from a saved player choice rather than this build's China default. */
    @Volatile
    var chosenByPlayer = false
        internal set

    /** The region in effect for an install whose `.build.info` Branch is [branch]. */
    fun effective(branch: String?): GameRegion = chosen ?: GameRegion.fromCode(branch) ?: GameRegion.US

    /**
     * The region the game will log into, for Settings to show. Until one is picked the game keeps the portal already
     * in Config.wtf ([configPortal]), which can differ from the install's region, for example after a reinstall over
     * a game folder that played elsewhere. Showing the install's region then marked the wrong one as selected (#46).
     */
    fun shown(branch: String?, configPortal: String?): GameRegion =
        chosen ?: forPortal(configPortal) ?: effective(branch)

    /** The region that logs in through [portal]; Korea for "KR", as Taiwan uses that portal too. */
    fun forPortal(portal: String?): GameRegion? =
        GameRegion.entries.firstOrNull { it != GameRegion.TW && it.portal.equals(portal, ignoreCase = true) }

    fun load(context: Context) {
        // This fork is built for China's Battle.net: default to CN until the player picks another region.
        val saved = GameRegion.fromCode(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))
        chosenByPlayer = saved != null
        chosen = saved ?: GameRegion.CN
    }

    /**
     * The region the player actually saved, or null while only this build's China default applies. [chosen] can hold a
     * default that was never picked, so a decision about which client an install already has must ask this instead
     * (see [app.gamenative.wow.product.exeName]).
     */
    fun saved(context: Context): GameRegion? =
        GameRegion.fromCode(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

    fun save(context: Context, region: GameRegion) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, region.code).apply()
        chosenByPlayer = true
        chosen = region
    }
}
