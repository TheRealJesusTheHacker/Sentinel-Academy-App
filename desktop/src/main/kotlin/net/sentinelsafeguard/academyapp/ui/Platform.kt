package net.sentinelsafeguard.academyapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.Locale
import net.sentinelsafeguard.academyapp.R
import net.sentinelsafeguard.academyapp.data.DesktopStore
import net.sentinelsafeguard.academyapp.data.VideoInfo
import net.sentinelsafeguard.academyapp.data.youtubeWatchUrl
import net.sentinelsafeguard.academyapp.desktop.DesktopStrings
import net.sentinelsafeguard.academyapp.ui.theme.SentinelContainer
import net.sentinelsafeguard.academyapp.ui.theme.SentinelContainerHigh
import net.sentinelsafeguard.academyapp.ui.theme.SentinelGreen
import net.sentinelsafeguard.academyapp.ui.theme.SentinelMuted
import net.sentinelsafeguard.academyapp.ui.theme.SentinelOnGreen
import org.jetbrains.skia.Image as SkiaImage
import androidx.compose.ui.graphics.toComposeImageBitmap

// ---------------------------------------------------------------------------
// Platform.kt — DESKTOP implementations of the port seams.
// Signatures are identical to the Android Platform.kt; behavior
// notes live on each function where desktop genuinely differs.
// ---------------------------------------------------------------------------

/** The desktop store instance backing desktop preferences (the
 *  credential store itself is created with the view model; both
 *  instances address the same OS/file backend). */
private val prefsStore: DesktopStore by lazy { DesktopStore() }

private object MotionPrefs {
    var enabled: Boolean by mutableStateOf(prefsStore.pref("reduce_motion") == "1")
        private set

    fun set(value: Boolean) {
        enabled = value
        prefsStore.setPref("reduce_motion", if (value) "1" else "0")
    }
}

private fun stringsFor(locale: Locale): Map<Int, String> =
    if (locale.language == "es") DesktopStrings.ES else DesktopStrings.EN

@Composable
fun stringResource(id: Int): String =
    stringsFor(Locale.getDefault())[id] ?: DesktopStrings.EN[id] ?: ""

@Composable
fun stringResource(id: Int, vararg formatArgs: Any): String {
    val template = stringResource(id)
    return runCatching { String.format(Locale.getDefault(), template, *formatArgs) }
        .getOrDefault(template)
}

@Composable
fun painterResource(id: Int): Painter {
    val path = when (id) {
        R.drawable.academy_mark -> "images/academy_mark.png"
        R.drawable.sentinel_logo -> "images/sentinel_logo.jpg"
        else -> "images/academy_mark.png"
    }
    return remember(path) {
        val bytes = requireNotNull(
            Thread.currentThread().contextClassLoader.getResourceAsStream(path),
        ) { "missing desktop resource $path" }.readAllBytes()
        BitmapPainter(SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap())
    }
}

/** Desktop reduced motion is the app's own setting (Settings →
 *  Reduce motion, persisted in the desktop store); there is no
 *  desktop animator-scale equivalent to read. */
@Composable
fun rememberReducedMotion(): Boolean = MotionPrefs.enabled

/** Desktop has no system back gesture; detail screens carry
 *  their own Back controls (the shared Lesson/Exam surfaces do),
 *  and window close is the window's own chrome. Honest no-op. */
@Composable
fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
}

/** Player orientation seams (1.5.1), desktop twins: a desktop
 *  window is never "rotated to landscape" — its shape is the
 *  user's own — so the orientation reads false and the shared
 *  video screen's fullscreen state machine simply never
 *  engages here. Playback on desktop is the system-player
 *  handoff below, whose window the user sizes as they like. */
@Composable
fun rememberIsLandscape(): Boolean = false

/** Desktop twin of the player display effects: no system bars
 *  to hide and no orientation to hold — the window frame is
 *  the chrome. Honest no-op. */
@Composable
fun PlatformPlayerDisplayEffects(fullscreen: Boolean, holdLandscape: Boolean) {
}

/** Window-focus twin of the Android lifecycle law: losing window
 *  focus during a live paper counts as a backgrounding (the
 *  score call's honest `blurs`); regaining focus runs the lock
 *  rule (the shared ViewModel's — since 1.3.0 with the
 *  warm-return grace, live papers excepted). */
@Composable
fun PlatformLifecycleEffects(vm: AcademyViewModel) {
    val focused = LocalWindowInfo.current.isWindowFocused
    var wasFocused by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(focused) {
        val prev = wasFocused
        wasFocused = focused
        if (prev == null) return@LaunchedEffect
        if (!focused) {
            vm.noteBackgrounded()
        } else {
            vm.relockIfArmed()
        }
    }
}

/** Desktop video: Compose Desktop carries no WebView in this
 *  app's pinned graph and none is added — the pane is an
 *  honest handoff to the system player/browser; nothing here
 *  pretends playback happens inside the desktop window. Since
 *  1.3.0 (desktop 1.0.6), when the video carries a first-party
 *  stream the handoff opens the progressive MP4 (the system
 *  player/browser plays OUR file); YouTube is the target only
 *  when the video has no stream. The shared VideoPlayerScreen
 *  also carries its own "Open on YouTube" button under the
 *  pane on both surfaces — the standing external escape. */
@Composable
fun VideoPlayerPane(
    video: VideoInfo,
    modifier: Modifier = Modifier,
    // Fullscreen (1.5.1): accepted for signature parity with
    // the Android pane and deliberately unused — desktop
    // playback is a handoff to the system player, whose own
    // window carries its own fullscreen. Nothing here
    // pretends otherwise.
    fullscreen: Boolean = false,
    onToggleFullscreen: (() -> Unit)? = null,
) {
    val openUrl = rememberUrlOpener()
    Column(modifier = modifier) {
        val mp4 = video.streamMp4Url
        if (mp4 != null) {
            PrimaryButton(
                text = stringResource(R.string.video_open_stream),
                onClick = { openUrl(mp4) },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            val watchUrl = youtubeWatchUrl(video.id)
            if (watchUrl != null) {
                PrimaryButton(
                    text = stringResource(R.string.video_open_external),
                    onClick = { openUrl(watchUrl) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** Desktop twin of the listen-mode seam (1.6.0): Compose
 *  Desktop carries no media player in this app's pinned
 *  graph, so — exactly like the video pane above — the audio
 *  card hands the narration MP3 to the system player/browser.
 *  Nothing here pretends playback happens inside the desktop
 *  window. */
@Composable
fun LessonAudioPlayer(
    audio: net.sentinelsafeguard.academyapp.data.AudioInfo,
    reduced: Boolean,
) {
    val openUrl = rememberUrlOpener()
    PrimaryButton(
        text = stringResource(R.string.audio_open_external),
        onClick = { openUrl(audio.url) },
        modifier = Modifier.fillMaxWidth(),
        reduced = reduced,
    )
}

// ---------------------------------------------------------------------------
// Offline downloads (1.5.0) — the DESKTOP seam twins.
//
// Downloads are an Android capability: the engine is Media3's
// DownloadManager, and Media3 has no desktop twin in the
// pinned graph. The desktop edition therefore keeps NO
// downloads — these twins render the honest note where the
// Android app renders its controls, and the purge is a no-op
// because there is nothing on a desktop to purge. Desktop
// playback stays the stream / system-player handoff.
// ---------------------------------------------------------------------------

@Composable
fun VideoDownloadControl(
    video: VideoInfo,
    trackSlug: String,
    courseSlug: String,
    courseTitle: String,
    permitted: Boolean,
    reduced: Boolean,
) {
    if (!permitted) return
    if (net.sentinelsafeguard.academyapp.data.downloadSourceFor(video) == null) return
    Text(
        stringResource(R.string.downloads_android_only),
        style = MaterialTheme.typography.bodySmall,
        color = SentinelMuted,
    )
}

@Composable
fun DownloadsSettingsSection(vm: AcademyViewModel, reduced: Boolean) {
    Spacer(Modifier.height(24.dp))
    SectionLabel(stringResource(R.string.downloads_title))
    Spacer(Modifier.height(8.dp))
    Text(
        stringResource(R.string.downloads_android_only),
        style = MaterialTheme.typography.bodyMedium,
        color = SentinelMuted,
    )
}

/** Desktop keeps no downloaded videos, so an entitlement loss
 *  has nothing to delete here. (Cached lessons are shared code
 *  and ARE purged — by the ViewModel itself, on both platforms.) */
fun platformPurgeLockedDownloads(lockedTracks: Set<String>) {
}

/** Desktop twin of the safe-area seam (layout fit, 1.2.1):
 *  identity — a desktop window has no system bars; its chrome
 *  is the window frame, and shared surfaces must not gain
 *  phantom padding for bars that do not exist. (@Composable
 *  because the Android twin reads WindowInsets.systemBars,
 *  a composable getter; the signatures must stay identical.) */
@Composable
fun Modifier.platformSafeAreaPadding(): Modifier = this

@Composable
fun rememberAcademyViewModel(): AcademyViewModel {
    val vm = remember {
        AcademyViewModel(
            store = DesktopStore(),
            catalogCacheDir = File(DesktopStore.configDir(), "catalog_cache"),
            userAgent = "SentinelAcademyApp/1.0.7 (Desktop)",
        )
    }
    DisposableEffect(vm) {
        onDispose { vm.close() }
    }
    return vm
}

@Composable
fun appVersionName(): String = "1.0.7"

/** Desktop twin of the update-check seam (1.0.4+): the feed
 *  carries Android editions only, so there is no honest code
 *  to compare — null makes the checker report no signal and
 *  offer the products page, never a guess. */
@Composable
fun appVersionCode(): Long? = null

@Composable
fun rememberUrlOpener(): (String) -> Unit = remember {
    { url: String ->
        runCatching {
            if (java.awt.Desktop.isDesktopSupported()) {
                java.awt.Desktop.getDesktop().browse(java.net.URI(url))
            } else {
                ProcessBuilder("xdg-open", url).start()
            }
        }
        Unit
    }
}

/** Desktop-only settings section: the Reduce motion switch (the
 *  setting rememberReducedMotion honors) and the honest
 *  credential-storage label for THIS machine — OS key storage
 *  when it is actually in use, the labeled file fallback when
 *  it is not. */
@Composable
fun PlatformExtraSettings() {
    Spacer(Modifier.height(24.dp))
    Text(
        stringResource(R.string.settings_reduce_motion),
        style = MaterialTheme.typography.labelMedium,
        color = SentinelMuted,
    )
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                stringResource(R.string.settings_reduce_motion),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                stringResource(R.string.settings_reduce_motion_body),
                style = MaterialTheme.typography.bodySmall,
                color = SentinelMuted,
            )
        }
        Switch(
            checked = MotionPrefs.enabled,
            onCheckedChange = { MotionPrefs.set(it) },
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
    Spacer(Modifier.height(8.dp))
    Text(
        stringResource(
            if (DesktopStore.osKeyStorageActive) {
                R.string.about_storage_os
            } else {
                R.string.about_storage_fallback
            },
        ),
        style = MaterialTheme.typography.bodySmall,
        color = SentinelMuted,
    )
}
