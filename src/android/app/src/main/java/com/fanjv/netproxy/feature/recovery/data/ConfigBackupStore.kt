package com.fanjv.netproxy.feature.recovery.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** 配置修改前保存的上一份可用内容。 */
@Serializable
internal data class ConfigBackupMeta(
    val id: String,
    val target: String,
    val savedAt: Long,
    val sizeBytes: Int,
)

internal data class ConfigBackup(
    val meta: ConfigBackupMeta,
    val content: String,
)

/**
 * 按独立文件保存最近若干份配置快照，避免将多兆配置内容长期驻留在 SharedPreferences 内存中。
 * 索引文件仅保存轻量元数据，各份快照按需从磁盘读取。
 */
internal class ConfigBackupStore(
    private val directory: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()
    private val indexFile = File(directory, INDEX_FILENAME)

    fun record(target: String, content: String) {
        if (target.isBlank() || content.isBlank()) return
        val bytes = content.toByteArray(Charsets.UTF_8)
        val sizeBytes = bytes.size
        if (sizeBytes > MAX_ENTRY_BYTES) return
        synchronized(lock) {
            if (!directory.exists() && !directory.mkdirs()) return
            val current = readMeta().filter { contentFile(it.id).isFile }
            val latestSameTarget = current.firstOrNull { it.target == target }
            if (latestSameTarget != null && loadContent(latestSameTarget.id) == content) return

            val entry = ConfigBackupMeta(
                id = UUID.randomUUID().toString(),
                target = target,
                savedAt = now(),
                sizeBytes = sizeBytes,
            )
            val kept = mutableListOf<ConfigBackupMeta>()
            val perTarget = mutableMapOf<String, Int>()
            var totalBytes = 0
            for (candidate in listOf(entry) + current) {
                val count = perTarget[candidate.target] ?: 0
                if (count >= MAX_PER_TARGET) continue
                if (kept.isNotEmpty() && totalBytes + candidate.sizeBytes > MAX_TOTAL_BYTES) continue
                if (kept.size >= MAX_ENTRIES) break
                kept += candidate
                totalBytes += candidate.sizeBytes
                perTarget[candidate.target] = count + 1
            }

            // 先原子写入新快照文件，再更新索引，最后清理被淘汰和孤立文件。
            writeFileAtomically(contentFile(entry.id), bytes)
            writeFileAtomically(indexFile, json.encodeToString(kept).toByteArray(Charsets.UTF_8))

            val keptIds = kept.mapTo(mutableSetOf()) { it.id }
            current.forEach { item ->
                if (item.id !in keptIds) contentFile(item.id).delete()
            }
            cleanupOrphanFiles(keptIds)
        }
    }

    fun list(): List<ConfigBackupMeta> = synchronized(lock) {
        readMeta().filter { contentFile(it.id).isFile }
    }

    fun load(id: String): ConfigBackup? = synchronized(lock) {
        if (!isSafeId(id)) return@synchronized null
        val meta = readMeta().firstOrNull { it.id == id } ?: return@synchronized null
        val content = loadContent(id) ?: return@synchronized null
        ConfigBackup(meta, content)
    }

    private fun readMeta(): List<ConfigBackupMeta> {
        if (!indexFile.isFile) return emptyList()
        return runCatching {
            json.decodeFromString<List<ConfigBackupMeta>>(indexFile.readText(Charsets.UTF_8))
        }.getOrDefault(emptyList())
    }

    private fun loadContent(id: String): String? {
        if (!isSafeId(id)) return null
        val file = contentFile(id)
        if (!file.isFile) return null
        return runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
    }

    private fun contentFile(id: String): File = File(directory, "$CONTENT_PREFIX$id$CONTENT_SUFFIX")

    private fun isSafeId(id: String): Boolean =
        id.isNotEmpty() && id.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == '-' }

    private fun writeFileAtomically(target: File, bytes: ByteArray) {
        val temp = File(directory, "${target.name}.tmp.${UUID.randomUUID()}")
        try {
            temp.writeBytes(bytes)
            if (!temp.renameTo(target)) {
                target.writeBytes(bytes)
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun cleanupOrphanFiles(keptIds: Set<String>) {
        val files = directory.listFiles() ?: return
        val keptNames = keptIds.mapTo(mutableSetOf()) { "$CONTENT_PREFIX$it$CONTENT_SUFFIX" }
        files.forEach { file ->
            val name = file.name
            if (name == INDEX_FILENAME) return@forEach
            if (name !in keptNames) file.delete()
        }
    }

    private companion object {
        const val INDEX_FILENAME = "index.json"
        const val CONTENT_PREFIX = "backup_"
        const val CONTENT_SUFFIX = ".json"
        const val MAX_PER_TARGET = 6
        const val MAX_ENTRIES = 24
        const val MAX_ENTRY_BYTES = 1024 * 1024
        const val MAX_TOTAL_BYTES = 4 * 1024 * 1024
    }
}
