package com.fanjv.netproxy.feature.proxy.data

import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
internal data class PolicySpeeds(
    val coreIdentity: Long = 0,
    // 正数表示下行速率（B/s），-1 表示测速失败。
    val nodes: Map<String, Long> = emptyMap(),
)

internal class PolicySpeedStore(
    private val read: () -> String?,
    private val write: (String) -> Unit,
) {
    constructor(preferences: SharedPreferences) : this(
        { preferences.getString("speed_history", null) },
        { preferences.edit().putString("speed_history", it).apply() },
    )

    fun load(): PolicySpeeds = try {
        read()?.let { Json.decodeFromString<PolicySpeeds>(it) } ?: PolicySpeeds()
    } catch (_: SerializationException) {
        PolicySpeeds()
    }

    fun save(speeds: PolicySpeeds) {
        write(Json.encodeToString(speeds))
    }
}
