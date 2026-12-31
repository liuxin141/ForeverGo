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
 * The client executable this install actually has, preferring the native ARM64 binary on every region (including
 * China) so x86_64 never has to go through FEX. Falls back to [x64Exe] only when no ARM64 client is present.
 * Matching is case-insensitive because some installs ship `Wow-ARM64.exe` where [armExe] is `Wow-arm64.exe`.
 */
fun WowProduct.exeName(root: File): String? {
    val dir = File(root, flavorDir)
    val names = dir.listFiles()?.map { it.name }.orEmpty()
    fun has(name: String) = names.any { it.equals(name, ignoreCase = true) }
    return listOf(armExe, x64Exe).firstOrNull(::has)
}

/** True when the native ARM64 client executable is present, even if an x86_64 [x64Exe] is also there. */
fun WowProduct.hasArmExe(root: File): Boolean {
    val dir = File(root, flavorDir)
    return dir.listFiles()?.any { it.name.equals(armExe, ignoreCase = true) } == true
}
