package com.fanjv.netproxy.feature.recovery.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.config.ConfigRepository
import com.fanjv.netproxy.core.config.ConfigurationWrites
import com.fanjv.netproxy.core.ui.UiText
import com.fanjv.netproxy.core.ui.toUiText
import com.fanjv.netproxy.feature.recovery.data.ConfigBackup
import com.fanjv.netproxy.feature.recovery.data.ConfigBackupMeta
import com.fanjv.netproxy.feature.recovery.data.ConfigBackupStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class RecoveryUiState(
    val backups: List<ConfigBackupMeta> = emptyList(),
    val pending: ConfigBackup? = null,
    val restoring: Boolean = false,
    val notice: UiText = UiText.Empty,
    val noticeId: Long = 0,
    val noticeIsError: Boolean = false,
)

/** 备份列表与恢复流程；磁盘读写均放在 IO 线程，恢复时重新读取当前 revision，避免覆盖并发修改。 */
internal class RecoveryViewModel(
    private val backupStore: ConfigBackupStore,
    private val configRepository: ConfigRepository,
    private val writes: ConfigurationWrites,
) : ViewModel() {
    private val mutableState = MutableStateFlow(RecoveryUiState())
    val state: StateFlow<RecoveryUiState> = mutableState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val backups = withContext(Dispatchers.IO) { backupStore.list() }
            mutableState.update { it.copy(backups = backups) }
        }
    }

    fun requestRestore(meta: ConfigBackupMeta) {
        if (mutableState.value.restoring) return
        viewModelScope.launch {
            val backup = withContext(Dispatchers.IO) { backupStore.load(meta.id) }
            if (backup == null) {
                val backups = withContext(Dispatchers.IO) { backupStore.list() }
                mutableState.update {
                    it.copy(
                        backups = backups,
                        notice = UiText.Resource(R.string.a_recovery_missing),
                        noticeId = it.noticeId + 1,
                        noticeIsError = true,
                    )
                }
                return@launch
            }
            mutableState.update { it.copy(pending = backup) }
        }
    }

    fun dismissRestore() {
        if (mutableState.value.restoring) return
        mutableState.update { it.copy(pending = null) }
    }

    fun confirmRestore() {
        val backup = mutableState.value.pending ?: return
        if (mutableState.value.restoring) return
        mutableState.update { it.copy(restoring = true) }
        viewModelScope.launch {
            val snapshot = try {
                configRepository.readSnapshot(backup.meta.target)
            } catch (cancelled: CancellationException) {
                mutableState.update { it.copy(restoring = false) }
                throw cancelled
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(
                        restoring = false,
                        notice = error.toUiText(),
                        noticeId = it.noticeId + 1,
                        noticeIsError = true,
                    )
                }
                return@launch
            }
            var failure: Exception? = null
            writes.launch(
                target = backup.meta.target,
                write = {
                    configRepository.restore(backup.meta.target, backup.content, snapshot.revision)
                },
                afterWrite = {
                    val backups = if (failure == null) {
                        withContext(Dispatchers.IO) { backupStore.list() }
                    } else null
                    mutableState.update {
                        if (failure == null) {
                            it.copy(
                                backups = backups ?: it.backups,
                                pending = null,
                                restoring = false,
                                notice = UiText.Resource(R.string.a_recovery_restore_done),
                                noticeId = it.noticeId + 1,
                                noticeIsError = false,
                            )
                        } else {
                            it.copy(
                                restoring = false,
                                notice = failure?.toUiText() ?: UiText.Empty,
                                noticeId = it.noticeId + 1,
                                noticeIsError = true,
                            )
                        }
                    }
                },
                onFailure = { error -> failure = error },
            )
        }
    }

    fun clearNotice() {
        mutableState.update { it.copy(notice = UiText.Empty) }
    }
}
