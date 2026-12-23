package app.renzoshiori.client.data.demo

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Placeholder data for the tour (see [DemoMode]). Everything here is made up:
 * example titles, example sources, generated covers. Answers are the server's
 * JSON shapes, so every Hub DTO that reads an endpoint decodes them unchanged.
 *
 * Web twin: lib/demo/demo-fixtures.ts — keep the two telling the same story.
 */
internal object DemoData {
    private const val DAY = 86_400_000L

    private fun <T> List<T>.at(i: Int): T = this[((i % size) + size) % size]
    private fun ago(days: Double): String =
        java.time.Instant.ofEpochMilli(System.currentTimeMillis() - (days * DAY).toLong()).toString()
    private fun ago(days: Int) = ago(days.toDouble())
    fun id(n: Int) = "00000000-0000-4000-8000-" + n.toString().padStart(12, '0')

    private val SOURCES = listOf("Example Source", "Sample Scans", "Demo Comics")
    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    private fun icon(name: String) = "/demo/icon/${enc(name)}"

    // SeriesStatus / QueueStatus / UserLevel / HealthStatusLevel values (data/model).
    private const val ONGOING = 1
    private const val COMPLETED = 2
    private const val PUBLISHING_FINISHED = 4
    private const val ON_HIATUS = 6
    private const val WAITING = 0
    private const val RUNNING = 1
    private const val DONE = 2
    private const val FAILED = 3
    private const val YELLOW = 1
    private const val RED = 2

    private class S(
        val n: Int, val letter: String, val chapters: Int, val read: Int, val status: Int,
        val genres: List<String>, val sources: List<Int>, val paused: Boolean = false, val updatedDays: Int,
    )

    private val SERIES = listOf(
        S(1, "A", 24, 6, ONGOING, listOf("Action", "Fantasy"), listOf(0, 1), updatedDays = 0),
        S(2, "B", 58, 58, COMPLETED, listOf("Romance", "Drama"), listOf(1), updatedDays = 1),
        S(3, "C", 112, 40, ONGOING, listOf("Adventure", "Comedy"), listOf(0, 2), updatedDays = 2),
        S(4, "D", 15, 0, ONGOING, listOf("Mystery"), listOf(2), updatedDays = 4),
        S(5, "E", 73, 73, ON_HIATUS, listOf("Sci-Fi", "Action"), listOf(0), paused = true, updatedDays = 9),
        S(6, "F", 36, 12, ONGOING, listOf("Slice of Life"), listOf(1, 2), updatedDays = 3),
        S(7, "G", 9, 2, ONGOING, listOf("Fantasy", "Comedy"), listOf(0), updatedDays = 6),
        S(8, "H", 140, 101, PUBLISHING_FINISHED, listOf("Drama", "Sports"), listOf(2, 0), updatedDays = 12),
    )

    /** The example series the tour opens (series page and reader). */
    val DEMO_SERIES = id(1)

    private fun title(s: S) = "Example Series ${s.letter}"
    private fun cover(s: S) = "/demo/cover/${enc("Series ${s.letter}")}"

    /** Tiny JSON builder: Kotlin values in, JsonElement out. */
    private fun v(x: Any?): JsonElement = when (x) {
        null -> JsonNull
        is JsonElement -> x
        is String -> JsonPrimitive(x)
        is Number -> JsonPrimitive(x)
        is Boolean -> JsonPrimitive(x)
        is List<*> -> JsonArray(x.map(::v))
        else -> error("unsupported ${x::class}")
    }
    private fun o(vararg pairs: Pair<String, Any?>) = JsonObject(pairs.associate { it.first to v(it.second) })
    private fun arr(list: List<Any?>) = JsonArray(list.map(::v))

    private fun small(s: S, src: Int) = o(
        "provider" to SOURCES.at(src), "scanlator" to SOURCES.at(src), "language" to "en",
        "isStorage" to (src == s.sources.at(0)), "title" to title(s), "thumbnailUrl" to cover(s), "status" to s.status,
    )

    private fun base(s: S) = mapOf(
        "id" to v(id(s.n)),
        "title" to v(title(s)),
        "thumbnailUrl" to v(cover(s)),
        "artist" to v("Example Artist"),
        "author" to v("Example Author"),
        "description" to v("A placeholder description for ${title(s)}. Your own series show their real summary, genres and authors here."),
        "genre" to v(s.genres),
        "status" to v(s.status),
        "storagePath" to v("/series/${title(s)}"),
        "type" to v("Manga"),
        "chapterCount" to v(s.chapters),
        "lastChapter" to v(s.chapters),
        "lastChangeUTC" to v(ago(s.updatedDays)),
        "lastChangeProvider" to small(s, s.sources.at(0)),
        "isActive" to v(!s.paused),
        "hasUnknown" to v(false),
        "pausedDownloads" to v(s.paused),
    )

    private fun seriesInfo(s: S) = JsonObject(base(s) + ("providers" to arr(s.sources.map { small(s, it) })))

    private fun seriesExtended(s: S): JsonObject {
        val providers = s.sources.mapIndexed { i, src ->
            val count = if (i == 0) s.chapters else s.chapters - 3
            o(
                "id" to id(1000 + s.n * 10 + i), "provider" to SOURCES.at(src), "scanlator" to SOURCES.at(src),
                "lang" to "en", "thumbnailUrl" to cover(s), "title" to title(s), "artist" to "Example Artist",
                "author" to "Example Author", "description" to "", "genre" to s.genres, "chapterCount" to count,
                "url" to "", "useCover" to (i == 0), "useStatus" to (i == 0), "isStorage" to (i == 0), "priority" to i,
                "isUnknown" to false, "isLocal" to false, "useTitle" to (i == 0), "isDisabled" to false,
                "isUninstalled" to false, "isDeleted" to false, "lastUpdatedUTC" to ago(s.updatedDays),
                "status" to s.status, "lastChapter" to count, "lastChangeUTC" to ago(s.updatedDays),
                "chapterList" to "1-$count", "matchId" to "",
            )
        }
        return JsonObject(base(s) + mapOf("providers" to arr(providers), "chapterList" to v("1-${s.chapters}")))
    }

    private fun bySeriesId(raw: String?) = SERIES.firstOrNull { id(it.n) == raw } ?: SERIES[0]

    private fun chapterDetails(s: S): JsonArray {
        val missingFrom = s.chapters - 2
        return arr(
            (0 until s.chapters).map { i ->
                val n = s.chapters - i // newest first
                val src = SOURCES.at(s.sources.at(n % s.sources.size))
                o(
                    "number" to n, "name" to "Chapter $n", "downloaded" to (n < missingFrom),
                    "sourceProviderName" to (if (n < missingFrom) src else null), "uploadDate" to ago(s.updatedDays + i * 7),
                    "availableProviders" to s.sources.mapIndexed { k, x -> o("id" to id(1000 + s.n * 10 + k), "name" to SOURCES.at(x)) },
                )
            },
        )
    }

    private fun readerChapters(s: S) = o(
        "seriesId" to id(s.n), "title" to title(s), "type" to "Manga",
        "chapters" to (1..s.chapters).map { n ->
            o(
                "number" to n, "name" to "Chapter $n", "filename" to "${title(s)} $n.cbz", "pageCount" to 8,
                "progress" to (if (n <= s.read) 1.0 else if (n == s.read + 1) 0.4 else 0.0),
                "isCompleted" to (n <= s.read), "bookmarked" to (n == 3),
                "lastReadAt" to (if (n <= s.read + 1) ago(s.read + 1 - n) else null),
            )
        },
    )

    private fun latest() = arr(
        (0 until 18).map { i ->
            val s = SERIES.at(i % SERIES.size)
            val n = i + 9
            val letter = ('A' + (n % 26)).toString()
            val inLib = i < SERIES.size
            o(
                "mihonId" to "demo-latest-$i", "mihonProviderId" to "demo-src-${i % 3}", "provider" to SOURCES.at(i % 3),
                "language" to "en", "title" to (if (inLib) title(s) else "Example Discovery $letter$i"),
                "thumbnailUrl" to (if (inLib) cover(s) else "/demo/cover/${enc("Discovery $letter")}"),
                "description" to "A placeholder series from an example source.", "genre" to s.genres,
                "fetchDate" to ago(i / 4.0), "chapterCount" to 10 + i * 3, "latestChapter" to 10 + i * 3,
                "latestChapterTitle" to "Chapter ${10 + i * 3}", "status" to s.status,
                "inLibrary" to (if (inLib) 1 else 0), "seriesId" to (if (inLib) id(s.n) else null),
            )
        },
    )

    private fun updates() = arr(
        SERIES.flatMapIndexed { i, s ->
            val src = SOURCES.at(s.sources.at(0))
            listOf(
                o(
                    "seriesId" to id(s.n), "seriesTitle" to title(s), "thumbnailUrl" to cover(s), "kind" to "newChapter",
                    "chapterNumber" to s.chapters, "chapterName" to "Chapter ${s.chapters}", "provider" to src,
                    "timestamp" to ago(s.updatedDays), "read" to (s.read >= s.chapters),
                ),
            ) + if (i % 3 == 0) {
                listOf(
                    o(
                        "seriesId" to id(s.n), "seriesTitle" to title(s), "thumbnailUrl" to cover(s), "kind" to "newChapter",
                        "chapterNumber" to s.chapters - 1, "chapterName" to "Chapter ${s.chapters - 1}", "provider" to src,
                        "timestamp" to ago(s.updatedDays + 0.2), "read" to false,
                    ),
                )
            } else {
                emptyList()
            }
        } + o(
            "seriesId" to id(4), "seriesTitle" to title(SERIES[3]), "thumbnailUrl" to cover(SERIES[3]),
            "kind" to "seriesAdded", "timestamp" to ago(14), "read" to false,
        ),
    )

    private fun history() = arr(
        SERIES.filter { it.read > 0 }.mapIndexed { i, s ->
            o(
                "seriesId" to id(s.n), "seriesTitle" to title(s), "thumbnailUrl" to cover(s),
                "kind" to (if (i == 0) "stack" else "chapter"), "readAt" to ago(i * 1.5),
                "chapterNumber" to s.read, "chapterName" to "Chapter ${s.read}", "progress" to 1, "completed" to true,
                "chapters" to (
                    if (i == 0) {
                        listOf(s.read, s.read - 1, s.read - 2).mapIndexed { k, n ->
                            o("chapterNumber" to n, "chapterName" to "Chapter $n", "readAt" to ago(k * 0.1), "progress" to 1, "completed" to true)
                        }
                    } else {
                        null
                    }
                    ),
            )
        },
    )

    private fun downloads(status: Int): List<JsonObject> =
        SERIES.take(5).flatMapIndexed { i, s ->
            listOf(0, 1).map { k ->
                val st = when {
                    i == 0 && k == 0 -> RUNNING
                    i == 4 -> FAILED
                    i < 2 -> WAITING
                    else -> DONE
                }
                st to o(
                    "id" to id(5000 + i * 10 + k), "title" to title(s), "chapter" to s.chapters - k,
                    "chapterTitle" to "Chapter ${s.chapters - k}", "provider" to SOURCES.at(s.sources.at(0)),
                    "language" to "en", "status" to st, "scheduledDateUTC" to ago(i * 0.3),
                    "downloadDateUTC" to (if (i in 2..3) ago(i * 0.3) else null),
                    "retries" to (if (i == 4) 3 else 0), "thumbnailUrl" to cover(s),
                )
            }
        }.filter { it.first == status }.map { it.second }

    private fun repoEntry(i: Int, name: String, version: String, days: Int) = o(
        "id" to "entry-$i", "onlineRepositoryName" to "Example Repository", "onlineRepositoryId" to "example-repo",
        "isLocal" to false, "name" to name, "downloadUTC" to ago(days), "package" to "example.extension.$i",
        "version" to version, "nsfw" to false, "sources" to listOf(o("name" to name, "lang" to "en")),
    )

    private fun providers() = arr(
        SOURCES.mapIndexed { i, name ->
            o(
                "package" to "example.extension.$i", "name" to name, "thumbnailUrl" to icon(name), "isStorage" to false,
                "isEnabled" to true, "isBroken" to false, "isDead" to false, "isInstaled" to true,
                "isEnabledForMe" to (i != 2), "activeEntry" to 0, "autoUpdate" to true,
                "onlineRepositories" to listOf(
                    o("name" to "Example Repository", "id" to "example-repo", "entries" to listOf(repoEntry(i, name, "1.4.$i", 20))),
                ),
            )
        } + o(
            "package" to "example.extension.3", "name" to "Another Example", "thumbnailUrl" to icon("Another Example"),
            "isStorage" to false, "isEnabled" to false, "isBroken" to false, "isDead" to false, "isInstaled" to false,
            "isEnabledForMe" to false, "activeEntry" to 0, "autoUpdate" to true,
            "onlineRepositories" to listOf(
                o("name" to "Example Repository", "id" to "example-repo", "entries" to listOf(repoEntry(3, "Another Example", "1.2.0", 30))),
            ),
        ),
    )

    private fun searchSources() = arr(
        SOURCES.mapIndexed { i, name ->
            o("mihonProviderId" to "demo-src-$i", "provider" to name, "scanlator" to name, "language" to "en", "isStorage" to false, "thumbnailUrl" to icon(name))
        },
    )

    private val speed get() = o("attempts" to 40, "downloads" to 38, "successRate" to 0.95, "medianSeconds" to 6)

    private fun seriesHealth() = listOf(
        o(
            "id" to id(5), "title" to title(SERIES[4]), "thumbnailUrl" to cover(SERIES[4]), "level" to YELLOW,
            "message" to "No new chapter for longer than usual", "lastChapterDate" to ago(9), "daysWithoutRelease" to 9,
            "releaseCadenceDays" to 7,
            "providers" to listOf(o("providerId" to id(1050), "providerName" to SOURCES[0], "language" to "en", "level" to YELLOW)),
        ),
        o(
            "id" to id(8), "title" to title(SERIES[7]), "thumbnailUrl" to cover(SERIES[7]), "level" to RED,
            "message" to "Every source failed the last check", "lastChapterDate" to ago(12), "daysWithoutRelease" to 12,
            "releaseCadenceDays" to 5,
            "providers" to listOf(o("providerId" to id(1080), "providerName" to SOURCES[2], "language" to "en", "level" to RED)),
        ),
    )

    /** Who the tour runs as, so the Users page lists the viewer first. */
    @Volatile var viewer: Triple<String, String, Int>? = null

    private fun users(): List<JsonObject> {
        val me = viewer
        fun user(id: String, name: String, level: Int, created: Int, login: Int?, hasPassword: Boolean = true) = o(
            "id" to id, "username" to name, "level" to level, "opdsPath" to "", "createdAt" to ago(created),
            "lastLoginAt" to login?.let { ago(it) }, "isActive" to true, "hasPassword" to hasPassword,
        )
        return listOf(
            user(me?.first ?: id(9001), me?.second ?: "you", me?.third ?: 3, 200, 0),
            user(id(9002), "example-admin", 2, 120, 2),
            user(id(9003), "example-reader", 0, 60, 1),
            user(id(9004), "invited-friend", 0, 3, null, hasPassword = false),
        )
    }

    private fun settings() = o(
        "preferredLanguages" to listOf("en"), "mihonRepositories" to listOf("https://example.com/repo/index.min.json"),
        "numberOfSimultaneousDownloads" to 6, "numberOfSimultaneousDownloadsPerProvider" to 2,
        "pagesInParallelPerChapter" to 4, "downloadMemoryBudgetMB" to 512, "maxRequestsPerHost" to 4,
        "numberOfSimultaneousSearches" to 4, "chapterDownloadFailRetryTime" to "00:30:00",
        "chapterDownloadFailRetries" to 5, "perTitleUpdateSchedule" to "04:00:00", "perSourceUpdateSchedule" to "01:00:00",
        "extensionsCheckForUpdateSchedule" to "12:00:00", "categorizedFolders" to false, "categories" to emptyList<String>(),
        "flareSolverrEnabled" to false, "flareSolverrUrl" to "", "flareSolverrTimeout" to "00:01:00",
        "flareSolverrSessionTtl" to "00:10:00", "flareSolverrAsResponseFallback" to false, "storageFolder" to "/series",
        "importFolder" to "/import", "socksProxyEnabled" to false, "socksProxyVersion" to 5, "socksProxyHost" to "",
        "socksProxyPort" to 1080, "socksProxyUsername" to "", "socksProxyPassword" to "", "nsfwVisibility" to "HideByDefault",
        "isWizardSetupComplete" to true, "wizardSetupStepCompleted" to 99, "authenticationEnabled" to true,
        "externalDomain" to "https://manga.example.com", "allowedOrigins" to emptyList<String>(), "sessionExpirationHours" to 24,
        "rememberMeExpirationDays" to 30, "smtpHost" to "", "smtpPort" to 587, "smtpUsername" to "", "smtpPassword" to "",
        "smtpUseSsl" to true, "smtpFromAddress" to "", "downloadAllChapters" to true, "autoDownloadNewChapters" to true, "redownloadFromTopSource" to true, "replacePermanentCopies" to false,
        "libraryScanIntervalHours" to 24,
    )

    private fun scrobblers() = arr(
        listOf(
            o("provider" to 1, "displayName" to "AniList", "isEnabled" to true, "isConnected" to true, "autoSync" to true, "lastSyncAt" to ago(0.2)),
            o("provider" to 0, "displayName" to "MyAnimeList", "isEnabled" to false, "isConnected" to false, "autoSync" to false),
        ),
    )

    private fun favorites() = arr(
        listOf(
            o("id" to id(7001), "name" to "Reading now", "sortOrder" to 0, "seriesIds" to listOf(id(1), id(3), id(6))),
            o("id" to id(7002), "name" to "Weekend picks", "sortOrder" to 1, "seriesIds" to listOf(id(2), id(8))),
        ),
    )

    private val EMPTY = JsonArray(emptyList())

    /**
     * The placeholder answer for a GET, by path, or null when the tour has no
     * example for it. [q] reads one query parameter.
     */
    fun get(path: String, q: (String) -> String?): JsonElement? {
        // The Hub pages these feeds (start/count); the examples are one page.
        val paged = (q("start")?.toIntOrNull() ?: 0) > 0
        return when (path) {
            "/api/serie/library" -> arr(SERIES.map(::seriesInfo))
            "/api/serie" -> seriesExtended(bySeriesId(q("id")))
            "/api/serie/chapters" -> chapterDetails(bySeriesId(q("seriesId")))
            "/api/serie/latest" -> if (paged) EMPTY else latest()
            "/api/serie/latest/genres" ->
                arr(listOf("Action", "Fantasy", "Romance", "Comedy", "Drama", "Mystery").mapIndexed { i, name -> o("name" to name, "count" to 12 - i) })
            "/api/serie/updates" -> if (paged) EMPTY else updates()
            "/api/serie/history" -> if (paged) EMPTY else history()
            "/api/serie/scan-status" -> o("waiting" to 0, "running" to 0)
            "/api/serie/match" -> JsonNull
            "/api/serie/check-purchases" -> o("running" to false)
            "/api/search/sources" -> searchSources()
            "/api/search" -> {
                val k = (q("keyword") ?: q("query") ?: "example").trim().ifEmpty { "example" }
                arr(
                    SOURCES.mapIndexed { i, p ->
                        o(
                            "providerId" to "demo-src-$i", "provider" to p, "lang" to "en", "thumbnailUrl" to cover(SERIES.at(i)),
                            "title" to "Example result for “$k”", "linkedIds" to emptyList<String>(), "useCover" to false,
                            "isStorage" to false, "isLocal" to false, "mihonId" to "demo-hit-$i", "mihonProviderId" to "demo-src-$i",
                        )
                    },
                )
            }
            "/api/favorites" -> favorites()
            "/api/settings" -> settings()
            "/api/settings/languages" -> arr(listOf("en", "es", "fr", "de", "ja"))
            "/api/settings/content-preferences" ->
                o("preferredLanguages" to listOf("en"), "nsfwVisibility" to "HideByDefault", "downloadAllChapters" to true)
            "/api/downloads/metrics" -> o("downloads" to 1, "queued" to 3, "failed" to 2)
            "/api/downloads" -> {
                val list = downloads(q("status")?.toIntOrNull() ?: WAITING)
                o("totalCount" to list.size, "downloads" to list)
            }
            "/api/downloads/series" -> arr(downloads(DONE).take(3))
            "/api/provider/list" -> providers()
            "/api/extensions" -> arr(
                SOURCES.mapIndexed { i, name ->
                    o(
                        "name" to name, "autoUpdate" to true, "activeVersion" to "1.4.$i",
                        "versions" to listOf(
                            o("version" to "1.4.$i", "isLocal" to false, "repositoryId" to "example-repo"),
                            o("version" to "1.3.$i", "isLocal" to false, "repositoryId" to "example-repo"),
                        ),
                    )
                },
            )
            "/api/sources/health" -> arr(
                SOURCES.mapIndexed { i, p ->
                    o(
                        "provider" to p, "seriesCount" to 5 - i, "enabledCount" to 5 - i, "steppedDownCount" to (if (i == 2) 1 else 0),
                        "reasons" to (if (i == 2) listOf("Timed out twice today") else emptyList()), "failuresLastDay" to (if (i == 2) 2 else 0),
                        "lastSuccessUtc" to ago(i * 0.2), "speed" to speed, "status" to (if (i == 2) "failing" else "ok"),
                    )
                },
            )
            "/api/sources/health/alerts" -> EMPTY
            "/api/migrate/sources" -> o(
                "from" to SOURCES.mapIndexed { i, p -> o("provider" to p, "language" to "en", "seriesCount" to 5 - i, "disabledCount" to 0, "speed" to speed) },
                "targets" to SOURCES.mapIndexed { i, p -> o("id" to "demo-src-$i", "provider" to p, "language" to "en", "speed" to speed, "suggested" to (i == 0)) },
            )
            "/api/status/series" -> arr(seriesHealth())
            "/api/status/providers" -> arr(
                listOf(
                    o(
                        "providerId" to id(1080), "providerName" to SOURCES[2], "scanlator" to SOURCES[2], "language" to "en",
                        "level" to YELLOW, "message" to "Two failed checks today", "lastErrorDate" to ago(0.3),
                        "consecutiveErrors" to 2, "isMihonInstalled" to true, "affectedSeries" to seriesHealth().drop(1),
                    ),
                ),
            )
            "/api/status/summary" -> o("totalYellowSeries" to 1, "totalRedSeries" to 1, "totalYellowProviders" to 1, "totalRedProviders" to 0)
            "/api/system/health" -> o(
                "engine" to o(
                    "running" to true, "responding" to true, "busyWorkers" to 1, "workers" to 8, "lastCompletedSecondsAgo" to 4,
                    "heapUsedMb" to 310, "heapMaxMb" to 1024, "browserHelpers" to 0, "browserHelperLimit" to 4, "zombieHelpers" to 0,
                    "startedAt" to ago(2), "restartsSinceAppStart" to 0,
                ),
                "downloads" to o(
                    "slotsInUse" to 1, "maxSlots" to 6, "perSource" to 2, "waitingDue" to 3, "waitingLater" to 0, "running" to 1,
                    "failed" to 2, "retries" to 0, "retryEveryMinutes" to 30, "autoDownloadNewChapters" to true,
                ),
                "background" to o("slotsInUse" to 0, "maxSlots" to 4),
            )
            "/api/users" -> arr(users())
            "/api/auth/devices" -> arr(
                listOf(
                    o("id" to id(8001), "deviceName" to "This device", "createdAt" to ago(10), "lastSeenAt" to ago(0), "expiresAt" to ago(-20), "isTvPairing" to false, "isCurrent" to true),
                    o("id" to id(8002), "deviceName" to "Example phone", "createdAt" to ago(30), "lastSeenAt" to ago(1), "expiresAt" to ago(-5), "isTvPairing" to false, "isCurrent" to false),
                    o("id" to id(8003), "deviceName" to "Living-room TV", "createdAt" to ago(40), "lastSeenAt" to ago(3), "expiresAt" to ago(-300), "isTvPairing" to true, "isCurrent" to false),
                ),
            )
            "/api/site-auth/sites" -> arr(listOf(o("provider" to SOURCES[1], "domain" to "scans.example.com", "supportsAutoLogin" to true, "coin" to true)))
            "/api/site-auth" -> EMPTY
            "/api/scrobbler/providers", "/api/scrobbler/config" -> scrobblers()
            "/api/scrobbler/matches", "/api/scrobbler/matches/unmatched", "/api/scrobbler/sync/status" -> EMPTY
            "/api/reader/chapters" -> readerChapters(bySeriesId(q("seriesId")))
            "/api/reader/chapter-info" -> o(
                "filename" to "${title(bySeriesId(q("seriesId")))}.cbz", "pageCount" to 8, "suggestedMode" to "paged",
                "pages" to (0 until 8).map { o("index" to it, "width" to 800, "height" to 1200, "isStrip" to false, "isSliver" to false) },
            )
            "/api/reader/stream/pages" -> o("pageCount" to 8, "source" to SOURCES[0], "sourceCount" to 2)
            "/api/reader/auto-buy" -> o("status" to "off")
            else -> when {
                path.startsWith("/api/users/") -> users().firstOrNull { path.endsWith((it["id"] as JsonPrimitive).content) } ?: users()[1]
                path.startsWith("/api/serie/match/") -> JsonNull
                path.startsWith("/api/provider/preferences/") -> o("pkgName" to path.substringAfterLast('/'), "preferences" to emptyList<Any>())
                else -> null
            }
        }
    }
}
