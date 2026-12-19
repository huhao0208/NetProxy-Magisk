package com.fanjv.netproxy.feature.ruleset.data

import com.fanjv.netproxy.core.api.ApiTestRequest
import com.fanjv.netproxy.core.api.ModuleApiClient
import com.fanjv.netproxy.core.api.ModuleHttpResponse
import com.fanjv.netproxy.core.api.TestApiTransport
import com.fanjv.netproxy.core.api.apiSuccess
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleSetRepositoryTest {
    @Test
    fun readsStatusAndSendsEncodedSingleUpdateByName() = runBlocking {
        val requests = mutableListOf<ApiTestRequest>()
        val client = ModuleApiClient(TestApiTransport { request ->
            requests += request
            when {
                request.method == "GET" && request.path == "/rule-sets" -> apiSuccess(
                    """[{"name":"geosite/category-ai-!cn","type":"Rule","vehicle_type":"REMOTE","behavior":"BINARY","rule_count":241,"updated_at":"2026-12-17T10:38:00+08:00"}]"""
                )

                request.method == "POST" && request.path == "/rule-sets/update" ->
                    apiSuccess("""{"name":"geosite/category-ai-!cn"}""")

                request.method == "POST" && request.path == "/rule-sets/update-all" ->
                    apiSuccess("""{"updated":[],"failed":[]}""")

                else -> error("Unexpected request ${request.method} ${request.path}")
            }
        })
        val repository = RuleSetRepository(client)

        val items = repository.list()
        assertEquals(1, items.size)
        assertEquals("geosite/category-ai-!cn", items.single().name)
        assertEquals("REMOTE", items.single().vehicleType)
        assertEquals(241, items.single().ruleCount)
        assertEquals("2026-12-17T10:38:00+08:00", items.single().updatedAt)

        repository.update("geosite/category-ai-!cn")
        repository.updateAll()

        assertEquals(3, requests.size)
        assertTrue(requests.all { it.query.isEmpty() && it.mutation || it.method == "GET" })
        assertEquals("geosite/category-ai-!cn", requests[1].text("name"))
        assertEquals("/rule-sets/update", requests[1].path)
        assertEquals("/rule-sets/update-all", requests[2].path)
        assertTrue(requests[2].mutation)
    }
}
