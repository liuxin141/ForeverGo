package app.gamenative.wow.product

import java.io.File

/**
 * The Blizzard products this app can run. Each product installs into its own flavor folder inside the
 * game root, while `Data/` is shared between them (both use the same CDN archives).
 */
enum class WowProduct(
    val code: String,
    val flavorDir: String,
    val armExe: String,
    val x64Exe: String,
    val portal: String,
    val displayName: String,
) {
    FOREVER("wowf", "_forever_", "Wow-arm64.exe", "Wow.exe", "US", "WoW Forever"),
    BETA("wow_classic_beta", "_classic_beta_", "WowB-ARM64.exe", "WowB.exe", "test", "WoW Forever Beta"),

    // Other official versions: only old installs and addon flavor/TOC matching still meet these.
    CLASSIC_ERA("wow_classic_era", "_classic_era_", "WowClassic-arm64.exe", "WowClassic.exe", "US", "Classic Era"),
    ANNIVERSARY("wow_anniversary", "_anniversary_", "WowClassic-arm64.exe", "WowClassic.exe", "US", "Burning Crusade Anniversary"),
    MISTS("wow_classic", "_classic_", "WowClassic-arm64.exe", "WowClassic.exe", "US", "Mists of Pandaria Classic"),
    RETAIL("wow", "_retail_", "Wow-ARM64.exe", "Wow.exe", "US", "Retail"),
    ;

    companion object {
        fun fromCode(code: String?): WowProduct? = entries.firstOrNull { it.code == code }
    }
}

/** The preferred WoW Forever product installed in [root] (see [BuildInfo.products]), or null if none. */
fun detectProduct(root: File): WowProduct? = BuildInfo.read(root)?.products()?.firstOrNull()

/**
 * The client executable this install actually has. The China client ships only `Wow.exe` (x86_64), so a folder that
 * was installed for another region and only then switched to China must not keep launching its ARM64 client: China's
 * game servers reject that client when it joins a realm (wow51900243). So for China only [x64Exe] counts, and a
 * leftover ARM64 binary is never picked. The player's own region choice outranks `.build.info`, because an install's
 * Branch/Tags are never rewritten when the region changes; the file falls back on it only until one is chosen.
 */
fun WowProduct.exeName(root: File): String? {
    val dir = File(root, flavorDir)
    val names = dir.listFiles()?.map { it.name }.orEmpty()
    fun has(name: String) = names.any { it.equals(name, ignoreCase = true) }
    return listOf(armExe, x64Exe).firstOrNull(::has)
}

/** Whether this install runs the China client, which is x86_64 only. */
internal fun WowProduct.isChinaInstall(root: File): Boolean {
    // Only a region the player saved wins; this build's China default does not, or every install would look Chinese.
    if (GameRegions.chosenByPlayer) return GameRegions.chosen?.code.equals(GameRegion.CN.code, ignoreCase = true)
    val row = BuildInfo.read(root)?.active(this) ?: return false
    return row["Branch"].equals("cn", ignoreCase = true) ||
        row["Tags"].orEmpty().contains("x86_64", ignoreCase = true)
}
