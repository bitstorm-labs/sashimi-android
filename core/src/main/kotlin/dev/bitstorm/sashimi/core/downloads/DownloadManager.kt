package dev.bitstorm.sashimi.core.downloads

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.workDataOf
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ChapterInfo
import dev.bitstorm.sashimi.core.model.EpisodeLetters
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.playback.AndroidCodecCapabilities
import dev.bitstorm.sashimi.core.playback.DeviceProfile
import dev.bitstorm.sashimi.core.playback.DeviceProfileBuilder
import dev.bitstorm.sashimi.core.plex.PlexClient
import dev.bitstorm.sashimi.core.plex.PlexError
import dev.bitstorm.sashimi.core.plex.PlexQueueEntry
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.session.InMemoryRemovedServers
import dev.bitstorm.sashimi.core.session.RemovedServers
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Orchestrates the downloads engine: enqueue/cancel/retry/delete, the max-2
 * concurrency cap, WorkManager scheduling, storage guarding, pending-progress
 * sync, and the actual OkHttp streaming (Range-resumable). The Android analogue
 * of the Swift `DownloadManager` singleton, minus its background-URLSession
 * plumbing (WorkManager owns that here).
 *
 * Concurrency is capped in [promote]: only queued items up to the free slots are
 * ever enqueued, and each finishing worker calls [onWorkFinished] to fill the
 * next slot — no reliance on WorkManager's own (unbounded for CoroutineWorker)
 * scheduling.
 */
class DownloadManager(
    context: Context,
    private val repository: DownloadRepository,
    private val fileManager: DownloadFileManager,
    /**
     * The client for a row's [DownloadedItemEntity.serverId]: a download always
     * talks to the server it came from, never to whichever server is active.
     * Null when that server is gone or signed out.
     */
    private val clientFor: (serverId: String?) -> MediaServerClient?,
    private val networkMonitor: NetworkMonitor,
    /**
     * Emits true once a session is restored. The first sync used to fire
     * eagerly from init, which runs BEFORE SessionManager.restoreSession()
     * completes, so MediaServerClient was still unconfigured and every attempt
     * failed. Nothing retried it, because the only other trigger is a
     * TRANSITION on isOnline and a device that is already online at process
     * start never emits one.
     */
    private val authenticated: StateFlow<Boolean>,
    private val scope: CoroutineScope,
    /** Which transcoded downloads the fixed tier URL produced; see [TierEncodeLedger]. */
    private val tierEncodes: TierEncodeLedger,
    /** Removals to finish if the app was killed before [serverRemoved] could. */
    private val removedServers: RemovedServers = InMemoryRemovedServers(),
    /** What Plex servers are preparing for this device. */
    private val plexEntries: PlexDownloadEntries = PlexDownloadEntries(InMemoryPlexDownloadRecordStore()),
    /** What this device plays by itself; decides what is taken from a Plex server as it is. */
    offlineProfile: () -> DeviceProfile = { DeviceProfileBuilder(AndroidCodecCapabilities(context.applicationContext)).build(NO_CAP) },
    private val nowMillis: () -> Long = System::currentTimeMillis,
    /** "Download over Mobile Data"; see [DownloadNetworkRule]. */
    private val allowsMobileData: StateFlow<Boolean> = MutableStateFlow(true),
    /** "Delete Downloads After Watching"; see [deleteWatched]. */
    private val deletesWatched: StateFlow<Boolean> = MutableStateFlow(false),
    /** For the titles a viewer reads: the notification, and what was deleted. */
    private val episodeLetters: () -> EpisodeLetters = { EpisodeLetters.ENGLISH },
    /** Told what the user removes, so that "Keep next episodes" doesn't download it straight back. */
    private val keepNext: KeepNextEpisodesStore = KeepNextEpisodesStore(InMemoryKeepNextEpisodesPersistence()),
) {
    private val appContext = context.applicationContext
    private val workManager = WorkManager.getInstance(appContext)
    private val promoteMutex = Mutex()
    private val deleting = Mutex()

    private val http = DownloadHttp()
    private val plexState = PlexDownloadState(plexEntries, nowMillis, offlineProfile)

    /** Only a download from a Plex server has a Plex client; one that names no server is Jellyfin's. */
    private fun sourceFor(client: MediaServerClient): DownloadSource =
        if (client is PlexClient) PlexDownloadSource(client, plexState) else JellyfinDownloadSource(client, http)

    private val preparing = PreparingDownloads(scope, ::checkWaiting) { DownloadWakeWorker.schedule(workManager, it, networkType()) }

    /** Those whose server has been asked for a missing poster since the app started. */
    private val askedForPosters: MutableSet<DownloadKey> = ConcurrentHashMap.newKeySet()

    /** Reactive snapshot of every download row for the UI. */
    val downloads: StateFlow<List<DownloadedItemEntity>> =
        repository.downloads.stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val _live = MutableStateFlow<Map<DownloadKey, LiveTransfer>>(emptyMap())

    /** Transfer rate and retry/restart state for in-flight downloads (memory only). */
    val live: StateFlow<Map<DownloadKey, LiveTransfer>> = _live.asStateFlow()

    private fun setLive(
        key: DownloadKey,
        transfer: LiveTransfer?,
    ) {
        _live.update { if (transfer == null) it - key else it + (key to transfer) }
    }

    /**
     * Completed High / Medium / Low downloads made before the tier URL sent a
     * real video bitrate: bad files the UI offers to re-download.
     */
    val needingRedownload: StateFlow<Set<DownloadKey>> =
        combine(repository.downloads, tierEncodes.keys) { rows, fixed ->
            rows.filter { DownloadPolicy.needsRedownload(it, fixed) }.map { it.key }.toSet()
        }.stateIn(scope, SharingStarted.Eagerly, emptySet())

    /** Why no download moves right now, or null when they may. */
    val waiting: StateFlow<DownloadWait?> =
        combine(allowsMobileData, networkMonitor.isOnline, networkMonitor.isFree, DownloadNetworkRule::wait)
            .stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * Nothing of a download may be fetched on this network. Not said of a device that is only offline while mobile
     * data is allowed: what happens then hasn't changed.
     */
    internal fun isHeld(): Boolean = !allowsMobileData.value && !networkMonitor.isFree.value

    private val _leftOut = MutableStateFlow<Set<DownloadKey>>(emptySet())

    /** Finished downloads whose pictures and subtitles wait until the network may be used again. */
    val leftOut: StateFlow<Set<DownloadKey>> = _leftOut.asStateFlow()

    private fun setLeftOut(
        key: DownloadKey,
        isLeftOut: Boolean,
    ) {
        fileManager.setLeftOut(key, isLeftOut)
        _leftOut.update { if (isLeftOut) it + key else it - key }
    }

    private val _deletedAfterWatching =
        MutableSharedFlow<List<String>>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** The titles of downloads that are gone because they were watched, for the person to be told. */
    val deletedAfterWatching: SharedFlow<List<String>> = _deletedAfterWatching.asSharedFlow()

    /** What each open player plays. */
    private val playing = ConcurrentHashMap<Any, DownloadKey>()
    private val syncing = Mutex()

    /** Saved in the order the player says it, and never while a watched download is being deleted. */
    private val savingPositions = Mutex()

    /**
     * One transfer per download at a time; see [cancel]. Like everything the launches below use, it
     * has to be declared above them: they can run before the constructor has finished.
     */
    private val transferLocks = ConcurrentHashMap<DownloadKey, Mutex>()

    /** Done once [recover] has ended, however it ended; [performDownload] waits for it. */
    private val recovery: Job = scope.launch { recover() }

    init {
        // Sync stashed offline progress once a session actually exists, and
        // again whenever connectivity returns.
        scope.launch {
            authenticated.first { it }
            syncPendingProgress()
            deletePreparedVideos()
            fetchMissingPosters()
        }
        scope.launch {
            networkMonitor.isOnline.drop(1).collect { online ->
                if (online) {
                    syncPendingProgress()
                    deletePreparedVideos()
                    checkWaiting(isEveryone = true)
                    promote()
                    fetchMissingPosters()
                }
            }
        }
        scope.launch {
            networkMonitor.isFree.drop(1).collect { if (it && !allowsMobileData.value) goOn() }
        }
        scope.launch {
            allowsMobileData.drop(1).collect {
                updateWork()
                if (!isHeld() && networkMonitor.isOnline.value) goOn()
            }
        }
        scope.launch {
            // What was watched before it is turned on again stays.
            deletesWatched.drop(1).collect { if (!it) forgetWatched() }
        }
    }

    /** Downloads were held, and no longer are. WorkManager would start them again too, but in its own time. */
    private suspend fun goOn() {
        recovery.join()
        checkWaiting(isEveryone = true)
        for (row in repository.all()) {
            val isStarted = row.downloadStatus == DownloadStatus.PREPARING || row.downloadStatus == DownloadStatus.DOWNLOADING
            if (isStarted && !transferLock(row.key).isLocked) {
                fileManager.forgetFailures(row.key)
                enqueueWork(row.key, ExistingWorkPolicy.REPLACE)
            }
        }
        promote()
        fetchMissingPosters()
    }

    private fun networkType(): NetworkType = if (allowsMobileData.value) NetworkType.CONNECTED else NetworkType.UNMETERED

    /** Has WorkManager wait for the network the setting now asks for. It doesn't interrupt what is running. */
    private suspend fun updateWork() =
        withContext(Dispatchers.IO) {
            recovery.join()
            runCatchingCancellable {
                val wanted = networkType()
                val requests =
                    repository.all().filter { it.isActive }.associate { row ->
                        DownloadWorker.uniqueName(row.key) to { workRequest(row.key) }
                    } + (DownloadWakeWorker.NAME to { DownloadWakeWorker.request(wanted) })
                for ((name, request) in requests) {
                    workManager
                        .getWorkInfosForUniqueWork(name)
                        .get()
                        .filter { !it.state.isFinished && it.constraints.requiredNetworkType != wanted }
                        .forEach { workManager.updateWork(request().setId(it.id).build()).get() }
                }
            }
        }

    /** Every download row, for callers that need a one-shot read rather than the flow. */
    suspend fun allDownloads(): List<DownloadedItemEntity> = repository.all()

    /** Bytes actually consumed on disk by downloads, independent of the database. */
    fun bytesOnDisk(): Long = runCatchingCancellable { fileManager.totalSize() }.getOrDefault(0)

    /**
     * Sync anything stashed while offline. Called on app foreground as well as
     * from init, because isOnline only fires on a TRANSITION: a device that was
     * already online when the process started never emits, so foregrounding is
     * the reliable second chance.
     */
    fun syncNow() {
        scope.launch {
            if (authenticated.value) syncPendingProgress()
        }
    }

    // MARK: - Enqueue

    /** Queues [item] from the saved server [serverId] (the active one, or the title's own). */
    fun enqueueDownload(
        item: BaseItemDto,
        quality: DownloadQuality,
        serverId: String?,
    ) {
        scope.launch {
            forgetRefusals(setOf(serverId))
            insertQueued(item, quality, serverId)
            promote()
        }
    }

    /**
     * Queues every item in [items] (a season, a whole series) at one quality,
     * skipping any already downloaded, queued or downloading. [byKeepNext]:
     * "Keep next episodes" queues them, not the user.
     */
    fun enqueueDownloads(
        items: List<BaseItemDto>,
        quality: DownloadQuality,
        serverId: String?,
        byKeepNext: Boolean = false,
    ) {
        scope.launch {
            forgetRefusals(setOf(serverId))
            items.forEach { insertQueued(it, quality, serverId, byKeepNext) }
            promote()
        }
    }

    /**
     * The user asked for these and they are here already, maybe because "Keep next episodes" queued them: they are
     * the user's now, and stay once watched.
     */
    fun noteByHand(keys: List<DownloadKey>) {
        scope.launch { keys.forEach { repository.noteByHand(it) } }
    }

    /**
     * Whether Original can be had for a title: this device plays the file by itself, or a Plex server can make it
     * into one that it does without touching the picture. Fails closed.
     */
    suspend fun offersOriginal(
        client: MediaServerClient,
        itemId: String,
    ): Boolean =
        runCatchingCancellable {
            val source = client.getPlaybackInfo(itemId).mediaSources?.firstOrNull()
            when {
                source == null -> false
                client.pinned() is PlexClient -> plexState.player.playsPicture(source)
                // Real device capabilities: the static allowlist alone
                // offered AC-3 "Original" downloads on devices with no
                // AC-3 decoder, producing a large unplayable file.
                else -> DeviceMediaCompatibility.canDirectPlayOnDevice(source, codecs = AndroidCodecCapabilities())
            }
        }.getOrDefault(false)

    /**
     * The subtitles to choose one from, for a title a Plex server would have to convert: only one fits. Null when
     * there is nothing to ask, as with a file that comes with all of its own.
     */
    suspend fun subtitlesToChoose(
        client: MediaServerClient,
        itemId: String,
    ): DownloadSubtitleChoices? =
        runCatchingCancellable {
            val plex = client.pinned() as? PlexClient ?: return null
            val (file, subtitles) = plex.downloads.subtitlesToChoose(itemId) ?: return null
            val source = plex.getPlaybackInfo(itemId).mediaSources?.firstOrNull()
            DownloadSubtitleChoices(file, subtitles, isAskedForOriginal = source == null || !plexState.player.playsFile(source))
        }.getOrNull()

    private suspend fun insertQueued(
        item: BaseItemDto,
        quality: DownloadQuality,
        serverId: String?,
        byKeepNext: Boolean = false,
    ) {
        val key = DownloadKey.of(serverId, item.id)
        if (!byKeepNext) keepNext.clearRemoved(key.serverId, key.itemId)
        val existing = repository.get(key)
        // It only queues what has no download, so this one came in meanwhile.
        if (byKeepNext && existing != null) return
        if (DownloadPolicy.isDuplicate(existing)) {
            repository.noteByHand(key)
            return
        }
        // A re-enqueue at a different quality must not resume onto the old
        // partial (different encoding) — drop it so the download restarts clean.
        if (DownloadPolicy.shouldDeletePartialOnReenqueue(existing, quality) && ownsDirectory(key)) {
            fileManager.partialFile(key).delete()
        }
        if (ownsDirectory(key)) fileManager.forgetFailures(key)
        val queued = DownloadRecords.queued(item, quality, serverId, now = System.currentTimeMillis(), byKeepNext).orRefused()
        repository.upsert(
            // Where a failed one was watched to before is told first; see [queueAgain].
            existing?.takeIf { it.pendingProgressSync }?.let {
                queued.copy(localPositionTicks = it.localPositionTicks, pendingProgressSync = true)
            } ?: queued,
        )
    }

    /** A row about to be queued, or a failed one when its item id could not name a directory. */
    private fun DownloadedItemEntity.orRefused(): DownloadedItemEntity =
        if (DownloadLayout.isPlainItemId(itemId)) {
            this
        } else {
            copy(status = DownloadStatus.FAILED.wireName, errorMessage = DownloadError.Reason.UNUSABLE_ID.stored)
        }

    /** False when [key]'s item id isn't a plain one and another download's maps to the same directory. */
    private suspend fun ownsDirectory(key: DownloadKey): Boolean =
        DownloadLayout.isPlainItemId(key.itemId) ||
            repository.all().none { it.key != key && DownloadLayout.itemPath(it.key) == DownloadLayout.itemPath(key) }

    // MARK: - Cancel / delete / retry

    /**
     * The user removes the download: row, files and ledger entry. The returned job ends
     * once the files are gone.
     *
     * `cancelUniqueWork` only asks the worker to stop. A worker that has not
     * noticed yet (mid-read, or already in [finalize]) used to recreate the
     * directory after this wiped it and re-add the ledger key, leaving orphaned
     * bytes. So the row goes first (the list updates at once), and the files
     * are wiped under the transfer's lock, after the worker has let go.
     */
    fun cancel(key: DownloadKey): Job =
        scope.launch {
            repository.get(key)?.seriesId?.let { keepNext.noteRemoved(key.serverId, it, key.itemId) }
            removeFiles(key, removeRow(key))
        }

    /** The half of [cancel] that never waits for a worker. Returns the row's dateAdded, for [removeFiles]. */
    private suspend fun removeRow(key: DownloadKey): Long? {
        val cancelled = repository.get(key)
        workManager.cancelUniqueWork(DownloadWorker.uniqueName(key))
        preparing.forget(key)
        setLive(key, null)
        repository.delete(key)
        tierEncodes.unmark(key)
        return cancelled?.dateAdded
    }

    private suspend fun removeFiles(
        key: DownloadKey,
        deletedDateAdded: Long?,
    ) {
        wipeOnceIdle(key, deletedDateAdded)
        // A download whose schema-3 directory could not be moved still owns
        // it; drop it too, unless another server's row has the same item id.
        if (repository.all().none { it.itemId == key.itemId }) fileManager.deleteLegacyItemDirectory(key.itemId)
        deletePreparedVideos()
        promote()
    }

    /**
     * The user removed [serverId], or signed out of it. Its finished downloads stay;
     * the others could never finish, because signing in again makes a new server.
     *
     * Returns once their rows are gone, so nothing of them can be saved as finished
     * any more. The files follow as each worker lets go, and what the server had prepared for them,
     * which only [client], made with the sign-in that is gone from here, can still delete.
     */
    suspend fun serverRemoved(
        serverId: String,
        client: MediaServerClient? = null,
    ) {
        keepNext.removeServer(serverId)
        val cancelled =
            repository
                .all()
                .filter { it.serverId == serverId && !it.isComplete }
                .map { it.key to removeRow(it.key) }
        // Nor can anybody be told any more how far those were watched.
        repository.all().filter { it.serverId == serverId && it.pendingProgressSync }.forEach { settled(it) }
        removedServers.done(serverId)
        val wipes = cancelled.map { (key, dateAdded) -> scope.launch { removeFiles(key, dateAdded) } }
        scope.launch {
            wipes.joinAll()
            if (client is PlexClient) deletePreparedVideos(serverId, client)
            plexEntries.forget(serverId)
        }
    }

    /**
     * Removes what is left of a deleted download once its worker has let go. A
     * finishing worker may have written the row back; a newer row (the user
     * queued it again meanwhile, so not [deletedDateAdded]) is left alone, but
     * not the old run's partial: the new run may be at another quality, and would
     * resume by appending its bytes to that file. At worst this costs the new
     * run a resume.
     */
    private suspend fun wipeOnceIdle(
        key: DownloadKey,
        deletedDateAdded: Long?,
    ) = transferLock(key).withLock {
        val now = repository.get(key)
        if (now == null || now.dateAdded == deletedDateAdded) {
            repository.delete(key)
            _leftOut.update { it - key }
            tierEncodes.unmark(key)
            preparing.forget(key)
            plexEntries.end(key)
            if (ownsDirectory(key)) fileManager.deleteItemDirectory(key)
        } else if (ownsDirectory(key)) {
            fileManager.partialFile(key).delete()
        }
    }

    private fun transferLock(key: DownloadKey): Mutex = transferLocks.getOrPut(key) { Mutex() }

    /** Cancel and delete are the same operation (Swift semantics): wipe files + row. */
    fun delete(key: DownloadKey) = cancel(key)

    /** "Keep next episodes" clears a watched one, unless the user asked for it by now. */
    fun deleteForKeepNext(key: DownloadKey): Job =
        scope.launch {
            if (repository.get(key)?.queuedByKeepNext != false) removeFiles(key, removeRow(key))
        }

    fun retry(key: DownloadKey) {
        scope.launch {
            forgetRefusals(setOf(key.serverId))
            queueAgain(key)
        }
    }

    private suspend fun queueAgain(key: DownloadKey) {
        val row = repository.get(key) ?: return
        if (ownsDirectory(key)) {
            fileManager.partialFile(key).delete()
            fileManager.forgetFailures(key)
        }
        preparing.forget(key)
        plexEntries.startOver(key)
        repository.upsert(
            row
                .copy(
                    // To be watched again, unless its server doesn't know yet that it was: then it is told first.
                    localPositionTicks =
                        if (row.pendingProgressSync) row.localPositionTicks else WatchedDownload.resumeTicks(row, row.localPositionTicks),
                    status = DownloadStatus.QUEUED.wireName,
                    progress = 0.0,
                    downloadedBytes = 0,
                    errorMessage = null,
                ).orRefused(),
        )
        promote()
    }

    /** The person asked for it now, so a no from a moment ago isn't the answer. Once for all that is asked for together. */
    private fun forgetRefusals(serverIds: Set<String?>) = serverIds.forEach { (clientFor(it) as? PlexClient)?.downloads?.forgetRefusals() }

    /**
     * Fetches a pre-fix transcoded download again at the same quality. The old
     * file stays on disk until the new one replaces it in [finalize], but the
     * row is no longer COMPLETED, so it is not playable in the meantime.
     */
    fun redownload(key: DownloadKey) {
        scope.launch {
            val row = repository.get(key) ?: return@launch
            if (DownloadPolicy.needsRedownload(row, tierEncodes.keys.value)) retry(key)
        }
    }

    fun redownloadAll() {
        needingRedownload.value.forEach(::redownload)
    }

    fun retryAllFailed() {
        scope.launch {
            val failed = repository.all().filter { it.downloadStatus == DownloadStatus.FAILED }.map { it.key }
            forgetRefusals(failed.map { it.serverId }.toSet())
            failed.forEach { queueAgain(it) }
        }
    }

    /**
     * Removes every download; the returned job ends once the files are gone.
     * As in [cancel], a worker that has not noticed yet (saving its artwork,
     * say) would otherwise recreate its directory after the wipe and leave
     * bytes no row owns. The sweep between the two frees the space at once,
     * and takes directories that never had a row. "Keep next episodes" is
     * turned off for every show, as on Apple.
     */
    fun deleteAll(): Job =
        scope.launch {
            keepNext.removeAll()
            workManager.cancelAllWorkByTag(DownloadWorker.TAG)
            val deleted = repository.all()
            _live.value = emptyMap()
            _leftOut.value = emptySet()
            repository.deleteAll()
            tierEncodes.clear()
            reconcileOrphanedFiles()
            deleted.forEach { wipeOnceIdle(it.key, it.dateAdded) }
            deletePreparedVideos()
        }

    // MARK: - Scheduling

    /**
     * Re-run any orphaned in-flight rows after a process restart, bring
     * schema-3 directories into the current layout, then sweep orphans. Must
     * never wait for a download: they wait for this (see [performDownload]).
     */
    private suspend fun recover() {
        runCatchingCancellable { removedServers.pending().forEach { serverRemoved(it) } }
        val rows = repository.all()
        rows.filter { it.isActive }.forEach {
            // Work enqueued before #86 is named by item id alone. Cancel it so it
            // cannot run beside the re-keyed work promote() enqueues below.
            workManager.cancelUniqueWork(DownloadWorker.legacyUniqueName(it.itemId))
        }
        rows
            .filter { it.downloadStatus == DownloadStatus.PREPARING || it.downloadStatus == DownloadStatus.DOWNLOADING }
            .forEach { repository.updateStatus(it.key, DownloadStatus.QUEUED) }
        relocateLegacyDirectories(rows)
        _leftOut.value = rows.filter { it.isComplete && fileManager.isLeftOut(it.key) }.map { it.key }.toSet()
        markMissingFilesFailed(rows)
        reconcileOrphanedFiles()
        promote()
    }

    /**
     * A finished download whose video is gone becomes a failed one the user can
     * retry. A restore from a backup made before the download database was kept
     * out of backups brings rows back without their files (downloads/ never
     * travels), and those used to sit in the list as finished but unplayable.
     * The row stays: the list is never dropped, only told the truth.
     */
    private suspend fun markMissingFilesFailed(rows: List<DownloadedItemEntity>) {
        runCatchingCancellable {
            rows
                .filter { it.isComplete }
                .filter { row -> row.videoFileName?.let { fileManager.localFile(row.key, it) } == null }
                .forEach { repository.updateStatus(it.key, DownloadStatus.FAILED, DownloadError.Reason.MISSING_FILE.stored) }
        }
    }

    /**
     * Moves schema-3 `downloads/{itemId}/` directories to
     * `downloads/servers/{serverId}/{itemId}/`. Idempotent: once moved there is
     * nothing left to move. A failed move leaves the directory where it was,
     * and [DownloadFileManager.localFile] still reads it from there.
     */
    private fun relocateLegacyDirectories(rows: List<DownloadedItemEntity>) {
        runCatchingCancellable {
            val legacy = fileManager.legacyDirectoriesOnDisk()
            if (legacy.isEmpty()) return
            fileManager.relocate(DownloadLayout.relocations(rows, legacy, fileManager.itemPathsOnDisk()))
        }
    }

    /**
     * Delete media on disk that no longer has a database row.
     *
     * The database is built with fallbackToDestructiveMigration, so a schema
     * bump drops every row while leaving filesDir/downloads/ untouched. Nothing
     * reconciled the two, so the user's offline library silently vanished from
     * the UI while the bytes stayed on disk -- and the Downloads tab returns its
     * empty state BEFORE rendering "Delete All", so there was no way to reclaim
     * the space from inside the app.
     *
     * Deleting is the right resolution rather than adopting the directories
     * back: without a row there is no title, no runtime and no source metadata,
     * so an adopted entry could not be presented or played.
     *
     * Runs after [relocateLegacyDirectories], against both layouts; see
     * [DownloadLayout.orphans] for what counts as owned.
     */
    private suspend fun reconcileOrphanedFiles() {
        runCatchingCancellable {
            // Disk first, rows second: a download queued meanwhile writes its row
            // before any file, so every directory listed here has its row in the
            // read below and cannot be mistaken for an orphan.
            val legacy = fileManager.legacyDirectoriesOnDisk()
            val current = fileManager.itemPathsOnDisk()
            DownloadLayout.orphans(repository.all(), legacy, current).forEach(fileManager::deleteRelative)
        }
    }

    /** Called by a finishing worker so the freed slot is refilled. */
    suspend fun onWorkFinished() = promote()

    private suspend fun promote() {
        promoteMutex.withLock {
            // Queued by a version that didn't check: too long an id makes enqueueWork throw.
            repository
                .all()
                .filter { it.downloadStatus == DownloadStatus.QUEUED && !DownloadLayout.isPlainItemId(it.itemId) }
                .forEach { repository.updateStatus(it.key, DownloadStatus.FAILED, DownloadError.Reason.UNUSABLE_ID.stored) }
            // One the server is still preparing takes no place: there is nothing to do for it.
            val items = repository.all().filterNot { it.downloadStatus == DownloadStatus.QUEUED && it.key in preparing }
            val running =
                items
                    .filter {
                        it.downloadStatus == DownloadStatus.PREPARING || it.downloadStatus == DownloadStatus.DOWNLOADING
                    }.map { it.key }
                    .toSet()
            val toStart = DownloadPolicy.nextToStart(items, running)
            for (key in toStart) {
                if (!StorageAccounting.hasRoomToDownload(fileManager.availableDiskSpace())) {
                    repository.updateStatus(key, DownloadStatus.FAILED, DownloadError.Reason.NOT_ENOUGH_SPACE.stored)
                    continue
                }
                repository.updateStatus(key, DownloadStatus.PREPARING)
                enqueueWork(key)
            }
        }
    }

    private fun enqueueWork(
        key: DownloadKey,
        policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP,
    ) {
        workManager.enqueueUniqueWork(DownloadWorker.uniqueName(key), policy, workRequest(key).build())
    }

    private fun workRequest(key: DownloadKey): OneTimeWorkRequest.Builder {
        val networkType = networkType()
        val request =
            OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(workDataOf(DownloadWorker.KEY_ITEM_ID to key.itemId, DownloadWorker.KEY_SERVER_ID to key.serverId))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(networkType).build())
                .addTag(DownloadWorker.TAG)
                .addTag(DownloadWorker.itemTag(key))
        // On mobile data that Android calls unmetered it is started, and held here. Not twice as long after each time:
        // that would be hours before it notices a Wi-Fi.
        if (networkType == NetworkType.UNMETERED) {
            request.setBackoffCriteria(BackoffPolicy.LINEAR, WorkRequest.DEFAULT_BACKOFF_DELAY_MILLIS, TimeUnit.MILLISECONDS)
        }
        return request
    }

    // MARK: - Download execution (invoked by DownloadWorker)

    suspend fun performDownload(
        key: DownloadKey,
        isStopped: () -> Boolean,
        onProgress: suspend (title: String, percent: Int) -> Unit = { _, _ -> },
    ): androidx.work.ListenableWorker.Result {
        // WorkManager may have started the process for this download, with
        // recovery still working from the rows it read first: a result written
        // now would be put back in the queue, and the download started again.
        // Before the lock, so that a cancel never waits for recovery.
        recovery.join()
        // Held for the whole transfer: a cancel waits for it before wiping the
        // files, and a re-queued download cannot write the same partial at once.
        return transferLock(key).withLock {
            // Counted here: WorkManager's own number also goes up each time the download is stopped or held.
            transfer(key, isStopped, withContext(Dispatchers.IO) { fileManager.failures(key) }, onProgress)
        }
    }

    /** Left as it is, with what has arrived, until [goOn] or WorkManager starts it again. */
    private suspend fun hold(
        key: DownloadKey,
        row: DownloadedItemEntity,
    ): androidx.work.ListenableWorker.Result {
        setLive(key, null)
        if (!stillWanted(key, row)) {
            return androidx.work.ListenableWorker.Result
                .success()
        }
        repository.updateStatus(key, DownloadStatus.PREPARING)
        return androidx.work.ListenableWorker.Result
            .retry()
    }

    private suspend fun transfer(
        key: DownloadKey,
        isStopped: () -> Boolean,
        failures: Int,
        onProgress: suspend (title: String, percent: Int) -> Unit,
    ): androidx.work.ListenableWorker.Result =
        withContext(Dispatchers.IO) {
            val itemId = key.itemId
            val row =
                repository.get(key) ?: return@withContext androidx.work.ListenableWorker.Result
                    .success()
            if (isHeld()) return@withContext hold(key, row)
            val notifyTitle = row.displayTitle(episodeLetters())

            // Cancelled and queued again while this run was still going: the row
            // under this key is the new run's, so this one must not mark it. A
            // queued row marked downloading or failed here was never started.
            suspend fun failThisRun(error: DownloadError) {
                if (stillWanted(key, row)) return fail(key, error)
                setLive(key, null)
                onWorkFinished()
            }

            val client = clientFor(row.serverId)
            if (client == null) {
                failThisRun(DownloadError.Reason.SIGNED_OUT)
                return@withContext androidx.work.ListenableWorker.Result
                    .failure()
            }
            val source = sourceFor(client)

            try {
                val step = source.next(row)
                if (step is DownloadStep.Later) {
                    waitForServer(key, row, step)
                    onWorkFinished()
                    return@withContext androidx.work.ListenableWorker.Result
                        .success()
                }
                step as DownloadStep.Fetch
                val quality = step.quality
                if (quality != row.downloadQuality) {
                    // Said as it is: this title can't be had as it was asked for.
                    repository.get(key)?.takeIf { it.dateAdded == row.dateAdded }?.let {
                        repository.upsert(it.copy(quality = quality.wireName))
                    }
                }
                step.origin?.let { fileManager.keepPartialOnlyOf(key, it) }
                val partial = fileManager.partialFile(key)
                val restarting = !step.canResume && partial.exists() && partial.length() > 0
                if (restarting) partial.delete()
                val startOffset = if (partial.exists()) partial.length() else 0L
                setLive(
                    key,
                    LiveTransfer(
                        phase =
                            when {
                                restarting -> DownloadPhase.RESTARTING
                                failures > 0 -> DownloadPhase.RETRYING
                                else -> null
                            },
                    ),
                )
                val estimatedTotal = step.estimatedTotal()
                val rate = TransferRate()
                repository.updateProgress(
                    key,
                    DownloadStatus.DOWNLOADING,
                    if (restarting) 0.0 else row.progress,
                    startOffset,
                    if (restarting) estimatedTotal ?: 0 else row.totalBytes,
                )
                step.open(startOffset).use { response ->
                    if (!response.isSuccessful) {
                        when (DownloadResponses.failure(response.code, response.header("Content-Range"), startOffset)) {
                            DownloadResponses.Failure.ALREADY_COMPLETE -> {
                                // The partial is the whole file (the worker died
                                // after the last byte, before the rename).
                                setLive(key, null)
                                if (stillWanted(key, row)) finalize(row, partial, source, step.videoName)
                                onWorkFinished()
                                return@withContext androidx.work.ListenableWorker.Result
                                    .success()
                            }
                            DownloadResponses.Failure.BAD_RANGE -> {
                                // The partial no longer matches the server's file:
                                // a retry must start from byte 0.
                                partial.delete()
                                failThisRun(DownloadError.ServerError(response.code))
                            }
                            DownloadResponses.Failure.SIGNED_OUT -> failThisRun(DownloadError.Reason.SIGNED_OUT)
                            DownloadResponses.Failure.FORBIDDEN -> failThisRun(DownloadError.Reason.FORBIDDEN)
                            DownloadResponses.Failure.OTHER -> failThisRun(DownloadError.ServerError(response.code))
                        }
                        return@withContext androidx.work.ListenableWorker.Result
                            .failure()
                    }
                    val resumed = response.code == 206
                    val body =
                        response.body ?: run {
                            failThisRun(DownloadError.Reason.EMPTY_RESPONSE)
                            return@withContext androidx.work.ListenableWorker.Result
                                .failure()
                        }
                    // Total = already-on-disk (if resumed) + reported remaining; -1 when unknown.
                    val reported = body.contentLength()
                    val total =
                        if (reported < 0) {
                            -1L
                        } else if (resumed) {
                            startOffset + reported
                        } else {
                            reported
                        }

                    val append = resumed && startOffset > 0
                    var written = if (append) startOffset else 0L
                    var lastPersist = 0L

                    body.byteStream().use { input ->
                        java.io.FileOutputStream(partial, append).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                if (isStopped()) {
                                    // Leave the partial file for a later Range resume.
                                    return@withContext androidx.work.ListenableWorker.Result
                                        .retry()
                                }
                                if (isHeld()) return@withContext hold(key, row)
                                val read = input.read(buffer)
                                if (read < 0) break
                                try {
                                    output.write(buffer, 0, read)
                                } catch (e: java.io.IOException) {
                                    throw DownloadNotWritten(e)
                                }
                                written += read
                                val now = System.currentTimeMillis()
                                if (now - lastPersist >= PROGRESS_PERSIST_MS) {
                                    lastPersist = now
                                    if (!stillWanted(key, row)) {
                                        setLive(key, null)
                                        return@withContext androidx.work.ListenableWorker.Result
                                            .success()
                                    }
                                    // A transcode has no Content-Length: estimate
                                    // from the tier and runtime rather than leave
                                    // the bar indeterminate for the whole encode.
                                    val snapshot = DownloadProgress.snapshot(written, total, estimatedTotal)
                                    val fraction = snapshot?.fraction ?: PROGRESS_UNKNOWN
                                    repository.updateProgress(key, DownloadStatus.DOWNLOADING, fraction, written, snapshot?.totalBytes ?: 0)
                                    val thisAttempt = written - (if (append) startOffset else 0)
                                    val phase = _live.value[key]?.phase?.takeIf { thisAttempt < PHASE_CLEAR_BYTES }
                                    setLive(
                                        key,
                                        LiveTransfer(rate.sample(written, now), phase, hasRealSize = snapshot?.isEstimate == false),
                                    )
                                    onProgress(notifyTitle, if (fraction >= 0) (fraction * 100).toInt() else -1)
                                }
                            }
                        }
                    }

                    // Over HTTP/2 a file cut short ends like a whole one.
                    if (written < total) throw java.io.IOException("The file ended early")

                    // An empty 200 (a conversion that died before its first byte, say)
                    // used to be saved as a finished, unplayable download.
                    if (written == 0L) {
                        failThisRun(DownloadError.Reason.EMPTY_FILE)
                        return@withContext androidx.work.ListenableWorker.Result
                            .failure()
                    }

                    // Recorded only when every byte came from this request, or the
                    // tier is a file that can be resumed. A resumed transcode (not
                    // something Jellyfin does, but not ours to assume) could begin
                    // with bytes the old URL made.
                    setLive(key, null)
                    // Cancelled while the last bytes arrived: write nothing back.
                    if (stillWanted(key, row)) {
                        if (quality != DownloadQuality.ORIGINAL && (!append || step.canResume)) tierEncodes.mark(key)
                        finalize(row, partial, source, step.videoName)
                    }
                    onWorkFinished()
                    androidx.work.ListenableWorker.Result
                        .success()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val failure = if (isStopped()) null else source.failure(e)
                when {
                    failure == null ->
                        androidx.work.ListenableWorker.Result
                            .retry()
                    !stillWanted(key, row) -> {
                        setLive(key, null)
                        androidx.work.ListenableWorker.Result
                            .success()
                    }
                    // The Wi-Fi went, and the connection with it.
                    failure is DownloadFailure.Passing && isHeld() -> hold(key, row)
                    // A dropped connection or a timeout mid-download is worth
                    // another go before it becomes a red "failed" row; the row
                    // stays in flight (and keeps its slot) while WorkManager
                    // backs off, and reads "Retrying…" when it runs again.
                    failure is DownloadFailure.Passing && failures < MAX_NETWORK_RETRIES -> {
                        fileManager.addFailure(key)
                        setLive(key, LiveTransfer(phase = DownloadPhase.RETRYING))
                        repository.updateStatus(key, DownloadStatus.PREPARING)
                        androidx.work.ListenableWorker.Result
                            .retry()
                    }
                    failure is DownloadFailure.AskAgain -> {
                        waitForServer(key, row, DownloadStep.Later(waitMs = SOON_MS, DownloadPhase.PREPARING_ON_SERVER))
                        onWorkFinished()
                        androidx.work.ListenableWorker.Result
                            .success()
                    }
                    else -> {
                        failThisRun(
                            when (failure) {
                                is DownloadFailure.Passing -> failure.error
                                is DownloadFailure.Lasting -> failure.error
                                DownloadFailure.AskAgain -> DownloadError.Reason.FAILED
                            },
                        )
                        androidx.work.ListenableWorker.Result
                            .failure()
                    }
                }
            }
        }

    // MARK: - Waiting for a server that prepares

    /**
     * Back in the queue, with no worker and none of the places, until the server is ready. A Plex server can take
     * hours for a film, and prepares others meanwhile.
     */
    private suspend fun waitForServer(
        key: DownloadKey,
        row: DownloadedItemEntity,
        step: DownloadStep.Later,
    ) {
        if (!stillWanted(key, row)) return setLive(key, null)
        fileManager.forgetFailures(key)
        preparing.wait(key, step.waitMs)
        setLive(key, LiveTransfer(phase = step.phase))
        repository.updateStatus(key, DownloadStatus.QUEUED)
    }

    /**
     * Asks about the videos whose time has come, or with [isEveryone] about all, and starts the ones that are ready.
     * True while there are more to wait for.
     */
    suspend fun checkWaiting(isEveryone: Boolean = false): Boolean {
        recovery.join()
        // It is asked when the network may be used again, and its time with the server goes on.
        if (isHeld()) return preparing.isNotEmpty()
        val added = repository.all().associate { it.key to it.dateAdded }
        for (key in preparing.due(isEveryone).sortedBy { added[it] }) {
            transferLock(key).withLock { check(key) }
        }
        promote()
        return preparing.isNotEmpty()
    }

    /** Woken by Android. True while there is something it may have to be woken for again. */
    internal suspend fun wakeUp(): Boolean {
        checkWaiting(isEveryone = true)
        // One the server has work for, which is only starting after the app was ended, doesn't wait yet and soon may.
        val isMoreComing =
            repository.all().any {
                it.isActive && it.downloadStatus != DownloadStatus.DOWNLOADING && plexEntries.waitedSince(it.key) != null
            }
        return !preparing.mayStopWaking(isMoreComing)
    }

    private suspend fun check(key: DownloadKey) {
        val row = repository.get(key)?.takeIf { it.downloadStatus == DownloadStatus.QUEUED } ?: return preparing.forget(key)
        val client = clientFor(row.serverId) ?: return fail(key, DownloadError.Reason.SIGNED_OUT)
        val source = sourceFor(client)
        try {
            when (val step = source.next(row, isCheck = true)) {
                is DownloadStep.Later -> waitForServer(key, row, step)
                // Its worker asks again, and fetches it.
                is DownloadStep.Fetch -> {
                    preparing.forget(key)
                    setLive(key, null)
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            when (val failure = source.failure(e)) {
                is DownloadFailure.Lasting -> if (stillWanted(key, row)) fail(key, failure.error) else setLive(key, null)
                // The server goes on without us, but nobody waits for ever. This device's own time offline is no answer.
                else -> {
                    val error = source.outOfPatience(key).takeIf { networkMonitor.isOnline.value && !isHeld() }
                    if (error != null && stillWanted(key, row)) fail(key, error) else preparing.wait(key, UNREACHABLE_WAIT_MS)
                }
            }
        }
    }

    /**
     * Once each time the app runs, for finished downloads without one: the server may have it by now. And all of what
     * was left out because the network might not be used.
     */
    private suspend fun fetchMissingPosters() =
        withContext(Dispatchers.IO) {
            recovery.join()
            for (row in repository.all().filter { it.isComplete }) {
                val key = row.key

                fun isLacking() = key !in askedForPosters && missingPosters(row, fileManager).isNotEmpty()
                if (!fileManager.isLeftOut(key) && !isLacking()) continue
                val source = sourceFor(clientFor(row.serverId) ?: continue)
                // Held as for a transfer: whoever deletes the download meanwhile waits, and then deletes these too.
                transferLock(key).withLock {
                    when {
                        isHeld() || !stillWanted(key, row) -> Unit
                        fileManager.isLeftOut(key) -> fetchLeftOut(row, source)
                        isLacking() -> if (source.saveMissingPosters(row, fileManager) { !isHeld() }) askedForPosters += key
                    }
                }
            }
        }

    /** Asked before each file, and remembers a no: the network may be free again by the time the rest is done. */
    private inner class MayFetch : () -> Boolean {
        var saidNo = false
            private set

        override fun invoke(): Boolean = !isHeld().also { if (it) saidNo = true }
    }

    private suspend fun fetchLeftOut(
        row: DownloadedItemEntity,
        source: DownloadSource,
    ) {
        val key = row.key
        val mayFetch = MayFetch()
        source.savePictures(row, fileManager, mayFetch)
        val subtitles = source.saveSubtitles(row, row.videoFileName.orEmpty(), mayFetch) { fileManager.subtitleFile(key, it) }
        if (mayFetch() && stillWanted(key, row)) saveChapters(key, source.chapters(row.itemId))
        // Interrupted, or no answer: again another time.
        if (subtitles == null || mayFetch.saidNo || !stillWanted(key, row)) return
        repository.saveSubtitles(key, subtitles)
        setLeftOut(key, false)
        endPreparing(key)
    }

    /** The download is over, so the server needn't keep a video for it, nor one it had to prepare again. */
    private fun endPreparing(key: DownloadKey) {
        plexEntries.end(key)
        if (plexEntries.done().isNotEmpty()) scope.launch { deletePreparedVideos() }
    }

    /** Best effort, one at a time: what is left is tried again when the app starts or is back online. */
    private suspend fun deletePreparedVideos() {
        plexEntries.done().map { it.serverId }.distinct().forEach { serverId ->
            (clientFor(serverId) as? PlexClient)?.let { deletePreparedVideos(serverId, it) }
        }
    }

    private suspend fun deletePreparedVideos(
        serverId: String,
        client: PlexClient,
    ) = deleting.withLock {
        for (entry in plexEntries.done().filter { it.serverId == serverId }) {
            try {
                client.downloads.remove(PlexQueueEntry(entry.queue, entry.item))
            } catch (_: PlexError.Network) {
                return@withLock
            } catch (_: PlexError.Unauthorized) {
                return@withLock
            } catch (_: PlexError) {
                // Refused: it would be the next time too. The server drops what nobody fetches.
            }
            plexEntries.deleted(entry)
        }
    }

    /** False once [row]'s download was cancelled (its row deleted, or replaced by a new queueing). */
    private suspend fun stillWanted(
        key: DownloadKey,
        row: DownloadedItemEntity,
    ): Boolean = repository.get(key)?.dateAdded == row.dateAdded

    /**
     * Saves the finished transfer of [started], the row as this run found it.
     * The title can be cancelled and queued again while the artwork and
     * subtitles are fetched, so each write first checks the row is still that one.
     */
    private suspend fun finalize(
        started: DownloadedItemEntity,
        partial: File,
        source: DownloadSource,
        videoName: String,
    ) {
        val key = started.key
        val target = fileManager.videoFile(key, videoName)
        // A failed move used to be ignored and the row marked finished with no
        // playable file behind it.
        if (!DownloadFileManager.promote(partial, target)) {
            // Not fail(): the caller still runs onWorkFinished once for this attempt.
            if (stillWanted(key, started)) {
                repository.updateStatus(key, DownloadStatus.FAILED, DownloadError.Reason.NOT_SAVED.stored)
            }
            return
        }

        fileManager.forgetPartialOrigin(key)
        fileManager.forgetFailures(key)
        // Fetched again after it was watched, it is there to be watched again.
        fileManager.unmarkWatched(key)
        // Fetched again in another form, the one it replaces has another name.
        started.videoFileName?.takeIf { it != videoName }?.let { fileManager.localFile(key, it)?.delete() }

        val mayFetch = MayFetch()
        source.savePictures(started, fileManager, mayFetch)
        val subtitles =
            source.saveSubtitles(started, videoName, mayFetch) { fileManager.subtitleFile(key, it) } ?: source.knownSubtitles(key)
        val chapters = if (mayFetch()) DownloadedItemEntity.encodeChapters(source.chapters(started.itemId)) else null
        // The video plays without them. What the server prepared stays until then: it says which subtitle is in it.
        val isLeftOut = mayFetch.saidNo
        setLeftOut(key, isLeftOut)
        if (!isLeftOut) endPreparing(key)

        val size = fileManager.itemSize(key)
        val row = repository.get(key)
        if (row != null && row.dateAdded == started.dateAdded) {
            repository.upsert(
                row.copy(
                    status = DownloadStatus.COMPLETED.wireName,
                    progress = 1.0,
                    downloadedBytes = size,
                    totalBytes = size,
                    videoFileName = videoName,
                    subtitlesJson = DownloadedItemEntity.encodeSubtitles(subtitles),
                    chaptersJson = chapters ?: row.chaptersJson,
                    posterFileName =
                        if (fileManager
                                .imageFile(
                                    key,
                                    DownloadFileManager.POSTER_NAME,
                                ).exists()
                        ) {
                            DownloadFileManager.POSTER_NAME
                        } else {
                            row.posterFileName
                        },
                    backdropFileName =
                        if (fileManager
                                .imageFile(
                                    key,
                                    DownloadFileManager.BACKDROP_NAME,
                                ).exists()
                        ) {
                            DownloadFileManager.BACKDROP_NAME
                        } else {
                            row.backdropFileName
                        },
                    dateCompleted = System.currentTimeMillis(),
                    errorMessage = null,
                ),
            )
        }
        // The network came back meanwhile, before there was a finished download to fetch the rest for.
        if (isLeftOut && !isHeld()) scope.launch { fetchMissingPosters() }
    }

    private suspend fun fail(
        key: DownloadKey,
        error: DownloadError,
    ) {
        setLive(key, null)
        preparing.forget(key)
        endPreparing(key)
        repository.updateStatus(key, DownloadStatus.FAILED, error.stored)
        onWorkFinished()
    }

    /** Free space available to the app, for the Downloads storage bar. */
    fun availableDiskSpace(): Long = fileManager.availableDiskSpace()

    // MARK: - Offline playback bridge

    /**
     * The key of the completed download to play for [itemId], resolved by
     * [DownloadLookup.playable]; null when there is none or its video is gone.
     */
    suspend fun playableDownload(
        itemId: String,
        serverId: String?,
        activeServerId: String?,
    ): DownloadKey? {
        val row = DownloadLookup.playable(repository.all(), itemId, serverId, activeServerId) ?: return null
        return row.key.takeIf { localVideoFile(it) != null }
    }

    /**
     * The server whose download of [itemId] plays when nothing says which, or null when there is none. The player has
     * to be opened on that server: its answers, and what it is told, are about the same title.
     */
    fun serverOfPlayable(
        itemId: String,
        activeServerId: String?,
    ): String? = DownloadLookup.playable(downloads.value, itemId, serverId = null, activeServerId)?.serverId

    suspend fun localVideoFile(key: DownloadKey): File? {
        val row = repository.get(key) ?: return null
        if (!row.isComplete) return null
        val name = row.videoFileName ?: return null
        return fileManager.localFile(key, name)
    }

    /** The stored download row for an item (for offline title/metadata reconstruction). */
    suspend fun downloadedItem(key: DownloadKey): DownloadedItemEntity? = repository.get(key)

    /** For playing [key] without the server. One downloaded before chapters were saved gets them this way. */
    suspend fun saveChapters(
        key: DownloadKey,
        chapters: List<ChapterInfo>?,
    ) {
        val json = DownloadedItemEntity.encodeChapters(chapters) ?: return
        if (repository.get(key)?.chaptersJson != json) repository.saveChapters(key, json)
    }

    // UNDISPATCHED: two positions are then saved in the order they are given.
    fun savePlaybackPosition(
        key: DownloadKey,
        positionTicks: Long,
    ) {
        val viewing = viewingAt(key, positionTicks)
        scope.launch(start = CoroutineStart.UNDISPATCHED) { savePosition(key, positionTicks, viewing) }
    }

    private suspend fun savePosition(
        key: DownloadKey,
        positionTicks: Long,
        viewing: Viewing,
    ) = savingPositions.withLock {
        val row = repository.get(key) ?: return@withLock
        val isAtEnd = WatchedDownload.isWatched(row.copy(localPositionTicks = positionTicks))
        if (isAtEnd) viewing.hasReachedEnd = true
        // Opened again, perhaps by mistake: its server still has to hear that it was watched, and only this row knows.
        // That is noted before the position goes.
        if (row.pendingProgressSync && WatchedDownload.isWatched(row) && !viewing.hasReachedEnd) {
            withContext(Dispatchers.IO) { videoOf(row)?.let(fileManager::markEndUntold) }
        }
        repository.savePlaybackPosition(key, positionTicks)
        if (deletesWatched.value) withContext(Dispatchers.IO) { noteWatched(row, isAtEnd, viewing) }
    }

    /**
     * Saves the position and, when a session exists, posts it to the server
     * now rather than at the next foreground. Used when a downloaded item is
     * closed: watching a download online used to leave every other client's
     * Continue Watching stale until this app was next resumed.
     */
    fun savePlaybackPositionAndSync(
        key: DownloadKey,
        positionTicks: Long,
    ) {
        val viewing = viewingAt(key, positionTicks)
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            savePosition(key, positionTicks, viewing)
            syncIfPossible()
        }
    }

    private suspend fun syncIfPossible() {
        if (authenticated.value && networkMonitor.isOnline.value) syncPendingProgress()
    }

    // MARK: - Delete after watching

    /** One time somebody watches a download, and the earliest they were in it. */
    private class Viewing(
        @Volatile var earliestTicks: Long = Long.MAX_VALUE,
    ) {
        /** Since the player last began: whoever goes back from the end then isn't at it any more. */
        @Volatile var hasReachedEnd = false
    }

    private val viewings = ConcurrentHashMap<DownloadKey, Viewing>()

    /** Taken when a position is given, not when it is saved: the player may be closed by then. */
    private fun viewingAt(
        key: DownloadKey,
        ticks: Long,
    ): Viewing = viewings.getOrPut(key) { Viewing() }.also { it.earliestTicks = minOf(it.earliestTicks, ticks) }

    /** The player begins [key] at [startTicks]. */
    fun startedPlaying(
        key: DownloadKey,
        startTicks: Long,
    ) {
        // Another one, so that a position given before, and saved after this, still belongs to the last.
        viewings[key] = Viewing(viewingAt(key, startTicks).earliestTicks)
    }

    /**
     * The video of [key] for [player] to play, or null when it is gone. From here on it isn't deleted under the player:
     * a deletion under way is waited for, and then there is no video.
     */
    suspend fun openVideo(
        player: Any,
        key: DownloadKey,
    ): File? {
        nowPlaying(player, key)
        val video = savingPositions.withLock { localVideoFile(key) }
        if (video == null) nowPlaying(player, null)
        return video
    }

    /**
     * [player] plays [key] now, or no download any more. A download is never deleted under a player, and may be once the
     * last one has let go of it.
     */
    fun nowPlaying(
        player: Any,
        key: DownloadKey?,
    ) {
        if (key != null && key !in playing.values) viewings -= key
        val before = if (key == null) playing.remove(player) else playing.put(player, key)
        if (before != null && before !in playing.values) viewings -= before
        if (before == null || before == key || !deletesWatched.value) return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            // After the position it was left at.
            savingPositions.withLock { }
            syncIfPossible()
        }
    }

    private fun videoOf(row: DownloadedItemEntity): File? = row.videoFileName?.let { fileManager.localFile(row.key, it) }

    /**
     * Remembers whether [row] has been watched, from where the player is in it now. Only while the setting is on: what
     * was watched before isn't deleted by turning it on. And only what was watched up to there this time: opened at its
     * end, or wound on to it from there, it wasn't.
     */
    private fun noteWatched(
        row: DownloadedItemEntity,
        isAtEnd: Boolean,
        viewing: Viewing,
    ) {
        if (!row.isComplete) return
        val video = videoOf(row) ?: return
        when {
            !isAtEnd -> fileManager.unmarkWatched(row.key)
            !WatchedDownload.isWatched(row.copy(localPositionTicks = viewing.earliestTicks)) -> fileManager.markWatched(video)
        }
    }

    private suspend fun forgetWatched() =
        withContext(Dispatchers.IO) {
            savingPositions.withLock { repository.all().forEach { fileManager.unmarkWatched(it.key) } }
        }

    private fun isToDelete(row: DownloadedItemEntity): Boolean =
        deletesWatched.value &&
            row.isComplete &&
            !row.pendingProgressSync &&
            WatchedDownload.isWatched(row) &&
            row.key !in playing.values &&
            fileManager.isWatched(row.key)

    /**
     * Deletes what was watched to its end, once its server says that it was: until then the download is the only one that
     * knows. The server decides: one that draws the line later than we do keeps the download here.
     */
    private suspend fun deleteWatched() =
        withContext(Dispatchers.IO) {
            val names = mutableListOf<String>()
            for (row in repository.all().filter(::isToDelete)) {
                val client = clientFor(row.serverId) ?: continue
                // No answer is no yes: it is asked again with the next report.
                val isKnown = runCatchingCancellable { client.getItem(row.itemId).userData?.played == true }.getOrDefault(false)
                if (!isKnown) continue
                // Looked at again: it may have been opened meanwhile.
                val removed =
                    savingPositions.withLock {
                        repository.get(row.key)?.takeIf { it.dateAdded == row.dateAdded && isToDelete(it) }?.let { it to removeRow(it.key) }
                    } ?: continue
                removeFiles(row.key, removed.second)
                names += row.displayTitle(episodeLetters())
            }
            if (names.isNotEmpty()) _deletedAfterWatching.emit(names)
        }

    // MARK: - Pending progress sync

    /** Posts stashed offline positions, each to the server its download came from. */
    suspend fun syncPendingProgress() =
        syncing.withLock {
            reportPositions()
            deleteWatched()
        }

    private suspend fun reportPositions() {
        val synced =
            PendingProgressSync.sync(
                repository.all(),
                clientFor,
                serverData = { client, itemId -> client.getItem(itemId).userData },
                // In another network something else can answer at a server's address, and knows no title: the server has to.
                isGone = { client, failure ->
                    ServerFailure.of(failure) == ServerFailure.GONE && runCatchingCancellable { client.getUserViews() }.isSuccess
                },
                isEndUntold = { withContext(Dispatchers.IO) { fileManager.isEndUntold(it.key) } },
            ) { client, itemId, ticks ->
                client.reportPlaybackStopped(itemId, ticks)
            }
        synced.forEach { settled(it) }
    }

    /** Nothing of [row] is left to tell, unless a position was saved meanwhile: then the end stays before that one. */
    private suspend fun settled(row: DownloadedItemEntity) =
        savingPositions.withLock {
            if (repository.clearSyncFlag(row)) withContext(Dispatchers.IO) { fileManager.forgetEndUntold(row.key) }
        }

    /** Absolute local file for a downloaded subtitle, or null if missing. */
    suspend fun localSubtitleFile(
        key: DownloadKey,
        fileName: String,
    ): File? =
        // Names stored before they were sanitised may still hold a separator: never read through one.
        fileName.takeIf(DownloadLayout::isSingleFileName)?.let {
            fileManager.localFile(key, "${DownloadFileManager.SUBTITLES_DIR}/$it")
        }

    companion object {
        private const val PROGRESS_PERSIST_MS = 1_500L

        private const val NO_CAP = Int.MAX_VALUE

        /** Not at once: the worker that found out has to be gone, or WorkManager keeps it and drops the next. */
        private const val SOON_MS = 1_000L

        /** Until a server that prepares a video, and didn't answer just now, is asked again. */
        private const val UNREACHABLE_WAIT_MS = 60_000L

        /** Network failures retried (with WorkManager's backoff) before a download is marked failed. */
        private const val MAX_NETWORK_RETRIES = 3

        /** A "Retrying" / "Restarting" note stays up until this much has arrived on the new attempt. */
        private const val PHASE_CLEAR_BYTES = 4L * 1024 * 1024

        /** Sentinel written to [DownloadedItemEntity.progress] for unknown-size streams. */
        const val PROGRESS_UNKNOWN = -1.0
    }
}
