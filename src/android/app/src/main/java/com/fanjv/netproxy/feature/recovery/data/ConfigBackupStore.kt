package com.fanjv.netproxy.feature.recovery.data

import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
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
 * 按目标分区保存最近若干份配置快照；仅在本地保存，不包含凭据之外的额外业务数据。
 */
internal class ConfigBackupStore(
    private val prefs: SharedPreferences,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    fun record(target: String, content: String) {
        if (target.isBlank() || content.isBlank()) return
        val sizeBytes = content.toByteArray(Charsets.UTF_8).size
        if (sizeBytes > MAX_ENTRY_BYTES) return
        synchronized(lock) {
            val current = readMeta()
            val latestSameTarget = current.firstOrNull { it.target == target }
            if (latestSameTarget != null && loadContent(latestSameTarget.id) == content) return

            val savedAt = now()
            val entry = ConfigBackupMeta(
                id = UUID.randomUUID().toString(),
                target = target,
                savedAt = savedAt,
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
            val keptIds = kept.mapTo(mutableSetOf()) { it.id }
            val removed = current.mapNotNull { item -> item.id.takeUnless { it in keptIds } }
            val editor = prefs.edit()
                .putString(KEY_META, json.encodeToString(kept))
                .putString(contentKey(entry.id), content)
            removed.forEach { editor.remove(contentKey(it)) }
            editor.apply()
        }
    }

    fun list(): List<ConfigBackupMeta> = synchronized(lock) {
        readMeta().filter { prefs.contains(contentKey(it.id)) }
    }

    fun load(id: String): ConfigBackup? = synchronized(lock) {
        val meta = readMeta().firstOrNull { it.id == id } ?: return@synchronized null
        val content = loadContent(id) ?: return@synchronized null
        ConfigBackup(meta, content)
    }

    private fun readMeta(): List<ConfigBackupMeta> =
        prefs.getString(KEY_META, null)?.let { raw ->
            runCatching { json.decodeFromString<List<ConfigBackupMeta>>(raw) }
                .getOrDefault(emptyList())
        } ?: emptyList()

    private fun loadContent(id: String): String? = prefs.getString(contentKey(id), null)

    private fun contentKey(id: String) = "$CONTENT_PREFIX$id"

    private companion object {
        const val KEY_META = "meta"
        const val CONTENT_PREFIX = "content_"
        const val MAX_PER_TARGET = 6
        const val MAX_ENTRIES = 24
        const val MAX_ENTRY_BYTES = 1024 * 1024
        const val MAX_TOTAL_BYTES = 4 * 1024 * 1024
    }
}
