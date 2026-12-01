package top.levitatemedia.renzo.hub.core.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.levitatemedia.renzo.hub.core.HubTarget

/** Review finding 15: an interrupted batch must still be queued afterwards. */
class DownloadQueueTest {
    private fun job(id: String) = DownloadJob(HubTarget.Shiori, "http://x", id, id, items = emptyList())

    @Test fun aJobStaysQueuedUntilItHasRun() {
        DownloadQueue().clear()
        DownloadQueue().enqueue(job("a"))
        DownloadQueue().enqueue(job("b"))
        val q = DownloadQueue()
        assertEquals("a", q.head()?.parentId)
        // The process dies here, before finished(): a new start sees the same head.
        assertEquals("a", DownloadQueue().head()?.parentId)
        q.finished(job("a"))
        assertEquals(listOf("b"), DownloadQueue().peekAll().map { it.parentId })
        q.finished(job("b"))
        assertTrue(DownloadQueue().isEmpty())
    }
}
