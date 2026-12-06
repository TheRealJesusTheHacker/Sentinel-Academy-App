package net.sentinelsafeguard.academyapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import net.sentinelsafeguard.academyapp.R
import net.sentinelsafeguard.academyapp.data.Track
import net.sentinelsafeguard.academyapp.ui.theme.SentinelContainer
import net.sentinelsafeguard.academyapp.ui.theme.SentinelGreen
import net.sentinelsafeguard.academyapp.ui.theme.SentinelMuted
import net.sentinelsafeguard.academyapp.ui.theme.SentinelSurfaceVariant

// ---------------------------------------------------------------------------
// AppRoot — the whole app, phase 2: the real Academy, section by
// section against the LIVE API (contract BUILD RECORD 2026-11-10).
//
// Phase machine: BOOT (stored session checked) -> LOCKED (PIN set
// + session stored) -> AUTH / PENDING_CONFIRM -> MAIN.
// MAIN = four tabs (Home, Tracks, Certificates, Settings) with
// detail surfaces (road, lesson, exam) above them.
//
// Lifecycle law wired here:
// - ON_STOP during a live exam paper increments the VM's honest
//   backgrounding count (the score call's `blurs`, contract §4.4).
// - Return from background with the lock armed re-locks: the PIN
//   protects the stored session on this device.
// ---------------------------------------------------------------------------

private enum class Tab(val labelRes: Int, val icon: ImageVector) {
    HOME(R.string.nav_home, Icons.Filled.Home),
    TRACKS(R.string.nav_tracks, Icons.Filled.School),
    CERTS(R.string.nav_certs, Icons.Filled.WorkspacePremium),
    SETTINGS(R.string.nav_settings, Icons.Filled.Settings),
}

private sealed interface Detail {
    data class Road(val trackSlug: String) : Detail
    data class Lesson(val track: String, val course: String, val lesson: String) : Detail
    data class Exam(val track: String, val kind: String, val course: String?, val mode: String?) : Detail
    data class Lab(val track: String, val course: String) : Detail
    data class Video(val video: net.sentinelsafeguard.academyapp.data.VideoInfo) : Detail
    data class Paywall(val trackSlug: String) : Detail
    data object FlashcardsHome : Detail
    data class FlashcardDeck(val track: String, val course: String) : Detail
    data object FlashcardQueue : Detail
}

@Composable
fun AppRoot() {
    val vm: AcademyViewModel = rememberAcademyViewModel()
    val reduced = rememberReducedMotion()
    var tab by remember { mutableStateOf(Tab.HOME) }
    var detail by remember { mutableStateOf<Detail?>(null) }
    // Where a video was opened from, so its Back returns there
    // (road or lesson), not to the top.
    var videoReturn by remember { mutableStateOf<Detail?>(null) }
    val openVideo: (net.sentinelsafeguard.academyapp.data.VideoInfo) -> Unit = { v ->
        videoReturn = detail
        detail = Detail.Video(v)
    }
    val requireSignIn: () -> Unit = {
        detail = null
        videoReturn = null
        vm.exitPreviewToAuth()
    }
    val openResume: (net.sentinelsafeguard.academyapp.data.ResumeItem) -> Unit = { item ->
        detail = when {
            item.kind == "quiz" -> Detail.Exam(item.track, "quiz", item.course, null)
            item.kind == "final" -> Detail.Exam(item.track, "final", null, "exam")
            item.lesson != null -> {
                vm.openLesson(item.track, item.course, item.lesson)
                Detail.Lesson(item.track, item.course, item.lesson)
            }
            else -> Detail.Road(item.track)
        }
    }

    PlatformLifecycleEffects(vm)

    // Navigation never outlives the auth surface: landing on
    // AUTH (sign-out, expiry, preview exit) clears any detail a
    // previous phase left open, so guest browsing always starts
    // at the tracks list.
    LaunchedEffect(vm.phase) {
        if (vm.phase == AppPhase.AUTH) {
            detail = null
            videoReturn = null
        }
    }

    // Expert paywall (1.4.0): a server paywall refusal anywhere
    // (lesson, check, paper, lab) routes here — the paywall
    // surface for that track, never a raw error or a dead end.
    LaunchedEffect(vm.paywallSignal) {
        vm.paywallSignal?.let { slug ->
            detail = Detail.Paywall(slug)
            vm.clearPaywallSignal()
        }
    }

    PlatformBackHandler(enabled = detail != null) {
        detail = when (val d = detail) {
            is Detail.Lesson -> Detail.Road(d.track)
            is Detail.Lab -> Detail.Road(d.track)
            is Detail.Paywall -> Detail.Road(d.trackSlug)
            is Detail.FlashcardDeck -> Detail.FlashcardsHome
            is Detail.FlashcardQueue -> Detail.FlashcardsHome
            is Detail.FlashcardsHome -> null
            is Detail.Video -> videoReturn
            is Detail.Exam -> {
                vm.clearExam()
                Detail.Road(d.track)
            }
            else -> null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // Edge-to-edge (layout fit, 1.2.1): the background
            // paints full-bleed, but every screen's content —
            // including the bottom bar — is padded clear of the
            // status and navigation bars by the platform seam
            // (Android: system-bar insets; desktop: identity).
            .platformSafeAreaPadding(),
    ) {
        when (vm.phase) {
            AppPhase.BOOT -> LoadingBlock()
            AppPhase.LOCKED -> LockScreen(vm, reduced)
            AppPhase.AUTH -> AuthScreen(vm, reduced)
            AppPhase.PENDING_CONFIRM -> PendingConfirmScreen(vm)
            AppPhase.PREVIEW -> {
                // Guest browsing: the anonymous catalog, the
                // road, the first lesson of each course, course
                // videos and labs to read — every gated action
                // routes to the sign-in prompt, and the header
                // states the terms up front.
                Column(Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SentinelSurfaceVariant)
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.preview_banner),
                            style = MaterialTheme.typography.bodySmall,
                            color = SentinelMuted,
                        )
                        Spacer(Modifier.height(10.dp))
                        GhostButton(
                            text = stringResource(R.string.preview_signin),
                            reduced = reduced,
                            onClick = requireSignIn,
                        )
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (val d = detail) {
                            is Detail.Road -> TrackRoadScreen(
                                vm = vm,
                                trackSlug = d.trackSlug,
                                reduced = reduced,
                                onOpenLesson = { t, c, l ->
                                    vm.openLesson(t, c, l)
                                    detail = Detail.Lesson(t, c, l)
                                },
                                onStartQuiz = { _, _ -> requireSignIn() },
                                onStartFinal = { _, _ -> requireSignIn() },
                                onOpenVideo = openVideo,
                                onOpenLab = { t, c -> detail = Detail.Lab(t, c) },
                                onOpenPaywall = { t -> detail = Detail.Paywall(t) },
                                onResume = openResume,
                            )
                            is Detail.Paywall -> ExpertPaywallScreen(
                                vm = vm,
                                trackSlug = d.trackSlug,
                                reduced = reduced,
                                onBack = { detail = Detail.Road(d.trackSlug) },
                            )
                            is Detail.Lesson -> LessonScreen(
                                vm = vm,
                                reduced = reduced,
                                onNavigateLesson = { t, c, l ->
                                    vm.openLesson(t, c, l)
                                    detail = Detail.Lesson(t, c, l)
                                },
                                onBack = { detail = Detail.Road(d.track) },
                                onRequireSignIn = requireSignIn,
                                onOpenVideo = openVideo,
                            )
                            is Detail.Lab -> LabScreen(
                                vm = vm,
                                trackSlug = d.track,
                                courseSlug = d.course,
                                reduced = reduced,
                                onBack = { detail = Detail.Road(d.track) },
                                onRequireSignIn = requireSignIn,
                            )
                            is Detail.Video -> VideoPlayerScreen(
                                video = d.video,
                                reduced = reduced,
                                onBack = { detail = videoReturn },
                            )
                            is Detail.Exam -> {
                                // Exams never open for guests; the
                                // road's quiz/final callbacks route
                                // to sign-in before this can render.
                                LoadingBlock()
                            }
                            is Detail.FlashcardsHome, is Detail.FlashcardDeck,
                            is Detail.FlashcardQueue -> {
                                // Flashcards need an account (the
                                // endpoints answer 401 to guests);
                                // guests have no path here — the
                                // entry points live on Home, which
                                // guest browsing never shows.
                                LoadingBlock()
                            }
                            null -> TracksScreen(vm, reduced) { t: Track ->
                                detail = Detail.Road(t.slug)
                            }
                        }
                    }
                }
            }
            AppPhase.MAIN -> {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (val d = detail) {
                            is Detail.Road -> TrackRoadScreen(
                                vm = vm,
                                trackSlug = d.trackSlug,
                                reduced = reduced,
                                onOpenLesson = { t, c, l ->
                                    vm.openLesson(t, c, l)
                                    detail = Detail.Lesson(t, c, l)
                                },
                                onStartQuiz = { t, c ->
                                    detail = Detail.Exam(t, "quiz", c, null)
                                },
                                onStartFinal = { t, mode ->
                                    detail = Detail.Exam(t, "final", null, mode)
                                },
                                onOpenVideo = openVideo,
                                onOpenLab = { t, c -> detail = Detail.Lab(t, c) },
                                onOpenPaywall = { t -> detail = Detail.Paywall(t) },
                                onResume = openResume,
                            )
                            is Detail.Paywall -> ExpertPaywallScreen(
                                vm = vm,
                                trackSlug = d.trackSlug,
                                reduced = reduced,
                                onBack = { detail = Detail.Road(d.trackSlug) },
                            )
                            is Detail.Lesson -> LessonScreen(
                                vm = vm,
                                reduced = reduced,
                                onNavigateLesson = { t, c, l ->
                                    vm.openLesson(t, c, l)
                                    detail = Detail.Lesson(t, c, l)
                                },
                                onBack = { detail = Detail.Road(d.track) },
                                onRequireSignIn = requireSignIn,
                                onOpenVideo = openVideo,
                            )
                            is Detail.Lab -> LabScreen(
                                vm = vm,
                                trackSlug = d.track,
                                courseSlug = d.course,
                                reduced = reduced,
                                onBack = { detail = Detail.Road(d.track) },
                                onRequireSignIn = requireSignIn,
                            )
                            is Detail.Video -> VideoPlayerScreen(
                                video = d.video,
                                reduced = reduced,
                                onBack = { detail = videoReturn },
                            )
                            is Detail.Exam -> ExamScreen(
                                vm = vm,
                                track = d.track,
                                kind = d.kind,
                                course = d.course,
                                mode = d.mode,
                                reduced = reduced,
                                onDone = { detail = Detail.Road(d.track) },
                                onGoCerts = {
                                    detail = null
                                    tab = Tab.CERTS
                                },
                            )
                            is Detail.FlashcardsHome -> FlashcardsHomeScreen(
                                vm = vm,
                                reduced = reduced,
                                onBack = { detail = null },
                                onOpenDeck = { t, c -> detail = Detail.FlashcardDeck(t, c) },
                                onOpenQueue = { detail = Detail.FlashcardQueue },
                                onOpenPaywall = { t -> detail = Detail.Paywall(t) },
                            )
                            is Detail.FlashcardDeck -> FlashcardDeckScreen(
                                vm = vm,
                                trackSlug = d.track,
                                courseSlug = d.course,
                                reduced = reduced,
                                onBack = { detail = Detail.FlashcardsHome },
                            )
                            is Detail.FlashcardQueue -> FlashcardQueueScreen(
                                vm = vm,
                                reduced = reduced,
                                onBack = { detail = Detail.FlashcardsHome },
                            )
                            null -> when (tab) {
                                Tab.HOME -> HomeScreen(
                                    vm, reduced,
                                    onOpenRoad = { t: Track -> detail = Detail.Road(t.slug) },
                                    onResume = openResume,
                                    onOpenFlashcards = { detail = Detail.FlashcardsHome },
                                )
                                Tab.TRACKS -> TracksScreen(vm, reduced) { t: Track ->
                                    detail = Detail.Road(t.slug)
                                }
                                Tab.CERTS -> CertificatesScreen(vm, reduced)
                                Tab.SETTINGS -> SettingsScreen(vm, reduced)
                            }
                        }
                    }
                    if (detail == null) {
                        BottomBar(tab) { tab = it }
                    } else if (detail is Detail.Road) {
                        BottomBar(tab) {
                            tab = it
                            detail = null
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomBar(current: Tab, onSelect: (Tab) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SentinelSurfaceVariant)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab.entries.forEach { t ->
            val selected = t == current
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) SentinelContainer else SentinelSurfaceVariant)
                    .clickable { onSelect(t) }
                    // Touch floor (layout fit, 1.2.1): icon +
                    // label + padding measured ~47dp — pin the
                    // tab target to at least 48dp tall.
                    .heightIn(min = 48.dp)
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = t.icon,
                    contentDescription = stringResource(t.labelRes),
                    tint = if (selected) SentinelGreen else SentinelMuted,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = stringResource(t.labelRes),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) SentinelGreen else SentinelMuted,
                )
            }
        }
    }
}
