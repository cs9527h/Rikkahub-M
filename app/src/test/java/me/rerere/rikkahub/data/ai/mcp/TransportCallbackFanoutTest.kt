package me.rerere.rikkahub.data.ai.mcp

import io.modelcontextprotocol.kotlin.sdk.shared.Transport
import io.modelcontextprotocol.kotlin.sdk.shared.TransportSendOptions
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCMessage
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCNotification
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.IOException

/**
 * SDK 的 `Client.connect()` 会写 `onClose` / `onError`，覆盖先注册的回调。
 * 重连依赖注册表先注册的那份，所以用广播层把 SDK 的行为一起留住。
 */
class TransportCallbackFanoutTest {
    @Test
    fun `handlers registered before and after connect both receive close`() = runBlocking {
        val delegate = RecordingTransport()
        val fanout = TransportCallbackFanout(delegate)

        var reconnecting = 0
        var sdkCleanup = 0
        fanout.onClose { reconnecting++ }
        // 模拟 SDK 在 connect() 期间注册自己的回调
        fanout.onClose { sdkCleanup++ }

        delegate.fireClose()

        assertEquals(1, reconnecting)
        assertEquals(1, sdkCleanup)
    }

    @Test
    fun `handlers registered before and after connect both receive errors`() = runBlocking {
        val delegate = RecordingTransport()
        val fanout = TransportCallbackFanout(delegate)

        var reconnectError: Throwable? = null
        var sdkError: Throwable? = null
        fanout.onError { reconnectError = it }
        fanout.onError { sdkError = it }

        val failure = IOException("socket closed")
        delegate.fireError(failure)

        assertSame(failure, reconnectError)
        assertSame(failure, sdkError)
    }

    @Test
    fun `messages still go straight to the single SDK consumer`() = runBlocking {
        val delegate = RecordingTransport()
        val fanout = TransportCallbackFanout(delegate)
        var delivered: JSONRPCMessage? = null

        fanout.onMessage { delivered = it }
        delegate.fireMessage(message = JSONRPCNotification(method = "x"))

        assertEquals("x", (delivered as? JSONRPCNotification)?.method)
    }

    private class RecordingTransport : Transport {
        private var onCloseHandler: (() -> Unit)? = null
        private var onErrorHandler: ((Throwable) -> Unit)? = null
        private var onMessageHandler: (suspend (JSONRPCMessage) -> Unit)? = null

        override suspend fun start() = Unit
        override suspend fun send(message: JSONRPCMessage, options: TransportSendOptions?) = Unit
        override suspend fun close() = Unit

        override fun onClose(block: () -> Unit) {
            onCloseHandler = block
        }

        override fun onError(handler: (Throwable) -> Unit) {
            onErrorHandler = handler
        }

        override fun onMessage(block: suspend (JSONRPCMessage) -> Unit) {
            onMessageHandler = block
        }

        fun fireClose() = onCloseHandler?.invoke()
        fun fireError(error: Throwable) = onErrorHandler?.invoke(error)
        suspend fun fireMessage(message: JSONRPCMessage) = onMessageHandler?.invoke(message)
    }
}
