package app.gamenative.wow.ui.addons

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.gamenative.BuildConfig
import app.gamenative.R
import app.gamenative.utils.Net
import app.gamenative.wow.addons.AddonAutoUpdate
import app.gamenative.wow.addons.AddonCategory
import app.gamenative.wow.addons.AddonDb
import app.gamenative.wow.addons.AddonFlavor
import app.gamenative.wow.addons.AddonListing
import app.gamenative.wow.addons.AddonManager
import app.gamenative.wow.addons.BundledAddonProtected
import app.gamenative.wow.addons.GameRunning
import app.gamenative.wow.addons.ProviderIds
import app.gamenative.wow.addons.SourceRef
import app.gamenative.wow.addons.addonProviders
import app.gamenative.wow.addons.addonTarget
import app.gamenative.wow.addons.provider.AddonProvider
import app.gamenative.wow.addons.provider.CurseForgeProvider
import app.gamenative.wow.addons.provider.HttpStatusException
import app.gamenative.wow.debug.DevLog
import app.gamenative.wow.product.GameVersion
import app.gamenative.wow.product.WowProduct
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import timber.log.Timber

/** One install or update the player started, and how far along it is. */
data class AddonJob(
    val name: String,
    val update: Boolean,
    val state: State = State.QUEUED,
    val bytes: Long = 0,
    val total: Long? = null,
    val error: String? = null,
) {
    enum class State { QUEUED, DOWNLOADING, UNPACKING, DONE, FAILED }

    val active get() = state == State.QUEUED || state == State.DOWNLOADING || state == State.UNPACKING

    /** Share of the download done, or null while the size isn't known. */
    val fraction: Float? get() = total?.takeIf { it > 0 }?.let { (bytes.toFloat() / it).coerceIn(0f, 1f) }

    /** This job's part of the batch bar: a queued job counts nothing, a finished one all of its share. */
    val share: Float get() = when (state) {
        State.QUEUED -> 0f
        State.DOWNLOADING -> (fraction ?: 0f) * 0.9f
        State.UNPACKING -> 0.9f
        State.DONE, State.FAILED -> 1f
    }
}

/** What the end of an addon's row says or offers. */
internal enum class RowStatus { RUNNING, FAILED, GET, BUILT_IN, UPDATE, NOT_LINKED, UPDATED, INSTALLED }

internal fun rowStatus(listing: AddonListing, job: AddonJob?): RowStatus {
    val installed = listing.installed
    return when {
        job?.active == true -> RowStatus.RUNNING
        // Not once the addon came or went another way: a failed update of an addon that is gone can't be tried again.
        job?.state == AddonJob.State.FAILED && job.update == (installed != null) -> RowStatus.FAILED
        installed == null -> RowStatus.GET
        installed.bundled -> RowStatus.BUILT_IN
        listing.updateAvailable -> RowStatus.UPDATE
        !installed.linked -> RowStatus.NOT_LINKED
        job?.state == AddonJob.State.DONE && job.update -> RowStatus.UPDATED
        else -> RowStatus.INSTALLED
    }
}

/** CurseForge project of Forever Smart Graphics, the addon the Addons screen recommends. */
private const val SMART_GRAPHICS_ID = "1812448"

/** Coming back to the app within this time doesn't look for updates again. */
private const val AUTO_UPDATE_PAUSE_MS = 15 * 60_000L

internal data class BrowseCacheKey(val category: AddonCategory?, val query: String)

/**
 * Small in-memory LRU+TTL cache for addon Browse pages so switching Installed <-> Browse
 * or toggling categories doesn't re-fetch the same catalog page over the network.
 * Empty results are never cached so transient offline states recover immediately.
 */
internal class AddonsBrowseCache(
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
    private class Entry(var items: List<AddonListing>, val storedAtMs: Long)

    private val entries = object : LinkedHashMap<BrowseCacheKey, Entry>(maxEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<BrowseCacheKey, Entry>): Boolean = size > maxEntries
    }

    fun get(key: BrowseCacheKey, nowMs: Long): List<AddonListing>? {
        val entry = entries[key] ?: return null
        if (nowMs - entry.storedAtMs > ttlMs) {
            entries.remove(key)
            return null
        }
        return entry.items
    }

    fun put(key: BrowseCacheKey, items: List<AddonListing>, nowMs: Long) {
        if (items.isEmpty()) return
        entries[key] = Entry(items, nowMs)
    }

    fun patch(transform: (AddonListing) -> AddonListing) {
        for (entry in entries.values) {
            entry.items = entry.items.map(transform)
        }
    }

    companion object {
        const val DEFAULT_TTL_MS = 5 * 60_000L
        const val DEFAULT_MAX_ENTRIES = 24
    }
}

/** UI state for the addon browser, bound to one `Interface/AddOns` folder whose addons are for [version]. */
class AddonsController internal constructor(
    val addonsDir: File,
    val version: GameVersion,
    private val scope: CoroutineScope,
    private val context: Context,
    private val providers: List<AddonProvider> = addonProviders(BuildConfig.CURSEFORGE_API_KEY, BuildConfig.CURSEFORGE_PROXY, version.addonTarget()),
    private val gameRunning: () -> Boolean = { false },
) {
    /** The addons of one of the app's own installs. */
    constructor(gameRoot: File, product: WowProduct, scope: CoroutineScope, context: Context, gameRunning: () -> Boolean) :
        this(File(gameRoot, "${product.flavorDir}/Interface/AddOns"), GameVersion.of(product), scope, context, gameRunning = gameRunning)

    enum class Mode { INSTALLED, BROWSE }

    private val target = version.addonTarget()
    private val curseForge = providers.filterIsInstance<CurseForgeProvider>().firstOrNull()
    val curseForgeEnabled = curseForge != null
    private val browseProvider = if (curseForgeEnabled) ProviderIds.CURSEFORGE else ProviderIds.GITHUB
    private val manager = AddonManager(
        addonsDir = addonsDir,
        db = AddonDb.forAddonsDir(addonsDir),
        providers = providers,
        http = Net.http,
        target = target,
        gameRunning = gameRunning,
    )

    var mode by mutableStateOf(Mode.INSTALLED)
        private set
    var query by mutableStateOf("")
        private set
    var category by mutableStateOf<AddonCategory?>(null)
        private set

    /** Long descriptions by addon key, loaded when an addon is selected. */
    var descriptions by mutableStateOf<Map<String, String?>>(emptyMap())
        private set
    private var descriptionJob: Job? = null
    var listings by mutableStateOf<List<AddonListing>>(emptyList())
        private set
    var installed by mutableStateOf<List<AddonListing>?>(null)
        private set
    var selected by mutableStateOf<AddonListing?>(null)
    var loading by mutableStateOf(false)
        private set
    var working by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)

    /** Installs and updates by addon key, in the order they started. A failed one stays until it is tried again or dismissed. */
    var jobs by mutableStateOf<Map<String, AddonJob>>(emptyMap())
        private set
    private val retries = mutableMapOf<String, () -> Unit>()

    /** Downloads at once: enough to keep a phone's connection busy without starving each one. */
    private val gate = kotlinx.coroutines.sync.Semaphore(3)

    val updates get() = installed?.count { it.updateAvailable }

    fun jobFor(listing: AddonListing): AddonJob? = jobs[keyOf(listing)]

    /** True once the installed list is read, CurseForge is on, and Forever Smart Graphics isn't in it. */
    val recommendedMissing get() = curseForgeEnabled && installed?.none { it.remote.provider == ProviderIds.CURSEFORGE && it.remote.projectId == SMART_GRAPHICS_ID } == true

    val recommendedJob get() = jobs["${ProviderIds.CURSEFORGE}:$SMART_GRAPHICS_ID"]

    /** Installs Forever Smart Graphics from CurseForge as a normal job; the refresh after it hides the card. */
    fun installRecommended() {
        val provider = curseForge ?: return
        startJob("${ProviderIds.CURSEFORGE}:$SMART_GRAPHICS_ID", context.getString(R.string.fw_smart_graphics_title), update = false, retry = { installRecommended() }) { step ->
            val remote = provider.get(SMART_GRAPHICS_ID) ?: throw java.io.IOException(context.getString(R.string.fw_addon_sites_unreachable))
            manager.install(remote, step)
        }
    }

    /** Installs that run or failed and have no row in the list shown, such as one from a link. An update's addon is always in the installed list. */
    val looseJobs get() = jobs.filter { (key, job) ->
        !job.update && job.state != AddonJob.State.DONE && listings.none { keyOf(it) == key } && !(recommendedMissing && job == recommendedJob)
    }

    fun retry(key: String) = retries[key]?.invoke()

    fun dismiss(key: String) {
        jobs = jobs - key
        retries -= key
    }

    /** The installed addon the player is linking by hand: Browse shows CurseForge projects to link it to. */
    var linking by mutableStateOf<AddonListing?>(null)
        private set

    /** Why the last Browse search gave no answer, shown instead of "nothing found"; null when it worked. */
    var browseError by mutableStateOf<String?>(null)
        private set
    private var loadJob: Job? = null

    private var readJob: Job? = null

    /** The AddOns folder is being read. */
    var reading by mutableStateOf(false)
        private set
    internal val browseCache = AddonsBrowseCache()
    // Counts while the phone sleeps, so a page from hours ago isn't shown as new.
    internal var clockMs: () -> Long = SystemClock::elapsedRealtime

    /** Reads the AddOns folder again, for addons added or deleted outside the app. Does nothing while it is being read. */
    fun refreshInstalled() {
        if (!reading) readInstalled()
    }

    private var autoUpdateDue = false
    private var autoUpdatedAtMs: Long? = null

    /** The app was opened: once the folder and the versions are read, the addons with a newer one are updated. */
    fun updateOnOpen() {
        val now = clockMs()
        val recent = autoUpdatedAtMs?.let { now - it < AUTO_UPDATE_PAUSE_MS } == true
        if (recent || gameRunning() || !AddonAutoUpdate.isOn(context)) return

        autoUpdatedAtMs = now
        autoUpdateDue = true
        refreshInstalled()
    }

    private fun updateByItself() {
        if (gameRunning() || !AddonAutoUpdate.isOn(context)) return
        installed.orEmpty().filter { it.updateAvailable && it.installed?.updatesByItself == true }.forEach(::update)
    }

    fun switchMode(newMode: Mode) {
        mode = newMode
        if (newMode == Mode.INSTALLED) {
            linking = null
            // It would show its Browse page in the installed list, and cache what the player picks there under the old category.
            loadJob?.cancel()
            loading = false
        }
        selected = null
        if (newMode == Mode.INSTALLED) show(installed.orEmpty()) else load()
    }

    fun search(text: String) {
        query = text
        if (mode == Mode.INSTALLED) show(installed.orEmpty()) else load(debounce = true)
    }

    fun selectCategory(value: AddonCategory?) {
        category = value
        if (mode == Mode.INSTALLED) show(installed.orEmpty()) else load()
    }

    fun keyOf(listing: AddonListing) = "${listing.remote.provider}:${listing.remote.projectId}"

    /** Fetches the long description for [listing] once; shows the summary until it arrives. */
    fun loadDescription(listing: AddonListing) {
        val key = keyOf(listing)
        if (key in descriptions) return
        descriptionJob?.cancel()
        descriptionJob = scope.launch {
            delay(250)
            val text = runCatching { withContext(Dispatchers.IO) { manager.description(listing) } }.getOrNull()
            descriptions = descriptions + (key to text)
        }
    }

    private fun load(debounce: Boolean = false) {
        loadJob?.cancel()
        browseError = null
        val key = BrowseCacheKey(category, query.trim().lowercase(Locale.ROOT))
        browseCache.get(key, clockMs())?.let { cached ->
            loading = false
            show(cached)
            return
        }
        // While typing, the last results stay up for the delay; with none, the empty list would already say "nothing found".
        loading = !debounce || listings.isEmpty()
        loadJob = scope.launch {
            if (debounce) delay(400)
            loading = true
            try {
                // CurseForge when a key is set; otherwise the keyless GitHub catalog. GitHub links still use the + button.
                val found = withContext(Dispatchers.IO) {
                    if (query.isBlank()) manager.popular(false, category, browseProvider) else manager.search(query, false, category, browseProvider)
                }
                browseCache.put(key, found, clockMs())
                show(found)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Addon search failed")
                val refused = e is HttpStatusException && curseForgeEnabled
                browseError = context.getString(if (refused) R.string.fw_addon_curseforge_unavailable else R.string.fw_addon_sites_unreachable)
                show(emptyList())
            }
            // Not in a finally: a cancelled search would end the "Searching" of the one that replaced it.
            loading = false
        }
    }

    internal fun show(items: List<AddonListing>) {
        val q = query.trim().lowercase()
        listings = items.filter { listing ->
            (mode == Mode.BROWSE || category == null || category in listing.remote.categories) &&
                (mode == Mode.BROWSE || q.isEmpty() || q in listing.remote.name.lowercase())
        }.let { shown ->
            // The installed list puts favorites first, then the addons with an update, each group in its usual order
            if (mode == Mode.INSTALLED) shown.sortedWith(compareBy({ it.installed?.favorite != true }, { !it.updateAvailable })) else shown
        }
        selected = selected?.let { sel -> listings.firstOrNull { it.remote.projectId == sel.remote.projectId } } ?: listings.firstOrNull()
    }

    fun toggleFavorite(listing: AddonListing) {
        val record = listing.installed ?: return
        val favorite = !record.favorite
        val key = keyOf(listing)
        installed = installed?.map { if (keyOf(it) == key) it.copy(installed = it.installed?.copy(favorite = favorite)) else it }
        browseCache.patch(::refreshed)
        if (mode == Mode.INSTALLED) show(installed.orEmpty())
        scope.launch {
            val saved = runCatching { withContext(Dispatchers.IO) { manager.setFavorite(record, favorite) } }.onFailure { if (it is CancellationException) throw it }
            // A read that began before this change, or a star that couldn't be saved, would show the wrong state.
            if (reading || saved.isFailure) readInstalled()
        }
    }

    fun install(listing: AddonListing) {
        startJob(keyOf(listing), listing.remote.name, update = false, retry = { install(listing) }) { step ->
            markInstalled(listing, manager.install(listing.remote, step))
        }
    }

    fun update(listing: AddonListing) {
        val record = listing.installed ?: return
        startJob(keyOf(listing), listing.remote.name, update = true, retry = { update(listing) }) { step ->
            val updated = if (record.flavor == AddonFlavor.FALLBACK && listing.bestFlavor == AddonFlavor.MAIN) {
                manager.install(listing.remote, step)
            } else {
                manager.update(record, listing.remote, step)
            }
            markInstalled(listing, updated)
        }
    }

    /**
     * Runs one install or update as a job: queued until one of the [gate]'s slots is free, then downloading with
     * progress and unpacking. Starting the same addon again while it runs does nothing. When the last running job
     * finishes, the installed list is read again once.
     */
    private fun startJob(key: String, name: String, update: Boolean, retry: () -> Unit, block: suspend ((AddonManager.Step) -> Unit) -> Unit) {
        if (jobs[key]?.active == true) return
        // A new round forgets what the last one finished, but not what it failed.
        if (jobs.values.none { it.active }) jobs.filterValues { it.state == AddonJob.State.DONE }.keys.forEach(::dismiss)
        retries[key] = retry
        message = null
        put(key, AddonJob(name, update))
        scope.launch {
            try {
                gate.withPermit {
                    put(key, AddonJob(name, update, AddonJob.State.DOWNLOADING))
                    var shown = AddonJob(name, update, AddonJob.State.DOWNLOADING)
                    withContext(Dispatchers.IO) {
                        block { step ->
                            val next = when (step) {
                                is AddonManager.Step.Downloading -> shown.copy(state = AddonJob.State.DOWNLOADING, bytes = step.bytes, total = step.total)
                                AddonManager.Step.Unpacking -> shown.copy(state = AddonJob.State.UNPACKING)
                            }
                            // Every 64 KB would redraw the list hundreds of times; a whole percent or 256 KB is enough.
                            val moved = next.state != shown.state || next.fraction?.let { f -> (f * 100).toInt() != ((shown.fraction ?: 0f) * 100).toInt() }
                                ?: (next.bytes - shown.bytes >= 256 * 1024)
                            if (moved) {
                                if (BuildConfig.DEV && next.state != shown.state) DevLog.session("addon ${if (update) "update" else "install"} $name: ${next.state}")
                                shown = next
                                scope.launch(Dispatchers.Main) { if (jobs[key]?.active == true) put(key, next) }
                            }
                        }
                    }
                }
                put(key, (jobs[key] ?: AddonJob(name, update)).copy(state = AddonJob.State.DONE))
                if (BuildConfig.DEV) DevLog.session("addon ${if (update) "update" else "install"} $name: done")
            } catch (e: CancellationException) {
                throw e
            } catch (e: GameRunning) {
                // Nothing went wrong with the addon: its row offers the update again.
                dismiss(key)
            } catch (e: Exception) {
                Timber.w(e, "Addon job $name")
                put(key, (jobs[key] ?: AddonJob(name, update)).copy(state = AddonJob.State.FAILED, error = failure(e)))
            } finally {
                // A read that began before this change would bring back the old state.
                if (reading || jobs.values.none { it.active }) readInstalled()
            }
        }
    }

    private fun put(key: String, job: AddonJob) {
        jobs = jobs + (key to job)
    }

    /** Shows the new state right away; the full refresh after the action fills in the rest. */
    private suspend fun markInstalled(listing: AddonListing, record: app.gamenative.wow.addons.InstalledAddon) = withContext(Dispatchers.Main) {
        val key = keyOf(listing)
        val patch = { l: AddonListing -> if (keyOf(l) == key) l.copy(installed = record, updateAvailable = false) else l }
        browseCache.patch(patch)
        listings = listings.map(patch)
        selected = selected?.let(patch)
    }

    fun remove(listing: AddonListing) = act(context.getString(R.string.fw_addon_removing, listing.remote.name)) { listing.installed?.let { manager.remove(it) } }

    /** Starts an update for every addon with one, from the versions the installed list already fetched. */
    fun updateAll() {
        installed.orEmpty().filter { it.updateAvailable && it.installed != null }.forEach { update(it) }
    }

    /** Opens Browse on CurseForge, searching for [listing]'s name, so the player can pick the project it belongs to. */
    fun findOnCurseForge(listing: AddonListing) {
        if (!curseForgeEnabled) return
        linking = listing
        category = null
        query = listing.remote.name
        mode = Mode.BROWSE
        selected = null
        message = context.getString(R.string.fw_addon_pick_project, listing.remote.name)
        load()
    }

    /** Links [listing] to the CurseForge project suggested for it. */
    fun acceptSuggestion(listing: AddonListing) {
        val record = listing.installed ?: return
        val suggestion = record.suggestion ?: return
        act(context.getString(R.string.fw_addon_linking, record.name)) { manager.linkTo(record, SourceRef(ProviderIds.CURSEFORGE, suggestion.projectId)) }
    }

    /** Turns the suggestion for [listing] down for good. */
    fun dismissSuggestion(listing: AddonListing) {
        val record = listing.installed ?: return
        act(context.getString(R.string.fw_addon_dismissing, record.name)) { manager.dismissSuggestion(record) }
    }

    /** Links the addon being linked ([linking]) to [project]'s CurseForge listing and goes back to the installed list. */
    fun linkTo(project: AddonListing) {
        val record = linking?.installed ?: return
        val projectId = project.sourceIds[ProviderIds.CURSEFORGE] ?: return
        switchMode(Mode.INSTALLED)
        act(context.getString(R.string.fw_addon_linking, record.name)) { manager.linkTo(record, SourceRef(ProviderIds.CURSEFORGE, projectId)) }
    }

    fun installFromUrl(url: String) {
        val link = url.trim()
        startJob("url:$link", context.getString(R.string.fw_addon_installing_link), update = false, retry = { installFromUrl(link) }) { step ->
            manager.installFromUrl(link, step)
        }
    }

    /** Installs the addons in a .zip the player picked on the device, copied to the cache first. */
    fun installFromFile(uri: android.net.Uri) {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: "add-on .zip"
        act(context.getString(R.string.fw_addon_installing, name)) {
            val zip = File(context.cacheDir, "addon-import-${System.nanoTime()}.zip")
            try {
                context.contentResolver.openInputStream(uri)?.use { input -> zip.outputStream().use { input.copyTo(it) } }
                    ?: throw java.io.IOException(context.getString(R.string.fw_addon_file_unreadable))
                manager.installFromZip(zip)
            } finally {
                zip.delete()
            }
        }
    }

    private fun act(label: String, block: suspend () -> Unit) {
        if (working != null) return
        working = label
        message = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
                message = context.getString(R.string.fw_addon_action_done, label)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, label)
                message = context.getString(R.string.fw_addon_action_failed, label, failure(e))
            } finally {
                working = null
                readInstalled()
            }
        }
    }

    private fun failure(e: Exception) = when (e) {
        is BundledAddonProtected -> context.getString(R.string.fw_addon_bundled_protected)
        else -> e.message ?: context.getString(R.string.fw_unknown_error)
    }

    /** A read that is still running started before the change that asks for this one, so it is replaced. */
    private fun readInstalled() {
        readJob?.cancel()
        reading = true
        readJob = scope.launch {
            installed = try {
                withContext(Dispatchers.IO) { manager.installed() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Listing installed addons failed")
                installed.orEmpty()
            }
            browseCache.patch(::refreshed)
            if (mode == Mode.INSTALLED) show(installed.orEmpty()) else show(listings.map { l -> refreshed(l) })
            // Not in a finally: a replaced read would end the "reading" of the one that replaced it.
            reading = false
            if (autoUpdateDue) {
                autoUpdateDue = false
                updateByItself()
            }
        }
    }

    private fun refreshed(listing: AddonListing): AddonListing {
        val record = installed?.firstOrNull { it.remote.provider == listing.remote.provider && it.remote.projectId == listing.remote.projectId }
        return listing.copy(installed = record?.installed, updateAvailable = record?.updateAvailable ?: false)
    }
}
