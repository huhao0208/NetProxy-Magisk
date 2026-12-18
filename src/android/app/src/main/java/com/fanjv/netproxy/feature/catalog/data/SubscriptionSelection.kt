package com.fanjv.netproxy.feature.catalog.data

import com.fanjv.netproxy.core.config.policyGroupTypes
import com.fanjv.netproxy.core.config.text
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** 首页与订阅页共用的订阅范围，直接映射到默认 Proxy / Auto 的 Provider 引用。 */
internal data class SubscriptionSelection(
    val mode: Mode = Mode.Unavailable,
    val provider: String = "",
) {
    enum class Mode { All, Provider, Custom, Unavailable }

    val switchable: Boolean get() = mode != Mode.Unavailable

    fun isActive(providerTag: String): Boolean = mode == Mode.Provider && provider == providerTag
}

private val scopedGroupTags = setOf("Proxy", "Auto")

private fun List<JsonObject>.scopeIndices(): List<Int> = mapIndexedNotNull { index, group ->
    if (group.text("tag") in scopedGroupTags && group.text("type") in policyGroupTypes) index else null
}

internal fun subscriptionSelection(outbounds: List<JsonObject>): SubscriptionSelection {
    val indices = outbounds.scopeIndices()
    if (indices.isEmpty()) return SubscriptionSelection()
    var useAllCount = 0
    var hasMixedProviders = false
    val providers = mutableSetOf<String>()
    for (index in indices) {
        val group = outbounds[index]
        if ((group["use_all_providers"] as? JsonPrimitive)?.booleanOrNull == true) {
            useAllCount++
            continue
        }
        val names = (group["providers"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?.filter(String::isNotBlank)
            .orEmpty()
        if (names.size == 1) providers += names.single() else hasMixedProviders = true
    }
    return when {
        useAllCount == indices.size -> SubscriptionSelection(SubscriptionSelection.Mode.All)
        useAllCount > 0 || hasMixedProviders -> SubscriptionSelection(SubscriptionSelection.Mode.Custom)
        providers.size == 1 -> SubscriptionSelection(SubscriptionSelection.Mode.Provider, providers.single())
        else -> SubscriptionSelection(SubscriptionSelection.Mode.Custom)
    }
}

internal fun applySubscriptionSelection(
    outbounds: List<JsonObject>,
    providerTag: String?,
): List<JsonObject> {
    val indices = outbounds.scopeIndices().toSet()
    require(indices.isNotEmpty()) { "没有可切换的 Proxy 或 Auto 策略组" }
    val provider = providerTag?.trim().orEmpty()
    return outbounds.mapIndexed { index, group ->
        if (index !in indices) return@mapIndexed group
        val fields = group.toMutableMap()
        if (provider.isEmpty()) {
            fields["use_all_providers"] = JsonPrimitive(true)
            fields.remove("providers")
        } else {
            fields.remove("use_all_providers")
            fields["providers"] = JsonArray(listOf(JsonPrimitive(provider)))
        }
        JsonObject(fields)
    }
}
