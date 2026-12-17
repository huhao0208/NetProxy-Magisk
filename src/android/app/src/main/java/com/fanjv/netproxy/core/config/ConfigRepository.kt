package com.fanjv.netproxy.core.config

import com.fanjv.netproxy.core.api.ModuleApiClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 模块与 sing-box 配置的事务读取、校验和写入入口。 */
internal class ConfigRepository(
    private val client: ModuleApiClient,
    private val awaitPendingWrites: suspend (String) -> Unit = {},
    private val backup: ((String, String) -> Unit)? = null,
) {
    suspend fun listDocuments(): List<ManagedConfigDocument> =
        client.read("/configs")

    suspend fun read(target: String): String =
        readSnapshot(target).content

    suspend fun readSnapshot(target: String): ConfigSnapshot {
        awaitPendingWrites(target)
        return client.read("/config", mapOf("target" to target))
    }

    suspend fun apply(
        target: String,
        content: String,
        revision: String,
        rememberPrevious: Boolean = true,
    ): String {
        val previous = if (rememberPrevious && backup != null) {
            try {
                client.read<ConfigSnapshot>("/config", mapOf("target" to target)).content
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        } else null
        val appliedRevision = client.put(
            "/config",
            buildJsonObject { put("content", content); put("revision", revision) },
            mapOf("target" to target),
        ).data.jsonObject["revision"]?.jsonPrimitive?.content
            ?: error("模块没有返回配置版本")
        val recordBackup = backup
        if (rememberPrevious && previous != null && recordBackup != null) {
            withContext(Dispatchers.IO) { recordBackup(target, previous) }
        }
        return appliedRevision
    }

    /** 恢复历史内容时不把当前内容再写回备份列表，避免失败配置挤掉已有备份。 */
    suspend fun restore(target: String, content: String, revision: String): String =
        apply(target, content, revision, rememberPrevious = false)

    suspend fun check() {
        client.post("/service/check")
    }

    suspend fun validate(target: String, content: String, revision: String) {
        client.post("/config/validate", buildJsonObject { put("content", content); put("revision", revision) },
            mutation = false, query = mapOf("target" to target))
    }

    suspend fun ebpfStatus(mode: String = "configured"): String =
        client.post("/diagnostics/ebpf", buildJsonObject { put("mode", mode) }).data.jsonObject["content"]
            ?.jsonPrimitive?.content
            ?: error("模块没有返回 eBPF 诊断结果")

    suspend fun savedWifiNetworks(): List<String> =
        client.json.decodeFromJsonElement(client.get("/network/wifi-list").data.jsonObject.getValue("ssids"))
}
