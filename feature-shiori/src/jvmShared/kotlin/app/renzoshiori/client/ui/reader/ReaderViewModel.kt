package app.renzoshiori.client.ui.reader

import app.renzoshiori.client.data.network.TrimStreamCacheRequestDto
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.renzoshiori.client.ShioriRuntime
import app.renzoshiori.client.data.model.ReaderChapterDto
import app.renzoshiori.client.data.model.ReaderMarkRequestDto
import app.renzoshiori.client.data.model.ReaderProgressRequestDto
import app.renzoshiori.client.data.network.ReaderApi
import app.renzoshiori.client.data.network.ReaderBookmarkRequestDto
import app.renzoshiori.client.data.network.encodeFilename
import app.renzoshiori.client.data.network.pageUrl
import app.renzoshiori.client.data.network.previewPageUrl
import app.renzoshiori.client.data.network.streamPageUrl
import app.renzoshiori.client.data.offline.OfflineSync
import app.renzoshiori.client.ui.series.chapterKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.floor

/** How this chapter's pages are sourced. */
enum class PageSource { OFFLINE, SERVER_FILE, STREAM }

/**
 * One chapter laid out in the reader. The first segment is the chapter the
 * reader opened on; later ones are appended as the reader scrolls past a
 * chapter boundary (the web reader's infinite scroll).
 */
data class ReaderSegment(
    val key: String,
    val chapterNumber: Double,
    val name: String,
    val pageCount: Int,
    /** Page models Coil can load: absolute URLs (server) or raw bytes (offline). */
    val pages: List<Any> = emptyList(),
    /** Per-page (width, height) when the server measured them; null = unknown. */
    val dims: List<Pair<Int, Int>?> = emptyList(),
    val streaming: Boolean = false,
    val filename: String? = null,
    /** Streamed only: the source that served it, how many have it, and the image-URL version ("Switch source"). */
    val streamSource: String? = null,
    val streamSourceCount: Int = 0,
    val streamVersion: Int = 0,
)

data class ReaderUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val seriesTitle: String = "",
    val seriesType: String = "",
    val chapters: List<ReaderChapterDto> = emptyList(),
    /** The chapter the reader opened on (segments[0]). */
    val chapterNumber: Double = 0.0,
    val segments: List<ReaderSegment> = emptyList(),
    val activeSegIndex: Int = 0,
    /** 0-based, within the active segment. */
    val currentPage: Int = 0,
    val resumePage: Int = 0,
    /** Server-measured layout verdict for the opening chapter ("webtoon"/"longstrip"/"paged"). */
    val serverSuggestedMode: String? = null,
    /** Client-side verdict from decoded image sizes (streamed / offline pages). */
    val detectedMode: String? = null,
    val source: PageSource = PageSource.SERVER_FILE,
    val locked: Boolean = false,
    val lockedUrl: String? = null,
    val unlockChecking: Boolean = false,
    /** Auto-buy is buying the locked chapter on the source right now. */
    val autoBuying: Boolean = false,
    /** Why auto-buy couldn't buy it (which requirement failed), for the purchase screen. */
    val autoBuyError: String? = null,
    val appending: Boolean = false,
    /** Why the next chapter couldn't be appended — surfaced with a Retry. */
    val appendError: String? = null,
    /** The paid chapter (number, name) infinite scroll stopped at, if it stopped at one. */
    val appendLocked: Pair<Double, String>? = null,
    val openingLabel: String? = null,
    val arrivedLabel: String? = null,
    val cacheBusy: Boolean = false,
    val toast: String? = null,
    /** "Switch source" is reloading the active chapter from the next source. */
    val switchingSource: Boolean = false,
    val settings: ReaderSettings = ReaderSettings(),
    val seriesModeOverride: ReaderMode? = null,
    /**
     * Preview reading of a Browse item (web `/reader?preview=1`): pages come
     * live from the source and NOTHING is stored — no downloads, no progress,
     * no marks, no bookmarks. Chapter numbers are reading-order positions.
     */
    val preview: Boolean = false,
) {
    val activeSegment: ReaderSegment? get() = segments.getOrNull(activeSegIndex)
    val activeChapterNumber: Double get() = activeSegment?.chapterNumber ?: chapterNumber
    val activeChapter: ReaderChapterDto? get() = chapters.firstOrNull { it.number == activeChapterNumber }
    val activePageCount: Int get() = activeSegment?.pageCount ?: 0
    val activeLabel: String get() = activeSegment?.let { it.name.ifBlank { "Chapter ${trimNumber(it.chapterNumber)}" } } ?: ""
    val streaming: Boolean get() = source == PageSource.STREAM

    /** Every chapter with a number, in reading order — all of them are readable. */
    val readable: List<ReaderChapterDto> get() = chapters.sortedBy { it.number }

    fun neighbor(direction: Int): ReaderChapterDto? {
        val list = readable
        val idx = list.indexOfFirst { it.number == activeChapterNumber }
        return if (idx < 0) null else list.getOrNull(idx + direction)
    }

    val hasNext: Boolean get() = neighbor(1) != null
    val hasPrev: Boolean get() = neighbor(-1) != null

    fun nameOf(chapter: ReaderChapterDto): String =
        chapter.name.ifBlank { "Chapter ${trimNumber(chapter.number)}" }

    /** Name of the chapter after the one on screen ("· next: …" in the top bar). */
    val nextChapterName: String? get() = neighbor(1)?.let { nameOf(it) }

    /**
     * The web reader's mode resolution, verbatim: an explicit choice wins; then
     * the server's measurement of the actual archive pages; then the client-side
     * measurement of decoded images; then the series type label as a last resort.
     */
    fun resolvedMode(): ResolvedMode {
        val chosen = seriesModeOverride ?: settings.mode
        if (chosen != ReaderMode.AUTO) return ResolvedMode.of(chosen)

        val type = seriesType.lowercase()
        val typedPaged = if (type.contains("manga") && !type.contains("manhwa") && !type.contains("manhua"))
            ResolvedMode.PAGED_RTL else ResolvedMode.PAGED

        if (serverSuggestedMode != null) {
            if (serverSuggestedMode == "webtoon") return ResolvedMode.WEBTOON
            if (serverSuggestedMode == "longstrip") return ResolvedMode.LONGSTRIP
            return typedPaged
        }
        if (detectedMode == "webtoon") return ResolvedMode.WEBTOON
        if (detectedMode == "longstrip") return ResolvedMode.LONGSTRIP
        if (detectedMode == "paged") return typedPaged
        // Nothing measured yet: a streamed manhwa/manhua/webtoon starts scrolling
        // immediately (a later measurement can still correct it).
        if (streaming && (type.contains("manhwa") || type.contains("manhua") || type.contains("webtoon")))
            return ResolvedMode.WEBTOON
        return ResolvedMode.PAGED
    }
}

/** "12.0" → "12", "12.5" → "12.5" (matches the web's chapter labels). */
fun trimNumber(n: Double): String =
    if (n == floor(n) && !n.isInfinite()) n.toLong().toString() else n.toString()

/** How old the reader's chapter list may get before a segment build re-reads it. */
private const val CHAPTER_STATE_TTL_MS = 15_000L

/**
 * Loads a chapter's pages from the best available source (offline bytes →
 * downloaded server file → live stream), tracks the current page, reports
 * progress/completion, and owns the reader's persisted settings. Works fully
 * offline when the chapter is saved on-device — progress then syncs next time
 * the server is reachable (server-side read-state remains the source of truth).
 */
class ReaderViewModel(
    private val seriesId: String,
    initialChapter: Double,
    /** Non-null = preview mode: read this Browse item live from the source. */
    private val previewMihonId: String? = null,
    private val previewTitle: String = "",
) : ViewModel() {
    private val app = ShioriRuntime.app
    private val offlineStore = ShioriRuntime.app.offlineStore
    private val prefs = ReaderPrefs()

    /** Preview: reading-order chapter number → the SOURCE list index the
     *  preview endpoints key on (source lists are usually newest-first). */
    private var previewIndexByNumber: Map<Double, Int> = emptyMap()

    private val _state = MutableStateFlow(
        ReaderUiState(
            chapterNumber = initialChapter,
            settings = prefs.load(),
            seriesModeOverride = prefs.seriesMode(seriesId),
            preview = previewMihonId != null,
        ),
    )
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    private var lastReportedKey = ""
    private var lastReportedPage = -1
    private var lastReportAt = 0L
    /** The rate-limited position still owed to the server (see reportProgress). */
    private var progressTrail: kotlinx.coroutines.Job? = null
    // Chapters seen at some page before their last. Arriving straight on the last
    // page (scrolling up into the previous chapter, or opening at the end) is not
    // reading it, so only a chapter read up to there is completed.
    private val readBeforeEnd = java.util.Collections.synchronizedSet(HashSet<String>())
    /** Progress reporting is armed a moment after load so layout/resume churn isn't written as reading. */
    private var progressArmedAt = 0L
    private var appendStopped = false
    private var appending = false
    /** True once anything was streamed live — only then is the server cache worth clearing on exit. */
    private var usedStream = false

    /**
     * Chapter number for which a fresh source pull has ALREADY been paid, by a
     * successful unlock poll. buildSegment consumes it once so the open that
     * follows an unlock does not re-fetch the same page list. Web's
     * `freshStreamRef` (page.tsx:325-330, 549-552).
     */
    private var freshStreamFor: Double? = null

    /**
     * When the chapter list (and with it each chapter's downloaded/streamed
     * state) was last read from the server. The list used to be read once per
     * open, so a chapter that finished downloading mid-session kept streaming
     * from the source, and one whose file was removed kept failing. Every
     * segment build re-reads it once it is older than [CHAPTER_STATE_TTL_MS].
     */
    private var chaptersFetchedAt = 0L
    private val chapterListLock = kotlinx.coroutines.sync.Mutex()
    private val loadedDims = ArrayList<Pair<Int, Int>>()

    init {
        openChapter(initialChapter)
    }

    // ── Loading ───────────────────────────────────────────────────────────

    /**
     * @param atEnd open on the chapter's LAST page instead of its saved spot —
     *   paging back past a chapter's first page, which is how continuous mode
     *   behaves when you scroll up into the chapter above.
     */
    fun openChapter(number: Double, openingLabel: String? = null, atEnd: Boolean = false) {
        // A load still running for the previous strip must not land in this
        // one (a late "chapter above" was stacked on the chapter just opened).
        val gen = ++stripGen
        appending = false
        prepending = false
        _state.update {
            it.copy(
                loading = true,
                error = null,
                chapterNumber = number,
                segments = emptyList(),
                activeSegIndex = 0,
                currentPage = 0,
                resumePage = 0,
                serverSuggestedMode = null,
                detectedMode = null,
                locked = false,
                lockedUrl = null,
                autoBuying = false,
                autoBuyError = null,
                appendLocked = null,
                openingLabel = openingLabel,
                arrivedLabel = null,
            )
        }
        _state.update { it.copy(appending = false) }
        lastReportedKey = ""
        lastReportedPage = -1
        // The reconnect clean-up never removes the chapter that is open.
        if (previewMihonId == null) OfflineSync.currentReadingKey = chapterKey(seriesId, number)
        appendStopped = false
        appendAttempts = 0
        prependStopped = false
        prependAttempts = 0
        loadedDims.clear()
        progressArmedAt = System.currentTimeMillis() + 1200

        viewModelScope.launch {
            if (_state.value.chapters.isEmpty()) {
                val previewId = previewMihonId
                if (previewId != null) {
                    // Preview: the chapter list comes from the source, live.
                    val api = app.network.currentApi()
                    val attempt = runCatching { api?.previewChapters(previewId) }
                    val list = attempt.getOrNull()
                    if (list == null) {
                        _state.update {
                            it.copy(loading = false, error = describeFailure(attempt.exceptionOrNull()))
                        }
                        return@launch
                    }
                    if (list.chapters.isEmpty()) {
                        _state.update {
                            it.copy(loading = false, error = "The source returned no chapters for this series.")
                        }
                        return@launch
                    }
                    // Reading order, web-verbatim: numbered chapters sort by
                    // their number; unnumbered source lists are newest-first,
                    // so reversed IS reading order.
                    val hasNumbers = list.chapters.any { it.number != null }
                    val order = if (hasNumbers) {
                        list.chapters.sortedBy { it.number ?: 0.0 }
                    } else {
                        list.chapters.reversed()
                    }
                    previewIndexByNumber = order.mapIndexed { pos, c -> pos.toDouble() to c.index }.toMap()
                    _state.update {
                        it.copy(
                            chapters = order.mapIndexed { pos, c ->
                                ReaderChapterDto(
                                    number = pos.toDouble(),
                                    name = c.name.ifBlank { "Chapter ${pos + 1}" },
                                )
                            },
                            seriesTitle = list.title.ifBlank { previewTitle },
                            seriesType = "",
                        )
                    }
                } else {
                    val api = app.network.currentApi()
                    val list = runCatching { api?.readerChapters(seriesId) }.getOrNull()
                    if (list != null) {
                        chaptersFetchedAt = System.currentTimeMillis()
                        _state.update {
                            it.copy(
                                chapters = list.chapters,
                                seriesTitle = list.title,
                                seriesType = list.type ?: "",
                            )
                        }
                    }
                }
            }
            // Preview opens on "-1" — the browse dialog has no way to know the
            // first chapter before the list exists. Resolve it now it does.
            val target = if (previewMihonId != null && number < 0) {
                _state.value.chapters.firstOrNull()?.number.also { first ->
                    if (first != null) _state.update { it.copy(chapterNumber = first) }
                } ?: 0.0
            } else {
                number
            }
            val known = _state.value.chapters.firstOrNull { it.number == target }
            if (known == null && _state.value.chapters.isNotEmpty()) {
                _state.update { it.copy(loading = false, error = "Chapter not found.") }
                return@launch
            }
            // No server metadata (offline, server unreachable): a bare chapter is
            // enough for buildSegment to find on-device pages.
            val chapter = known ?: ReaderChapterDto(number = target)

            val cached = prefetched?.takeIf { it.first == target }?.second
            prefetched = null
            val opened = cached ?: buildSegment(chapter)
            if (gen != stripGen) return@launch // another chapter was opened meanwhile
            when (val result = opened) {
                is SegResult.Ok -> {
                    if (result.source == PageSource.STREAM) usedStream = true
                    _state.update {
                        it.copy(
                            loading = false,
                            segments = listOf(result.segment),
                            activeSegIndex = 0,
                            source = result.source,
                            serverSuggestedMode = result.suggestedMode,
                            resumePage = startPage(chapter, result.segment.pageCount, atEnd),
                            currentPage = startPage(chapter, result.segment.pageCount, atEnd),
                            arrivedLabel = it.openingLabel,
                            openingLabel = null,
                        )
                    }
                    _state.value.arrivedLabel?.let(::flashArrived)
                }
                is SegResult.Locked -> {
                    _state.update {
                        it.copy(loading = false, locked = true, lockedUrl = result.url, openingLabel = null)
                    }
                    startUnlockWatch(number)
                    startAutoBuy(number)
                }
                is SegResult.Failed ->
                    _state.update { it.copy(loading = false, error = result.message, openingLabel = null) }
            }
        }
    }

    private sealed interface SegResult {
        data class Ok(val segment: ReaderSegment, val suggestedMode: String?, val source: PageSource) : SegResult
        data class Locked(val url: String?) : SegResult
        data class Failed(val message: String) : SegResult
    }

    /** Resolve a chapter's pages: saved-on-device → downloaded on the server → live stream. */
    /**
     * [stale] as the server sees it now: re-reads the chapter list when ours is
     * older than [CHAPTER_STATE_TTL_MS], so each chapter is read from wherever
     * is fastest at the moment it is opened — the downloaded file if it has one
     * by now, a live stream if it doesn't (any more).
     */
    private suspend fun freshChapter(stale: ReaderChapterDto): ReaderChapterDto {
        if (previewMihonId != null) return stale
        if (System.currentTimeMillis() - chaptersFetchedAt > CHAPTER_STATE_TTL_MS) {
            chapterListLock.withLock {
                if (System.currentTimeMillis() - chaptersFetchedAt <= CHAPTER_STATE_TTL_MS) return@withLock
                val api = app.network.currentApi() ?: return@withLock
                runCatching { api.readerChapters(seriesId) }.getOrNull()?.let { list ->
                    chaptersFetchedAt = System.currentTimeMillis()
                    _state.update { it.copy(chapters = list.chapters) }
                }
            }
        }
        return _state.value.chapters.firstOrNull { it.number == stale.number } ?: stale
    }

    /**
     * True when the chapter after [afterNumber] will have to be streamed live
     * from the source (not on this device, not downloaded on the server) — the
     * slow path, so the reader starts loading it further ahead.
     */
    fun nextNeedsStream(afterNumber: Double?): Boolean {
        if (previewMihonId != null) return true
        val chapters = _state.value.chapters
        // Asked on every scroll frame: answer from the last computation while
        // the chapter list is the same instance (the offline lookup decodes
        // the download manifest).
        nextStreamMemo?.let { (list, after, answer) -> if (list === chapters && after == afterNumber) return answer }
        val i = chapters.indexOfFirst { it.number == afterNumber }
        val next = chapters.getOrNull(i + 1)?.takeIf { i >= 0 }
        val answer = next != null && !next.locked && next.filename == null &&
            app.offline.listChapters(seriesId).none { it.chapterKey == chapterKey(seriesId, next.number) }
        nextStreamMemo = Triple(chapters, afterNumber, answer)
        return answer
    }
    private var nextStreamMemo: Triple<List<ReaderChapterDto>, Double?, Boolean>? = null

    private suspend fun buildSegment(staleChapter: ReaderChapterDto): SegResult {
        var chapter = staleChapter
        val number = chapter.number
        val name = chapter.name.ifBlank { "Chapter ${trimNumber(number)}" }

        // Preview: one path only — the source, live. Nothing on disk to check
        // and nothing may be written.
        val mihonId = previewMihonId
        if (mihonId != null) {
            val api = app.network.currentApi()
            val base = app.tokenStore.serverUrl
            if (api == null || base == null) return SegResult.Failed("Can't reach the server.")
            val sourceIndex = previewIndexByNumber[number]
                ?: return SegResult.Failed("Chapter not found.")
            val attempt = runCatching { api.previewPages(mihonId, sourceIndex) }
            val pages = attempt.getOrNull() ?: return SegResult.Failed(describeFailure(attempt.exceptionOrNull()))
            if (pages.locked) {
                return SegResult.Failed("This chapter is locked on the source, so it can't be previewed.")
            }
            if (pages.pageCount <= 0) {
                // Same distinction as the library path below: no pages is not
                // evidence of a paywall, so don't claim one.
                return SegResult.Failed("No pages came back from the source for this chapter.")
            }
            return SegResult.Ok(
                ReaderSegment(
                    key = "pv:$sourceIndex",
                    chapterNumber = number,
                    name = name,
                    pageCount = pages.pageCount,
                    pages = (0 until pages.pageCount).map { previewPageUrl(base, mihonId, sourceIndex, it) },
                    dims = List(pages.pageCount) { null },
                    streaming = true,
                ),
                suggestedMode = null, // smart-detect measures the decoded images
                source = PageSource.STREAM,
            )
        }

        val offline = withContext(Dispatchers.IO) { loadOfflinePages(chapterKey(seriesId, number)) }
        if (offline != null) {
            return SegResult.Ok(
                ReaderSegment(
                    key = "ch:$number",
                    chapterNumber = number,
                    name = name,
                    pageCount = offline.size,
                    pages = offline,
                    dims = List(offline.size) { null },
                ),
                suggestedMode = null, // no dims metadata — smart-detect measures the decoded images
                source = PageSource.OFFLINE,
            )
        }

        val api = app.network.currentApi()
        val base = app.tokenStore.serverUrl
        if (api == null || base == null)
            return SegResult.Failed("This chapter isn't saved offline and the server is unreachable.")

        chapter = freshChapter(chapter)
        if (chapter.locked) return SegResult.Locked(chapter.url)

        val filename = chapter.filename
        // A downloaded file that can't be opened (removed, or the archive is
        // unreadable) falls through to streaming the chapter rather than
        // stranding the reader on an error — the server clears the stale
        // filename on its side (missing-chapter self-heal).
        val info = filename?.let { runCatching { api.chapterInfo(seriesId, encodeFilename(it)) }.getOrNull() }
            ?.takeIf { it.pageCount > 0 }
        if (filename != null && info != null) {
            val dims = (0 until info.pageCount).map { i ->
                info.pages.firstOrNull { it.index == i }?.let { p ->
                    val w = p.width ?: 0
                    val h = p.height ?: 0
                    if (w > 0 && h > 0) w to h else null
                }
            }
            return SegResult.Ok(
                ReaderSegment(
                    key = "ch:$number",
                    chapterNumber = number,
                    name = name,
                    pageCount = info.pageCount,
                    pages = (0 until info.pageCount).map { pageUrl(base, seriesId, filename, it) },
                    dims = dims,
                    filename = filename,
                ),
                suggestedMode = info.suggestedMode,
                source = PageSource.SERVER_FILE,
            )
        }

        // Not downloaded anywhere → stream it live from the source. This is
        // the slow path: the server fetches the page list from the source site
        // (sometimes through a Cloudflare solver), so it can take a while.
        // Force a fresh source pull rather than trusting the server's cached
        // page list (web readerService.ts does this on every open), EXCEPT
        // immediately after a successful unlock poll, which has just paid for
        // one for this very chapter. Transliterates freshStreamRef in
        // page.tsx:325-330 / 549-552.
        val alreadyFresh = freshStreamFor == number
        if (alreadyFresh) freshStreamFor = null
        val attempt = runCatching { api.streamPages(seriesId, number, refresh = !alreadyFresh) }
        val stream = attempt.getOrNull()
        if (stream == null) return SegResult.Failed(describeFailure(attempt.exceptionOrNull()))
        // Locked and "no pages" are NOT the same answer, and the server is careful
        // to keep them apart: it sets `locked` only when a source actually said
        // "requires purchase", because an empty page list also covers a timeout, a
        // Cloudflare challenge, or the extension host restarting mid-read. Folding
        // the two together here threw that away and showed the buy screen for a
        // free chapter — "this is a paid chapter, buy it on the source site" for
        // something nobody is selling.
        if (stream.locked) return SegResult.Locked(chapter.url)
        if (stream.pageCount <= 0) return SegResult.Failed(
            "No pages came back for this chapter. No source reported it as paid, so this is " +
                "usually the source having a bad moment — try again in a minute.",
        )
        return SegResult.Ok(
            ReaderSegment(
                key = "ch:$number",
                chapterNumber = number,
                name = name,
                pageCount = stream.pageCount,
                pages = (0 until stream.pageCount).map { streamPageUrl(base, seriesId, number, it) },
                dims = List(stream.pageCount) { null },
                streaming = true,
                streamSource = stream.source,
                streamSourceCount = stream.sourceCount,
            ),
            suggestedMode = null,
            source = PageSource.STREAM,
        )
    }

    private fun startPage(chapter: ReaderChapterDto?, pageCount: Int, atEnd: Boolean): Int =
        if (atEnd && pageCount > 0) pageCount - 1 else resumeFrom(chapter, pageCount)

    private fun resumeFrom(chapter: ReaderChapterDto?, pageCount: Int): Int {
        val ch = chapter ?: return 0
        if (ch.isCompleted || ch.progress <= 0f || ch.progress >= 1f || pageCount <= 0) return 0
        // Progress is the 1-based page seen / count; reopen ON that page, not the one after.
        return (Math.round(ch.progress * pageCount) - 1).coerceIn(0, pageCount - 1)
    }

    private fun loadOfflinePages(key: String): List<Any>? {
        val chapter = app.offline.listChapters().firstOrNull { it.chapterKey == key } ?: return null
        val out = ArrayList<Any>(chapter.pagePaths.size)
        for (path in chapter.pagePaths) {
            // A missing page means the chapter is not wholly on disk; fall back
            // to streaming rather than showing a reader with holes in it.
            out.add(offlineStore.readFile(path) ?: return null)
        }
        return out
    }

    // ── Infinite scroll ───────────────────────────────────────────────────

    /**
     * Append the chapter after the last-loaded segment. Called by the strip as
     * the bottom approaches; no-ops unless infinite scroll is on and there is a
     * further, unlocked chapter to pull.
     */
    fun maybeAppendNext(fromSegIndex: Int = _state.value.activeSegIndex) {
        val s = _state.value
        if (!s.settings.infiniteScroll || appending || appendStopped || s.loading) return
        // Never queue a chapter while the reader is still inside an earlier
        // one, or one append makes room for the next and the reader
        // chain-loads (and marks read) chapters nobody has looked at.
        // [fromSegIndex] is the chapter owning the last page above the
        // boundary block, which an insert cannot fake — unlike the tracked
        // active segment, which shifts when pages appear above it.
        if (fromSegIndex < s.segments.lastIndex) return
        // A scroll still running when a chapter lands would otherwise be free
        // to trigger the next one instantly, over and over. One append per
        // cooldown keeps a fling — or a held tap-scroll — from burning
        // through the series.
        val sinceLast = (System.nanoTime() / 1_000_000) - lastAppendAt
        if (sinceLast < APPEND_COOLDOWN_MS) {
            // Re-arm rather than drop it: the reader may already be parked at
            // the boundary, in which case no further scroll event would come
            // to try again.
            if (!cooldownRetryQueued) {
                cooldownRetryQueued = true
                viewModelScope.launch {
                    kotlinx.coroutines.delay(APPEND_COOLDOWN_MS - sinceLast)
                    cooldownRetryQueued = false
                    maybeAppendNext(fromSegIndex)
                }
            }
            return
        }
        val last = s.segments.lastOrNull() ?: return
        val list = s.readable
        val idx = list.indexOfFirst { it.number == last.chapterNumber }
        val next = if (idx < 0) null else list.getOrNull(idx + 1)
        if (next == null) { appendStopped = true; return }
        // Don't roll a paid chapter into the strip — but say so, rather than
        // reporting a failed load (web: appendLocked).
        if (next.locked) {
            appendStopped = true
            _state.update { it.copy(appendLocked = next.number to s.nameOf(next)) }
            return
        }

        appending = true
        _state.update { it.copy(appending = true) }
        val gen = stripGen
        viewModelScope.launch {
            val built = buildSegment(next)
            if (gen != stripGen) return@launch
            when (val result = built) {
                is SegResult.Ok -> {
                    appendAttempts = 0
                    if (result.source == PageSource.STREAM) usedStream = true
                    if (result.segment.pageCount > 0) {
                        _state.update { it.copy(segments = it.segments + result.segment, appendError = null) }
                    } else {
                        appendStopped = true
                    }
                }
                // A failed load is not the same thing as nothing to load —
                // this stack's sources fail routinely, and treating one 500 as
                // "no next chapter" disabled infinite scroll for the session
                // (the web fixed the same wedge in reader/page.tsx). Back off
                // and retry (2s × attempt, 4 tries) before dead-ending into
                // the visible "Try again" block.
                is SegResult.Failed -> {
                    appendAttempts += 1
                    if (appendAttempts < APPEND_MAX_ATTEMPTS) {
                        viewModelScope.launch {
                            kotlinx.coroutines.delay(2_000L * appendAttempts)
                            if (gen == stripGen) maybeAppendNext(fromSegIndex)
                        }
                    } else {
                        appendStopped = true
                        _state.update { it.copy(appendError = result.message) }
                    }
                }
                is SegResult.Locked -> {
                    appendStopped = true
                    _state.update { it.copy(appendLocked = next.number to it.nameOf(next)) }
                }
            }
            lastAppendAt = (System.nanoTime() / 1_000_000)
            appending = false
            _state.update { it.copy(appending = false) }
        }
    }

    /**
     * The upward twin (web: infinite scroll prepends the PREVIOUS chapter as
     * the top approaches). The strip preserves the viewport by item key, so a
     * prepend inserts above without moving what's on screen.
     */
    fun maybePrependPrev() {
        val s = _state.value
        if (!s.settings.infiniteScroll || prepending || prependStopped || s.loading) return
        val sinceLast = (System.nanoTime() / 1_000_000) - lastPrependAt
        if (sinceLast < APPEND_COOLDOWN_MS) return
        val first = s.segments.firstOrNull() ?: return
        val list = s.readable
        val idx = list.indexOfFirst { it.number == first.chapterNumber }
        val prev = if (idx < 0) null else list.getOrNull(idx - 1)
        if (prev == null || prev.locked) { prependStopped = true; return }

        prepending = true
        val gen = stripGen
        viewModelScope.launch {
            val built = buildSegment(prev)
            if (gen != stripGen) return@launch
            when (val result = built) {
                is SegResult.Ok -> {
                    prependAttempts = 0
                    if (result.source == PageSource.STREAM) usedStream = true
                    if (result.segment.pageCount > 0) {
                        _state.update {
                            it.copy(
                                segments = listOf(result.segment) + it.segments,
                                // Every segment index shifted down by one.
                                activeSegIndex = it.activeSegIndex + 1,
                            )
                        }
                    } else {
                        prependStopped = true
                    }
                }
                // Same backoff shape as appends; the dead end is silent here —
                // there is no "Try again" block at the top of the strip.
                is SegResult.Failed -> {
                    prependAttempts += 1
                    if (prependAttempts >= APPEND_MAX_ATTEMPTS) prependStopped = true
                }
                is SegResult.Locked -> prependStopped = true
            }
            lastPrependAt = (System.nanoTime() / 1_000_000)
            prepending = false
        }
    }

    private var prepending = false
    /** Bumped by openChapter; loads started for an older strip check it and drop out. */
    private var stripGen = 0
    private var prependStopped = false
    private var prependAttempts = 0
    private var lastPrependAt = 0L

    /** Minimum gap between infinite-scroll appends (see maybeAppendNext). */
    private var lastAppendAt = 0L
    private var cooldownRetryQueued = false
    private val APPEND_COOLDOWN_MS = 400L

    /** Consecutive failed appends; reset by success, retry, or a new chapter. */
    private var appendAttempts = 0
    private val APPEND_MAX_ATTEMPTS = 4

    /**
     * Paged mode has no strip to append into, so instead the NEXT chapter's
     * page list is resolved a couple of pages before the end and parked here.
     * [openChapter] takes it if the reader actually turns the page, which
     * makes the chapter change instant rather than a spinner. Nothing is
     * fetched for a reader who stops before the last pages.
     */
    private var prefetched: Pair<Double, SegResult.Ok>? = null
    private var prefetching = false

    fun prefetchChapter(number: Double) {
        if (prefetching || prefetched?.first == number) return
        val chapter = _state.value.chapters.firstOrNull { it.number == number } ?: return
        if (chapter.locked) return
        prefetching = true
        viewModelScope.launch {
            val result = buildSegment(chapter)
            if (result is SegResult.Ok) prefetched = number to result
            prefetching = false
        }
    }

    /** "Try again" from the end-of-chapter block after a failed append. */
    fun retryAppend() {
        appendStopped = false
        appendAttempts = 0
        lastAppendAt = 0L
        _state.update { it.copy(appendError = null) }
        maybeAppendNext()
    }

    /** Turn a network failure into something worth reading on screen. */
    private fun describeFailure(cause: Throwable?): String = when (cause) {
        is java.net.SocketTimeoutException ->
            "The source is taking too long to answer."
        is java.io.IOException ->
            "Can't reach the server."
        is retrofit2.HttpException ->
            "The server returned HTTP ${cause.code()}."
        else -> cause?.message?.take(120) ?: "Couldn't load chapter pages."
    }

    // ── Position + progress ───────────────────────────────────────────────

    /**
     * The strip / pager reports where the reader is. Progress is written against
     * whichever segment is on screen — with infinite scroll that may be several
     * chapters past the one the reader opened on.
     */
    fun onPosition(segIndex: Int, page0: Int) {
        val s = _state.value
        val seg = s.segments.getOrNull(segIndex) ?: return
        val from = s.activeSegment
        if (s.activeSegIndex != segIndex || s.currentPage != page0)
            _state.update { it.copy(activeSegIndex = segIndex, currentPage = page0) }
        // The strip scrolled from one chapter into another: the same pill a
        // chapter switch shows, so a new chapter announces itself even to
        // someone moving too fast to read the break (web: the same, keyed on
        // the chapter rather than an index for the same reason — a prepend
        // shifts every index without the reader moving).
        if (from != null && from.key != seg.key) {
            flashArrived(seg.name.ifBlank { "Chapter ${trimNumber(seg.chapterNumber)}" })
        }
        reportProgress(seg, page0)
    }

    private var arrivedJob: kotlinx.coroutines.Job? = null

    /**
     * Shows the chapter-name pill for two seconds. One timer whoever raised it
     * — a chapter opening or the strip scrolling into the next one — so a newer
     * pill is never cut short by an older one's timer.
     */
    private fun flashArrived(label: String) {
        arrivedJob?.cancel()
        _state.update { it.copy(arrivedLabel = label) }
        arrivedJob = viewModelScope.launch {
            delay(2000)
            _state.update { it.copy(arrivedLabel = null) }
        }
    }

    private fun reportProgress(seg: ReaderSegment, page0: Int) {
        // Preview reads leave no trace — no progress, no auto-mark-read.
        if (previewMihonId != null) return
        val total = seg.pageCount
        if (total == 0) return
        val page1 = (page0 + 1).coerceAtMost(total)
        val key = seg.chapterNumber.toString()
        if (page1 < total) readBeforeEnd.add(key) // even during the open churn below
        if (System.currentTimeMillis() < progressArmedAt) return

        if (key == lastReportedKey && page1 == lastReportedPage) return

        val now = System.currentTimeMillis()
        val atEnd = page1 >= total
        // Rate-limit writes within a chapter so scrolling doesn't spam; the end
        // is always reported so completion is never missed. A skipped position
        // is sent once the window closes (replaced by any newer one for the same
        // chapter): dropping it left the saved spot pages behind wherever a
        // quick scroll stopped. A pending one for another chapter is left to send.
        if (key == lastReportedKey) progressTrail?.cancel()
        if (key == lastReportedKey && !atEnd && now - lastReportAt < 800) {
            val wait = 800 - (now - lastReportAt)
            progressTrail = viewModelScope.launch {
                delay(wait)
                reportProgress(seg, page0)
            }
            return
        }
        lastReportedKey = key
        lastReportedPage = page1
        lastReportAt = now

        val markRead = atEnd && _state.value.settings.autoMarkRead && (total == 1 || key in readBeforeEnd)
        val progress = (page1.toFloat() / total).coerceAtMost(1f)
        _state.update { st ->
            st.copy(
                chapters = st.chapters.map { c ->
                    if (c.number != seg.chapterNumber) c
                    else c.copy(
                        progress = if (c.isCompleted) c.progress else progress,
                        isCompleted = c.isCompleted || markRead,
                    )
                },
            )
        }

        OfflineSync.currentReadingKey = chapterKey(seriesId, seg.chapterNumber)
        viewModelScope.launch {
            val api = app.network.currentApi() ?: return@launch
            // A write that can't REACH the server (offline, a saved chapter on a
            // trip) is queued and synced on reconnect — OfflineSync. A refusal
            // (HTTP error) is the server's answer and is not retried.
            var unreachable = false
            runCatching {
                api.setProgress(
                    ReaderProgressRequestDto(
                        seriesId = seriesId,
                        chapterNumber = seg.chapterNumber,
                        lastReadPage = page1,
                        totalPages = total,
                        filename = seg.filename,
                        // The server completed the chapter at the last page
                        // whatever this setting said (review finding 52).
                        autoComplete = markRead,
                    ),
                )
            }.onFailure { if (it is java.io.IOException) unreachable = true }
            if (markRead && !unreachable) {
                runCatching { api.markChapters(ReaderMarkRequestDto(seriesId, listOf(seg.chapterNumber), true)) }
                    .onFailure { if (it is java.io.IOException) unreachable = true }
            }
            if (unreachable) {
                OfflineSync.record(seriesId, seg.chapterNumber, page1, total, seg.filename, completed = markRead)
            } else {
                OfflineSync.forget(seriesId, seg.chapterNumber)
            }
        }
    }

    /**
     * Smart detect for pages with no server-measured dims (streamed or saved
     * offline): mirrors the server-side rule — tall panels are native webtoon
     * artwork, short wide slivers are off-cuts from slicing a long strip.
     */
    fun onImageLoaded(width: Int, height: Int) {
        val s = _state.value
        if (width <= 0 || height <= 0) return
        if (s.serverSuggestedMode != null) return
        if (s.detectedMode == "webtoon" || s.detectedMode == "longstrip") return
        loadedDims.add(width to height)
        val pageCount = s.activeSegment?.pageCount ?: return
        if (loadedDims.size < minOf(6, pageCount)) return

        val strips = loadedDims.count { it.second.toFloat() / it.first >= 3f }
        val slivers = loadedDims.count { it.second.toFloat() / it.first <= 0.5f }
        // ≥2.0 (not 1.6): ordinary paged comics include portrait pages up to ~1.9×.
        val tall = loadedDims.count { it.second.toFloat() / it.first >= 2.0f }
        val verdict = when {
            strips * 2 >= loadedDims.size -> "webtoon"
            tall * 5 >= loadedDims.size * 4 -> "webtoon"
            tall + slivers > 4 -> "longstrip"
            else -> "paged"
        }
        if (verdict != s.detectedMode) _state.update { it.copy(detectedMode = verdict) }
    }

    // ── Navigation ────────────────────────────────────────────────────────

    /** The chapter one step from the one on screen, or null at either end. */
    fun neighborChapter(direction: Int): ReaderChapterDto? = _state.value.neighbor(direction)

    fun goToChapter(direction: Int, atEnd: Boolean = false) {
        val s = _state.value
        val next = s.neighbor(direction)
        if (next == null) {
            _state.update {
                it.copy(toast = if (direction > 0) "That was the last chapter." else "This is the first chapter.")
            }
            return
        }
        openChapter(next.number, s.nameOf(next), atEnd)
    }

    private var lastTrimSignature = ""

    /**
     * Paged mode: tell the server to keep only the chapter on screen and its two
     * neighbours in its streamed-page cache — the previous one so stepping back
     * is instant, the next because it is prefetched. Returns that window so the
     * caller can drop the same chapters' decoded bitmaps on this device.
     * Continuous mode keeps its own wider window and does not call this.
     */
    fun trimToNeighbours(): List<ReaderChapterDto> {
        if (previewMihonId != null) return emptyList()
        val s = _state.value
        val current = s.activeChapter ?: return emptyList()
        val keep = listOfNotNull(s.neighbor(-1), current, s.neighbor(1))
        val signature = keep.joinToString(",") { it.number.toString() }
        if (signature != lastTrimSignature) {
            lastTrimSignature = signature
            viewModelScope.launch {
                val api = app.network.currentServiceOf<ReaderApi>() ?: return@launch
                runCatching {
                    api.trimStreamCache(
                        TrimStreamCacheRequestDto(seriesId, keep.map { it.number }),
                    )
                }
            }
        }
        return keep
    }

    /**
     * Chapter-list pick. Continuous mode scrolls to a chapter already in the
     * strip before calling this (ReaderScreen); anything else opens it — even
     * the opening chapter, which infinite scroll may have moved away from.
     * Only re-picking the one chapter already on its own is a no-op.
     */
    fun jumpToChapter(number: Double) {
        val s = _state.value
        if (s.segments.size == 1 && s.segments[0].chapterNumber == number) return
        openChapter(number, s.chapters.firstOrNull { it.number == number }?.let { s.nameOf(it) })
    }

    // ── Actions ───────────────────────────────────────────────────────────

    /**
     * "Switch source": reload the chapter being read from the next source that
     * has it (each press moves one further down the list), for a broken or poor
     * upload. Streamed chapters only; a downloaded one reads from its file.
     * Web: switchSource in app/reader/page.tsx.
     */
    fun switchSource() {
        if (previewMihonId != null) return
        val s = _state.value
        val seg = s.activeSegment ?: return
        if (!seg.streaming || s.switchingSource) return
        val api = app.network.currentApi() ?: return
        val base = app.tokenStore.serverUrl ?: return
        _state.update { it.copy(switchingSource = true) }
        viewModelScope.launch {
            val sp = runCatching { api.streamPages(seriesId, seg.chapterNumber, nextSource = true) }.getOrNull()
            _state.update { st ->
                val i = st.segments.indexOfFirst { it.key == seg.key }
                when {
                    sp == null -> st.copy(switchingSource = false, toast = "Couldn't switch source.")
                    sp.pageCount <= 0 -> st.copy(switchingSource = false, toast = "No other source could load this chapter right now.")
                    i < 0 -> st.copy(switchingSource = false)
                    else -> {
                        val version = seg.streamVersion + 1
                        val segs = st.segments.toMutableList()
                        segs[i] = seg.copy(
                            pageCount = sp.pageCount,
                            pages = (0 until sp.pageCount).map { streamPageUrl(base, seriesId, seg.chapterNumber, it, version) },
                            dims = List(sp.pageCount) { null },
                            streamSource = sp.source,
                            streamSourceCount = sp.sourceCount,
                            streamVersion = version,
                        )
                        st.copy(
                            segments = segs,
                            switchingSource = false,
                            currentPage = if (st.activeSegIndex == i) st.currentPage.coerceAtMost(sp.pageCount - 1) else st.currentPage,
                            toast = if (sp.source != null && sp.source != seg.streamSource) "Now reading from ${sp.source}"
                            else "No other source could load it; still on the same one.",
                        )
                    }
                }
            }
        }
    }

    fun toggleBookmark() {
        if (previewMihonId != null) return
        val s = _state.value
        val chapter = s.activeChapter ?: return
        val number = chapter.number
        val next = !chapter.bookmarked
        viewModelScope.launch {
            val api = app.network.currentServiceOf<ReaderApi>()
            if (api == null) {
                _state.update { it.copy(toast = "Failed to update bookmark") }
                return@launch
            }
            val ok = runCatching {
                api.setBookmark(ReaderBookmarkRequestDto(seriesId, number, next))
            }.isSuccess
            if (ok) {
                _state.update { st ->
                    st.copy(
                        chapters = st.chapters.map { if (it.number == number) it.copy(bookmarked = next) else it },
                        toast = if (next) "Bookmarked" else "Bookmark removed",
                    )
                }
            } else {
                _state.update { it.copy(toast = "Failed to update bookmark") }
            }
        }
    }

    /** The settings sheet's "Mark chapter read / unread" button. */
    fun toggleChapterRead() {
        if (previewMihonId != null) return
        val s = _state.value
        val chapter = s.activeChapter ?: return
        val number = chapter.number
        val completed = !chapter.isCompleted
        _state.update { st ->
            st.copy(
                chapters = st.chapters.map {
                    if (it.number == number) it.copy(isCompleted = completed, progress = if (completed) 1f else 0f) else it
                },
            )
        }
        viewModelScope.launch {
            val api = app.network.currentApi() ?: return@launch
            runCatching { api.markChapters(ReaderMarkRequestDto(seriesId, listOf(number), completed)) }
                .onFailure { e ->
                    // Offline "mark read" is queued; an offline UN-read is not —
                    // the sync never makes a chapter less read than the server has it.
                    if (completed && e is java.io.IOException) {
                        OfflineSync.record(seriesId, number, 0, 0, chapter.filename, completed = true)
                    }
                }
        }
    }

    fun clearStreamCache() {
        if (_state.value.cacheBusy) return
        _state.update { it.copy(cacheBusy = true) }
        viewModelScope.launch {
            val api = app.network.currentServiceOf<ReaderApi>()
            val result = if (api == null) null else runCatching { api.clearStreamCache() }.getOrNull()
            _state.update {
                it.copy(
                    cacheBusy = false,
                    toast = when {
                        result == null -> "Couldn't clear the cache."
                        result.cleared > 0 ->
                            "Cleared ${result.cleared} cached page image${if (result.cleared == 1L) "" else "s"}."
                        else -> "Cache was already empty."
                    },
                )
            }
        }
    }

    /**
     * Locked-chapter unlock detection. The purchase happens on the source site,
     * so an explicit "check again" is the certain path; a lazy 60s heartbeat
     * covers purchases made elsewhere and chapters turning free with time.
     */
    private fun startUnlockWatch(number: Double) {
        viewModelScope.launch {
            delay(3000)
            while (_state.value.locked && _state.value.chapterNumber == number) {
                checkUnlock()
                delay(60_000)
            }
        }
    }

    /**
     * Auto-buy (page.tsx's auto-buy effect): the locked chapter is ON SCREEN, so
     * ask the server to buy it. The server decides whether auto-buy is on for
     * this series or account; when it can't buy, its message names the
     * requirement that failed and shows on the purchase screen. Bought → the
     * same reopen a manual unlock gets.
     */
    private fun startAutoBuy(number: Double) {
        viewModelScope.launch {
            val api = app.network.currentApi() ?: return@launch
            fun stillHere() = _state.value.locked && _state.value.chapterNumber == number
            var r = runCatching { api.startAutoBuy(seriesId, number) }.getOrNull() ?: return@launch
            if (r.status == "running" && stillHere()) _state.update { it.copy(autoBuying = true) }
            while (r.status == "running" && stillHere()) {
                delay(2500)
                r = runCatching { api.autoBuyStatus(seriesId, number) }.getOrNull() ?: continue
            }
            if (!stillHere()) return@launch
            when (r.status) {
                "bought" -> {
                    _state.update { st ->
                        st.copy(
                            autoBuying = false,
                            chapters = st.chapters.map { if (it.number == number) it.copy(locked = false) else it },
                        )
                    }
                    openChapter(number)
                }
                "failed" -> _state.update {
                    it.copy(autoBuying = false, autoBuyError = r.message ?: "Auto-buy couldn't buy this chapter.")
                }
                else -> _state.update { it.copy(autoBuying = false) }
            }
        }
    }

    fun checkUnlock() {
        val s = _state.value
        if (!s.locked || s.unlockChecking) return
        val number = s.chapterNumber
        _state.update { it.copy(unlockChecking = true) }
        viewModelScope.launch {
            val api = app.network.currentApi()
            // refresh=true bypasses the backend's cached (empty) page list, and
            // refreshChapters=true re-reads the source's chapter LISTING — a
            // coin-gated chapter is missing from that listing until it is
            // owned, so without it an unlock is never noticed no matter how
            // often we poll. Web does the same at page.tsx:620-624.
            val stream = if (api == null) null else runCatching {
                api.streamPages(seriesId, number, refresh = true, refreshChapters = true)
            }.getOrNull()
            _state.update { it.copy(unlockChecking = false) }
            if (stream != null && !stream.locked && stream.pageCount > 0) {
                _state.update { st ->
                    st.copy(chapters = st.chapters.map { if (it.number == number) it.copy(locked = false) else it })
                }
                // The call above was already a fresh pull for this chapter; let
                // the open that follows skip paying for a second one.
                freshStreamFor = number
                openChapter(number)
            }
        }
    }

    // ── Settings ──────────────────────────────────────────────────────────

    fun updateSettings(transform: (ReaderSettings) -> ReaderSettings) {
        val next = transform(_state.value.settings)
        prefs.save(next)
        _state.update { it.copy(settings = next) }
    }

    /**
     * Reading mode. Library reading stores it PER SERIES (the web writes
     * `renzo_reader_mode_<id>`); "Auto" clears the override.
     */
    fun setMode(mode: ReaderMode) {
        prefs.setSeriesMode(seriesId, mode)
        _state.update { it.copy(seriesModeOverride = if (mode == ReaderMode.AUTO) null else mode) }
    }

    fun consumeToast() {
        if (_state.value.toast != null) _state.update { it.copy(toast = null) }
    }

    override fun onCleared() {
        super.onCleared()
        if (previewMihonId == null) OfflineSync.currentReadingKey = null
        // Clear the server's streamed-page cache on exit — but only if pages were
        // actually streamed (downloaded reads don't touch that cache). viewModelScope
        // is already cancelled here, so this runs on its own short-lived scope.
        if (_state.value.settings.autoClearCache && usedStream) {
            val api = app.network.currentServiceOf<ReaderApi>()
            if (api != null) {
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    runCatching { api.clearStreamCache() }
                }
            }
        }
    }

    companion object {
        fun factory(seriesId: String, chapter: Double) =
            viewModelFactory {
                initializer { ReaderViewModel(seriesId, chapter) }
            }

        /** Preview a Browse item live from the source. `chapter` -1 = first. */
        fun previewFactory(mihonId: String, chapter: Double, title: String) =
            viewModelFactory {
                initializer {
                    ReaderViewModel(
                        seriesId = "",
                        initialChapter = chapter,
                        previewMihonId = mihonId,
                        previewTitle = title,
                    )
                }
            }
    }
}
