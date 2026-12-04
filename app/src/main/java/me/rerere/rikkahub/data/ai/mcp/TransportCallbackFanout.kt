package me.rerere.rikkahub.data.ai.mcp

import io.modelcontextprotocol.kotlin.sdk.shared.Transport
import io.modelcontextprotocol.kotlin.sdk.shared.TransportSendOptions
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCMessage
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 让 SDK 与注册表同时收到传输事件。
 *
 * MCP Kotlin SDK 的 `Transport` 只保留一个 `onClose` / `onError` 回调，`Client.connect()`
 * 时 Protocol 会把自己的回调写进去，把注册表先注册的重连回调覆盖掉——断线后状态仍停在 Connected，
 * 只能等下一次手动操作才暴露。这里把回调改成广播：先注册的一方也保留，重连和 SDK 内部清理都能跑。
 *
 * 只做事件转发，不改变连接、发送与关闭语义。
 */
internal class TransportCallbackFanout(private val delegate: Transport) : Transport {
    private val closeHandlers = CopyOnWriteArrayList<() -> Unit>()
    private val errorHandlers = CopyOnWriteArrayList<(Throwable) -> Unit>()

    override suspend fun start() = delegate.start()

    override suspend fun send(message: JSONRPCMessage, options: TransportSendOptions?) =
        delegate.send(message, options)

    override suspend fun close() = delegate.close()

    override fun onClose(block: () -> Unit) {
        closeHandlers += block
        delegate.onClose {
            closeHandlers.toList().forEach { handler -> runCatching(handler) }
        }
    }

    override fun onError(handler: (Throwable) -> Unit) {
        errorHandlers += handler
        delegate.onError { error ->
            errorHandlers.toList().forEach { consumer -> runCatching { consumer(error) } }
        }
    }

    override fun onMessage(block: suspend (JSONRPCMessage) -> Unit) = delegate.onMessage(block)
}
