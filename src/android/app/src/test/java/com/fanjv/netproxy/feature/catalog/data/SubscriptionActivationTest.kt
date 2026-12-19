package com.fanjv.netproxy.feature.catalog.data

import com.fanjv.netproxy.core.api.ApiTestRequest
import com.fanjv.netproxy.core.api.ModuleApiClient
import com.fanjv.netproxy.core.api.ModuleEvent
import com.fanjv.netproxy.core.api.ModuleHttpResponse
import com.fanjv.netproxy.core.api.TestApiTransport
import com.fanjv.netproxy.core.api.apiSuccess
import com.fanjv.netproxy.core.config.ConfigRepository
import com.fanjv.netproxy.core.config.parsePolicySection
import com.fanjv.netproxy.feature.catalog.presentation.subscriptions.SubscriptionsViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionActivationTest {
    private val defaultOutbounds = """
        {"outbounds":[
          {"type":"selector","tag":"Proxy","outbounds":["Auto","block"],"use_all_providers":true,"default":"Auto"},
          {"type":"urltest","tag":"Auto","outbounds":["block"],"use_all_providers":true,"interval":"30m"},
          {"type":"selector","tag":"Custom","use_all_providers":true}
        ]}
    """.trimIndent()

    @Test fun selectionOnlyUsesManagedGroupsAndKeepsOtherOutbounds() {
        val outbounds = parsePolicySection(defaultOutbounds, "outbounds")
        assertEquals(SubscriptionSelection.Mode.All, subscriptionSelection(outbounds).mode)

        val switched = applySubscriptionSelection(outbounds, "B")
        val selection = subscriptionSelection(switched)
        assertEquals(SubscriptionSelection.Mode.Provider, selection.mode)
        assertEquals("B", selection.provider)
        assertTrue(selection.isActive("B"))
        assertFalse(selection.isActive("A"))
        assertEquals(outbounds.last(), switched.last())
        assertFalse("use_all_providers" in switched[0])
        assertEquals("B", ((switched[0]["providers"] as JsonArray).single() as JsonPrimitive).content)
        assertEquals(outbounds[0]["outbounds"], switched[0]["outbounds"])
        assertEquals(outbounds[1]["interval"], switched[1]["interval"])
    }

    @Test fun allSelectionRemovesManagedProviderFilter() {
        val switched = applySubscriptionSelection(parsePolicySection(defaultOutbounds, "outbounds"), "B")
        val restored = applySubscriptionSelection(switched, null)
        assertEquals(SubscriptionSelection.Mode.All, subscriptionSelection(restored).mode)
        assertTrue("providers" !in restored[0])
        assertTrue("providers" !in restored[1])
        assertEquals(restored.last(), switched.last())
    }

    @Test fun mixedManagedGroupsAreReportedAsCustom() {
        val outbounds = parsePolicySection(
            """
            {"outbounds":[
              {"type":"selector","tag":"Proxy","providers":["A"]},
              {"type":"urltest","tag":"Auto","providers":["B"]}
            ]}
            """.trimIndent(),
            "outbounds",
        )
        assertEquals(SubscriptionSelection.Mode.Custom, subscriptionSelection(outbounds).mode)
    }

    @Test fun blankProviderReferenceIsNotTreatedAsASelection() {
        val outbounds = parsePolicySection(
            """
            {"outbounds":[
              {"type":"selector","tag":"Proxy","providers":[""]},
              {"type":"urltest","tag":"Auto","providers":[""]}
            ]}
            """.trimIndent(),
            "outbounds",
        )
        assertEquals(SubscriptionSelection.Mode.Custom, subscriptionSelection(outbounds).mode)
    }

    @Test fun missingManagedGroupsDisablesSwitching() {
        val outbounds = parsePolicySection(
            """{"outbounds":[{"type":"selector","tag":"Custom","use_all_providers":true}]}""",
            "outbounds",
        )
        assertFalse(subscriptionSelection(outbounds).switchable)
    }

    @Test fun activationWritesRevisionCheckedOutboundsAndUpdatesViewModel() = runBlocking {
        var content = defaultOutbounds
        var writes = 0
        val transport = TestApiTransport { request ->
            when {
                request.path == "/subscriptions" -> apiSuccess(
                    """
                    [
                      {"id":"a","name":"A","type":"subscription","node_count":2,"runtime_tag":"A"},
                      {"id":"b","name":"B","type":"subscription","node_count":3,"runtime_tag":"B"}
                    ]
                    """.trimIndent()
                )
                request.path == "/config" && request.method == "GET" -> apiSuccess(
                    buildJsonObject {
                        put("content", content)
                        put("revision", "r1")
                    }.toString()
                )
                request.path == "/config" && request.method == "PUT" -> {
                    request.assertConfig("PUT", "singbox/outbounds", "r1")
                    writes++
                    content = request.text("content")
                    apiSuccess("""{"revision":"r2"}""")
                }
                else -> error("Unexpected request ${request.method} ${request.path}")
            }
        }
        val client = ModuleApiClient(transport)
        val repository = SubscriptionRepository(client, ConfigRepository(client))
        val vm = SubscriptionsViewModel(repository, this)
        vm.refresh()
        val loaded = withTimeout(5_000) {
            vm.state.first { it.groups.size == 2 && it.selection.mode == SubscriptionSelection.Mode.All }
        }
        vm.activateAll()
        assertEquals("", vm.state.value.operation)
        assertEquals(0, writes)

        vm.activate(loaded.groups.first { it.id == "b" })
        val updated = withTimeout(5_000) {
            vm.state.first {
                it.selection.mode == SubscriptionSelection.Mode.Provider && it.operation.isEmpty()
            }
        }
        assertEquals("B", updated.selection.provider)
        assertEquals(1, writes)
        vm.activate(updated.groups.first { it.id == "b" })
        assertEquals("", vm.state.value.operation)
        assertEquals(1, writes)
        val groups = parsePolicySection(content, "outbounds")
        assertEquals(SubscriptionSelection.Mode.Provider, subscriptionSelection(groups).mode)
        assertEquals(groups.last(), parsePolicySection(defaultOutbounds, "outbounds").last())
    }

    @Test fun sseGroupsEventStillLoadsSelectionWhenInitialRefreshIsCanceled() = runBlocking {
        val holdList = CompletableDeferred<Unit>()
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val groupsJson = """[{"id":"a","name":"A","type":"subscription","node_count":2,"runtime_tag":"A"}]"""
        val transport = object : TestApiTransport() {
            override suspend fun respond(request: ApiTestRequest): ModuleHttpResponse = when {
                request.path == "/subscriptions" -> {
                    holdList.await()
                    apiSuccess(groupsJson)
                }
                request.path == "/config" && request.method == "GET" -> apiSuccess(
                    buildJsonObject {
                        put("content", defaultOutbounds)
                        put("revision", "r1")
                    }.toString()
                )
                else -> error("Unexpected request ${request.method} ${request.path}")
            }

            override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
                consume(ModuleEvent("subscriptions", apiSuccess(groupsJson).content))
                awaitCancellation()
            }
        }
        try {
            val client = ModuleApiClient(transport, scope)
            val repository = SubscriptionRepository(client, ConfigRepository(client))
            val vm = SubscriptionsViewModel(repository, scope)
            vm.setVisible(true)
            val state = withTimeout(5_000) {
                vm.state.first { it.groups.size == 1 && it.selection.mode == SubscriptionSelection.Mode.All }
            }
            assertEquals("a", state.groups.single().id)
            assertTrue(state.selection.switchable)
            vm.setVisible(false)
        } finally {
            holdList.complete(Unit)
            scope.cancel()
        }
    }
}
