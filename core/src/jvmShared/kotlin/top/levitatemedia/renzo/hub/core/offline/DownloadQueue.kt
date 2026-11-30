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

    fun enqueue(job: DownloadJob) = synchronized(LOCK) {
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
    fun head(): DownloadJob? = synchronized(LOCK) { peekAll().firstOrNull() }

    /** Removes [job] (the head [head] returned) after it has run. */
    fun finished(job: DownloadJob) = synchronized(LOCK) {
        val all = peekAll().toMutableList()
        val i = all.indexOf(job)
        if (i >= 0) { all.removeAt(i); write(all) }
    }

    fun peekAll(): List<DownloadJob> = synchronized(LOCK) {
        val raw = prefs.getString(KEY_JOBS, null) ?: return emptyList()
        runCatching { json.decodeFromString<List<DownloadJob>>(raw) }.getOrDefault(emptyList())
    }

    fun clear() = synchronized(LOCK) { prefs.remove(KEY_JOBS) }

    fun isEmpty(): Boolean = peekAll().isEmpty()

    private fun write(jobs: List<DownloadJob>) {
        prefs.putString(KEY_JOBS, json.encodeToString(jobs))
    }

    private companion object {
        /**
         * One lock for every instance: callers construct their own
         * DownloadQueue (the Android enqueue path and the service each do), and
         * a per-instance lock let an enqueue and a finished() interleave their
         * read-modify-write and drop a job.
         */
        val LOCK = Any()
        const val PREFS_NAME = "renzo_offline"
        /**
         * A new key, not the old `download_jobs`. The payload shape changed and
         * anything still queued from the standalone client carries a token that
         * has long since expired — dropping it is correct, not lossy.
         */
        const val KEY_JOBS = "hub_download_jobs"
    }
}
