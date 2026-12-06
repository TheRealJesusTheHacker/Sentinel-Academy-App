package net.sentinelsafeguard.academyapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import net.sentinelsafeguard.academyapp.R
import net.sentinelsafeguard.academyapp.data.Course
import net.sentinelsafeguard.academyapp.data.ResumeItem
import net.sentinelsafeguard.academyapp.data.VideoInfo
import net.sentinelsafeguard.academyapp.data.EXPERT_UNLOCK_URL
import net.sentinelsafeguard.academyapp.data.labAllChecked
import net.sentinelsafeguard.academyapp.data.priceLabel
import net.sentinelsafeguard.academyapp.data.youtubeWatchUrl
import net.sentinelsafeguard.academyapp.ui.theme.SentinelContainer
import net.sentinelsafeguard.academyapp.ui.theme.SentinelGreen
import net.sentinelsafeguard.academyapp.ui.theme.SentinelMuted

// ---------------------------------------------------------------------------
// Improvement program (2026-12-01) surfaces: the course video
// card + locked player, the hands-on lab, the home "Continue
// learning" card, and the guest sign-in prompt.
//
// Honesty rules held throughout:
// - A video card exists only when the server overlay names a
//   video; playback is the platform pane (Android: the native
//   Media3 player over first-party streams — see Platform.kt
//   and SECURITY.md; desktop: an honest system-player/browser
//   handoff).
// - Lab checkboxes are local UI state only. Completion exists
//   only when the server confirms it (lab_done on the catalog
//   overlay, refreshed after the attestation POST).
// - The resume card renders /api/me's `resume` verbatim and is
//   simply absent when the field is missing or empty.
// ---------------------------------------------------------------------------

@Composable
fun VideoCard(
    video: VideoInfo,
    reduced: Boolean,
    onWatch: (VideoInfo) -> Unit,
    // Offline downloads (1.5.0): when a call site supplies the
    // course context, the platform download control renders
    // under the Watch button (Android: the real control;
    // desktop: the honest note). [downloadPermitted] is the
    // pure entitlement rule applied by the call site, which is
    // where the track's access/locked facts live.
    downloadTrack: String? = null,
    downloadCourse: String? = null,
    downloadCourseTitle: String = "",
    downloadPermitted: Boolean = false,
) {
    SentinelCard(modifier = Modifier.fillMaxWidth()) {
        SectionLabel(stringResource(R.string.video_section))
        Spacer(Modifier.height(8.dp))
        Text(
            text = video.title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        if (video.series.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (video.episode > 0) {
                    stringResource(R.string.video_episode, video.series, video.episode)
                } else {
                    video.series
                },
                style = MaterialTheme.typography.bodySmall,
                color = SentinelMuted,
            )
        }
        Spacer(Modifier.height(12.dp))
        PrimaryButton(
            text = stringResource(R.string.video_watch),
            reduced = reduced,
            modifier = Modifier.fillMaxWidth(),
            onClick = { onWatch(video) },
        )
        if (downloadTrack != null && downloadCourse != null) {
            Spacer(Modifier.height(10.dp))
            VideoDownloadControl(
                video = video,
                trackSlug = downloadTrack,
                courseSlug = downloadCourse,
                courseTitle = downloadCourseTitle,
                permitted = downloadPermitted,
                reduced = reduced,
            )
        }
    }
}

/** The lesson's listen-mode card (Wave 6, app 1.6.0): the
 *  heading, the narration's length when the server stated
 *  one, and the platform player seam. The card exists only
 *  when the lesson payload carried audio — which the server
 *  only sends past its entitlement gate — so, like the video
 *  card, it carries no lock state of its own. */
@Composable
fun AudioCard(
    audio: net.sentinelsafeguard.academyapp.data.AudioInfo,
    reduced: Boolean,
) {
    SentinelCard(modifier = Modifier.fillMaxWidth()) {
        SectionLabel(stringResource(R.string.audio_section))
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.audio_listen),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        if (audio.seconds > 0) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(
                    R.string.audio_length,
                    net.sentinelsafeguard.academyapp.data.formatAudioDuration(audio.seconds),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = SentinelMuted,
            )
        }
        Spacer(Modifier.height(12.dp))
        LessonAudioPlayer(audio = audio, reduced = reduced)
    }
}

@Composable
fun VideoPlayerScreen(video: VideoInfo, reduced: Boolean, onBack: () -> Unit) {
    val openUrl = rememberUrlOpener()
    // Fullscreen law (1.5.1): the state machine in
    // PlayerFullscreenLogic decides the pane's shape — the
    // device turning sideways enters fullscreen IN PLACE, the
    // player controller's button toggles it by hand (for
    // rotation-locked devices), and Back in fullscreen exits
    // to the inline pane instead of leaving the lesson. The
    // composition below never changes SHAPE across the toggle:
    // same children in the same order, only modifier values
    // and the header/footer blocks' visibility differ — so
    // the pane never leaves its slot and the player instance
    // inside it (with its position) is never recreated by a
    // rotation or a fullscreen change.
    var fs by remember(video) { mutableStateOf(PlayerFullscreenState()) }
    val isLandscape = rememberIsLandscape()
    // The settle (1.6.1): an orientation report is consumed
    // in the composition that delivers it, not in an effect
    // after it. 1.5.1's LaunchedEffect ran one frame late —
    // the rotation composed a full frame of the INLINE pane
    // inside the landscape window first, then the fullscreen
    // shape landed as a second relayout, and on the player's
    // surface that read as a glitch. Writing the settled
    // state during composition (the documented
    // adjust-state-on-input pattern) makes the rotation and
    // the shape change ONE layout. [settledLandscape] is the
    // last orientation the machine consumed; toggle and Back
    // write [fs] directly and never touch it — orientation
    // reports only ever flow through the settle.
    var settledLandscape by remember(video) { mutableStateOf<Boolean?>(null) }
    playerFullscreenSettle(fs, settledLandscape, isLandscape)?.let { (next, settled) ->
        fs = next
        settledLandscape = settled
    }
    PlatformPlayerDisplayEffects(
        fullscreen = fs.fullscreen,
        holdLandscape = fs.orientationRequest == PlayerOrientationRequest.LANDSCAPE,
    )
    PlatformBackHandler(enabled = fs.fullscreen) {
        playerFullscreenOnBack(fs, isLandscape)?.let { fs = it }
    }
    val chromeHidden = fs.fullscreen
    val scrollState = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                if (chromeHidden) Color.Black
                else MaterialTheme.colorScheme.background
            )
            // Scrollable (layout fit, 1.2.1): on a short
            // viewport (landscape, split-screen, 1.3x font
            // scale) the title + 16:9 pane can exceed the
            // height; the pane must stay reachable, not clip.
            // Fullscreen drops the scroll: the pane IS the
            // viewport there.
            .then(
                if (chromeHidden) Modifier
                else Modifier.verticalScroll(scrollState)
            )
            .padding(if (chromeHidden) 0.dp else 20.dp),
    ) {
        Column(
            modifier = if (chromeHidden) {
                Modifier.height(0.dp).alpha(0f)
            } else {
                Modifier
            },
        ) {
            GhostButton(stringResource(R.string.common_back), onClick = onBack, reduced = reduced)
            Spacer(Modifier.height(16.dp))
            Text(
                text = video.title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (video.series.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (video.episode > 0) {
                        stringResource(R.string.video_episode, video.series, video.episode)
                    } else {
                        video.series
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = SentinelMuted,
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        VideoPlayerPane(
            video = video,
            modifier = if (chromeHidden) {
                Modifier.fillMaxSize()
            } else {
                Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            },
            fullscreen = chromeHidden,
            onToggleFullscreen = {
                fs = playerFullscreenOnToggle(fs, isLandscape)
            },
        )
        Column(
            modifier = if (chromeHidden) {
                Modifier.height(0.dp).alpha(0f)
            } else {
                Modifier
            },
        ) {
            // "Open on YouTube" (1.2.2, mirror parity; since 1.3.0
            // the SECONDARY affordance): playback is native now,
            // but the button stays under the pane on BOTH surfaces
            // as the standing escape — the only affordance for a
            // video with no first-party stream, and the way out
            // when native playback fails. Wired through the
            // platform URL opener (Android: ACTION_VIEW; desktop:
            // the system browser). The URL comes from
            // youtubeWatchUrl — a malformed id shows no button
            // rather than a URL built from unvalidated input.
            val watchUrl = youtubeWatchUrl(video.id)
            if (watchUrl != null) {
                Spacer(Modifier.height(16.dp))
                GhostButton(
                    text = stringResource(R.string.video_open_external),
                    onClick = { openUrl(watchUrl) },
                    modifier = Modifier.fillMaxWidth(),
                    reduced = reduced,
                )
            }
        }
    }
}

/** The road's lab section for one course: title + honest meta,
 *  the server's done state when the overlay carries it, and the
 *  way into the lab screen. Renders nothing when the course has
 *  no lab — absence is the truthful state, not an empty card. */
@Composable
fun LabRoadSection(
    course: Course,
    reduced: Boolean,
    onOpenLab: () -> Unit,
) {
    val lab = course.lab ?: return
    Spacer(Modifier.height(12.dp))
    SentinelCard(modifier = Modifier.fillMaxWidth()) {
        SectionLabel(stringResource(R.string.lab_section))
        Spacer(Modifier.height(8.dp))
        Text(
            text = lab.title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.lab_meta, lab.minutes, lab.stepCount),
            style = MaterialTheme.typography.bodySmall,
            color = SentinelMuted,
        )
        if (course.labDone == true) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                DrawnTick(modifier = Modifier.size(18.dp), playKey = 1, reduced = reduced)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.lab_done_badge),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SentinelGreen,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        GhostButton(
            text = stringResource(R.string.lab_open),
            reduced = reduced,
            modifier = Modifier.fillMaxWidth(),
            onClick = onOpenLab,
        )
    }
}

@Composable
fun LabScreen(
    vm: AcademyViewModel,
    trackSlug: String,
    courseSlug: String,
    reduced: Boolean,
    onBack: () -> Unit,
    onRequireSignIn: () -> Unit,
) {
    val course = vm.catalog?.tracks?.firstOrNull { it.slug == trackSlug }
        ?.courses?.firstOrNull { it.slug == courseSlug }
    val lab = course?.lab
    var checked by remember(trackSlug, courseSlug, lab?.id) { mutableStateOf<Set<Int>>(emptySet()) }
    var localConfirmed by remember(trackSlug, courseSlug, lab?.id) { mutableStateOf(false) }
    var failure by remember(trackSlug, courseSlug, lab?.id) { mutableStateOf<String?>(null) }
    var attemptedEarly by remember(trackSlug, courseSlug, lab?.id) { mutableStateOf(false) }
    val done = course?.labDone == true || localConfirmed
    val notConfirmed = stringResource(R.string.lab_not_confirmed)
    val network = stringResource(R.string.error_network)

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
    ) {
        item {
            GhostButton(stringResource(R.string.common_back), onClick = onBack, reduced = reduced)
            Spacer(Modifier.height(16.dp))
        }
        if (lab == null || course == null) {
            item {
                if (vm.catalogFailed) {
                    ErrorLine(stringResource(R.string.error_network))
                } else {
                    LoadingBlock()
                }
            }
            return@LazyColumn
        }
        item {
            SectionLabel(stringResource(R.string.lab_section))
            Spacer(Modifier.height(8.dp))
            Text(
                text = lab.title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.lab_meta, lab.minutes, lab.stepCount),
                style = MaterialTheme.typography.bodySmall,
                color = SentinelMuted,
            )
            if (lab.intro.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = lab.intro,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            Spacer(Modifier.height(18.dp))
            SectionLabel(stringResource(R.string.lab_steps_title))
            Spacer(Modifier.height(10.dp))
        }
        lab.steps.forEachIndexed { idx, step ->
            item {
                val isChecked = idx in checked
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !done) {
                            checked = if (isChecked) checked - idx else checked + idx
                            attemptedEarly = false
                        }
                        // Touch floor (layout fit, 1.2.1):
                        // the whole step row is the checkbox —
                        // at least 48dp tall even for a one-line
                        // step (24dp box + 16dp padding was 40).
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (isChecked || done) SentinelGreen else SentinelContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isChecked || done) {
                            DrawnTick(modifier = Modifier.size(15.dp), playKey = 1, reduced = reduced)
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = step.t,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        if (step.verify.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = stringResource(R.string.lab_verify, step.verify),
                                style = MaterialTheme.typography.bodySmall,
                                color = SentinelMuted,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
        item {
            Spacer(Modifier.height(14.dp))
            if (done) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DrawnTick(modifier = Modifier.size(22.dp), playKey = 1, reduced = reduced)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.lab_completed),
                        style = MaterialTheme.typography.titleMedium,
                        color = SentinelGreen,
                    )
                }
            } else if (!vm.isSignedIn()) {
                Text(
                    text = stringResource(R.string.lab_signin_required),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SentinelMuted,
                )
                Spacer(Modifier.height(10.dp))
                PrimaryButton(
                    text = stringResource(R.string.preview_signin),
                    reduced = reduced,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onRequireSignIn,
                )
            } else {
                Text(
                    text = stringResource(R.string.lab_attest_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = SentinelMuted,
                )
                Spacer(Modifier.height(10.dp))
                if (attemptedEarly && !labAllChecked(checked.size, lab.stepCount)) {
                    ErrorLine(stringResource(R.string.lab_all_steps_first))
                    Spacer(Modifier.height(8.dp))
                }
                failure?.let {
                    ErrorLine(it)
                    Spacer(Modifier.height(8.dp))
                }
                PrimaryButton(
                    text = stringResource(R.string.lab_attest),
                    busy = vm.labBusy,
                    reduced = reduced,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (!labAllChecked(checked.size, lab.stepCount)) {
                            attemptedEarly = true
                        } else {
                            failure = null
                            vm.completeLab(trackSlug, courseSlug) { ok, msg ->
                                if (ok) {
                                    localConfirmed = true
                                } else {
                                    failure = when (msg) {
                                        AcademyViewModel.LAB_NOT_CONFIRMED -> notConfirmed
                                        AcademyViewModel.SIGNIN_REQUIRED -> {
                                            onRequireSignIn(); null
                                        }
                                        AcademyViewModel.NETWORK_ERROR -> network
                                        null -> network
                                        else -> msg
                                    }
                                }
                            }
                        }
                    },
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/** Home's "Continue learning" card: one row per /api/me resume
 *  entry, deep-linking through the callback into the existing
 *  road/lesson/exam navigation. Absent entirely when the server
 *  sent no resume entries — a missing field must never break
 *  Home or render an empty promise. */
@Composable
fun ContinueLearningCard(
    vm: AcademyViewModel,
    reduced: Boolean,
    onResume: (ResumeItem) -> Unit,
) {
    val resume = vm.me?.resume ?: emptyList()
    if (resume.isEmpty()) return
    SentinelCard(modifier = Modifier.fillMaxWidth()) {
        SectionLabel(stringResource(R.string.home_continue_title))
        Spacer(Modifier.height(10.dp))
        resume.forEachIndexed { idx, item ->
            if (idx > 0) Spacer(Modifier.height(10.dp))
            val trackName = vm.catalog?.tracks?.firstOrNull { it.slug == item.track }?.name
            Column {
                Text(
                    text = stringResource(
                        when (item.kind) {
                            "quiz" -> R.string.resume_kind_quiz
                            "final" -> R.string.resume_kind_final
                            else -> R.string.resume_kind_lesson
                        },
                    ).uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    color = SentinelGreen,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = item.title.ifBlank { item.course },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                if (!trackName.isNullOrBlank()) {
                    Text(
                        text = trackName,
                        style = MaterialTheme.typography.bodySmall,
                        color = SentinelMuted,
                    )
                }
                Spacer(Modifier.height(8.dp))
                GhostButton(
                    text = stringResource(R.string.home_continue_cta),
                    reduced = reduced,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onResume(item) },
                )
            }
        }
    }
}

/** The Expert paywall surface (1.4.0): where every locked
 *  tap and every server paywall refusal lands. It states the
 *  deal plainly — what Expert includes, the one-time price
 *  the server named (or no figure when it named none), and
 *  the promo exemption — and its one action hands the
 *  server's own unlock page to the system browser: checkout
 *  is external by design (a direct APK, not a Play listing),
 *  and the web page carries the signed-in session, the live
 *  price and the honest checkout state. */
@Composable
fun ExpertPaywallScreen(
    vm: AcademyViewModel,
    trackSlug: String,
    reduced: Boolean,
    onBack: () -> Unit,
) {
    val track = vm.catalog?.tracks?.firstOrNull { it.slug == trackSlug }
    val openUrl = rememberUrlOpener()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        GhostButton(stringResource(R.string.common_back), onClick = onBack, reduced = reduced)
        Spacer(Modifier.height(16.dp))
        if (track == null) {
            if (vm.catalogFailed) {
                ErrorLine(stringResource(R.string.error_network))
            } else {
                LoadingBlock()
            }
            return@Column
        }
        SectionLabel(stringResource(R.string.paywall_title))
        Spacer(Modifier.height(8.dp))
        Text(
            text = track.name,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.paywall_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(18.dp))
        SectionLabel(stringResource(R.string.paywall_includes_title))
        Spacer(Modifier.height(8.dp))
        listOf(
            R.string.paywall_includes_courses,
            R.string.paywall_includes_labs,
            R.string.paywall_includes_final,
            R.string.paywall_includes_cert,
        ).forEach { res ->
            Row(verticalAlignment = Alignment.Top) {
                DrawnTick(modifier = Modifier.size(18.dp), playKey = 1, reduced = reduced)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(res),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(10.dp))
        priceLabel(track.priceCents)?.let { price ->
            Text(
                text = stringResource(R.string.paywall_price, price),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(12.dp))
        }
        PrimaryButton(
            text = stringResource(R.string.paywall_unlock),
            reduced = reduced,
            modifier = Modifier.fillMaxWidth(),
            onClick = { openUrl(EXPERT_UNLOCK_URL) },
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.paywall_promo_note),
            style = MaterialTheme.typography.bodySmall,
            color = SentinelMuted,
        )
    }
}

/** The owned-state welcome (Wave 1's app-side follow-up,
 *  shipped in 1.6.0): the paywall surface's entitled twin.
 *  Where the web unlock page greets an entitled member with
 *  gratitude and a live-counted inventory, the app's road for
 *  an entitled paid track opens with this card: the Expert
 *  Member marker, the thank-you, and what the member owns —
 *  counted live from the catalog payload itself (courses,
 *  lessons, labs, the final's bank/draw/minutes/pass mark),
 *  never from figures baked into the client. When /api/me
 *  carries a resume entry for this track, the card offers the
 *  web's second button too: pick up where you left off. No
 *  money-back language anywhere — the owner's ruling. */
@Composable
fun ExpertWelcomeCard(
    vm: AcademyViewModel,
    track: net.sentinelsafeguard.academyapp.data.Track,
    reduced: Boolean,
    onResume: (ResumeItem) -> Unit = {},
) {
    val inventory = net.sentinelsafeguard.academyapp.data.expertInventory(track) ?: return
    SentinelCard(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(SentinelContainer)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text(
                text = stringResource(R.string.welcome_member_pill),
                style = MaterialTheme.typography.labelMedium,
                color = SentinelGreen,
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.welcome_expert_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.welcome_expert_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(
                R.string.welcome_counts,
                inventory.coreCourses,
                inventory.electives,
                inventory.lessons,
                inventory.labs,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = SentinelMuted,
        )
        track.final?.let { fin ->
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(
                    R.string.welcome_final,
                    fin.bankQuestions,
                    fin.draw,
                    fin.minutes,
                    fin.passPct,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = SentinelMuted,
            )
        }
        val resumeItem = vm.me?.resume?.firstOrNull { it.track == track.slug }
        if (resumeItem != null) {
            Spacer(Modifier.height(12.dp))
            PrimaryButton(
                text = stringResource(R.string.welcome_resume_cta),
                reduced = reduced,
                modifier = Modifier.fillMaxWidth(),
                onClick = { onResume(resumeItem) },
            )
        }
    }
}

/** The guest sign-in prompt: shown where a signed-out learner
 *  meets a gated action (preview check submit, gated lesson).
 *  It states the gate as itself and offers the way in — never
 *  an error costume. */
@Composable
fun SignInPromptCard(reduced: Boolean, onSignIn: () -> Unit) {
    SentinelCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.lesson_signin_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.lesson_signin_body),
            style = MaterialTheme.typography.bodyMedium,
            color = SentinelMuted,
        )
        Spacer(Modifier.height(12.dp))
        PrimaryButton(
            text = stringResource(R.string.preview_signin),
            reduced = reduced,
            modifier = Modifier.fillMaxWidth(),
            onClick = onSignIn,
        )
    }
}
