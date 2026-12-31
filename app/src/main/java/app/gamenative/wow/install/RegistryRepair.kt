package app.gamenative.wow.install

import app.gamenative.utils.writeSafely
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import timber.log.Timber

/**
 * Wine renames a new registry file over the old one without flushing it, so a power loss can leave it empty, full of zeros or cut
 * short. Wine then refuses the whole Windows folder at every start. [keep] saves whole files before a game starts, [plan] and
 * [replace] put them back. Nothing else in the Windows folder is touched, and the broken file stays beside the new one.
 */
object RegistryRepair {
    const val COPY = ".forevergo-registry.zip"
    const val DAMAGED = ".damaged"
    private val FILES = listOf("system.reg", "user.reg", "userdef.reg")
    private val HEADER = Regex("WINE REGISTRY Version 2\r?\n")
    private const val HEADER_BYTES = 32

    /** The session bridge writes a one-time sign-in here for each start. It has no place in a copy that is kept. */
    private const val SIGN_IN = "[Software\\\\Blizzard Entertainment\\\\Battle.net\\\\Launch Options"

    /** The file and what it gets. [fromCopy] is false when it is the one Wine's own Windows folder starts with. */
    class Replacement(val name: String, val bytes: ByteArray, val fromCopy: Boolean)

    fun damaged(wine: File): List<String> = FILES.map { File(wine, it) }.filter { it.isFile && !isWhole(it.readBytes()) }.map { it.name }

    /**
     * What to replace, without changing anything. [template] finds an unused Windows folder, and is asked only for a file without a
     * header and without a copy: Wine still reads a file that was cut short, and what is left of it is the player's own.
     */
    fun plan(wine: File, template: () -> File?): List<Replacement> {
        val broken = damaged(wine).ifEmpty { return emptyList() }
        val kept = readCopy(File(wine, COPY))
        val fresh by lazy(template)
        return broken.mapNotNull { name ->
            kept[name]?.let { return@mapNotNull Replacement(name, it, fromCopy = true) }
            if (hasHeader(File(wine, name).readBytes())) return@mapNotNull null
            fresh?.let { File(it, name) }?.takeIf { it.isFile }?.readBytes()?.takeIf(::isWhole)?.let { Replacement(name, it, fromCopy = false) }
        }
    }

    /** A file is replaced only once its broken content has been written beside it and read back. */
    @Throws(IOException::class)
    fun replace(wine: File, plan: List<Replacement>) = plan.forEach { replacement ->
        val file = File(wine, replacement.name)
        val broken = file.readBytes()
        val aside = generateSequence(1) { it + 1 }.map { File(wine, file.name + DAMAGED + if (it == 1) "" else "-$it") }
            .first { !it.exists() || it.readBytes().contentEquals(broken) }
        if (!aside.exists()) write(aside, broken)
        write(file, replacement.bytes)
    }

    /** Saves the registry when all of it is whole and it changed. False when there was nothing to save. */
    @Throws(IOException::class)
    fun keep(wine: File): Boolean {
        val files = FILES.associateWith { name -> File(wine, name).takeIf { it.isFile }?.readBytes()?.takeIf(::isWhole)?.let(::withoutSignIn) ?: return false }
        val copy = File(wine, COPY)
        if (same(readCopy(copy), files)) return false

        val zip = pack(files)
        if (!same(unpack(zip), files)) throw IOException("The registry copy can't be read back")
        write(copy, zip)
        return true
    }

    internal fun isWhole(bytes: ByteArray) = hasHeader(bytes) && bytes.last() == '\n'.code.toByte() && 0.toByte() !in bytes

    private fun hasHeader(bytes: ByteArray) = HEADER.matchesAt(String(bytes, 0, minOf(bytes.size, HEADER_BYTES), Charsets.ISO_8859_1), 0)

    internal fun withoutSignIn(bytes: ByteArray): ByteArray {
        val text = String(bytes, Charsets.ISO_8859_1)
        if (!text.contains(SIGN_IN, ignoreCase = true)) return bytes
        var skipping = false
        return text.split('\n').filter { line ->
            if (line.startsWith("[")) skipping = line.startsWith(SIGN_IN, ignoreCase = true)
            !skipping
        }.joinToString("\n").let { if (it.endsWith("\n")) it else it + "\n" }.toByteArray(Charsets.ISO_8859_1)
    }

    /** Empty unless the copy has every file, whole. */
    private fun readCopy(copy: File): Map<String, ByteArray> {
        val files = if (copy.isFile) runCatching { unpack(copy.readBytes()) }.getOrDefault(emptyMap()) else emptyMap()
        return files.takeIf { FILES.all { name -> it[name]?.let(::isWhole) == true } }.orEmpty()
    }

    private fun same(a: Map<String, ByteArray>, b: Map<String, ByteArray>) = a.keys == b.keys && a.all { (name, bytes) -> bytes.contentEquals(b[name]) }

    private fun pack(files: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.setLevel(Deflater.BEST_SPEED)
            files.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
            }
        }
        return out.toByteArray()
    }

    /** Checks each file's checksum on the way. */
    private fun unpack(zip: ByteArray): Map<String, ByteArray> =
        ZipInputStream(ByteArrayInputStream(zip)).use { input -> generateSequence { input.nextEntry }.associate { it.name to input.readBytes() } }

    private fun write(file: File, bytes: ByteArray) {
        file.writeSafely { it.write(bytes) }
        // The new name has to reach the storage too. Some file systems refuse this.
        runCatching { FileChannel.open(file.parentFile!!.toPath(), StandardOpenOption.READ).use { it.force(true) } }
            .onFailure { Timber.w("Folder of ${file.name} not flushed: $it") }
        if (!file.readBytes().contentEquals(bytes)) throw IOException("${file.name} doesn't have what was written to it")
    }
}
