package app.gamenative.wow

import java.io.File
import java.security.MessageDigest

// Every archive carries the same build of these two. Older copies crash at game start on Android 17 phones with BTI.
private val HOOK_LIBRARIES = mapOf(
    "libadrenotools.so" to "683c99f7778aed21d58b0eea0c5db92506d06acf406b67f02eefdaeee5c87494",
    "libhook_impl.so" to "fe3bb437df546826a838986b4207a737302a89746078ac783ee7e06af8def692",
)

/** The wrappers all install the same filenames in the shared Wine image. Identify the installed libraries by content. */
internal enum class WrapperArchive(val asset: String, private val librarySha256: String, private val replacedAsset: String? = null) {
    STANDARD("wrapper-20261204.tzst", "b598a54166790a6fc071f08495f141f92dc192f1eb339e029bfc7a303c7486ce", "wrapper.tzst"),
    GAMENATIVE("wrapper-gamenative-20261212.tzst", "ebd7a1e4d67c1735bc92322a8cfd378edce749e713a830ce01c924b5dc464618"),

    /** Dev builds only: in src/dev/assets, see tools/dev-components.sha256. */
    GAMENATIVE_NEXT("wrapper-gamenative-20261227.1.tzst", "dd1f9ce213b5a4f95362fd07977c651500a421f657b1065860db2cf22b28d6cc");

    val installId get() = "$asset:$librarySha256"

    fun installed(root: File) = mainLibraryInstalled(root) && HOOK_LIBRARIES.all { (name, sha256) -> hasSha256(File(root, "usr/lib/$name"), sha256) }

    /**
     * The archive this one replaced is still in place and only its own files are out of date. The extra libraries and the zink
     * DLLs next to it did not change, so they need no second unpack, or download when their cached files are gone.
     */
    fun updatesInstalled(root: File, lastInstalled: String) =
        replacedAsset != null && lastInstalled == "$replacedAsset:$librarySha256" && mainLibraryInstalled(root)

    private fun mainLibraryInstalled(root: File): Boolean {
        val icd = File(root, "usr/share/vulkan/icd.d/wrapper_icd.aarch64.json")
        return hasSha256(File(root, "usr/lib/libvulkan_wrapper.so"), librarySha256) &&
            runCatching { icd.readText().contains("libvulkan_wrapper.so") }.getOrDefault(false)
    }

    companion object {
        fun forSelection(selection: String): WrapperArchive? = when {
            selection.equals(STANDARD_WRAPPER, true) -> STANDARD
            selection.equals(GAMENATIVE_WRAPPER, true) -> GAMENATIVE
            selection.equals(GAMENATIVE_NEXT_WRAPPER, true) -> GAMENATIVE_NEXT
            else -> null
        }

        private fun hasSha256(file: File, expected: String) = runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) } == expected
        }.getOrDefault(false)
    }
}
