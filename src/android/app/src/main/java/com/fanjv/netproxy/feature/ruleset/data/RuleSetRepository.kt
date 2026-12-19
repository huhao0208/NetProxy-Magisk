package com.fanjv.netproxy.feature.ruleset.data

import com.fanjv.netproxy.core.api.ModuleApiClient
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 模块 HTTP API 返回的远程规则集状态。 */
@Serializable
internal data class RuleSet(
    val name: String,
    val type: String = "",
    @SerialName("vehicle_type") val vehicleType: String = "",
    val behavior: String = "",
    @SerialName("rule_count") val ruleCount: Int = 0,
    @SerialName("updated_at") val updatedAt: String = "",
)

/** 远程规则集查询与手动更新入口，仅通过模块 HTTPS API 通信。 */
internal class RuleSetRepository(private val client: ModuleApiClient) {
    suspend fun list(): List<RuleSet> = client.read("/rule-sets")

    suspend fun update(name: String) {
        client.post(
            "/rule-sets/update",
            buildJsonObject { put("name", name) },
        )
    }

    suspend fun updateAll() {
        client.post("/rule-sets/update-all")
    }
}
