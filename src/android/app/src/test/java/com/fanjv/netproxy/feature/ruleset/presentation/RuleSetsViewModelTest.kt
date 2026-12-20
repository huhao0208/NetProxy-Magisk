package com.fanjv.netproxy.feature.ruleset.presentation

import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.api.ApiTestRequest
import com.fanjv.netproxy.core.api.ModuleApiClient
import com.fanjv.netproxy.core.api.ModuleHttpResponse
import com.fanjv.netproxy.core.api.TestApiTransport
import com.fanjv.netproxy.core.api.apiSuccess
import com.fanjv.netproxy.core.ui.UiText
import com.fanjv.netproxy.feature.ruleset.data.RuleSetRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlin.coroutines.coroutineContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleSetsViewModelTest {
    private val listPayload =
        """[{"name":"geosite/google","type":"Rule","vehicle_type":"REMOTE","behavior":"BINARY","rule_count":1090,"updated_at":"2026-12-17T10:38:00+08:00"}]"""

    private fun failure(code: String, status: Int = 503) = ModuleHttpResponse(
        status,
        """{"schema":1,"ok":false,"code":"$code","message":"server detail","data":{}}""",
    )

    @Test
    fun refreshFailureKeepsLoadedRulesAndMapsUnavailableLocally() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        var fail = false
        try {
            val client = ModuleApiClient(TestApiTransport {
                if (fail) failure("ruleset.unavailable") else apiSuccess(listPayload)
            })
            val viewModel = RuleSetsViewModel(RuleSetRepository(client), scope)
            viewModel.refresh()
            scope.coroutineContext.job.children.toList().joinAll()
            assertEquals("geosite/google", viewModel.state.value.items.single().name)
            assertFalse(viewModel.state.value.loading)
            assertEquals(UiText.Empty, viewModel.state.value.loadError)

            fail = true
            viewModel.refresh()
            scope.coroutineContext.job.children.toList().joinAll()
            assertEquals("geosite/google", viewModel.state.value.items.single().name)
            assertEquals(UiText.Resource(R.string.rulesets_unavailable), viewModel.state.value.loadError)
            assertEquals(UiText.Resource(R.string.rulesets_unavailable), viewModel.state.value.notice)
            assertTrue(viewModel.state.value.noticeIsError)

            fail = false
            viewModel.refresh()
            scope.coroutineContext.job.children.toList().joinAll()
            assertEquals(UiText.Empty, viewModel.state.value.loadError)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun updateReloadsStatusAndBatchFailureRemainsReported() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        var failBatch = false
        val requests = mutableListOf<ApiTestRequest>()
        try {
            val client = ModuleApiClient(TestApiTransport { request ->
                requests += request
                when {
                    request.method == "GET" -> apiSuccess(listPayload)
                    request.path == "/rule-sets/update" -> apiSuccess("""{"name":"geosite/google"}""")
                    request.path == "/rule-sets/update-all" && failBatch -> failure("ruleset.update_failed", 502)
                    else -> apiSuccess("""{"updated":["geosite/google"],"failed":[]}""")
                }
            })
            val viewModel = RuleSetsViewModel(RuleSetRepository(client), scope)
            viewModel.update("geosite/google")
            scope.coroutineContext.job.children.toList().joinAll()
            assertEquals("geosite/google", requests.first { it.path == "/rule-sets/update" }.text("name"))
            assertEquals("geosite/google", viewModel.state.value.items.single().name)
            assertEquals(UiText.Resource(R.string.rulesets_updated), viewModel.state.value.notice)
            assertFalse(viewModel.state.value.noticeIsError)

            failBatch = true
            val previousNotice = viewModel.state.value.noticeId
            viewModel.updateAll()
            scope.coroutineContext.job.children.toList().joinAll()
            assertTrue(viewModel.state.value.noticeId > previousNotice)
            assertEquals(UiText.Resource(R.string.rulesets_update_failed), viewModel.state.value.notice)
            assertTrue(viewModel.state.value.noticeIsError)
            assertEquals(null, viewModel.state.value.updating)
            assertFalse(viewModel.state.value.updatingAll)
            assertEquals("geosite/google", viewModel.state.value.items.single().name)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun initialEmptyLoadFailureOnlyShowsCardWithoutDuplicateNotice() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val client = ModuleApiClient(TestApiTransport { failure("ruleset.unavailable") })
            val viewModel = RuleSetsViewModel(RuleSetRepository(client), scope)
            viewModel.refresh()
            scope.coroutineContext.job.children.toList().joinAll()
            assertTrue(viewModel.state.value.items.isEmpty())
            assertEquals(UiText.Resource(R.string.rulesets_unavailable), viewModel.state.value.loadError)
            assertEquals(UiText.Empty, viewModel.state.value.notice)
            assertEquals(0L, viewModel.state.value.noticeId)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun missingRuleSetEndpointPromptsForModuleUpdate() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val client = ModuleApiClient(TestApiTransport { failure("api.not_found", 404) })
            val viewModel = RuleSetsViewModel(RuleSetRepository(client), scope)
            viewModel.refresh()
            scope.coroutineContext.job.children.toList().joinAll()
            assertEquals(UiText.Resource(R.string.rulesets_backend_outdated), viewModel.state.value.loadError)
            assertEquals(UiText.Empty, viewModel.state.value.notice)
        } finally {
            scope.cancel()
        }
    }
}
