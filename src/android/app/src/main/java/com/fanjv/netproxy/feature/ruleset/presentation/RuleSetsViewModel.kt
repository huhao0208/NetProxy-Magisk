package com.fanjv.netproxy.feature.ruleset.presentation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.api.ModuleApiException
import com.fanjv.netproxy.core.ui.UiText
import com.fanjv.netproxy.core.ui.toUiText
import com.fanjv.netproxy.feature.ruleset.data.RuleSet
import com.fanjv.netproxy.feature.ruleset.data.RuleSetRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
internal data class RuleSetsUiState(
    val items: List<RuleSet> = emptyList(),
    val loading: Boolean = false,
    val updating: String? = null,
    val updatingAll: Boolean = false,
    val loadError: UiText = UiText.Empty,
    val notice: UiText = UiText.Empty,
    val noticeId: Long = 0,
    val noticeIsError: Boolean = false,
) {
    val isUpdating: Boolean get() = updatingAll || updating != null
}

/** 手动读取与刷新规则集；列表只在进入页面、点击刷新或更新完成后读取。 */
internal class RuleSetsViewModel(
    private val repository: RuleSetRepository,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(RuleSetsUiState())
    val state: StateFlow<RuleSetsUiState> = mutableState.asStateFlow()
    private var loadJob: Job? = null

    fun refresh() {
        if (mutableState.value.isUpdating) return
        loadJob?.cancel()
        mutableState.update { it.copy(loading = true, loadError = UiText.Empty) }
        loadJob = viewModelScope.launch {
            try {
                val items = repository.list()
                mutableState.update {
                    it.copy(items = items, loading = false, loadError = UiText.Empty)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val message = error.ruleSetText()
                mutableState.update {
                    // 空列表时由页面错误卡片直接展示原因，不再重复弹出相同内容的 Snackbar。
                    val showNotice = it.items.isNotEmpty()
                    it.copy(
                        loading = false,
                        loadError = message,
                        notice = if (showNotice) message else it.notice,
                        noticeId = if (showNotice) it.noticeId + 1 else it.noticeId,
                        noticeIsError = if (showNotice) true else it.noticeIsError,
                    )
                }
            }
        }
    }

    fun update(name: String) = runUpdate(name, all = false)

    fun updateAll() = runUpdate(target = null, all = true)

    private fun runUpdate(target: String?, all: Boolean) {
        if (mutableState.value.isUpdating) return
        loadJob?.cancel()
        mutableState.update {
            it.copy(
                updating = if (all) null else target,
                updatingAll = all,
                loadError = UiText.Empty,
            )
        }
        viewModelScope.launch {
            var failure: UiText? = null
            try {
                if (all) repository.updateAll() else repository.update(requireNotNull(target))
            } catch (cancelled: CancellationException) {
                mutableState.update { it.copy(updating = null, updatingAll = false) }
                throw cancelled
            } catch (error: Exception) {
                failure = error.ruleSetText()
            }
            val refreshed = try {
                repository.list()
            } catch (cancelled: CancellationException) {
                mutableState.update { it.copy(updating = null, updatingAll = false) }
                throw cancelled
            } catch (_: Exception) {
                null
            }
            val notice = failure ?: UiText.Resource(
                if (all) R.string.rulesets_updated_all else R.string.rulesets_updated
            )
            mutableState.update { current ->
                current.copy(
                    items = refreshed ?: current.items,
                    loading = false,
                    updating = null,
                    updatingAll = false,
                    loadError = if (refreshed == null && current.items.isEmpty() && failure != null) {
                        failure
                    } else {
                        UiText.Empty
                    },
                    notice = notice,
                    noticeId = current.noticeId + 1,
                    noticeIsError = failure != null,
                )
            }
        }
    }

    fun clearNotice() {
        mutableState.update { it.copy(notice = UiText.Empty) }
    }

    private fun Throwable.ruleSetText(): UiText =
        when ((this as? ModuleApiException)?.resultCode) {
            "ruleset.unavailable" -> UiText.Resource(R.string.rulesets_unavailable)
            "ruleset.not_found" -> UiText.Resource(R.string.rulesets_not_found)
            "ruleset.update_failed" -> UiText.Resource(R.string.rulesets_update_failed)
            "api.not_found" -> UiText.Resource(R.string.rulesets_backend_outdated)
            else -> toUiText()
        }
}
