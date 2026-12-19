package com.fanjv.netproxy.feature.catalog.presentation.subscriptions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.ui.UiText
import com.fanjv.netproxy.core.ui.toUiText
import com.fanjv.netproxy.feature.catalog.data.SubscriptionRepository
import com.fanjv.netproxy.feature.catalog.data.SubscriptionSelection
import com.fanjv.netproxy.feature.catalog.model.CatalogGroupSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class SubscriptionsUiState(
    val groups: List<CatalogGroupSummary> = emptyList(),
    val selection: SubscriptionSelection = SubscriptionSelection(),
    val loading: Boolean = false,
    val loadFailed: Boolean = false,
    val operation: String = "",
    val operationGroupId: String = "",
    val error: UiText = UiText.Empty,
    val notice: UiText = UiText.Empty,
    val noticeId: Long = 0
)

/** 管理订阅列表及列表级更新、启用和删除操作。 */
internal class SubscriptionsViewModel(
    private val repository: SubscriptionRepository,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) : ViewModel(scope) {
    private val _state = MutableStateFlow(SubscriptionsUiState())
    val state: StateFlow<SubscriptionsUiState> = _state.asStateFlow()
    private var visible = false
    private var loaded = false
    private var selectionRefreshNeeded = false
    private var refreshJob: Job? = null
    private var selectionJob: Job? = null
    private var refreshGeneration = 0L
    private var selectionGeneration = 0L
    private var eventsJob: Job? = null

    fun setVisible(value: Boolean) {
        visible = value
        if (value) {
            selectionRefreshNeeded = true
            refresh(silent = loaded)
            if (eventsJob?.isActive != true) eventsJob = viewModelScope.launch {
                repository.observe().collect { result ->
                    if (_state.value.operation.isEmpty()) result.fold(
                        onSuccess = { groups ->
                            ++refreshGeneration
                            refreshJob?.cancel()
                            _state.update { it.copy(groups = groups, loading = false, loadFailed = false) }
                            loaded = true
                            // SSE 只推送订阅摘要，进入页面后即使缓存重放取消了 refresh，也要刷新最新 selection。
                            if (selectionRefreshNeeded || _state.value.selection.mode == SubscriptionSelection.Mode.Unavailable) {
                                refreshSelection()
                            }
                        },
                        onFailure = { error -> _state.update { it.copy(loading = false, error = error.toUiText(), noticeId = it.noticeId + 1) } }
                    )
                }
            }
        }
        else {
            eventsJob?.cancel(); eventsJob = null
            ++refreshGeneration
            refreshJob?.cancel()
            ++selectionGeneration
            selectionJob?.cancel()
            _state.update { it.copy(loading = false) }
        }
    }

    private fun refreshSelection() {
        if (_state.value.operation.isNotEmpty() || selectionJob?.isActive == true) return
        val request = ++selectionGeneration
        selectionJob = viewModelScope.launch {
            try {
                val selection = repository.selection()
                currentCoroutineContext().ensureActive()
                if (request == selectionGeneration && _state.value.operation.isEmpty()) {
                    selectionRefreshNeeded = false
                    _state.update { it.copy(selection = selection) }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // 保持当前 selection 状态，由下一次显式刷新重试。
            }
        }
    }

    fun refresh(silent: Boolean = false) {
        if (_state.value.operation.isNotEmpty()) return
        refreshJob?.cancel()
        val request = ++refreshGeneration
        if (!silent) _state.update { it.copy(loading = true) }
        refreshJob = viewModelScope.launch {
            try {
                val groups = repository.list()
                val selection = repository.selection()
                currentCoroutineContext().ensureActive()
                if (request == refreshGeneration) {
                    selectionRefreshNeeded = false
                    _state.update {
                        it.copy(groups = groups, selection = selection, loading = false, loadFailed = false)
                    }
                    loaded = true
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                if (request == refreshGeneration) _state.update {
                    it.copy(
                        loading = false,
                        loadFailed = true,
                        error = if (it.error == UiText.Empty) error.toUiText() else it.error,
                        noticeId = it.noticeId + 1
                    )
                }
            } finally {
                if (request == refreshGeneration) _state.update { it.copy(loading = false) }
            }
        }
    }

    fun updateSubscription(id: String) = runOperation("update", id) {
        repository.update(id)
        UiText.Resource(R.string.subscription_updated)
    }

    fun updateAll() = runOperation("update-all", "*") {
        repository.updateAll()
        UiText.Resource(R.string.subscription_update_all_success)
    }

    fun remove(id: String, replacement: String = "") = runOperation("remove", id) {
        repository.remove(id, replacement)
        UiText.Resource(R.string.subscription_deleted)
    }

    fun activate(group: CatalogGroupSummary) {
        if (group.type != "subscription" || group.nodeCount <= 0 || group.runtimeTag.isBlank()) return
        if (_state.value.selection.isActive(group.runtimeTag)) return
        runOperation("activate", group.id) {
            val selection = repository.activate(group.runtimeTag)
            _state.update { it.copy(selection = selection) }
            UiText.Resource(R.string.subscription_activated)
        }
    }

    fun activateAll() {
        if (_state.value.selection.mode == SubscriptionSelection.Mode.All) return
        runOperation("activate-all", "*") {
            val selection = repository.activate(null)
            _state.update { it.copy(selection = selection) }
            UiText.Resource(R.string.subscription_activated)
        }
    }

    fun clearNotice() {
        _state.update { it.copy(notice = UiText.Empty, error = UiText.Empty) }
    }

    private fun runOperation(
        operation: String,
        groupId: String,
        action: suspend () -> UiText
    ) {
        if (_state.value.operation.isNotEmpty()) return
        ++refreshGeneration
        refreshJob?.cancel()
        ++selectionGeneration
        selectionJob?.cancel()
        _state.update {
            it.copy(operation = operation, operationGroupId = groupId, loading = false, error = UiText.Empty)
        }
        viewModelScope.launch {
            try {
                val message = action()
                currentCoroutineContext().ensureActive()
                _state.update { it.copy(notice = message, noticeId = it.noticeId + 1) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                _state.update { it.copy(error = error.toUiText(), noticeId = it.noticeId + 1) }
            } finally {
                _state.update { it.copy(operation = "", operationGroupId = "") }
            }
            if (visible) refresh(silent = true)
        }
    }
}
