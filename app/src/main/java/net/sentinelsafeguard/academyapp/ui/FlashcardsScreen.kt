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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import net.sentinelsafeguard.academyapp.R
import net.sentinelsafeguard.academyapp.data.Flashcard
import net.sentinelsafeguard.academyapp.data.FlashcardQueueItem
import net.sentinelsafeguard.academyapp.data.deckKnownCount
import net.sentinelsafeguard.academyapp.data.firstStudyIndex
import net.sentinelsafeguard.academyapp.data.nextStudyIndex
import net.sentinelsafeguard.academyapp.ui.theme.SentinelContainer
import net.sentinelsafeguard.academyapp.ui.theme.SentinelGreen
import net.sentinelsafeguard.academyapp.ui.theme.SentinelMuted

// ---------------------------------------------------------------------------
// Glossary flashcards (Wave 6, app 1.6.0): the Home card with
// the due count, the deck browser, and the two study sessions
// (one course deck; the daily review queue).
//
// The rules are the SERVER's, end to end: decks are each
// course's glossary in the server's order with the caller's
// per-card state merged in; the queue is the server's set of
// due cards; a mark is recorded server-side and the CONFIRMED
// state it returns is what the session applies (the ViewModel
// folds it into the deck before the session advances). The
// client keeps only session state — which card is on screen,
// whether it is flipped — and never computes due-ness,
// streaks or retirement. Expert decks are gated server-side
// (402), and the refusal routes to the paywall through the
// ViewModel's standing paywall signal, like every other
// Expert gate in the app.
// ---------------------------------------------------------------------------

/** Home's flashcards card: the entry point, carrying the
 *  server's due count for today. Renders only for a signed-in
 *  learner (the queue endpoint requires an account); before
 *  the first queue load lands it shows the plain description,
 *  never an invented zero. */
@Composable
fun FlashcardsHomeCard(
    vm: AcademyViewModel,
    reduced: Boolean,
    onOpen: () -> Unit,
) {
    if (vm.me == null) return
    LaunchedEffect(Unit) { vm.loadFlashcardQueue() }
    val queue = vm.flashcardQueue
    SentinelCard(modifier = Modifier.fillMaxWidth()) {
        SectionLabel(stringResource(R.string.flashcards_title))
        Spacer(Modifier.height(8.dp))
        Text(
            text = when {
                queue == null -> stringResource(R.string.flashcards_home_body)
                queue.total > 0 -> stringResource(R.string.flashcards_due, queue.total)
                else -> stringResource(R.string.flashcards_due_none)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(12.dp))
        PrimaryButton(
            text = stringResource(R.string.flashcards_open_cta),
            reduced = reduced,
            modifier = Modifier.fillMaxWidth(),
            onClick = onOpen,
        )
    }
}

@Composable
fun FlashcardsHomeScreen(
    vm: AcademyViewModel,
    reduced: Boolean,
    onBack: () -> Unit,
    onOpenDeck: (track: String, course: String) -> Unit,
    onOpenQueue: () -> Unit,
    onOpenPaywall: (track: String) -> Unit,
) {
    LaunchedEffect(Unit) { vm.loadFlashcardQueue() }
    val queue = vm.flashcardQueue
    val tracks = vm.catalog?.tracks ?: emptyList()
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
    ) {
        item {
            GhostButton(stringResource(R.string.common_back), onClick = onBack, reduced = reduced)
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.flashcards_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.flashcards_rule_note),
                style = MaterialTheme.typography.bodyMedium,
                color = SentinelMuted,
            )
            Spacer(Modifier.height(16.dp))
            SentinelCard(modifier = Modifier.fillMaxWidth()) {
                SectionLabel(stringResource(R.string.flashcards_queue_title))
                Spacer(Modifier.height(8.dp))
                Text(
                    text = when {
                        queue == null && vm.flashcardQueueError != null ->
                            stringResource(R.string.error_network)
                        queue == null -> stringResource(R.string.flashcards_home_body)
                        queue.total > 0 -> stringResource(R.string.flashcards_due, queue.total)
                        else -> stringResource(R.string.flashcards_due_none)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                if (queue != null && queue.total > 0) {
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton(
                        text = stringResource(R.string.flashcards_review_cta),
                        reduced = reduced,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onOpenQueue,
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            SectionLabel(stringResource(R.string.flashcards_browse_title))
            Spacer(Modifier.height(10.dp))
        }
        if (tracks.isEmpty()) {
            item {
                if (vm.catalogFailed) {
                    ErrorLine(stringResource(R.string.error_network))
                } else {
                    LoadingBlock()
                }
            }
        }
        itemsIndexed(tracks) { _, track ->
            Column {
                Text(
                    text = track.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(6.dp))
                track.courses.forEach { course ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                if (track.locked) {
                                    onOpenPaywall(track.slug)
                                } else {
                                    onOpenDeck(track.slug, course.slug)
                                }
                            }
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = course.title,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = stringResource(
                                if (track.locked) {
                                    R.string.road_locked
                                } else {
                                    R.string.flashcards_study_cta
                                },
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = SentinelMuted,
                        )
                    }
                }
                if (track.locked) {
                    Text(
                        text = stringResource(R.string.flashcards_locked_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = SentinelMuted,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

/** One card of a study session: term first, tap to flip to
 *  the definition, then the two verdicts. The verdict buttons
 *  exist only once the definition is showing — a verdict
 *  given without seeing the answer would be recorded by the
 *  server all the same, and the session does not invite it. */
@Composable
private fun FlashcardStudyCard(
    term: String,
    def: String,
    courseTitle: String?,
    stateLabel: String?,
    flipped: Boolean,
    busy: Boolean,
    markError: Boolean,
    reduced: Boolean,
    onFlip: () -> Unit,
    onMark: (known: Boolean) -> Unit,
) {
    Column {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(SentinelContainer)
                .clickable(enabled = !flipped) { onFlip() }
                .heightIn(min = 180.dp)
                .padding(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (!courseTitle.isNullOrBlank()) {
                    Text(
                        text = courseTitle.uppercase(),
                        style = MaterialTheme.typography.labelLarge,
                        color = SentinelGreen,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                if (flipped) {
                    Text(
                        text = term,
                        style = MaterialTheme.typography.titleMedium,
                        color = SentinelMuted,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = def,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                } else {
                    Text(
                        text = term,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    if (stateLabel != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stateLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = SentinelMuted,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.flashcards_tap_flip),
                        style = MaterialTheme.typography.bodySmall,
                        color = SentinelMuted,
                    )
                }
            }
        }
        if (markError) {
            Spacer(Modifier.height(10.dp))
            ErrorLine(stringResource(R.string.error_network))
        }
        if (flipped) {
            Spacer(Modifier.height(14.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                GhostButton(
                    text = stringResource(R.string.flashcards_still_learning),
                    reduced = reduced,
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                    onClick = { onMark(false) },
                )
                Spacer(Modifier.width(10.dp))
                PrimaryButton(
                    text = stringResource(R.string.flashcards_know),
                    reduced = reduced,
                    modifier = Modifier.weight(1f),
                    busy = busy,
                    onClick = { onMark(true) },
                )
            }
        }
    }
}

@Composable
fun FlashcardDeckScreen(
    vm: AcademyViewModel,
    trackSlug: String,
    courseSlug: String,
    reduced: Boolean,
    onBack: () -> Unit,
) {
    LaunchedEffect(trackSlug, courseSlug) { vm.openFlashcardDeck(trackSlug, courseSlug) }
    val deck = vm.flashcardDeck
    var position by remember(trackSlug, courseSlug) { mutableStateOf<Int?>(null) }
    var flipped by remember(trackSlug, courseSlug) { mutableStateOf(false) }
    var markError by remember(trackSlug, courseSlug) { mutableStateOf(false) }
    var finished by remember(trackSlug, courseSlug) { mutableStateOf(false) }

    // The session opens on the deck's first un-retired card;
    // a deck whose cards are all known opens on its end state.
    LaunchedEffect(deck) {
        if (deck != null && position == null && !finished) {
            val first = firstStudyIndex(deck.cards)
            if (first == null) finished = true else position = first
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
    ) {
        item {
            GhostButton(stringResource(R.string.common_back), onClick = onBack, reduced = reduced)
            Spacer(Modifier.height(16.dp))
        }
        when {
            vm.flashcardDeckLoading || (deck == null && vm.flashcardDeckError == null) ->
                item { LoadingBlock() }
            vm.flashcardDeckError != null -> item {
                ErrorLine(
                    if (vm.flashcardDeckError == AcademyViewModel.NETWORK_ERROR) {
                        stringResource(R.string.error_network)
                    } else vm.flashcardDeckError!!,
                )
            }
            deck == null -> item { LoadingBlock() }
            deck.cards.isEmpty() -> item {
                Text(
                    text = stringResource(R.string.flashcards_deck_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SentinelMuted,
                )
            }
            finished -> item {
                Text(
                    text = deck.courseTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (deckKnownCount(deck.cards) >= deck.cards.size) {
                        stringResource(R.string.flashcards_deck_done)
                    } else {
                        stringResource(R.string.flashcards_session_done)
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(
                        R.string.flashcards_known_count,
                        deckKnownCount(deck.cards),
                    ) + " / " + deck.cards.size,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SentinelMuted,
                )
                Spacer(Modifier.height(14.dp))
                GhostButton(
                    text = stringResource(R.string.flashcards_study_again),
                    reduced = reduced,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        finished = false
                        flipped = false
                        markError = false
                        position = firstStudyIndex(deck.cards)
                        if (position == null) finished = true
                    },
                )
            }
            else -> {
                val pos = position ?: 0
                val card: Flashcard = deck.cards[pos]
                item {
                    Text(
                        text = deck.courseTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.flashcards_progress, pos + 1, deck.cards.size) +
                            " · " + stringResource(
                                R.string.flashcards_known_count,
                                deckKnownCount(deck.cards),
                            ),
                        style = MaterialTheme.typography.labelMedium,
                        color = SentinelMuted,
                    )
                    Spacer(Modifier.height(8.dp))
                    ProgressLine(
                        if (deck.cards.isEmpty()) 0f
                        else deckKnownCount(deck.cards).toFloat() / deck.cards.size.toFloat(),
                    )
                    Spacer(Modifier.height(16.dp))
                    FlashcardStudyCard(
                        term = card.term,
                        def = card.def,
                        courseTitle = null,
                        stateLabel = stringResource(
                            when (card.state) {
                                "learning" -> R.string.flashcards_state_learning
                                "known" -> R.string.flashcards_state_known
                                else -> R.string.flashcards_state_new
                            },
                        ),
                        flipped = flipped,
                        busy = vm.flashcardMarkBusy,
                        markError = markError,
                        reduced = reduced,
                        onFlip = { flipped = true },
                        onMark = { known ->
                            markError = false
                            vm.markFlashcard(deck.track, deck.course, card.index, known) { mark ->
                                if (mark == null) {
                                    markError = true
                                } else {
                                    flipped = false
                                    val updated = vm.flashcardDeck
                                    val next = updated?.let {
                                        nextStudyIndex(it.cards, pos)
                                    }
                                    if (next == null) {
                                        finished = true
                                    } else {
                                        position = next
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun FlashcardQueueScreen(
    vm: AcademyViewModel,
    reduced: Boolean,
    onBack: () -> Unit,
) {
    LaunchedEffect(Unit) { vm.loadFlashcardQueue() }
    // The session studies the queue as it was fetched: marks
    // change server state (and the ViewModel's queue total),
    // but the session's list is this morning's snapshot — a
    // card marked still-learning is due TOMORROW, not again
    // in this session, and the session walks its list once.
    var sessionItems by remember { mutableStateOf<List<FlashcardQueueItem>?>(null) }
    var position by remember { mutableStateOf(0) }
    var flipped by remember { mutableStateOf(false) }
    var markError by remember { mutableStateOf(false) }
    LaunchedEffect(vm.flashcardQueue) {
        if (sessionItems == null && vm.flashcardQueue != null) {
            sessionItems = vm.flashcardQueue!!.items
        }
    }
    val items = sessionItems
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
    ) {
        item {
            GhostButton(stringResource(R.string.common_back), onClick = onBack, reduced = reduced)
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.flashcards_queue_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(16.dp))
        }
        when {
            items == null -> item {
                if (vm.flashcardQueueError != null) {
                    ErrorLine(stringResource(R.string.error_network))
                } else {
                    LoadingBlock()
                }
            }
            items.isEmpty() -> item {
                Text(
                    text = stringResource(R.string.flashcards_queue_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SentinelMuted,
                )
            }
            position >= items.size -> item {
                Text(
                    text = stringResource(R.string.flashcards_queue_done),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            else -> {
                val entry = items[position]
                item {
                    Text(
                        text = stringResource(
                            R.string.flashcards_progress,
                            position + 1,
                            items.size,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = SentinelMuted,
                    )
                    Spacer(Modifier.height(8.dp))
                    ProgressLine(position.toFloat() / items.size.toFloat())
                    Spacer(Modifier.height(16.dp))
                    FlashcardStudyCard(
                        term = entry.term,
                        def = entry.def,
                        courseTitle = entry.courseTitle,
                        stateLabel = null,
                        flipped = flipped,
                        busy = vm.flashcardMarkBusy,
                        markError = markError,
                        reduced = reduced,
                        onFlip = { flipped = true },
                        onMark = { known ->
                            markError = false
                            vm.markFlashcard(entry.track, entry.course, entry.index, known) { mark ->
                                if (mark == null) {
                                    markError = true
                                } else {
                                    flipped = false
                                    position += 1
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}
