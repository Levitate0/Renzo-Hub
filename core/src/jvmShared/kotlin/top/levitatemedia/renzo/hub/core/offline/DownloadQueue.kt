package top.levitatemedia.renzo.hub.core.offline

import kotlinx.serialization.json.Json
import top.levitatemedia.renzo.hub.core.keyValuePrefs

/**
 * Persisted job queue, shared by both halves.
 *
 * Jobs live here rather than travelling in the Intent that starts the service:
 * a batch of a hundred chapters would blow the Binder transaction size limit,
 * and a persisted queue also survives the process being killed mid-download.
 * That reasoning is inherited from the standalone Shiori client and still holds.
 */
class DownloadQueue {
    private val prefs = keyValuePrefs(PREFS_NAME)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Synchronized
    fun enqueue(job: DownloadJob) {
        val all = peekAll().toMutableList()
        all.add(job)
        write(all)
    }

    /**
     * The job at the head, left in place. It is removed with [finished] only
     * once it has run, so a batch interrupted part-way (the service killed,
     * the window closed) is still queued and resumes, skipping the items
     * already complete. take() used to remove it before anything ran, and an
     * interrupted season download was silently lost (review finding 15).
     */
    @Synchronized
    fun head(): DownloadJob? = peekAll().firstOrNull()

    /** Removes [job] (the head [head] returned) after it has run. */
    @Synchronized
    fun finished(job: DownloadJob) {
        val all = peekAll().toMutableList()
        val i = all.indexOf(job)
        if (i >= 0) { all.removeAt(i); write(all) }
    }

    @Synchronized
    fun peekAll(): List<DownloadJob> {
        val raw = prefs.getString(KEY_JOBS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<DownloadJob>>(raw) }.getOrDefault(emptyList())
    }

    @Synchronized
    fun clear() = prefs.remove(KEY_JOBS)

    fun isEmpty(): Boolean = peekAll().isEmpty()

    private fun write(jobs: List<DownloadJob>) {
        prefs.putString(KEY_JOBS, json.encodeToString(jobs))
    }

    private companion object {
        const val PREFS_NAME = "renzo_offline"
        /**
         * A new key, not the old `download_jobs`. The payload shape changed and
         * anything still queued from the standalone client carries a token that
         * has long since expired — dropping it is correct, not lossy.
         */
        const val KEY_JOBS = "hub_download_jobs"
    }
}
