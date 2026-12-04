package net.sentinelsafeguard.academyapp.data

import android.app.Notification
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MimeTypes
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import java.io.File
import java.util.concurrent.Executors
import net.sentinelsafeguard.academyapp.BuildConfig
import net.sentinelsafeguard.academyapp.R

// ---------------------------------------------------------------------------
// DownloadsEngine — the Android half of offline downloads
// (1.5.0): Media3's DownloadManager + DownloadService over the
// app's own cache, playing by the pure rules in AcademyLogic.
//
// This file is ANDROID-ONLY by nature (Media3 has no desktop
// twin in the pinned graph): it lives in the app module's
// sources and is deliberately NOT in the desktop module's
// shared-source list — the desktop Platform.kt carries the
// matching seam signatures with an honest "Android feature"
// note instead. Every decision that matters (what may be
// downloaded, which source, what gets purged) is made by the
// unit-tested pure rules; this file is the machinery.
//
// Trust shape:
// - Downloads are enqueued ONLY from a VideoInfo's parsed
//   stream fields, and the chosen URL is re-checked against
//   streamUrlAllowed at enqueue time — even though parse
//   already validated it, no code path here can be handed an
//   off-host or non-https source by any caller.
// - One SimpleCache serves both the DownloadManager and
//   playback (the player reads it read-only through a
//   CacheDataSource with no write sink), so a downloaded video
//   plays from the device and streamed playback never silently
//   grows the cache behind the Downloads manager's back.
// - The cache evictor is NoOp: bytes leave ONLY through an
//   explicit remove (learner delete, delete-all, or the
//   entitlement purge) — never through an LRU surprise.
// - Downloads live in app-private internal storage; the
//   manifest backup rules already exclude app files from
//   cloud backup of credentials, and media bytes are the
//   learner's own copies of public/free or entitled content.
// ---------------------------------------------------------------------------

/** One row of the Downloads manager: a Media3 [Download] plus
 *  the [DownloadRef] decoded from its request data. */
data class ManagedDownload(val ref: DownloadRef, val download: Download)

object DownloadsEngine {

    private const val CACHE_DIR_NAME = "media_downloads"
    /** Field separator for the encoded DownloadRef in a
     *  request's data: the ASCII unit separator, which cannot
     *  appear in a track slug, course slug, or display title. */
    private const val REF_SEPARATOR = "\u001F"

    private var appContext: Context? = null
    private var cache: SimpleCache? = null
    private var manager: DownloadManager? = null

    /** Compose-observable revision: bumped whenever the
     *  download index changes (listener callbacks + a 1s poll
     *  while anything is active, so progress bars move). The
     *  seam composables read snapshots keyed on this. */
    var revision by mutableStateOf(0)
        private set

    private val mainHandler = Handler(Looper.getMainLooper())
    private var polling = false

    private val pollRunnable = object : Runnable {
        override fun run() {
            bump()
            if (hasActiveDownloads()) {
                mainHandler.postDelayed(this, 1_000L)
            } else {
                polling = false
            }
        }
    }

    /** Idempotent and lazy: the first caller that needs the
     *  manager builds it (the service, the player pane, the
     *  seam composables, the purge). The context falls back to
     *  the Application's own, so the ViewModel's purge — which
     *  holds no Context — reaches the same engine. */
    @Synchronized
    fun init(context: Context) {
        if (manager != null) return
        val app = context.applicationContext
        appContext = app
        val databaseProvider = StandaloneDatabaseProvider(app)
        val downloadCache = SimpleCache(
            File(app.filesDir, CACHE_DIR_NAME),
            NoOpCacheEvictor(),
            databaseProvider,
        )
        cache = downloadCache
        val upstreamFactory = DefaultDataSource.Factory(
            app,
            DefaultHttpDataSource.Factory().setUserAgent(userAgent()),
        )
        val created = DownloadManager(
            app,
            databaseProvider,
            downloadCache,
            upstreamFactory,
            Executors.newFixedThreadPool(3),
        )
        created.addListener(object : DownloadManager.Listener {
            override fun onDownloadChanged(
                downloadManager: DownloadManager,
                download: Download,
                finalException: Exception?,
            ) {
                bump()
                ensurePolling()
            }

            override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
                bump()
            }
        })
        created.resumeDownloads()
        manager = created
    }

    private fun userAgent(): String =
        "SentinelAcademyApp/" + BuildConfig.VERSION_NAME + " (Android)"

    private fun bump() {
        revision += 1
    }

    private fun ensurePolling() {
        if (!polling && hasActiveDownloads()) {
            polling = true
            mainHandler.postDelayed(pollRunnable, 1_000L)
        }
    }

    fun downloadManager(context: Context): DownloadManager {
        init(context)
        return manager!!
    }

    private fun hasActiveDownloads(): Boolean =
        snapshot().any {
            val s = it.download.state
            s == Download.STATE_DOWNLOADING || s == Download.STATE_QUEUED ||
                s == Download.STATE_RESTARTING
        }

    /** Every download the index knows, newest first. Cheap at
     *  this app's scale (a learner's library, not a catalog). */
    fun snapshot(): List<ManagedDownload> {
        val m = manager ?: return emptyList()
        val out = mutableListOf<ManagedDownload>()
        runCatching {
            m.downloadIndex.getDownloads().use { cursor ->
                while (cursor.moveToNext()) {
                    val d = cursor.download
                    decodeRef(d.request)?.let { out += ManagedDownload(it, d) }
                }
            }
        }
        return out.sortedByDescending { it.download.startTimeMs }
    }

    /** Enqueue (or re-enqueue after failure) the download for
     *  [video] on behalf of [ref]'s course. Refuses — silently,
     *  returning false — when the video has no stream or the
     *  chosen source fails the stream rule: the UI only offers
     *  the control when a source exists, so a refusal here is a
     *  bug or a tampered caller, never a user-facing state. */
    fun startDownload(ref: DownloadRef, video: VideoInfo): Boolean {
        val ctx = appContext ?: return false
        val source = downloadSourceFor(video) ?: return false
        if (!streamUrlAllowed(source)) return false
        val mime = if (source.substringBefore('?').endsWith(".m3u8")) {
            MimeTypes.APPLICATION_M3U8
        } else {
            MimeTypes.VIDEO_MP4
        }
        val request = DownloadRequest.Builder(downloadIdFor(ref.videoId), Uri.parse(source))
            .setMimeType(mime)
            .setCustomCacheKey(source)
            .setData(encodeRef(ref))
            .build()
        DownloadService.sendAddDownload(ctx, AcademyDownloadService::class.java, request, true)
        bump()
        ensurePolling()
        return true
    }

    fun removeDownload(videoId: String) {
        val ctx = appContext ?: return
        DownloadService.sendRemoveDownload(
            ctx, AcademyDownloadService::class.java, downloadIdFor(videoId), false,
        )
        bump()
    }

    fun removeCourse(track: String, course: String) {
        val key = courseDownloadKey(track, course)
        snapshot().filter { it.ref.courseKey() == key }
            .forEach { removeDownload(it.ref.videoId) }
    }

    fun removeAll() {
        val ctx = appContext ?: return
        DownloadService.sendRemoveAllDownloads(ctx, AcademyDownloadService::class.java, false)
        bump()
    }

    /** The entitlement-loss purge's Android half: delete every
     *  download belonging to a now-locked track. The selection
     *  is the pure downloadsToPurge rule over the live index. */
    fun purgeTracks(lockedTracks: Set<String>) {
        if (lockedTracks.isEmpty()) return
        if (manager == null) {
            // Cold process, engine untouched so far: the purge
            // is exactly the moment it must exist (the index is
            // persisted — downloads from a previous process are
            // still on the device and still purgeable).
            val ctx = appContext
                ?: net.sentinelsafeguard.academyapp.AcademyApplication.appContextOrNull()
                ?: return
            init(ctx)
        }
        val doomed = downloadsToPurge(snapshot().map { it.ref }, lockedTracks)
        doomed.forEach { removeDownload(it.videoId) }
    }

    /** The completed download's source URL for [video], or null
     *  when no completed download exists — the player pane's
     *  offline-first lookup (playbackOrderFor does the rest). */
    fun downloadedSourceFor(video: VideoInfo): String? {
        val m = manager ?: return null
        val d = runCatching { m.downloadIndex.getDownload(downloadIdFor(video.id)) }.getOrNull()
            ?: return null
        return if (d.state == Download.STATE_COMPLETED) d.request.uri.toString() else null
    }

    /** Total bytes the download cache currently holds on disk
     *  (completed + in-progress partials — the honest "storage
     *  used" figure for the Downloads manager). */
    fun totalCacheBytes(): Long = cache?.cacheSpace ?: 0L

    /** The player's read path over the download cache: cached
     *  bytes serve playback (downloaded videos play offline);
     *  anything not cached streams from upstream and is NOT
     *  written back (no write sink), so casual streaming never
     *  inflates the library the Downloads manager reports. */
    fun playbackDataSourceFactory(context: Context): CacheDataSource.Factory {
        init(context)
        val upstream = DefaultDataSource.Factory(
            context.applicationContext,
            DefaultHttpDataSource.Factory().setUserAgent(userAgent()),
        )
        return CacheDataSource.Factory()
            .setCache(cache!!)
            .setUpstreamDataSourceFactory(upstream)
            .setCacheWriteDataSinkFactory(null)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    private fun encodeRef(ref: DownloadRef): ByteArray =
        listOf(ref.track, ref.course, ref.courseTitle, ref.videoId, ref.videoTitle)
            .joinToString(REF_SEPARATOR)
            .toByteArray(Charsets.UTF_8)

    private fun decodeRef(request: DownloadRequest): DownloadRef? {
        val data = request.data ?: return null
        if (data.isEmpty()) return null
        val parts = String(data, Charsets.UTF_8).split(REF_SEPARATOR)
        if (parts.size != 5) return null
        return DownloadRef(
            track = parts[0], course = parts[1], courseTitle = parts[2],
            videoId = parts[3], videoTitle = parts[4],
        )
    }
}

/** The foreground service hosting downloads (manifest-declared,
 *  dataSync type): Media3's DownloadService over the engine's
 *  one DownloadManager, with progress notifications on the
 *  app's own channel, wearing the Academy stat icon. */
class AcademyDownloadService : DownloadService(
    // Media3 1.5.1 names no default-id constant (only
    // FOREGROUND_NOTIFICATION_ID_NONE = "no notification");
    // 1 is the id the Media3 samples use for the one foreground
    // notification a download service posts.
    1,
    DownloadService.DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    CHANNEL_ID,
    R.string.downloads_channel_name,
    0,
) {

    override fun getDownloadManager(): DownloadManager =
        DownloadsEngine.downloadManager(this)

    override fun getScheduler(): androidx.media3.exoplayer.scheduler.Scheduler? = null

    override fun getForegroundNotification(
        downloads: MutableList<Download>,
        notMetRequirements: Int,
    ): Notification {
        val helper = DownloadNotificationHelper(this, CHANNEL_ID)
        return helper.buildProgressNotification(
            this,
            R.drawable.ic_stat_academy,
            null,
            getString(R.string.app_name),
            downloads,
            notMetRequirements,
        )
    }

    companion object {
        const val CHANNEL_ID = "academy_downloads"
    }
}
