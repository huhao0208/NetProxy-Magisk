package com.fanjv.netproxy.feature.proxy

import com.fanjv.netproxy.core.api.ApiTestRequest
import com.fanjv.netproxy.core.api.ModuleApiClient
import com.fanjv.netproxy.core.api.ModuleEvent
import com.fanjv.netproxy.core.api.ModuleHttpResponse
import com.fanjv.netproxy.core.api.TestApiTransport
import com.fanjv.netproxy.core.api.apiSuccess
import com.fanjv.netproxy.core.ui.UiText
import com.fanjv.netproxy.feature.proxy.data.PolicyDelayStore
import com.fanjv.netproxy.feature.proxy.data.PolicyDelays
import com.fanjv.netproxy.feature.proxy.data.PolicyGroup
import com.fanjv.netproxy.feature.proxy.data.PolicyMember
import com.fanjv.netproxy.feature.proxy.data.PolicyRepository
import com.fanjv.netproxy.feature.proxy.data.PolicySnapshot
import com.fanjv.netproxy.feature.proxy.data.PolicySpeedStore
import com.fanjv.netproxy.feature.proxy.data.PolicySpeeds
import com.fanjv.netproxy.feature.proxy.data.withRuntime
import com.fanjv.netproxy.feature.proxy.presentation.ManualPolicyTest
import com.fanjv.netproxy.feature.proxy.presentation.PolicyData
import com.fanjv.netproxy.feature.proxy.presentation.PolicyState
import com.fanjv.netproxy.feature.proxy.presentation.PolicyViewModel
import com.fanjv.netproxy.feature.proxy.presentation.displayMembers
import com.fanjv.netproxy.feature.proxy.presentation.displayName
import com.fanjv.netproxy.feature.proxy.presentation.formatSpeedRate
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyViewModelTest {
    @Test fun feedbackReusesMembersButNewCoreDropsOldSelectionAndLatency() {
        val member = PolicyMember("node", "socks")
        val group = PolicyGroup("Proxy", "selector", false, listOf(member))
        val config = PolicySnapshot(listOf(group), false, 0)
        val running = PolicySnapshot(listOf(group.copy(selectable = true, selected = "node")), true, 1)
        val delays = PolicyDelays(1, mapOf("Proxy" to mapOf("node" to 42)))
        val state = PolicyState(PolicyData(config, running, delays = delays))
        val initial = state.snapshot!!
        assertEquals(42, initial.groups.single().items.single().delay)
        assertEquals("node", initial.groups.single().selected)
        val busy = state.copy(noticeId = 1, operating = true)
        assertTrue(initial === busy.snapshot)
        assertFalse(busy.canSelect(initial.groups.single(), initial.groups.single().items.single()))

        val restarted = running.copy(groups = listOf(group), coreIdentity = 2)
        val updated = busy.copy(data = busy.data.copy(runtime = restarted)).snapshot!!.groups.single()
        assertEquals("", updated.selected)
        assertEquals(0, updated.items.single().delay)
    }

    @Test fun stoppedEventsReusePersistedMembersWithoutAnotherConfigRead() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val events = Channel<ModuleEvent>(Channel.UNLIMITED)
        val requests = CopyOnWriteArrayList<ApiTestRequest>()
        val transport = object : TestApiTransport() {
            override suspend fun respond(request: ApiTestRequest): ModuleHttpResponse {
                requests += request
                return apiSuccess(snapshot(live = false))
            }

            override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
                for (event in events) consume(event)
            }
        }
        val vm = PolicyViewModel(PolicyRepository(ModuleApiClient(transport, scope)), scope)
        try {
            vm.setVisible(true)
            withTimeout(5_000) { vm.state.first { it.stopped && !it.loading } }
            for (revision in listOf("a", "b")) {
                val selected = "Example/$revision"
                val payload = snapshot(live = false, selected = "Example/日本")
                    .replace("Example/日本", selected)
                    .replaceFirst("{", "{\"config_revision\":\"$revision\",")
                events.send(ModuleEvent("groups", apiSuccess(payload).content))
                val state = withTimeout(5_000) { vm.state.first { it.data.runtime?.configRevision == revision } }
                val group = state.snapshot!!.groups.first()
                assertEquals(selected, group.items.last().tag)
                assertEquals(selected, state.selectedMember(group))
            }
            assertEquals(1, requests.count { it.query["source"] == "config" })
            assertEquals(1, requests.count { it.query.isEmpty() })
        } finally {
            scope.cancel()
        }
    }

    @Test fun runtimeChangesOnlyReadConfigurationWhenRevisionChanges() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val updates = Channel<ModuleEvent>(Channel.UNLIMITED)
        val reads = Channel<Unit>(Channel.UNLIMITED)
        val currentConfig = AtomicReference(snapshot(live = false))
        val transport = object : TestApiTransport() {
            override suspend fun respond(request: ApiTestRequest): ModuleHttpResponse {
                if (request.query["source"] != "config") return apiSuccess(snapshot())
                val config = currentConfig.get()
                reads.send(Unit)
                return apiSuccess(config)
            }

            override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
                for (event in updates) consume(event)
            }
        }
        val vm = PolicyViewModel(PolicyRepository(ModuleApiClient(transport, scope)), scope)
        suspend fun publish(revision: String, selected: String) {
            val payload = snapshot(selected = selected).replaceFirst("{", "{\"config_revision\":\"$revision\",")
            updates.send(ModuleEvent("groups", apiSuccess(payload).content))
        }
        try {
            vm.setVisible(true)
            withTimeout(5_000) { reads.receive() }
            publish("config-a", "direct")
            withTimeout(5_000) { reads.receive() }
            publish("config-a", "Example/日本")
            withTimeout(5_000) { vm.state.first { it.snapshot?.groups?.first()?.selected == "Example/日本" } }
            assertTrue(reads.tryReceive().isFailure)

            currentConfig.set(snapshot(live = false, selected = "Example/日本"))
            publish("config-b", "Example/日本")
            withTimeout(5_000) {
                reads.receive()
                val updated = vm.state.first { it.data.configured?.groups?.first()?.configuredDefault == "Example/日本" }
                assertEquals("Example/日本", updated.data.configured?.groups?.first()?.configuredDefault)
            }
        } finally {
            scope.cancel()
        }
    }

    @Test fun mainSessionKeepsSelectionCurrentWithoutProxyScreenCollector() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val updates = Channel<ModuleEvent>(Channel.UNLIMITED)
        val transport = object : TestApiTransport() {
            override suspend fun respond(request: ApiTestRequest) = apiSuccess(snapshot(live = false))

            override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
                for (event in updates) consume(event)
            }
        }
        val vm = PolicyViewModel(PolicyRepository(ModuleApiClient(transport, scope)), scope)
        fun PolicyState.selected() = snapshot?.groups?.first()?.selected.orEmpty()
        try {
            vm.setVisible(true)
            updates.send(groupsEvent())
            withTimeout(5_000) { vm.state.first { it.selected() == "direct" } }

            // With no screen collecting, the main session must still accept a core update.
            updates.send(ModuleEvent("groups", apiSuccess(snapshot(selected = "Example/日本")).content))
            withTimeout(5_000) { vm.state.first { it.selected() == "Example/日本" } }
            assertEquals("Example/日本", vm.state.first().selected())

            updates.send(ModuleEvent("groups", apiSuccess(snapshot(live = false)).content))
            val stopped = withTimeout(5_000) { vm.state.first { it.data.runtimeConfirmed && it.data.runtime?.live == false } }
            assertEquals("", stopped.selected())
            assertEquals(2, stopped.snapshot?.groups?.size)
        } finally {
            scope.cancel()
        }
    }

    @Test fun resumeConfirmsSelectionWithoutEventsAndKeepsCardsUntilReadback() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val reads = Channel<CompletableDeferred<ModuleHttpResponse>>(Channel.UNLIMITED)
        val calls = CopyOnWriteArrayList<ApiTestRequest>()
        val transport = object : TestApiTransport() {
            override suspend fun respond(request: ApiTestRequest): ModuleHttpResponse {
                calls += request
                if (request.query["source"] == "config") return apiSuccess(snapshot(live = false))
                val result = CompletableDeferred<ModuleHttpResponse>()
                reads.send(result)
                return result.await()
            }

            override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) = awaitCancellation()
        }
        val vm = PolicyViewModel(PolicyRepository(ModuleApiClient(transport, scope)), scope)
        fun PolicyState.selected() = snapshot?.groups?.first()?.selected.orEmpty()
        try {
            vm.setVisible(true)
            withTimeout(5_000) { reads.receive() }.complete(apiSuccess(snapshot()))
            withTimeout(5_000) { vm.state.first { it.live && it.selected() == "direct" } }
            vm.setVisible(false)
            vm.setVisible(true)
            val resume = withTimeout(5_000) { reads.receive() }
            assertEquals("direct", vm.state.value.selected())
            assertFalse(vm.state.value.live)
            vm.select("Work / 组", "Example/日本")
            assertTrue(calls.none { it.mutation })
            resume.complete(apiSuccess(snapshot(selected = "Example/日本")))
            withTimeout(5_000) { vm.state.first { it.live && it.selected() == "Example/日本" } }

            vm.refresh(showProgress = true)
            withTimeout(5_000) { reads.receive() }.complete(apiSuccess(snapshot(live = false)))
            val stopped = withTimeout(5_000) { vm.state.first { it.data.runtimeConfirmed && it.data.runtime?.live == false } }
            assertEquals("", stopped.selected())
            assertFalse(stopped.live)
        } finally {
            scope.cancel()
        }
    }

    @Test fun manualResultMustBeFreshAndBelongToARequestedMember() {
        val previous = PolicyMember("fixture", "socks", delay = 80, delayTime = 200)
        val test = ManualPolicyTest(1234, 200, mapOf(previous.tag to previous))
        assertFalse(test.hasResult(previous))
        assertFalse(test.hasResult(previous.copy(delayTime = 199, delay = 81)))
        assertTrue(test.hasResult(previous.copy(delayTime = 0, delay = 0)))
        assertFalse(test.hasResult(previous.copy(delayTime = 201, delay = 0)))
        assertFalse(test.hasResult(previous.copy(delayTime = 201, tag = "other")))
        assertTrue(test.hasResult(previous.copy(delayTime = 201)))
        assertTrue(test.hasResult(previous.copy(delay = 81)))
    }

    @Test fun pendingStateStopsPerMemberAfterFreshResult() {
        val old = PolicyMember("a", "vless", delay = 80, delayTime = 200)
        val pending = PolicyMember("b", "vless")
        val test = ManualPolicyTest(1, 200, mapOf(old.tag to old, pending.tag to pending))
        val state = PolicyState(manualTests = mapOf("Proxy" to test))
        assertTrue(state.isTesting("Proxy"))
        assertTrue(state.isPending("Proxy", old))
        assertTrue(state.isPending("Proxy", pending))
        assertFalse(state.isPending("Proxy", old.copy(delay = 90, delayTime = 201)))
        assertFalse(state.isPending("Other", old))
        assertFalse(state.copy(manualTests = mapOf("Proxy" to test.copy(finished = true))).isPending("Proxy", old))
        assertFalse(state.copy(manualTests = mapOf("Proxy" to test.copy(timedOut = true))).isPending("Proxy", old))
    }

    @Test fun manualTestStaysRunningAfterAcceptedAndKeepsPreviousDelay() = runBlocking {
        val timestamp = Instant.now().epochSecond
        var live = snapshot(delay = 0, delayTime = 0)
        val stored = """{"coreIdentity":1234,"groups":{"Auto":{"Example/日本":88}}}"""
        val events = Channel<ModuleEvent>(Channel.UNLIMITED)
        val requested = CompletableDeferred<Unit>()
        val acknowledge = CompletableDeferred<Unit>()
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val transport = object : TestApiTransport() {
            override suspend fun respond(request: ApiTestRequest): ModuleHttpResponse = when {
                request.path == "/policy-groups/delay" -> {
                    requested.complete(Unit)
                    acknowledge.await()
                    apiSuccess("{}", "policy.delay_requested")
                }
                request.query["source"] == "config" -> apiSuccess(snapshot(live = false))
                else -> apiSuccess(live)
            }

            override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
                for (event in events) consume(event)
            }
        }
        val vm = PolicyViewModel(
            PolicyRepository(ModuleApiClient(transport, scope)),
            scope,
            PolicyDelayStore({ stored }, {}),
            manualTestTimeoutMillis = 5_000,
        )
        fun PolicyState.autoDelay() = snapshot!!.groups.last().items.single().delay
        try {
            vm.setVisible(true)
            withTimeout(5_000) { vm.state.first { it.live } }
            assertEquals(88, vm.state.value.autoDelay())

            vm.delay("Auto")
            withTimeout(5_000) { requested.await() }
            assertTrue(vm.state.value.isTesting("Auto"))
            assertEquals(88, vm.state.value.autoDelay())
            acknowledge.complete(Unit)
            withTimeout(5_000) { vm.state.first { !it.operating } }
            assertTrue(vm.state.value.isTesting("Auto"))
            assertEquals(88, vm.state.value.autoDelay())

            live = snapshot(delay = 33, delayTime = timestamp + 5)
            events.send(ModuleEvent("groups", apiSuccess(live).content))
            val updated = withTimeout(5_000) {
                vm.state.first { !it.isTesting("Auto") && it.autoDelay() == 33 }
            }
            assertEquals(0, updated.snapshot!!.groups.first().items.last().delay)
        } finally {
            acknowledge.complete(Unit)
            scope.cancel()
        }
    }

    @Test fun manualTestTimeoutStopsIndicatorAndStillAcceptsLateResults() = runBlocking {
        val timestamp = Instant.now().epochSecond
        var live = snapshot(delay = 0, delayTime = 0)
        val stored = """{"coreIdentity":1234,"groups":{"Auto":{"Example/日本":88}}}"""
        val events = Channel<ModuleEvent>(Channel.UNLIMITED)
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val transport = object : TestApiTransport() {
            override suspend fun respond(request: ApiTestRequest): ModuleHttpResponse = when {
                request.path == "/policy-groups/delay" -> apiSuccess("{}", "policy.delay_requested")
                request.query["source"] == "config" -> apiSuccess(snapshot(live = false))
                else -> apiSuccess(live)
            }

            override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
                for (event in events) consume(event)
            }
        }
        val vm = PolicyViewModel(
            PolicyRepository(ModuleApiClient(transport, scope)),
            scope,
            PolicyDelayStore({ stored }, {}),
            manualTestTimeoutMillis = 80,
        )
        fun PolicyState.autoDelay() = snapshot!!.groups.last().items.single().delay
        try {
            vm.setVisible(true)
            withTimeout(5_000) { vm.state.first { it.live } }
            vm.delay("Auto")
            withTimeout(5_000) { vm.state.first { !it.operating && it.isTesting("Auto") } }
            val timedOut = withTimeout(5_000) {
                vm.state.first { it.noticeId > 0 && it.noticeIsError && !it.isTesting("Auto") }
            }
            assertEquals(88, timedOut.autoDelay())

            live = snapshot(delay = 44, delayTime = timestamp + 5)
            events.send(ModuleEvent("groups", apiSuccess(live).content))
            val late = withTimeout(5_000) {
                vm.state.first { it.autoDelay() == 44 && it.manualTests.isEmpty() }
            }
            assertFalse(late.isTesting("Auto"))
        } finally {
            scope.cancel()
        }
    }

    @Test fun failedResultClearsPreviousDelayAndEndsManualTest() = runBlocking {
        val timestamp = Instant.now().epochSecond
        var live = snapshot(delay = 80, delayTime = timestamp - 5)
        val stored = """{"coreIdentity":1234,"groups":{"Auto":{"Example/日本":80}}}"""
        val events = Channel<ModuleEvent>(Channel.UNLIMITED)
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val transport = object : TestApiTransport() {
            override suspend fun respond(request: ApiTestRequest): ModuleHttpResponse = when {
                request.path == "/policy-groups/delay" -> apiSuccess("{}", "policy.delay_requested")
                request.query["source"] == "config" -> apiSuccess(snapshot(live = false))
                else -> apiSuccess(live)
            }

            override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
                for (event in events) consume(event)
            }
        }
        val vm = PolicyViewModel(
            PolicyRepository(ModuleApiClient(transport, scope)),
            scope,
            PolicyDelayStore({ stored }, {}),
            manualTestTimeoutMillis = 5_000,
        )
        try {
            vm.setVisible(true)
            withTimeout(5_000) { vm.state.first { it.live } }
            vm.delay("Auto")
            withTimeout(5_000) { vm.state.first { !it.operating && it.isTesting("Auto") } }
            live = snapshot(delay = 0, delayTime = 0)
            events.send(ModuleEvent("groups", apiSuccess(live).content))
            val failed = withTimeout(5_000) {
                vm.state.first { !it.isTesting("Auto") && it.snapshot!!.groups.last().items.single().delay == 0 }
            }
            assertTrue(failed.manualTests.isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test fun nodeDelayOnlyMarksRequestedMemberAndUpdatesItsDelay() = runBlocking {
        val timestamp = Instant.now().epochSecond
        var live = snapshot(delay = 0, delayTime = 0, directDelay = 50)
        val events = Channel<ModuleEvent>(Channel.UNLIMITED)
        val calls = CopyOnWriteArrayList<ApiTestRequest>()
        val requested = CompletableDeferred<Unit>()
        val acknowledge = CompletableDeferred<Unit>()
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val transport = object : TestApiTransport() {
            override suspend fun respond(request: ApiTestRequest): ModuleHttpResponse = when {
                request.path == "/policy-groups/delay" -> {
                    calls += request
                    requested.complete(Unit)
                    acknowledge.await()
                    apiSuccess("{}", "policy.delay_requested")
                }
                request.query["source"] == "config" -> apiSuccess(snapshot(live = false))
                else -> apiSuccess(live)
            }

            override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
                for (event in events) consume(event)
            }
        }
        val vm = PolicyViewModel(PolicyRepository(ModuleApiClient(transport, scope)), scope)
        fun PolicyState.workItems() = snapshot!!.groups.first().items
        try {
            vm.setVisible(true)
            withTimeout(5_000) { vm.state.first { it.live } }
            vm.delayNode("Work / 组", "missing")
            withTimeout(5_000) {
                vm.delayNode("Work / 组", "Example/日本")
                requested.await()
            }
            val request = calls.single()
            assertEquals("1234", request.text("core_started_at_millis"))
            assertEquals("Work / 组", request.text("group_tag"))
            assertEquals("Example/日本", request.text("member_tag"))
            val pending = vm.state.value
            assertEquals(listOf("direct", "Example/日本"), pending.workItems().map { it.tag })
            assertTrue(pending.isPending("Work / 组", pending.workItems()[1]))
            assertFalse(pending.isPending("Work / 组", pending.workItems()[0]))
            assertFalse(pending.isTesting("Work / 组"))
            assertTrue(pending.hasActiveManualTest)
            acknowledge.complete(Unit)
            withTimeout(5_000) { vm.state.first { !it.operating } }
            assertTrue(vm.state.value.isPending("Work / 组", vm.state.value.workItems()[1]))

            live = snapshot(delay = 33, delayTime = timestamp + 5, directDelay = 50)
            events.send(ModuleEvent("groups", apiSuccess(live).content))
            val updated = withTimeout(5_000) {
                vm.state.first { it.workItems()[1].delay == 33 && it.manualTests.isEmpty() }
            }
            assertEquals(0, updated.workItems()[0].delay)
            assertFalse(updated.hasActiveManualTest)
        } finally {
            acknowledge.complete(Unit)
            scope.cancel()
        }
    }

    @Test fun unchangedFailedMembersFinishIndicatorWithoutTimeoutNotice() = runBlocking {
        val timestamp = Instant.now().epochSecond
        var live = snapshot(delay = 0, delayTime = 0)
        val events = Channel<ModuleEvent>(Channel.UNLIMITED)
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val transport = object : TestApiTransport() {
            override suspend fun respond(request: ApiTestRequest): ModuleHttpResponse = when {
                request.path == "/policy-groups/delay" -> apiSuccess("{}", "policy.delay_requested")
                request.query["source"] == "config" -> apiSuccess(snapshot(live = false))
                else -> apiSuccess(live)
            }

            override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
                for (event in events) consume(event)
            }
        }
        val vm = PolicyViewModel(
            PolicyRepository(ModuleApiClient(transport, scope)),
            scope,
            manualTestTimeoutMillis = 5_000,
        )
        fun PolicyState.workDelays() = snapshot!!.groups.first().items.map { it.delay }
        try {
            vm.setVisible(true)
            withTimeout(5_000) { vm.state.first { it.live } }
            vm.delay("Work / 组")
            withTimeout(5_000) { vm.state.first { !it.operating && it.isTesting("Work / 组") } }

            live = snapshot(directDelay = 20, delay = 0, delayTime = timestamp + 5)
            events.send(ModuleEvent("groups", apiSuccess(live).content))
            val settled = withTimeout(5_000) {
                vm.state.first { !it.isTesting("Work / 组") && it.workDelays() == listOf(20, 0) }
            }
            assertEquals(0L, settled.noticeId)

            live = snapshot(directDelay = 20, delay = 31, delayTime = timestamp + 6)
            events.send(ModuleEvent("groups", apiSuccess(live).content))
            val late = withTimeout(5_000) {
                vm.state.first { it.workDelays() == listOf(20, 31) && it.manualTests.isEmpty() }
            }
            assertFalse(late.isTesting("Work / 组"))
        } finally {
            scope.cancel()
        }
    }

    @Test fun manualDelaysSurviveReopeningAndAreNotReusedForAnotherCore() = runBlocking {
        var stored: String? = null
        val timestamp = Instant.now().epochSecond
        var live = snapshot(delay = 90, delayTime = timestamp - 1)
        var requests = 0
        val requested = CompletableDeferred<Unit>()
        val acknowledge = CompletableDeferred<Unit>()
        val events = Channel<ModuleEvent>(Channel.UNLIMITED)
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val transport = object : TestApiTransport() {
            override suspend fun respond(request: ApiTestRequest): ModuleHttpResponse = when {
                request.path == "/policy-groups/delay" -> {
                    requests++
                    requested.complete(Unit)
                    acknowledge.await()
                    apiSuccess("{}", "policy.delay_requested")
                }
                request.query["source"] == "config" -> apiSuccess(snapshot(live = false))
                else -> apiSuccess(live)
            }

            override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
                for (event in events) consume(event)
            }
        }
        fun open() = PolicyViewModel(
            PolicyRepository(ModuleApiClient(transport, scope)), scope, PolicyDelayStore({ stored }, { stored = it }),
        ).also { it.setVisible(true) }
        fun PolicyState.delaysByGroup() = snapshot?.groups?.map { group -> group.items.map { it.delay } }
        suspend fun publish(snapshot: String) {
            live = snapshot
            events.send(ModuleEvent("groups", apiSuccess(live).content))
        }
        suspend fun PolicyViewModel.awaitLive() = withTimeout(5_000) { state.first { it.live } }

        try {
            val first = open()
            assertEquals(listOf(listOf(0, 0), listOf(0)), first.awaitLive().delaysByGroup())
            first.delay("Work / 组")
            withTimeout(5_000) { requested.await() }
            publish(snapshot(selected = "Example/日本", delay = 41, delayTime = timestamp + 5))
            withTimeout(5_000) { first.state.first { it.data.runtime?.groups?.first()?.selected == "Example/日本" } }
            acknowledge.complete(Unit)
            withTimeout(5_000) { first.state.first { !it.operating } }
            assertEquals(listOf(listOf(0, 41), listOf(0)), first.state.value.delaysByGroup())

            // A later frame delivers the second result without overwriting the first one.
            publish(snapshot(delay = 42, delayTime = timestamp + 6, directDelay = 20))
            val measured = listOf(listOf(20, 41), listOf(0))
            withTimeout(5_000) { first.state.first { it.delaysByGroup() == measured } }
            first.setVisible(false)
            first.setVisible(true)
            assertEquals(measured, first.awaitLive().delaysByGroup())
            first.setVisible(false)

            // The replacement ViewModel only sees serialized preferences and a fresh API response.
            val reopened = open()
            assertEquals(measured, reopened.awaitLive().delaysByGroup())
            live = snapshot(delay = 23, delayTime = timestamp + 7, identity = 1235)
            reopened.refresh(showProgress = true)
            val restarted = withTimeout(5_000) {
                reopened.state.first { it.live && it.snapshot?.coreIdentity == 1235L }
            }
            assertEquals(listOf(listOf(0, 0), listOf(0)), restarted.delaysByGroup())
            assertEquals(PolicyDelays(1235), PolicyDelayStore({ stored }, {}).load())
            assertEquals(1, requests)
        } finally {
            scope.cancel()
        }
    }

    @Test fun onlyManualRefreshShowsRefreshIndicatorAndKeepsExistingCards() = runBlocking {
        val initial = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val requests = CopyOnWriteArrayList<ApiTestRequest>()
        var reads = 0
        val transport = TestApiTransport { request ->
            requests += request
            if (request.query.isEmpty()) {
                apiSuccess(snapshot(live = false))
            } else if (++reads == 1) {
                initial.await()
                apiSuccess(snapshot(live = false))
            } else {
                finish.await()
                apiSuccess(snapshot(selected = "Example/日本", live = false))
            }
        }
        val vm = PolicyViewModel(PolicyRepository(ModuleApiClient(transport, scope)), scope)
        try {
            vm.setVisible(true)
            assertTrue(vm.state.value.loading)
            assertFalse(vm.state.value.refreshing)
            initial.complete(Unit)
            withTimeout(5_000) { vm.state.first { !it.loading && it.stopped } }
            vm.refresh(showProgress = true)
            assertTrue(vm.state.value.refreshing)
            assertEquals("direct", vm.state.value.snapshot?.groups?.first()?.configuredDefault)
            finish.complete(Unit)
            val updated = withTimeout(5_000) { vm.state.first { !it.loading } }
            assertFalse(updated.refreshing)
            assertEquals("Example/日本", updated.snapshot?.groups?.first()?.configuredDefault)
            // 在测试协程中检查两轮完整请求，避免后台协程的断言脱离测试结果。
            assertEquals(4, requests.size)
            assertTrue(requests.all { it.path == "/policy-groups" && !it.mutation })
            assertEquals(2, requests.count { it.query.isEmpty() })
            assertEquals(2, requests.count { it.query == mapOf("source" to "config") })
        } finally {
            scope.cancel()
        }
    }

    @Test fun runtimeMetadataCannotAddRemoveOrReorderConfiguredCards() {
        val direct = PolicyMember("direct", "direct")
        val local = PolicyMember("Local/node", "vless")
        val extra = PolicyMember("runtime-only", "socks", 11)
        val configured = PolicyGroup("Work", "selector", false, listOf(direct, local), configuredDefault = "direct")
        val runtime = configured.copy(type = "Selector", selectable = true, items = listOf(extra, direct.copy(delay = 32)),
            selected = extra.tag)
        val view = PolicySnapshot(listOf(configured), false, 0)
            .withRuntime(PolicySnapshot(listOf(runtime, runtime.copy(tag = "Other")), true, 1234))

        val group = view.groups.single()
        assertEquals(listOf(direct.tag, local.tag), group.items.map { it.tag })
        assertEquals(listOf(32, 0), group.items.map { it.delay })
        assertEquals(listOf(true, false), group.items.map { it.runtimeAvailable })
        assertEquals("direct", group.configuredDefault)
        assertEquals("", group.selected)
    }

    @Test fun displayNamesDoNotMergeMembersFromDifferentProviders() {
        val first = PolicyMember("First/日本/01", "vless", name = "日本/01")
        val second = PolicyMember("Second/日本/01", "trojan", name = "日本/01")
        val native = PolicyMember("Work / 组", "selector")
        val group = PolicyGroup("Proxy", "selector", true, listOf(first, second, native))

        assertEquals("日本/01", first.displayName)
        assertEquals("日本/01", second.displayName)
        assertEquals("Work / 组", native.displayName)
        assertEquals(listOf(native.tag, second.tag, first.tag), group.displayMembers(2, live = true).map { it.tag })
    }

    @Test fun delaySortUsesOnlyLivePositiveResults() {
        val original = listOf(PolicyMember("direct", "direct"), PolicyMember("B", "vless", 350),
            PolicyMember("C", "vless", 12), PolicyMember("D", "vless", -1))
        val group = PolicyGroup("Proxy", "selector", true, original)

        assertEquals(original, group.displayMembers(3, live = false))
        assertEquals(listOf("C", "B", "direct", "D"), group.displayMembers(3, live = true).map { it.tag })
    }

    @Test fun sortingKeepsUnicodeNamesAndProviderOrderForEqualKeys() {
        val items = listOf("İ", "i", "Node", "NODE", "香港").mapIndexed { index, name ->
            PolicyMember("provider-$index", "socks", name = name)
        }
        val group = PolicyGroup("Proxy", "selector", true, items)
        val expected = listOf("i", "İ", "Node", "NODE", "香港")
        for (sort in 1..2) assertEquals(expected, group.displayMembers(sort, true).map { it.name })
        assertEquals(items, group.displayMembers(0, true))
    }

    @Test fun selectionRequiresLiveSelectorAndPublishesOnlyConfirmedResult() = runBlocking {
        val calls = CopyOnWriteArrayList<ApiTestRequest>()
        val written = CompletableDeferred<Unit>()
        val confirm = CompletableDeferred<Unit>()
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val transport = policyTransport { request ->
            calls += request
            when (request.path) {
                "/policy-groups" -> apiSuccess(snapshot(live = false))
                "/policy-groups/select" -> {
                    assertEquals("POST", request.method)
                    assertTrue(request.mutation)
                    assertEquals("1234", request.text("core_started_at_millis"))
                    assertEquals("Work / 组", request.text("group_tag"))
                    assertEquals("Example/日本", request.text("member_tag"))
                    written.complete(Unit)
                    confirm.await()
                    apiSuccess(snapshot(selected = "Example/日本"))
                }
                else -> error("Unexpected request ${request.path}")
            }
        }
        val vm = PolicyViewModel(PolicyRepository(ModuleApiClient(transport, scope)), scope)
        try {
            vm.setVisible(true)
            withTimeout(5_000) { vm.state.first { it.live } }
            vm.select("Auto", "Example/日本")
            vm.select("Work / 组", "missing")
            vm.select("Work / 组", "Example/日本")
            withTimeout(5_000) { written.await() }
            vm.select("Work / 组", "Example/日本")
            assertEquals("direct", vm.state.value.snapshot?.groups?.first()?.selected)
            confirm.complete(Unit)
            withTimeout(5_000) {
                vm.state.first { !it.operating && it.snapshot?.groups?.first()?.selected == "Example/日本" }
            }
            assertEquals(1, calls.count { it.mutation })
            vm.setVisible(false)
            assertFalse(vm.state.value.stale)
            assertFalse(vm.state.value.live)
            assertEquals(listOf("direct", "Example/日本"), vm.state.value.snapshot?.groups?.first()?.items?.map { it.tag })
            vm.setVisible(true)
            assertFalse(vm.state.value.stale)
            assertEquals(2, vm.state.value.snapshot?.groups?.size)
        } finally {
            confirm.complete(Unit)
            scope.cancel()
        }
    }

    @Test fun lostWriteIsNotRepeatedAndDisconnectedSnapshotCannotAuthorizeOperations() = runBlocking {
        val calls = CopyOnWriteArrayList<ApiTestRequest>()
        val listening = CompletableDeferred<Unit>()
        val disconnect = CompletableDeferred<Unit>()
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val transport = object : TestApiTransport() {
            override suspend fun respond(request: ApiTestRequest): ModuleHttpResponse {
                calls += request
                return if (request.mutation) {
                    ModuleHttpResponse(502, """{"schema":1,"ok":false,"code":"policy.outcome_unknown","message":"Read back before retry","data":null}""")
                } else apiSuccess(snapshot(live = false))
            }

            override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
                consume(groupsEvent())
                listening.complete(Unit)
                disconnect.await()
                if (calls.none { it.mutation }) awaitCancellation()
                error("offline")
            }
        }
        val vm = PolicyViewModel(PolicyRepository(ModuleApiClient(transport, scope)), scope)
        try {
            vm.setVisible(true)
            withTimeout(5_000) {
                listening.await()
                vm.state.first { it.live }
            }
            vm.select("Work / 组", "Example/日本")
            withTimeout(5_000) { vm.state.first { !it.operating && it.noticeIsError && it.notice != UiText.Empty } }
            disconnect.complete(Unit)
            withTimeout(5_000) { vm.state.first { !it.live } }
            assertFalse(vm.state.value.stale)
            assertEquals(2, vm.state.value.snapshot?.groups?.size)
            assertFalse(vm.state.value.live)
            vm.select("Work / 组", "Example/日本")
            vm.delay("Auto")
            assertEquals(1, calls.count { it.mutation })
        } finally {
            scope.cancel()
        }
    }

    @Test fun offlineDefaultAndAsynchronousDelayUseDifferentContracts() = runBlocking {
        val calls = CopyOnWriteArrayList<ApiTestRequest>()
        val coreStarted = CompletableDeferred<Unit>()
        val saved = AtomicReference("direct")
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val transport = policyTransport(beforeLive = { coreStarted.await() }) { request ->
            calls += request
            when (request.path) {
                "/policy-groups" -> apiSuccess(snapshot(live = false, selected = saved.get()))
                "/policy-groups/select" -> {
                    assertEquals("0", request.text("core_started_at_millis"))
                    assertEquals("Work / 组", request.text("group_tag"))
                    assertEquals("Example/日本", request.text("member_tag"))
                    saved.set("Example/日本")
                    apiSuccess(snapshot(live = false, selected = saved.get()))
                }
                "/policy-groups/delay" -> {
                    assertEquals("Auto", request.text("group_tag"))
                    assertEquals("1234", request.text("core_started_at_millis"))
                    apiSuccess("{}", "policy.delay_requested")
                }
                else -> error("Unexpected request ${request.path}")
            }
        }
        val vm = PolicyViewModel(PolicyRepository(ModuleApiClient(transport, scope)), scope)
        try {
            vm.setVisible(true)
            val stopped = withTimeout(5_000) { vm.state.first { it.stopped && !it.loading } }
            val groups = stopped.snapshot!!.groups
            val selector = groups.first()
            assertEquals("direct", stopped.selectedMember(selector))
            assertTrue(stopped.canSelect(selector, selector.items.last()))
            val pending = stopped.copy(data = stopped.data.copy(runtime = stopped.data.runtime!!.copy(canSelectOffline = false)))
            assertFalse(pending.stopped)
            assertFalse(pending.canSelect(selector, selector.items.last()))
            assertEquals("", pending.selectedMember(selector))
            assertFalse(stopped.canSelect(groups.last(), groups.last().items.single()))
            vm.delay("Auto")
            assertTrue(calls.none { it.mutation })
            vm.select(selector.tag, selector.items.last().tag)
            val updated = withTimeout(5_000) {
                vm.state.first { !it.operating && it.data.configured?.groups?.first()?.configuredDefault == "Example/日本" }
            }
            val selected = updated.snapshot!!.groups.first()
            assertEquals("Example/日本", updated.selectedMember(selected))
            assertEquals("", selected.selected)
            assertFalse(updated.live)
            assertEquals(1, calls.count { it.mutation })
            coreStarted.complete(Unit)
            withTimeout(5_000) { vm.state.first { it.live } }
            vm.delay("Auto")
            withTimeout(5_000) { vm.state.first { !it.operating } }
            assertEquals(2, calls.count { it.mutation })
            assertEquals(setOf("Auto"), vm.state.value.manualTests.keys)
            assertEquals(0, vm.state.value.snapshot?.groups?.last()?.items?.single()?.delay)
            vm.setVisible(false)
            assertTrue(vm.state.value.manualTests.isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test fun manualTestTimeoutStillFiresAfterPartialMemberResult() = runBlocking {
        val timestamp = Instant.now().epochSecond
        var live = """
            {"live":true,"can_select_offline":false,"core_started_at_millis":1234,"groups":[
              {"tag":"Work / 组","type":"selector","selectable":true,"selected":"direct",
               "items":[{"tag":"direct","type":"direct","url_test_delay":50,"url_test_time":${timestamp - 10}},
                        {"tag":"Example/日本","type":"vless","url_test_delay":80,"url_test_time":${timestamp - 10}}]}
            ]}
        """.trimIndent()
        val events = Channel<ModuleEvent>(Channel.UNLIMITED)
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val transport = object : TestApiTransport() {
            override suspend fun respond(request: ApiTestRequest): ModuleHttpResponse = when {
                request.path == "/policy-groups/delay" -> apiSuccess("{}", "policy.delay_requested")
                request.query["source"] == "config" -> apiSuccess(snapshot(live = false))
                else -> apiSuccess(live)
            }

            override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
                for (event in events) consume(event)
            }
        }
        val vm = PolicyViewModel(
            PolicyRepository(ModuleApiClient(transport, scope)),
            scope,
            manualTestTimeoutMillis = 120,
        )
        try {
            vm.setVisible(true)
            withTimeout(5_000) { vm.state.first { it.live } }
            vm.delay("Work / 组")
            withTimeout(5_000) { vm.state.first { !it.operating && it.isTesting("Work / 组") } }

            // 仅第一个成员返回新延迟，第二个成员持续无响应。
            live = """
                {"live":true,"can_select_offline":false,"core_started_at_millis":1234,"groups":[
                  {"tag":"Work / 组","type":"selector","selectable":true,"selected":"direct",
                   "items":[{"tag":"direct","type":"direct","url_test_delay":25,"url_test_time":${timestamp + 5}},
                            {"tag":"Example/日本","type":"vless","url_test_delay":80,"url_test_time":${timestamp - 10}}]}
                ]}
            """.trimIndent()
            events.send(ModuleEvent("groups", apiSuccess(live).content))
            val partial = withTimeout(5_000) {
                vm.state.first { it.snapshot?.groups?.first()?.items?.first()?.delay == 25 }
            }
            val items = partial.snapshot!!.groups.first().items
            assertFalse(partial.isPending("Work / 组", items[0]))
            assertTrue(partial.isPending("Work / 组", items[1]))

            // 部分结果更新了 previous，但剩余成员超时仍必须正常触发。
            val timedOut = withTimeout(5_000) {
                vm.state.first { it.noticeId > 0 && it.noticeIsError && !it.isTesting("Work / 组") }
            }
            assertFalse(timedOut.isPending("Work / 组", items[1]))
        } finally {
            scope.cancel()
        }
    }

    @Test fun speedTestPollsProgressPersistsSpeedsAndSupportsCancel() = runBlocking {
        assertEquals("512 B/s", formatSpeedRate(512))
        assertEquals("256 KB/s", formatSpeedRate(256 * 1024L))
        assertEquals("18.5 MB/s", formatSpeedRate((18.5 * 1_048_576).toLong()))

        var storedSpeeds: String? = null
        var live = snapshot()
        val speedResponse = AtomicReference(
            """
                {"running":true,"state":"running","core_started_at_millis":1234,"group_tag":"Work / 组",
                 "current_member":"Example/日本","total":1,"completed":0,
                 "results":[{"tag":"Example/日本","status":"testing"}]}
            """.trimIndent()
        )
        val events = Channel<ModuleEvent>(Channel.UNLIMITED)
        val polled = CompletableDeferred<Unit>()
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val transport = object : TestApiTransport() {
            override suspend fun respond(request: ApiTestRequest): ModuleHttpResponse = when {
                request.path == "/policy-groups/speed" && request.method == "POST" -> {
                    assertEquals("1234", request.text("core_started_at_millis"))
                    assertEquals("Work / 组", request.text("group_tag"))
                    apiSuccess(speedResponse.get(), "policy.speed_started")
                }
                request.path == "/policy-groups/speed" && request.method == "GET" -> {
                    polled.complete(Unit)
                    apiSuccess(speedResponse.get(), "policy.speed_status")
                }
                request.path == "/policy-groups/speed" && request.method == "DELETE" -> {
                    val canceled = """
                        {"running":false,"state":"canceled","core_started_at_millis":1234,"group_tag":"Work / 组",
                         "total":1,"completed":1,
                         "results":[{"tag":"Example/日本","status":"ok","bytes_per_second":15728640,"ttfb_ms":48}]}
                    """.trimIndent()
                    speedResponse.set(canceled)
                    apiSuccess(canceled, "policy.speed_canceled")
                }
                request.query["source"] == "config" -> apiSuccess(snapshot(live = false))
                else -> apiSuccess(live)
            }

            override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
                for (event in events) consume(event)
            }
        }
        val store = PolicySpeedStore({ storedSpeeds }, { storedSpeeds = it })
        val vm = PolicyViewModel(
            PolicyRepository(ModuleApiClient(transport, scope)),
            scope,
            speedStore = store,
            speedPollIntervalMillis = 30,
        )
        try {
            vm.setVisible(true)
            withTimeout(5_000) { vm.state.first { it.live } }

            vm.toggleSpeedTest("Work / 组")
            withTimeout(5_000) { vm.state.first { it.isSpeedTesting("Work / 组") && !it.operating } }
            val node = vm.state.value.snapshot!!.groups.first().items.last()
            assertTrue(vm.state.value.isSpeedTestingMember("Work / 组", node))

            speedResponse.set(
                """
                    {"running":true,"state":"running","core_started_at_millis":1234,"group_tag":"Work / 组",
                     "current_member":"Example/日本","total":2,"completed":1,
                     "results":[{"tag":"Example/日本","status":"ok","bytes_per_second":15728640,"ttfb_ms":48}]}
                """.trimIndent()
            )
            withTimeout(5_000) {
                polled.await()
                vm.state.first { it.memberSpeed(node) == 15728640L }
            }
            assertEquals(PolicySpeeds(1234, mapOf("Example/日本" to 15728640L)), store.load())

            // 再次点击一键测速按钮停止正在进行的测速
            vm.toggleSpeedTest("Work / 组")
            withTimeout(5_000) { vm.state.first { !it.isSpeedTesting("Work / 组") && !it.operating } }
            assertEquals(15728640L, vm.state.value.memberSpeed(node))

            // 核心重启换新实例后清除旧实例测速缓存
            live = snapshot(identity = 1235)
            events.send(ModuleEvent("groups", apiSuccess(live).content))
            val restarted = withTimeout(5_000) { vm.state.first { it.snapshot?.coreIdentity == 1235L } }
            assertEquals(null, restarted.memberSpeed(node))
        } finally {
            scope.cancel()
        }
    }

    private fun groupsEvent() = ModuleEvent("groups", apiSuccess(snapshot()).content)

    private fun policyTransport(
        beforeLive: suspend () -> Unit = {},
        block: suspend (ApiTestRequest) -> ModuleHttpResponse,
    ) = object : TestApiTransport() {
        override suspend fun respond(request: ApiTestRequest) = block(request)
        override suspend fun watch(topics: Set<String>, consume: suspend (ModuleEvent) -> Unit) {
            beforeLive()
            consume(groupsEvent())
            awaitCancellation()
        }
    }

    private fun snapshot(
        selected: String = "direct",
        live: Boolean = true,
        delay: Int = 0,
        delayTime: Long = 0,
        directDelay: Int = 0,
        identity: Long = 1234,
    ) = """
        {"live":$live,"can_select_offline":${!live},"core_started_at_millis":${if (live) identity else 0},"groups":[
          {"tag":"Work / 组","type":"selector","selectable":$live,
           ${if (live) "\"selected\":\"$selected\"" else "\"configured_default\":\"$selected\""},
           "items":[{"tag":"direct","type":"direct","url_test_delay":$directDelay,"url_test_time":$delayTime},
                    {"tag":"Example/日本","type":"vless","url_test_delay":$delay,"url_test_time":$delayTime}]},
          {"tag":"Auto","type":"urltest","selectable":false,
           "items":[{"tag":"Example/日本","type":"vless","url_test_delay":$delay,"url_test_time":$delayTime}]}
        ]}
    """.trimIndent()
}
