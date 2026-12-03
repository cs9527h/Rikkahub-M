package me.rerere.rikkahub.data.ai.mcp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlin.uuid.Uuid

internal class McpStatusStore {
    private val _status = MutableStateFlow<Map<Uuid, McpStatus>>(emptyMap())
    val status: StateFlow<Map<Uuid, McpStatus>> = _status.asStateFlow()

    fun get(configId: Uuid): Flow<McpStatus> =
        status.map { it[configId] ?: McpStatus.Idle }.distinctUntilChanged()

    fun update(configId: Uuid, status: McpStatus) {
        _status.update { current -> current + (configId to status) }
    }

    /** Pull-to-refresh has a UI-owned coroutine. Cancellation must not strand its progress state. */
    suspend fun withSyncFeedback(configId: Uuid, isCurrent: () -> Boolean, sync: suspend () -> Unit) {
        if (!isCurrent()) return
        val previous = _status.getAndUpdate { it + (configId to McpStatus.Connecting) }[configId]
        try {
            sync()
        } catch (cancelled: CancellationException) {
            _status.update { current ->
                when {
                    !isCurrent() || current[configId] != McpStatus.Connecting -> current
                    previous == null -> current - configId
                    else -> current + (configId to previous)
                }
            }
            throw cancelled
        }
    }

    fun remove(configId: Uuid) {
        _status.update { current -> current - configId }
    }
}
