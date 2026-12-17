package com.fanjv.netproxy.feature.recovery.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ConfigBackupStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun recordDeduplicatesLatestContentAndLoadsBack() {
        var tick = 1000L
        val dir = tempFolder.newFolder("backups")
        val store = ConfigBackupStore(dir, now = { tick++ })

        store.record("singbox/config", """{"v":1}""")
        store.record("singbox/config", """{"v":1}""")
        store.record("singbox/config", """{"v":2}""")

        val list = store.list()
        assertEquals(2, list.size)
        assertEquals("""{"v":2}""", store.load(list[0].id)?.content)
        assertEquals("""{"v":1}""", store.load(list[1].id)?.content)

        // 重新构造实例验证索引和内容已落盘。
        val reloaded = ConfigBackupStore(dir)
        assertEquals(2, reloaded.list().size)
        assertNotNull(reloaded.load(list[0].id))
    }

    @Test
    fun enforcesPerTargetLimitAndCleansEvictedOrphanFiles() {
        var tick = 1000L
        val dir = tempFolder.newFolder("limit")
        val orphan = File(dir, "backup_orphan.json").apply { writeText("stale") }
        val store = ConfigBackupStore(dir, now = { tick++ })

        repeat(8) { index ->
            store.record("singbox/config", """{"v":$index}""")
        }

        val list = store.list()
        assertEquals(6, list.size)
        assertEquals("""{"v":7}""", store.load(list.first().id)?.content)
        assertEquals("""{"v":2}""", store.load(list.last().id)?.content)
        assertTrue(!orphan.exists())
        // 目录中只应保留 index.json 和 6 份活跃快照文件。
        val files = dir.listFiles().orEmpty().map { it.name }.sorted()
        assertEquals(7, files.size)
    }

    @Test
    fun rejectsUnsafeIdsAndOversizedEntries() {
        val dir = tempFolder.newFolder("safety")
        val store = ConfigBackupStore(dir)

        store.record("singbox/config", "x".repeat(1024 * 1024 + 1))
        assertTrue(store.list().isEmpty())
        assertNull(store.load("../index"))
    }
}
