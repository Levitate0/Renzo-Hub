package top.levitatemedia.renzo.hub.core.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.levitatemedia.renzo.hub.core.HubTarget
import java.io.OutputStream

/** Review finding 16: one account must not see or delete another's downloads. */
class OfflineOwnerTest {
    private class MemFiles : HubOfflineFiles {
        var m = DownloadManifest()
        val deleted = mutableListOf<String>()
        override fun readFile(relPath: String): ByteArray? = null
        override fun exists(relPath: String) = false
        override fun sizeOf(relPath: String) = 0L
        override fun writeFile(relPath: String, bytes: ByteArray) {}
        override fun openOutput(relPath: String, append: Boolean): OutputStream? = null
        override fun deletePath(relPath: String) { deleted += relPath }
        override fun folderLabel(): String? = null
        override fun usableSpaceBytes() = 0L
        override fun kvGet(key: String): String? = null
        override fun kvSet(key: String, value: String) {}
        override fun getManifest() = m
        override fun setManifest(m: DownloadManifest) { this.m = m }
        override fun updateManifest(block: (DownloadManifest) -> DownloadManifest) { m = block(m) }
    }

    private fun item(key: String, owners: Set<String>) = OfflineItem(
        HubTarget.Shiori, "s1", key, 1.0, "t",
        listOf(OfflineAsset(AssetRole.PAGE, 0, "p/$key")), 1, 0, owners = owners,
    )

    private fun files() = MemFiles().apply {
        m = DownloadManifest(
            parents = mapOf(DownloadManifest.parentKey(HubTarget.Shiori, "s1") to OfflineParent(HubTarget.Shiori, "s1", "S")),
            items = listOf(item("a", setOf("alice")), item("b", setOf("bob")), item("both", setOf("alice", "bob")), item("old", emptySet()))
                .associateBy { DownloadManifest.itemKey(HubTarget.Shiori, it.itemKey) },
        )
    }

    @Test fun eachAccountSeesOnlyItsOwnPlusUnowned() {
        val f = files()
        var me: String? = "alice"
        val lib = OfflineLibrary(f, HubTarget.Shiori) { me }
        assertEquals(listOf("a", "both", "old"), lib.listItems().map { it.itemKey }.sorted())
        assertNull(lib.item("b"))
        me = null
        assertEquals(listOf("old"), lib.listItems().map { it.itemKey })
    }

    @Test fun deletingASharedItemKeepsTheFilesForTheOtherAccount() {
        val f = files()
        val alice = OfflineLibrary(f, HubTarget.Shiori) { "alice" }
        alice.deleteItem("both")
        assertTrue(f.deleted.isEmpty())
        assertEquals(setOf("bob"), f.m.items[DownloadManifest.itemKey(HubTarget.Shiori, "both")]!!.owners)
        alice.deleteItem("b") // not hers: untouched
        assertTrue(f.deleted.isEmpty())
        alice.deleteItem("a")
        assertEquals(listOf("p/a"), f.deleted)
    }
}
