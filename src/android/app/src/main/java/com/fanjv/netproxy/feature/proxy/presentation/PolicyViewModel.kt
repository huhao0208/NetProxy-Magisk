package com.fanjv.netproxy.feature.proxy.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.ui.UiText
import com.fanjv.netproxy.core.ui.toUiText
import com.fanjv.netproxy.feature.proxy.data.PolicyDelayStore
import com.fanjv.netproxy.feature.proxy.data.PolicyDelays
import com.fanjv.netproxy.feature.proxy.data.PolicyGroup
import com.fanjv.netproxy.feature.proxy.data.PolicyMember
import com.fanjv.netproxy.feature.proxy.data.PolicyRepository
import com.fanjv.netproxy.feature.proxy.data.PolicySnapshot
import com.fanjv.netproxy.core.config.policyGroupTypes
import com.fanjv.netproxy.feature.proxy.data.withRuntime
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay as coroutineDelay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class PolicyData(
    val configured: PolicySnapshot? = null,
    val runtime: PolicySnapshot? = null,
    val runtimeConfirmed: Boolean = runtime != null,
    val runtimeUnavailable: Boolean = false,
    val delays: PolicyDelays = PolicyDelays(),
) {
    val snapshot: PolicySnapshot? by lazy {
        configured?.withRuntime(runtime.takeUnless { runtimeUnavailable }) { tag, member ->
            if (runtimeConfirmed && delays.coreIdentity == runtime?.coreIdentity) {
                delays.groups[tag]?.get(member.tag) ?: 0
            } else 0
        }
    }
}

internal data class PolicyState(
    val data: PolicyData = PolicyData(),
    val refreshing: Boolean = false,
    val stale: Boolean = false,
    val operating: Boolean = false,
    val notice: UiText = UiText.Empty,
    val noticeId: Long = 0,
    val noticeIsError: Boolean = false,
    val manualTests: Map<String, ManualPolicyTest> = emptyMap(),
) {
    val loading: Boolean get() = refreshing || (data.configured == null && !stale)
    val live: Boolean get() = !stale && data.runtimeConfirmed && snapshot?.live == true
    val stopped: Boolean get() = !stale && data.runtimeConfirmed && data.runtime?.live == false && data.runtime.canSelectOffline

    fun selectedMember(group: PolicyGroup): String =
        if (stale) "" else if (stopped && group.type == "selector") group.configuredDefault else group.selected

    fun canSelect(group: PolicyGroup, member: PolicyMember): Boolean = !operating &&
        (live && group.selectable && member.runtimeAvailable ||
            stopped && group.type == "selector" && member.type.isNotEmpty())

    val hasActiveManualTest: Boolean get() = manualTests.values.any { !it.timedOut && !it.finished }

    fun isTesting(groupTag: String): Boolean =
        manualTests[groupTag]?.let { it.testMember == null && !it.timedOut && !it.finished } == true

    fun isPending(groupTag: String, member: PolicyMember): Boolean =
        manualTests[groupTag]?.let { !it.timedOut && !it.finished && member.tag in it.previous && !it.hasResult(member) } == true

    val snapshot: PolicySnapshot? get() = data.snapshot
}

internal data class ManualPolicyTest(
    val coreIdentity: Long,
    val requestedAtSeconds: Long,
    val previous: Map<String, PolicyMember>,
    val timedOut: Boolean = false,
    val finished: Boolean = false,
    val id: Long = 0,
    val testMember: String? = null,
) {
    fun hasResult(member: PolicyMember): Boolean {
        val old = previous[member.tag] ?: return false
        val delay = member.delay.coerceAtLeast(0)
        if (delay > 0) {
            if (member.delayTime < requestedAtSeconds) return false
            // The core exposes whole seconds, so a changed result can also arrive in the same second.
            return member.delayTime > old.delayTime ||
                member.delayTime == old.delayTime && delay != old.delay.coerceAtLeast(0) ||
                old.delayTime < requestedAtSeconds
        }
        // Failed URL tests remove both the delay and timestamp from the member history.
        return member.delayTime == 0L && (old.delay > 0 || old.delayTime > 0)
    }
}

internal class PolicyViewModel(
    private val repository: PolicyRepository,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val delayStore: PolicyDelayStore? = null,
    private val manualTestTimeoutMillis: Long = 30_000,
) : ViewModel(scope) {
    private val mutable = MutableStateFlow(PolicyState(PolicyData(delays = delayStore?.load() ?: PolicyDelays())))
    val state = mutable.asStateFlow()
    private var changes: Job? = null
    private var read: Job? = null
    private var runtimeRead: Job? = null
    private var visible = false
    private var visibilityGeneration = 0L
    private var runtimeRevision = 0L
    private var configuredEventRevision = ""
    private var configuredRefreshPending = false
    private var manualTestId = 0L
    private val testTimeouts = mutableMapOf<String, Job>()

    fun setVisible(value: Boolean) {
        if (visible == value) return
        visible = value
        visibilityGeneration++
        if (!value) {
            changes?.cancel()
            read?.cancel()
            runtimeRead?.cancel()
            clearManualTestJobs()
            mutable.update { it.copy(data = it.data.copy(runtimeConfirmed = false), refreshing = false, manualTests = emptyMap()) }
            return
        }
        refresh()
        refreshRuntime()
        changes = viewModelScope.launch {
            repository.changes().collect { result ->
                val snapshot = result.getOrNull()
                val revision = snapshot?.configRevision.orEmpty()
                val current = mutable.value
                if (revision.isEmpty() || revision != configuredEventRevision || current.stale) {
                    configuredEventRevision = revision
                    if (snapshot != null && !snapshot.live && snapshot.coreIdentity == 0L && revision.isNotEmpty() &&
                        current.data.runtime?.live != true && !current.operating && !current.refreshing
                    ) {
                        // 停服事件已携带该版本的完整配置，不再重复请求 source=config。
                        read?.cancel()
                        mutable.update { it.copy(data = it.data.copy(configured = snapshot), stale = false) }
                    } else {
                        configuredRefreshPending = true
                        refresh()
                    }
                }
                if (snapshot != null && (snapshot.live || mutable.value.data.runtime?.live != true)) {
                    runtimeRevision++
                    applyRuntime(snapshot)
                } else {
                    mutable.update { it.copy(data = it.data.copy(runtimeConfirmed = false)) }
                    refreshRuntime()
                }
            }
        }
    }

    fun refresh(showProgress: Boolean = false) {
        if (!visible || mutable.value.operating) return
        configuredRefreshPending = false
        if (showProgress) refreshRuntime()
        read?.cancel()
        if (showProgress) mutable.update { it.copy(refreshing = true) }
        read = viewModelScope.launch {
            try {
                val snapshot = repository.snapshot()
                ensureActive()
                mutable.update { it.copy(data = it.data.copy(configured = snapshot), stale = false, refreshing = false) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                ensureActive()
                mutable.update { it.copy(stale = true, refreshing = false) }
            }
        }
    }

    private fun refreshRuntime() {
        if (!visible || mutable.value.operating) return
        runtimeRead?.cancel()
        val revision = runtimeRevision
        runtimeRead = viewModelScope.launch {
            try {
                val snapshot = repository.runtimeSnapshot()
                ensureActive()
                if (revision == runtimeRevision) applyRuntime(snapshot)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                ensureActive()
                if (revision == runtimeRevision && !mutable.value.data.runtimeConfirmed) markRuntimeUnavailable()
            }
        }
    }

    private fun applyRuntime(snapshot: PolicySnapshot) {
        val current = mutable.value
        var delays = current.data.delays
        val tests = current.manualTests.filterValues { snapshot.live && it.coreIdentity == snapshot.coreIdentity }
            .toMutableMap()
        (current.manualTests.keys - tests.keys).forEach { testTimeouts.remove(it)?.cancel() }
        if (snapshot.live && snapshot.coreIdentity > 0) {
            if (delays.coreIdentity != snapshot.coreIdentity) {
                delays = PolicyDelays(snapshot.coreIdentity)
                clearManualTestJobs()
            }
            for (group in snapshot.groups) {
                val test = tests[group.tag] ?: continue
                val fresh = group.items.filter(test::hasResult).associate { it.tag to it.delay.coerceAtLeast(0) }
                if (fresh.isEmpty()) continue
                val results = delays.groups[group.tag].orEmpty() + fresh
                delays = delays.copy(groups = delays.groups + (group.tag to results))
                val remaining = test.previous - fresh.keys
                val healthyRemaining = remaining.keys.any { (test.previous[it]?.delay ?: 0) > 0 }
                if (remaining.isEmpty()) {
                    tests.remove(group.tag)
                    testTimeouts.remove(group.tag)?.cancel()
                } else if (!healthyRemaining) {
                    // 已完成图标收起，但保留跟踪以接收失败节点晚到的成功结果。
                    tests[group.tag] = test.copy(previous = remaining, finished = true)
                    testTimeouts.remove(group.tag)?.cancel()
                } else {
                    tests[group.tag] = test.copy(previous = remaining)
                }
            }
        }
        if (delays != current.data.delays) delayStore?.save(delays)
        mutable.value = current.copy(
            data = PolicyData(current.data.configured, snapshot, delays = delays),
            manualTests = tests,
        )
    }

    private fun markRuntimeUnavailable() {
        clearManualTestJobs()
        mutable.update {
            it.copy(data = it.data.copy(runtimeConfirmed = false, runtimeUnavailable = true), manualTests = emptyMap())
        }
    }

    fun select(group: String, member: String) {
        val current = mutable.value
        val target = current.snapshot?.groups?.firstOrNull { it.tag == group } ?: return
        val item = target.items.firstOrNull { it.tag == member } ?: return
        if (!current.canSelect(target, item) ||
            (current.selectedMember(target) == member && target.configuredDefault == member)
        ) return
        operate(group) { identity -> repository.select(identity, group, member) }
    }

    fun delay(group: String) = operate(group, testDelay = true) { identity ->
        repository.delay(identity, group)
        null
    }

    fun delayNode(group: String, member: String) = operate(group, testDelay = true, testMember = member) { identity ->
        repository.delay(identity, group, member)
        null
    }

    fun deleteGroup(tag: String, type: String) {
        val current = mutable.value
        if (type !in policyGroupTypes ||
            current.data.configured?.groups?.none { it.tag == tag && it.type == type } != false
        ) return
        updateGroups {
            repository.deleteGroup(tag, type)
            UiText.Empty
        }
    }

    private fun updateGroups(change: suspend () -> UiText) {
        if (!visible || mutable.value.stale || mutable.value.operating) return
        read?.cancel()
        mutable.update { it.copy(operating = true, notice = UiText.Empty) }
        viewModelScope.launch {
            try {
                val message = change()
                ensureActive()
                if (message != UiText.Empty) postNotice(message)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                postNotice(error.toUiText(), isError = true)
            } finally {
                mutable.update { it.copy(operating = false) }
                refresh()
            }
        }
    }

    private fun operate(
        group: String,
        testDelay: Boolean = false,
        testMember: String? = null,
        action: suspend (Long) -> PolicySnapshot?,
    ) {
        val current = mutable.value
        val snapshot = current.snapshot ?: return
        val targetGroup = snapshot.groups.firstOrNull { it.tag == group }
        val testable = if (testMember == null) {
            targetGroup?.items?.any { it.runtimeAvailable } == true
        } else {
            targetGroup?.items?.firstOrNull { it.tag == testMember }?.runtimeAvailable == true
        }
        if (!visible || current.operating || (!current.live && (testDelay || !current.stopped)) ||
            (testDelay && current.hasActiveManualTest) ||
            (testDelay && !testable)
        ) return
        val runtimeItems = current.data.runtime?.groups?.firstOrNull { it.tag == group }?.items.orEmpty()
        val previous = if (testMember == null) {
            runtimeItems.associateBy { it.tag }
        } else {
            runtimeItems.firstOrNull { it.tag == testMember }?.let { mapOf(it.tag to it) }.orEmpty()
        }
        if (testDelay && previous.isEmpty()) return
        val generation = visibilityGeneration
        val test = if (testDelay) ManualPolicyTest(
            snapshot.coreIdentity,
            Instant.now().epochSecond,
            previous,
            id = ++manualTestId,
            testMember = testMember,
        ) else null
        read?.cancel()
        runtimeRead?.cancel()
        mutable.update {
            it.copy(
                operating = true,
                notice = UiText.Empty,
                manualTests = if (test == null) it.manualTests else it.manualTests + (group to test),
            )
        }
        var rejected = false
        viewModelScope.launch {
            try {
                val confirmed = action(snapshot.coreIdentity)
                ensureActive()
                // 按测试 ID 匹配而非值相等，避免部分结果提前更新 previous 后跳过超时定时器。
                if (test != null && generation == visibilityGeneration && mutable.value.manualTests[group]?.id == test.id) {
                    armTestTimeout(group, test.id)
                }
                if (visible && generation == visibilityGeneration && confirmed != null) {
                    val latest = mutable.value
                    if (!confirmed.live && latest.stopped) {
                        mutable.update { it.copy(data = it.data.copy(configured = confirmed)) }
                    } else if (confirmed.live && confirmed.coreIdentity == snapshot.coreIdentity &&
                        latest.data.runtime?.coreIdentity == confirmed.coreIdentity && latest.data.runtimeConfirmed
                    ) {
                        runtimeRevision++
                        applyRuntime(confirmed)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                rejected = true
                ensureActive()
                postNotice(error.toUiText(), isError = true)
            } finally {
                if (rejected && test != null) {
                    testTimeouts.remove(group)?.cancel()
                    mutable.update {
                        if (it.manualTests[group]?.id == test.id) it.copy(manualTests = it.manualTests - group) else it
                    }
                }
                mutable.update { it.copy(operating = false) }
                if (!testDelay || configuredRefreshPending || mutable.value.data.configured == null) refresh()
                if (!mutable.value.data.runtimeConfirmed) refreshRuntime()
            }
        }
    }

    private fun armTestTimeout(group: String, testId: Long) {
        testTimeouts.remove(group)?.cancel()
        testTimeouts[group] = viewModelScope.launch {
            coroutineDelay(manualTestTimeoutMillis)
            val latest = mutable.value.manualTests[group]
            if (latest == null || latest.id != testId || latest.finished || latest.timedOut) return@launch
            // 保留已收到的最新 remaining 集合并标记超时，允许晚到结果继续回填而不卡住动画。
            mutable.update { it.copy(manualTests = it.manualTests + (group to latest.copy(timedOut = true))) }
            testTimeouts.remove(group)
            postNotice(UiText.Resource(R.string.node_delay_timeout), isError = true)
        }
    }

    private fun clearManualTestJobs() {
        testTimeouts.values.forEach { it.cancel() }
        testTimeouts.clear()
    }

    private fun postNotice(message: UiText, isError: Boolean = false) =
        mutable.update { it.copy(notice = message, noticeId = it.noticeId + 1, noticeIsError = isError) }

    fun clearNotice() = mutable.update { it.copy(notice = UiText.Empty) }
}
