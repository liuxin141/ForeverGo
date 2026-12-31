package app.gamenative.wow.product

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import app.gamenative.wow.install.GameTransfer
import java.io.File
import kotlinx.serialization.Serializable

@Serializable
data class GameInstall(val root: String, val product: WowProduct, val version: String)

/** Finds existing WoW Forever installs on the device's storage volumes. */
object InstallScanner {
    private const val SYSTEM_ONLY = "/mnt/media_rw/"

    /** AID_EXTERNAL_STORAGE. */
    private const val EXTERNAL_STORAGE_GROUP = "1077"

    fun scan(storageRoots: List<File>, maxDepth: Int = 3): List<GameInstall> {
        val found = mutableListOf<GameInstall>()
        val visited = mutableSetOf<String>()

        fun visit(dir: File, depth: Int) {
            val canonical = runCatching { dir.canonicalPath }.getOrNull() ?: return
            if (!visited.add(canonical)) return
            asInstall(dir)?.let {
                found += it
                return
            }
            if (depth >= maxDepth) return
            dir.listFiles()
                ?.filter { it.isDirectory && !it.name.startsWith(".") && it.name != "Android" && !it.name.endsWith(GameTransfer.SUFFIX) }
                ?.sortedBy { it.name }
                ?.forEach { visit(it, depth + 1) }
        }

        storageRoots.forEach { visit(it, 0) }
        return found
    }

    private fun asInstall(dir: File): GameInstall? {
        val info = BuildInfo.read(dir) ?: return null
        val product = info.products().firstOrNull() ?: return null
        if (File(dir, "Data").listFiles().isNullOrEmpty()) return null
        return GameInstall(dir.absolutePath, product, info.active(product)?.get("Version").orEmpty())
    }

    /** Internal shared storage plus every mounted removable volume (SD cards, USB drives). */
    fun storageRoots(context: Context): List<File> {
        val roots = linkedSetOf(Environment.getExternalStorageDirectory())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.getSystemService(StorageManager::class.java).storageVolumes
                .filter { it.state == Environment.MEDIA_MOUNTED }
                .mapNotNullTo(roots) { it.directory }
        } else {
            context.getExternalFilesDirs(null).filterNotNull().mapNotNullTo(roots) { appDir ->
                generateSequence(appDir) { it.parentFile }.firstOrNull { it.parentFile?.name == "storage" }
            }
        }
        return roots.toList()
    }

    /**
     * Some phones (Galaxy S25 Ultra, Z Fold6) mount a USB drive for the system only, at /mnt/media_rw. Android opens those to an app
     * with "All files access" through a group a process gets when it starts, so an app that was just allowed can't read them yet.
     */
    fun needsAppRestart(drive: File) = needsAppRestart(drive, runCatching { File("/proc/self/status").readText() }.getOrDefault(""))

    /** Pure. [status] is this process's /proc status. With the group and still no access, a restart wouldn't help. */
    internal fun needsAppRestart(drive: File, status: String): Boolean {
        if (!drive.path.startsWith(SYSTEM_ONLY) || drive.canRead()) return false
        val groups = status.lineSequence().firstOrNull { it.startsWith("Groups:") } ?: return false
        return EXTERNAL_STORAGE_GROUP !in groups.removePrefix("Groups:").trim().split(' ')
    }

    /** The app's own folder on each mounted volume, internal first. It needs no file access, and Android deletes it with the app. */
    fun appRoots(context: Context): List<File> =
        context.getExternalFilesDirs(null).filterNotNull().filter { Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED }
}
