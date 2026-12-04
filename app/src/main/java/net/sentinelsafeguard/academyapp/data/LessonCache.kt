package net.sentinelsafeguard.academyapp.data

import java.io.File

// ---------------------------------------------------------------------------
// LessonCache — the on-device copies of fetched lesson bodies
// (offline downloads, 1.5.0), so a downloaded course can be
// STUDIED offline, not just watched.
//
// What lives here: the raw JSON body of GET /api/app/lesson
// responses, one file per lesson, keyed by the lesson id
// ("track--course--lesson" — see lessonIdFor /
// lessonCacheFileName in AcademyLogic). The body is exactly
// what the server sent this account: blocks, the check and the
// practice questions — which carry NO answer and NO explanation
// (the lesson models have no field for either, and the server
// strips both), so the cache can never become an answer key.
// Grading still needs the network: offline, a learner reads
// and watches; checks submit when a connection returns, and
// the UI says so through the standing network-error surface.
//
// Trust + entitlement:
// - A cached body is served ONLY under lessonUseCached: the
//   live fetch produced no answer at all (transport failure).
//   Any real HTTP answer — the 402 paywall refusal included —
//   is presented as itself; the cache never papers over the
//   server's word (the catalogUseStored law, restated).
// - The ViewModel purges a track's cached lessons the moment
//   an AUTHENTICATED catalog refresh reports that track
//   locked (deleteForTrack), together with its downloaded
//   videos: downloaded Expert content the account no longer
//   holds does not stay on the device.
// - A body that no longer parses is dropped, never served
//   (the API layer deletes it on parse failure) — there is no
//   ETag here to pin integrity with, so parse-or-drop is the
//   integrity rule, and it fails closed.
//
// Writes are temp-file + rename (the CatalogCache pattern): a
// crash mid-store leaves at worst a torn file the parse-or-drop
// rule refuses.
// ---------------------------------------------------------------------------
class LessonCache(private val dir: File) {

    private fun fileFor(lessonId: String): File =
        File(dir, lessonCacheFileName(lessonId))

    /** The stored body for [lessonId], or null when absent or
     *  unreadable. Parse validation is the caller's step (see
     *  the header: parse-or-drop). */
    fun load(lessonId: String): String? =
        runCatching { fileFor(lessonId).readText() }.getOrNull()
            ?.takeIf { it.isNotBlank() }

    /** Stores a server-issued lesson body under its id. */
    fun store(lessonId: String, body: String) {
        dir.mkdirs()
        val target = fileFor(lessonId)
        val tmp = File(dir, target.name + ".tmp")
        tmp.writeText(body)
        if (!tmp.renameTo(target)) {
            target.writeText(body)
            tmp.delete()
        }
    }

    fun delete(lessonId: String) {
        runCatching { fileFor(lessonId).delete() }
    }

    /** The entitlement-loss purge: every cached lesson whose
     *  id belongs to [track] is deleted. Matching is by the
     *  sanitized file-name prefix (lessonCacheTrackPrefix), so
     *  it cannot reach another track's files ("expert--" does
     *  not prefix "expert-es--..."). */
    fun deleteForTrack(track: String) {
        val prefix = lessonCacheTrackPrefix(track)
        val files = runCatching { dir.listFiles() }.getOrNull() ?: return
        files.filter { it.name.startsWith(prefix) }
            .forEach { runCatching { it.delete() } }
    }

    /** Lesson ids currently cached (file names mapped back by
     *  stripping the suffix — ids are stored sanitized, and the
     *  sanitization is lossless for server slug shapes). */
    fun cachedIds(): List<String> {
        val files = runCatching { dir.listFiles() }.getOrNull() ?: return emptyList()
        return files.map { it.name }
            .filter { it.endsWith(".json") }
            .map { it.removeSuffix(".json") }
    }

    fun clear() {
        val files = runCatching { dir.listFiles() }.getOrNull() ?: return
        files.forEach { runCatching { it.delete() } }
    }
}
