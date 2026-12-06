package net.sentinelsafeguard.academyapp.ui

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.File
import net.sentinelsafeguard.academyapp.BuildConfig
import net.sentinelsafeguard.academyapp.R
import net.sentinelsafeguard.academyapp.data.BiometricKeyVault
import net.sentinelsafeguard.academyapp.data.BiometricReadiness
import net.sentinelsafeguard.academyapp.data.SecureStore
import net.sentinelsafeguard.academyapp.data.biometricToggleReady
import net.sentinelsafeguard.academyapp.data.shouldAutoPromptBiometric
import net.sentinelsafeguard.academyapp.ui.theme.SentinelContainer
import net.sentinelsafeguard.academyapp.ui.theme.SentinelContainerHigh
import net.sentinelsafeguard.academyapp.ui.theme.SentinelGreen
import net.sentinelsafeguard.academyapp.ui.theme.SentinelMuted
import net.sentinelsafeguard.academyapp.ui.theme.SentinelOnGreen
import androidx.activity.compose.BackHandler as AndroidBackHandler
import androidx.compose.ui.res.painterResource as AndroidPainterResource
import androidx.compose.ui.res.stringResource as AndroidStringResource

// ---------------------------------------------------------------------------
// Platform.kt — ANDROID implementations of the desktop-port seams
// (2026-11-13). Every function here has an identical signature in
// the desktop module's Platform.kt; the shared UI sources call
// only these. Android behavior is exactly what the pre-port code
// did inline — these are moves, not changes.
// ---------------------------------------------------------------------------

@Composable
fun stringResource(id: Int): String = AndroidStringResource(id)

@Composable
fun stringResource(id: Int, vararg formatArgs: Any): String =
    AndroidStringResource(id, *formatArgs)

@Composable
fun painterResource(id: Int): Painter = AndroidPainterResource(id)

// ---------------------------------------------------------------------------
// Video playback (1.3.0) — the NATIVE player, and the end of
// the WebView exception.
//
// History, honestly: 1.2.0 played course videos in the app's
// one locked WebView (a YouTube nocookie embed — the recorded
// exception to the family's zero-WebView law). 1.2.1's wrapper
// fix for Error 153 rendered a dead black pane on the owner's
// phone; 1.2.2 widened that pane's cookies/DOM storage and
// still never earned a confirmed play. The owner's directive
// closed the experiment: video plays inside the app WITHOUT
// YouTube. The WebView is deleted outright — zero WebViews
// again, the law fully restored (SECURITY.md) — and this pane
// is a Media3 ExoPlayer over FIRST-PARTY streams.
//
// The trust shape:
// - The only URLs the player can be handed come from
//   playbackSources(video): the overlay's `stream` (HLS) then
//   `stream_mp4` (progressive) — and videoFromMap kept them
//   only if they are https on exactly sentinelsafeguard.net
//   (streamUrlAllowed, unit-tested). No other input reaches
//   the player; there is no navigation surface to police
//   because there is no browser.
// - Source order is HLS -> MP4, one fallback: a player error
//   on the current source advances to the next; when no
//   source remains, the pane shows an honest error line and
//   the shared screen's "Open on YouTube" button (the only
//   YouTube left in the app — an external handoff) is the
//   way out. A video with NO stream at all renders a plain
//   notice in the pane pointing at that same button. Never
//   a dead black box again.
// - The poster (poster.jpg beside the stream files) covers
//   the surface until the first frame renders.
// - The player is released when the pane leaves composition
//   and paused when the app backgrounds.
// The desktop twin has no native player: its pane hands the
// MP4 (or YouTube, when there is no stream) to the system
// player/browser (its Platform.kt).
// ---------------------------------------------------------------------------

@Composable
fun VideoPlayerPane(
    video: net.sentinelsafeguard.academyapp.data.VideoInfo,
    modifier: Modifier = Modifier,
    // Fullscreen (1.5.1): the shared screen's state machine
    // (PlayerFullscreenLogic) owns the decision; this pane
    // only renders it. [fullscreen] drops the 16:9 box so the
    // surface fills the screen (PlayerView letterboxes the
    // picture itself), and [onToggleFullscreen] wires the
    // controller's fullscreen button — Media3 shows the
    // button only when a click listener is set, and its icon
    // is kept truthful by setFullscreenButtonState in the
    // view update below. The player instance is untouched by
    // either change: same player, same position, new bounds.
    // The view itself is inflated with a TextureView surface
    // (1.6.1, res/layout/player_view.xml): Media3's default
    // SurfaceView is recreated across the rotation and was
    // the visible glitch in the owner's fullscreen report.
    fullscreen: Boolean = false,
    onToggleFullscreen: (() -> Unit)? = null,
) {
    // The pane is a 16:9 box by construction (layout fit,
    // 1.2.1): full width, height derived from the ratio —
    // never a fixed height and never unbounded, whatever the
    // call site passes. A caller-supplied aspectRatio in
    // [modifier] states the same ratio and composes harmlessly.
    // Fullscreen is the one exception: the box is the screen.
    val paneModifier = if (fullscreen) {
        modifier.fillMaxSize()
    } else {
        modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
    }
    val context0 = LocalContext.current
    // Offline first (1.5.0): a completed download of this video
    // leads the source order (playbackOrderFor — the downloaded
    // copy plays from the device; the streaming sources remain
    // as fallbacks). The engine lookup is a local index read.
    val downloadedSource = remember(video) {
        net.sentinelsafeguard.academyapp.data.DownloadsEngine.init(context0)
        net.sentinelsafeguard.academyapp.data.DownloadsEngine.downloadedSourceFor(video)
    }
    val sources = remember(video, downloadedSource) {
        net.sentinelsafeguard.academyapp.data.playbackOrderFor(video, downloadedSource)
    }
    if (sources.isEmpty()) {
        // No first-party stream: nothing native to play. The
        // pane is an honest notice, not a black box — the
        // shared screen's "Open on YouTube" button under it
        // is the affordance.
        Box(
            modifier = paneModifier.background(SentinelContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.video_youtube_only),
                style = MaterialTheme.typography.bodyMedium,
                color = SentinelMuted,
                modifier = Modifier.padding(20.dp),
            )
        }
        return
    }
    var attempt by remember(video) { mutableStateOf(0) }
    var exhausted by remember(video) { mutableStateOf(false) }
    if (exhausted) {
        // Every source failed: say so, in the pane, and let
        // the YouTube button below be the way out.
        Box(
            modifier = paneModifier.background(SentinelContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.video_playback_error),
                style = MaterialTheme.typography.bodyMedium,
                color = SentinelMuted,
                modifier = Modifier.padding(20.dp),
            )
        }
        return
    }
    val context = LocalContext.current
    val sourceUrl = sources[attempt]
    var firstFrame by remember(video, attempt) { mutableStateOf(false) }
    val player = remember(video, attempt) {
        // The media-source factory reads through the download
        // cache (read-only CacheDataSource, DownloadsEngine):
        // downloaded bytes serve playback — the downloaded
        // source AND any downloaded HLS segments — and anything
        // not cached streams from upstream without being
        // written back.
        val mediaSourceFactory =
            androidx.media3.exoplayer.source.DefaultMediaSourceFactory(context)
                .setDataSourceFactory(
                    net.sentinelsafeguard.academyapp.data.DownloadsEngine
                        .playbackDataSourceFactory(context),
                )
        androidx.media3.exoplayer.ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(sourceUrl))
            addListener(object : androidx.media3.common.Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    // One fallback step per error: HLS -> MP4.
                    // Past the last source the pane gives up
                    // honestly (the error surface above).
                    if (attempt < sources.lastIndex) {
                        attempt += 1
                    } else {
                        exhausted = true
                    }
                }

                override fun onRenderedFirstFrame() {
                    firstFrame = true
                }
            })
            prepare()
            playWhenReady = true
        }
    }
    // The player dies with the pane: leaving the screen (or
    // advancing to the fallback source, which remembers a
    // fresh player) releases it — no audio, no decoder, no
    // network left running behind the learner's back.
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    // Pause on background: the app going to the background
    // stops playback; the learner resumes deliberately.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) player.pause()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    Box(modifier = paneModifier.background(androidx.compose.ui.graphics.Color.Black)) {
        androidx.compose.ui.viewinterop.AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                // Inflated from res/layout/player_view.xml
                // for its surface_type (1.6.1): a TextureView,
                // not Media3's default SurfaceView. The
                // default surface lives in a separate window
                // layer that lags and is recreated across the
                // fullscreen rotation — the owner's reported
                // glitch; the texture renders in the view
                // hierarchy and rescales with the layout.
                // Media3 1.5.1 exposes no programmatic
                // surface-type setter, so inflation is the
                // only route. One view instance for the pane's
                // life: created here, never re-parented, never
                // recreated by a rotation or a toggle.
                val view = android.view.LayoutInflater.from(ctx)
                    .inflate(R.layout.player_view, null) as
                    androidx.media3.ui.PlayerView
                view.apply {
                    useController = true
                    this.player = player
                    if (onToggleFullscreen != null) {
                        // The tap is reported to the shared
                        // screen's state machine, which owns
                        // the enter/exit decision (and the
                        // landscape hold that goes with a
                        // manual entry); the button's own
                        // requested-state argument is not the
                        // authority.
                        setFullscreenButtonClickListener {
                            onToggleFullscreen()
                        }
                    }
                }
            },
            update = { view ->
                if (view.player !== player) view.player = player
                view.setFullscreenButtonState(fullscreen)
            },
        )
        if (!firstFrame) {
            VideoPoster(
                url = net.sentinelsafeguard.academyapp.data.posterUrlFor(video),
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Listen mode (1.6.0) — the lesson audio player, Android half
// of the LessonAudioPlayer seam.
//
// A Media3 ExoPlayer over the lesson payload's narration MP3.
// The URL reached this seam only after audioFromMap kept it
// through streamUrlAllowed (https on exactly
// sentinelsafeguard.net) — the same trust rule as every other
// stream in the app, enforced at parse, so no caller can hand
// this player an unexpected source.
//
// The playback discipline is the video pane's, restated for
// audio:
// - FOREGROUND ONLY. This codebase has no media-session
//   service, so there is no background playback and no
//   lock-screen control surface: the player pauses when the
//   app backgrounds and is released when the lesson leaves
//   composition, exactly like the video pane. The limit is
//   deliberate and recorded in the 1.6.0 record — a
//   media-session service is a new surface, not a patch.
// - STREAMED, not downloaded. The 1.5.0 download machinery
//   keys its index, grouping and entitlement purge on course
//   videos; audio lessons carry no catalog-level identity to
//   hang a download on, so they do not ride it.
// - The controls are the app's own Compose (play/pause, seek,
//   position/length). The payload's indexed length stands in
//   until the stream reports its own duration. A playback
//   error renders the honest error line in the card — one
//   source, no fallback to invent.
// ---------------------------------------------------------------------------

@Composable
fun LessonAudioPlayer(
    audio: net.sentinelsafeguard.academyapp.data.AudioInfo,
    reduced: Boolean,
) {
    val context = LocalContext.current
    val player = remember(audio.url) {
        androidx.media3.exoplayer.ExoPlayer.Builder(context).build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(audio.url))
            prepare()
        }
    }
    var playing by remember(audio.url) { mutableStateOf(false) }
    var positionMs by remember(audio.url) { mutableStateOf(0L) }
    var durationMs by remember(audio.url) { mutableStateOf(audio.seconds.toLong() * 1000L) }
    var failed by remember(audio.url) { mutableStateOf(false) }
    var seeking by remember(audio.url) { mutableStateOf(false) }
    var seekFraction by remember(audio.url) { mutableStateOf(0f) }

    DisposableEffect(player) {
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                failed = true
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    // Pause on background, exactly like the video pane: the
    // app going away stops playback; resuming is deliberate.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) player.pause()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // The position poll: the one clock the controls read.
    // Runs only while this player is composed.
    LaunchedEffect(player) {
        while (true) {
            playing = player.isPlaying
            if (!seeking) {
                positionMs = player.currentPosition.coerceAtLeast(0L)
                val d = player.duration
                if (d > 0L) durationMs = d
            }
            kotlinx.coroutines.delay(250L)
        }
    }
    if (failed) {
        ErrorLine(stringResource(R.string.audio_playback_error))
        return
    }
    val shownPositionMs = if (seeking) (seekFraction * durationMs).toLong() else positionMs
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(SentinelGreen)
                    .clickable {
                        if (player.playbackState ==
                            androidx.media3.common.Player.STATE_ENDED
                        ) {
                            player.seekTo(0L)
                        }
                        if (player.isPlaying) player.pause() else player.play()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(
                        if (playing) R.string.audio_pause else R.string.audio_play,
                    ),
                    tint = SentinelOnGreen,
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(
                    R.string.audio_position,
                    net.sentinelsafeguard.academyapp.data
                        .formatAudioDuration((shownPositionMs / 1000L).toInt()),
                    net.sentinelsafeguard.academyapp.data
                        .formatAudioDuration((durationMs / 1000L).toInt()),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
        Slider(
            value = if (seeking) seekFraction else net.sentinelsafeguard.academyapp.data
                .audioProgressFraction(positionMs, durationMs),
            onValueChange = { v ->
                seeking = true
                seekFraction = v
            },
            onValueChangeFinished = {
                if (durationMs > 0L) {
                    player.seekTo((seekFraction * durationMs).toLong())
                }
                seeking = false
            },
            enabled = durationMs > 0L,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** The stream's poster (poster.jpg beside the stream files),
 *  fetched once and shown until the player's first frame.
 *  Display-only: any failure simply leaves the player's own
 *  surface — a poster is a nicety, never an error path. */
@Composable
private fun VideoPoster(url: String?, modifier: Modifier = Modifier) {
    if (url == null) return
    var bitmap by remember(url) {
        mutableStateOf<android.graphics.Bitmap?>(null)
    }
    LaunchedEffect(url) {
        bitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val conn = java.net.URL(url).openConnection()
                    as java.net.HttpURLConnection
                conn.connectTimeout = 10_000
                conn.readTimeout = 10_000
                conn.inputStream.use {
                    android.graphics.BitmapFactory.decodeStream(it)
                }
            }.getOrNull()
        }
    }
    val bmp = bitmap ?: return
    androidx.compose.foundation.Image(
        bitmap = bmp.asImageBitmap(),
        contentDescription = null,
        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        modifier = modifier,
    )
}

// ---------------------------------------------------------------------------
// Offline downloads (1.5.0) — the Android seam implementations.
//
// The shared VideoCard renders VideoDownloadControl under its
// Watch button whenever a call site supplies the course
// context; the shared Settings screen renders
// DownloadsSettingsSection above the platform extras. All
// decisions come from the pure rules (downloadPermitted was
// applied by the call site; downloadSourceFor picks the URL);
// the state comes from DownloadsEngine's observable index.
// The desktop twins render the honest note instead: downloads
// are an Android capability (Media3 has no desktop twin in the
// pinned graph), and desktop playback stays the stream /
// system-player handoff it has always been.
// ---------------------------------------------------------------------------

@Composable
fun VideoDownloadControl(
    video: net.sentinelsafeguard.academyapp.data.VideoInfo,
    trackSlug: String,
    courseSlug: String,
    courseTitle: String,
    permitted: Boolean,
    reduced: Boolean,
) {
    // Not entitled (a locked paid track) or nothing first-party
    // to fetch: no control. The road's lock banner and the
    // paywall already state the gate; a dead download button
    // would only repeat it worse.
    if (!permitted) return
    remember(video) {
        net.sentinelsafeguard.academyapp.data.downloadSourceFor(video)
    } ?: return
    val context = LocalContext.current
    remember { net.sentinelsafeguard.academyapp.data.DownloadsEngine.init(context) }
    // Reading revision subscribes this control to the engine's
    // changes (download callbacks + the active-download poll).
    val revision = net.sentinelsafeguard.academyapp.data.DownloadsEngine.revision
    val entry = remember(revision, video.id) {
        net.sentinelsafeguard.academyapp.data.DownloadsEngine.snapshot()
            .firstOrNull { it.ref.videoId == video.id }
    }
    val ref = net.sentinelsafeguard.academyapp.data.DownloadRef(
        track = trackSlug, course = courseSlug, courseTitle = courseTitle,
        videoId = video.id, videoTitle = video.title,
    )
    val engine = net.sentinelsafeguard.academyapp.data.DownloadsEngine
    when (entry?.download?.state) {
        androidx.media3.exoplayer.offline.Download.STATE_COMPLETED -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DrawnTick(modifier = Modifier.size(18.dp), playKey = 1, reduced = reduced)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.downloads_downloaded),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SentinelGreen,
                    modifier = Modifier.weight(1f),
                )
                GhostButton(
                    text = stringResource(R.string.downloads_delete),
                    reduced = reduced,
                    onClick = { engine.removeDownload(video.id) },
                )
            }
        }
        androidx.media3.exoplayer.offline.Download.STATE_DOWNLOADING,
        androidx.media3.exoplayer.offline.Download.STATE_QUEUED,
        androidx.media3.exoplayer.offline.Download.STATE_RESTARTING -> {
            val download = entry!!.download
            val pct = net.sentinelsafeguard.academyapp.data
                .downloadPercentDisplay(download.percentDownloaded)
            Column {
                if (pct != null) {
                    ProgressLine(pct / 100f)
                    Spacer(Modifier.height(6.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (pct != null) {
                            stringResource(R.string.downloads_downloading, pct)
                        } else {
                            stringResource(R.string.downloads_downloading_unknown)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = SentinelMuted,
                        modifier = Modifier.weight(1f),
                    )
                    GhostButton(
                        text = stringResource(R.string.downloads_delete),
                        reduced = reduced,
                        onClick = { engine.removeDownload(video.id) },
                    )
                }
            }
        }
        androidx.media3.exoplayer.offline.Download.STATE_FAILED -> {
            Column {
                ErrorLine(stringResource(R.string.downloads_failed))
                Spacer(Modifier.height(8.dp))
                GhostButton(
                    text = stringResource(R.string.downloads_retry),
                    reduced = reduced,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { engine.startDownload(ref, video) },
                )
            }
        }
        androidx.media3.exoplayer.offline.Download.STATE_REMOVING -> {
            Text(
                text = stringResource(R.string.downloads_downloading_unknown),
                style = MaterialTheme.typography.bodyMedium,
                color = SentinelMuted,
            )
        }
        else -> {
            // No download yet (or a stopped one — re-adding the
            // same request resumes it from the cached bytes).
            GhostButton(
                text = stringResource(R.string.downloads_download),
                reduced = reduced,
                modifier = Modifier.fillMaxWidth(),
                onClick = { engine.startDownload(ref, video) },
            )
        }
    }
}

/** The Downloads management surface (Settings): what is on the
 *  device, grouped by course, how much storage it uses, and
 *  the deletes — per course and all. The entitlement note is
 *  stated on the surface itself: Expert downloads are removed
 *  automatically if the account loses Expert access (the
 *  ViewModel purge + DownloadsEngine.purgeTracks). */
@Composable
fun DownloadsSettingsSection(vm: AcademyViewModel, reduced: Boolean) {
    val context = LocalContext.current
    remember { net.sentinelsafeguard.academyapp.data.DownloadsEngine.init(context) }
    val revision = net.sentinelsafeguard.academyapp.data.DownloadsEngine.revision
    val engine = net.sentinelsafeguard.academyapp.data.DownloadsEngine
    val downloads = remember(revision) { engine.snapshot() }
    val totalBytes = remember(revision) { engine.totalCacheBytes() }
    Spacer(Modifier.height(24.dp))
    SectionLabel(stringResource(R.string.downloads_title))
    Spacer(Modifier.height(8.dp))
    Text(
        stringResource(R.string.downloads_entitlement_note),
        style = MaterialTheme.typography.bodySmall,
        color = SentinelMuted,
    )
    Spacer(Modifier.height(10.dp))
    if (downloads.isEmpty()) {
        Text(
            stringResource(R.string.downloads_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = SentinelMuted,
        )
        return
    }
    Text(
        stringResource(
            R.string.downloads_storage,
            net.sentinelsafeguard.academyapp.data.formatStorageSize(totalBytes),
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onBackground,
    )
    Spacer(Modifier.height(10.dp))
    val byCourse = downloads.groupBy {
        net.sentinelsafeguard.academyapp.data.courseDownloadKey(it.ref.track, it.ref.course)
    }
    byCourse.values.forEach { group ->
        val first = group.first()
        SentinelCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = first.ref.courseTitle.ifBlank { first.ref.course },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(6.dp))
            group.forEach { item ->
                val d = item.download
                val stateText = when (d.state) {
                    androidx.media3.exoplayer.offline.Download.STATE_COMPLETED ->
                        net.sentinelsafeguard.academyapp.data
                            .formatStorageSize(d.bytesDownloaded)
                    androidx.media3.exoplayer.offline.Download.STATE_DOWNLOADING,
                    androidx.media3.exoplayer.offline.Download.STATE_QUEUED,
                    androidx.media3.exoplayer.offline.Download.STATE_RESTARTING -> {
                        val pct = net.sentinelsafeguard.academyapp.data
                            .downloadPercentDisplay(d.percentDownloaded)
                        if (pct != null) {
                            stringResource(R.string.downloads_downloading, pct)
                        } else {
                            stringResource(R.string.downloads_downloading_unknown)
                        }
                    }
                    androidx.media3.exoplayer.offline.Download.STATE_FAILED ->
                        stringResource(R.string.downloads_failed)
                    else -> ""
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.ref.videoTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f),
                    )
                    if (stateText.isNotBlank()) {
                        Text(
                            text = stateText,
                            style = MaterialTheme.typography.bodySmall,
                            color = SentinelMuted,
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            Spacer(Modifier.height(6.dp))
            GhostButton(
                text = stringResource(R.string.downloads_delete),
                reduced = reduced,
                modifier = Modifier.fillMaxWidth(),
                onClick = { engine.removeCourse(first.ref.track, first.ref.course) },
            )
        }
        Spacer(Modifier.height(12.dp))
    }
    GhostButton(
        text = stringResource(R.string.downloads_delete_all),
        reduced = reduced,
        modifier = Modifier.fillMaxWidth(),
        onClick = { engine.removeAll() },
    )
}

/** The entitlement purge's platform half (ViewModel-driven):
 *  Android deletes the locked tracks' downloaded videos via
 *  the engine; the desktop twin is a no-op (it keeps none). */
fun platformPurgeLockedDownloads(lockedTracks: Set<String>) {
    net.sentinelsafeguard.academyapp.data.DownloadsEngine.purgeTracks(lockedTracks)
}

/** Edge-to-edge safe area (layout fit, 1.2.1), Android side:
 *  on Android 15+ the window draws edge-to-edge by default, so
 *  without this the top screen content slides under the status
 *  bar and the bottom bar under the gesture bar. The root
 *  surface pads its CONTENT by the system-bar insets (its
 *  background still paints full-bleed). The desktop twin is an
 *  identity: a desktop window's chrome is the window frame,
 *  and there are no system bars to dodge. */
@Composable
fun Modifier.platformSafeAreaPadding(): Modifier =
    windowInsetsPadding(WindowInsets.systemBars)

/** True when the system asks for no animation (animator scale 0). */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    val scale = remember {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
    }
    return reducedMotion(scale)
}

@Composable
fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    AndroidBackHandler(enabled = enabled, onBack = onBack)
}

// ---------------------------------------------------------------------------
// Player orientation + display seams (1.5.1) — the platform
// half of PlayerFullscreenLogic. The shared video screen reads
// the orientation and states the display it wants; everything
// window-shaped happens here. The desktop twins are an honest
// false and a no-op: a desktop window's shape is the user's
// own, and its chrome is the window frame.
// ---------------------------------------------------------------------------

/** True when the current configuration is landscape. Reads
 *  the composition's configuration, so a rotation the activity
 *  handled itself (manifest configChanges) recomposes the
 *  caller with the new answer — no recreation, no state loss. */
@Composable
fun rememberIsLandscape(): Boolean =
    LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

/** The video screen's display requests, applied to the
 *  activity window:
 *  - [fullscreen]: the system bars hide (immersive; a swipe
 *    brings them back transiently) and return on exit.
 *  - [holdLandscape]: the activity is asked to hold landscape
 *    (a manual fullscreen entry on a rotation-locked device);
 *    released the moment the state clears.
 *  Leaving the video screen releases both, unconditionally:
 *  the app never keeps a hold it took for the player. */
@Composable
fun PlatformPlayerDisplayEffects(fullscreen: Boolean, holdLandscape: Boolean) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    LaunchedEffect(activity, fullscreen, holdLandscape) {
        if (activity == null) return@LaunchedEffect
        activity.requestedOrientation = if (holdLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        val controller = WindowCompat.getInsetsController(
            activity.window, activity.window.decorView,
        )
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (fullscreen) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(activity) {
        onDispose {
            if (activity != null) {
                activity.requestedOrientation =
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                WindowCompat.getInsetsController(
                    activity.window, activity.window.decorView,
                ).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}

/** The hosting activity behind a context, or null when the
 *  context chain has none (a preview, a dialog on a service
 *  context) — the display effects simply do not apply there. */
private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

/** Lifecycle law: ON_STOP during a live exam paper increments the
 *  honest backgrounding count; return from background runs the
 *  lock rule (AcademyViewModel.relockIfArmed — since 1.3.0 with
 *  the warm-return grace, live papers excepted). */
@Composable
fun PlatformLifecycleEffects(vm: AcademyViewModel) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, vm) {
        var stopped = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    stopped = true
                    vm.noteBackgrounded()
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (stopped) {
                        stopped = false
                        vm.relockIfArmed()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    PlatformBiometricAutoPrompt(vm)
}

// ---------------------------------------------------------------------------
// Fingerprint unlock (1.1.4) — the estate's automatic biometric
// sign-in standard (owner-ruled 2026-11-20), Android side. The
// decision rules are pure (data/BiometricLogic.kt, unit-tested);
// this layer only maps the platform onto them. The desktop twin
// has no biometric surface: its lock stays PIN-only and no copy
// claims otherwise.
// ---------------------------------------------------------------------------

/** The device's strong-fingerprint answer, in the logic layer's
 *  terms. STRONG only — a weak face match does not open a
 *  session lock in this app. */
fun biometricReadiness(context: Context): BiometricReadiness =
    when (BiometricManager.from(context)
        .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)) {
        BiometricManager.BIOMETRIC_SUCCESS -> BiometricReadiness.READY
        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> BiometricReadiness.NO_HARDWARE
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricReadiness.NOT_ENROLLED
        else -> BiometricReadiness.UNAVAILABLE
    }

/** Show the system fingerprint prompt. Success is the ONLY
 *  outcome reported: every error (dismissed, negative button,
 *  lockout, hardware) simply closes the prompt and leaves
 *  whatever the user was doing — the PIN field — fully usable.
 *  The negative button is the PIN path, named as such.
 *
 *  Since 1.2.1 the prompt can carry a [BiometricKeyVault]
 *  cipher as its CryptoObject: the caller receives the
 *  authenticated result and completes the cryptographic step
 *  (verify the unwrap, or seal the enrolment) — a bare
 *  success callback no longer opens anything by itself. */
private fun showBiometricPrompt(
    context: Context,
    title: String,
    subtitle: String,
    negativeButtonText: String,
    cryptoObject: BiometricPrompt.CryptoObject? = null,
    onSuccess: (BiometricPrompt.AuthenticationResult) -> Unit,
) {
    val activity = context as? FragmentActivity ?: return
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(context),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess(result)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                // Deliberately silent: a dismissal is not an
                // error state for the app — the PIN is right
                // there, and the lock screen says so.
            }
        },
    )
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle(subtitle)
        .setNegativeButtonText(negativeButtonText)
        .apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            }
        }
        .build()
    if (cryptoObject != null) prompt.authenticate(info, cryptoObject)
    else prompt.authenticate(info)
}

/** The automatic prompt: when the app lands on its lock screen
 *  with fingerprint unlock on, ready, and ENROLLED (a wrapped
 *  lock secret exists — 1.2.1), the prompt is simply THERE —
 *  no button press (the owner's standard). Fires once per lock
 *  cycle; a dismissal never re-fires until the app locks
 *  again. The app unlocks only when the authenticated unwrap
 *  verifies against the stored check hash. */
@Composable
private fun PlatformBiometricAutoPrompt(vm: AcademyViewModel) {
    val context = LocalContext.current
    var promptedThisLock by remember { mutableStateOf(false) }
    val title = stringResource(R.string.lock_title)
    val subtitle = stringResource(R.string.lock_biometric_subtitle)
    val usePin = stringResource(R.string.lock_biometric_use_pin)
    LaunchedEffect(vm.phase) {
        if (vm.phase != AppPhase.LOCKED) {
            promptedThisLock = false
            return@LaunchedEffect
        }
        val store = vm.store as? SecureStore ?: return@LaunchedEffect
        val vault = BiometricKeyVault(context, store)
        if (!shouldAutoPromptBiometric(
                locked = true,
                hasPin = store.hasPin(),
                enabled = store.biometricEnabled(),
                wrapReady = vault.wrapReady(),
                readiness = biometricReadiness(context),
                alreadyPrompted = promptedThisLock,
            )
        ) {
            return@LaunchedEffect
        }
        promptedThisLock = true
        val cipher = vault.unlockCipher() ?: return@LaunchedEffect
        showBiometricPrompt(
            context, title, subtitle, usePin,
            BiometricPrompt.CryptoObject(cipher),
        ) { result ->
            val authed = result.cryptoObject?.cipher
            if (authed != null && vault.verifyUnlock(authed)) {
                vm.unlock()
            }
        }
    }
}

/** Retained holder so the plain AcademyViewModel survives
 *  configuration changes exactly as the old AndroidViewModel did. */
class AcademyViewModelHolder(app: Application) : AndroidViewModel(app) {
    val vm: AcademyViewModel = AcademyViewModel(
        store = SecureStore(app),
        catalogCacheDir = File(app.filesDir, "catalog_cache"),
        userAgent = "SentinelAcademyApp/" + BuildConfig.VERSION_NAME + " (Android)",
    )

    override fun onCleared() {
        vm.close()
    }
}

@Composable
fun rememberAcademyViewModel(): AcademyViewModel {
    val holder: AcademyViewModelHolder = viewModel()
    return holder.vm
}

@Composable
fun appVersionName(): String {
    val context = LocalContext.current
    return remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: ""
    }
}

/** This build's versionCode for the update check (1.2.1) —
 *  the Android feed comparison is by code, never by name.
 *  The desktop twin returns null: its edition is not in the
 *  feed, and the checker honestly reports no signal there. */
@Composable
fun appVersionCode(): Long? {
    val context = LocalContext.current
    return remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        }.getOrNull()
    }
}

@Composable
fun rememberUrlOpener(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { url: String ->
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
            Unit
        }
    }
}

/** Android's extra platform settings section is the fingerprint
 *  unlock control (1.1.4): reduced motion is the system's
 *  animator scale (above) and the credential store is the
 *  Android Keystore, but fingerprint unlock is an Android-only
 *  surface, so its switch lives behind this seam. The desktop
 *  edition renders its own section here (its storage posture);
 *  its lock is PIN-only.
 *
 *  The switch reads the same Keystore-backed store the
 *  ViewModel holds (a second wrapper over the same encrypted
 *  file — the underlying preferences are one per file per
 *  process). Turning ON first proves the fingerprint with a
 *  real prompt: the flag is written only on success, so the
 *  app can never be left "on" behind a fingerprint that does
 *  not work. Turning OFF is immediate and needs no prompt. */
@Composable
fun PlatformExtraSettings() {
    val context = LocalContext.current
    val store = remember { SecureStore(context) }
    // Read on every composition: the PIN section above this one
    // can set or remove the PIN during the same Settings visit,
    // and this section's state must follow it (removing the PIN
    // also removes the stored flag — see SecureStore.clearPin).
    val hasPin = store.hasPin()
    var enabled by remember { mutableStateOf(store.biometricEnabled()) }
    val effectiveEnabled = enabled && hasPin
    val readiness = biometricReadiness(context)
    val ready = biometricToggleReady(hasPin, readiness)
    val promptTitle = stringResource(R.string.settings_biometric_prompt_title)
    val promptSubtitle = stringResource(R.string.lock_biometric_subtitle)
    val usePin = stringResource(R.string.lock_biometric_use_pin)

    Spacer(Modifier.height(24.dp))
    SectionLabel(stringResource(R.string.settings_biometric_title))
    Spacer(Modifier.height(8.dp))
    Text(
        stringResource(R.string.settings_biometric_body),
        style = MaterialTheme.typography.bodyMedium,
        color = SentinelMuted,
    )
    Spacer(Modifier.height(10.dp))
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                stringResource(
                    if (effectiveEnabled) R.string.settings_biometric_on
                    else R.string.settings_biometric_off,
                ),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                stringResource(
                    when {
                        !hasPin -> R.string.settings_biometric_requires_pin
                        readiness != BiometricReadiness.READY ->
                            R.string.settings_biometric_unavailable
                        else -> R.string.lock_biometric_subtitle
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = SentinelMuted,
            )
        }
        Switch(
            checked = effectiveEnabled,
            // On is offered only when it can actually work (PIN +
            // ready fingerprint); off is always available.
            enabled = effectiveEnabled || ready,
            onCheckedChange = { wantOn ->
                if (!wantOn) {
                    store.setBiometricEnabled(false)
                    enabled = false
                    // The wrap dies with the switch: blob,
                    // check hash, and Keystore key.
                    BiometricKeyVault(context, store).disable()
                } else if (ready) {
                    // Turning ON is the enrolment (1.2.1): the
                    // confirmation prompt carries the wrap's
                    // encrypt cipher, and the flag is written
                    // only after the wrap is actually sealed —
                    // the app can never be left "on" behind a
                    // fingerprint that does not work, and the
                    // prompt is cryptographic, not a UI flip.
                    val vault = BiometricKeyVault(context, store)
                    val cipher = try {
                        vault.enrollmentCipher()
                    } catch (e: Exception) {
                        null
                    }
                    if (cipher != null) {
                        showBiometricPrompt(
                            context, promptTitle, promptSubtitle, usePin,
                            BiometricPrompt.CryptoObject(cipher),
                        ) { result ->
                            val authed = result.cryptoObject?.cipher
                            if (authed != null && vault.completeEnrollment(authed)) {
                                store.setBiometricEnabled(true)
                                enabled = true
                            }
                        }
                    }
                }
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = SentinelOnGreen,
                checkedTrackColor = SentinelGreen,
                checkedBorderColor = SentinelGreen,
                uncheckedThumbColor = SentinelMuted,
                uncheckedTrackColor = SentinelContainer,
                uncheckedBorderColor = SentinelContainerHigh,
            ),
        )
    }
}
