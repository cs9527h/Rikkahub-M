package me.rerere.ai.provider.mock

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.rerere.ai.ui.StreamChunk
import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * RM-031 的模拟服务。
 *
 * 仓库里的 OkHttp 是 5.x，本地没有可靠的 mockwebserver 版本（见
 * `FinalHttpRequestSerializationTest` 的说明），所以这里用**应用层拦截器**接管整个请求：
 * 不建连接、不联网，但拿到的是 OkHttp 真正发出去的那个 [Request]（请求体已序列化），
 * 返回的也是真正的 [Response]，因此 `okhttp3.sse` 的事件读取器、`streamFailure` 的
 * 状态码分类、`eventSource.cancel()` 的取消传播走的都是生产代码，没有替身。
 *
 * 与 [me.rerere.ai.provider.FinalHttpRequestSerializationTest] 的区别：那边只记录请求后
 * 直接抛异常（因为当时目标只是请求体），这里要能返回 200/4xx/5xx、SSE 事件流和「长时间
 * 不结束的连接」，才能覆盖流式解码、错误分类与取消。
 */
internal val EVENT_STREAM_TYPE = "text/event-stream".toMediaType()
internal val JSON_TYPE = "application/json".toMediaType()

/** 一次被拦截到的请求：断言协议字段映射用 */
internal class RecordedExchange(
    val url: String,
    val method: String,
    val headers: Map<String, List<String>>,
    val body: String,
)

/**
 * 脚本化响应。
 *
 * - [failure] 不为 null 时在拦截器里直接抛，模拟连接层失败（超时、DNS、断流）；
 * - [body] 每次请求调用一次，用 [Call] 可以知道客户端是否已经取消。
 */
private fun String.withEventStreamTerminator(): String = when {
    endsWith("\n\n") -> this
    endsWith("\n") -> this + "\n"
    else -> this + "\n\n"
}

internal class ScriptedResponse(
    val code: Int = 200,
    val message: String = "OK",
    val headers: List<Pair<String, String>> = emptyList(),
    val failure: Throwable? = null,
    val body: (Call) -> ResponseBody = { "".toResponseBody(EVENT_STREAM_TYPE) },
) {
    companion object {
        /** 200 + text/event-stream，正文是完整的 SSE 文本 */
        fun sse(
            text: String,
            code: Int = 200,
            headers: List<Pair<String, String>> = emptyList(),
        ): ScriptedResponse = ScriptedResponse(
            code = code,
            headers = headers,
            // SSE 只在遇到空行时派发一个事件；正文若以单个换行结尾，最后一个事件会在
            // 流结束时被丢弃（okhttp 的 EventSource 不会 flush 半截事件），于是
            // “终止事件 / 最后一个 data 行”这类断言会看到空列表。补齐结束空行。
            body = { text.withEventStreamTerminator().toResponseBody(EVENT_STREAM_TYPE) },
        )

        /** 任意 JSON 正文（错误体、非流式响应） */
        fun json(
            text: String,
            code: Int = 200,
            headers: List<Pair<String, String>> = emptyList(),
        ): ScriptedResponse = ScriptedResponse(
            code = code,
            headers = headers,
            body = { text.toResponseBody(JSON_TYPE) },
        )

        /** 任意正文与 Content-Type：用来模拟网关返回的 HTML/纯文本错误页 */
        fun text(
            text: String,
            code: Int = 200,
            contentType: String = "text/event-stream",
            headers: List<Pair<String, String>> = emptyList(),
        ): ScriptedResponse = ScriptedResponse(
            code = code,
            headers = headers,
            body = { text.toResponseBody(contentType.toMediaType()) },
        )

        /** 连接层失败：拦截器直接抛，客户端看不到任何响应 */
        fun failing(error: Throwable): ScriptedResponse = ScriptedResponse(failure = error)

        /** 先下发一条事件，然后把连接挂住，直到客户端取消（用来验证取消传播） */
        fun stalled(firstEvent: String): ScriptedResponse =
            ScriptedResponse(body = { call -> stalledBody(call, firstEvent) })
    }
}

private const val STALL_LIMIT_NANOS = 20_000_000_000L

/**
 * 只吐一条事件、之后一直阻塞的正文。
 *
 * 阻塞而不是直接抛错，是为了让「取消」成为唯一能结束它的路径：客户端调用
 * `eventSource.cancel()` 后 [Call.isCanceled] 立刻为真，读取线程随即退出。
 * 万一取消没有传播到 OkHttp（这正是要测的东西），20 秒后自己失败，不会把 CI 挂死。
 */
private fun stalledBody(call: Call, firstEvent: String): ResponseBody {
    val source = object : Source {
        private var served = false

        override fun timeout(): Timeout = Timeout.NONE

        override fun close() = Unit

        override fun read(sink: Buffer, byteCount: Long): Long {
            if (!served) {
                served = true
                sink.writeUtf8(firstEvent)
                return firstEvent.toByteArray(Charsets.UTF_8).size.toLong()
            }
            val deadline = System.nanoTime() + STALL_LIMIT_NANOS
            while (!call.isCanceled()) {
                if (System.nanoTime() > deadline) {
                    throw IOException("stalled mock body timed out")
                }
                Thread.sleep(10)
            }
            // 客户端取消：抛 OkHttp 约定的取消异常文本「Canceled」，而不是自造的
            // "stream canceled by client"。两者都是 IOException，区别在语义——
            // 调用方/日志按 "Canceled" 识别为用户取消，不是服务端断流。
            throw IOException("Canceled")
        }
    }
    return source.buffer().asResponseBody(EVENT_STREAM_TYPE)
}

internal class MockProviderGateway {
    private val pending = java.util.concurrent.atomic.AtomicReference<ScriptedResponse?>(null)

    val recorded = CopyOnWriteArrayList<RecordedExchange>()

    /** 最近一次请求对应的 [Call]，取消用例靠它判断取消有没有传到 OkHttp */
    @Volatile
    var lastCall: Call? = null
        private set

    private val interceptor = object : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val script = pending.get() ?: error("mock 没有配置响应：先调用 respond()")
            lastCall = chain.call()
            recorded += RecordedExchange(
                url = request.url.toString(),
                method = request.method,
                headers = request.headers.toMultimap(),
                body = request.bodyText(),
            )
            script.failure?.let { throw it }
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(script.code)
                .message(script.message)
                .apply { script.headers.forEach { (name, value) -> addHeader(name, value) } }
                .body(script.body(chain.call()))
                .build()
        }
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(interceptor)
        .build()

    fun respond(script: ScriptedResponse) {
        pending.set(script)
    }

    fun lastExchange(): RecordedExchange = recorded.last()

    fun lastBody(): String = lastExchange().body
}

private fun Request.bodyText(): String {
    val payload = body ?: return ""
    val sink = Buffer()
    payload.writeTo(sink)
    return sink.readUtf8()
}

/**
 * 跑完一条流并收集全部事件。
 *
 * [timeoutMillis] 是硬上限：SSE 用例里如果流没有正常收尾（例如 `[DONE]` 之后没有关闭），
 * 这里会以超时失败，而不是把测试进程挂在 CI 上。
 */
internal fun Flow<StreamChunk>.collectChunks(timeoutMillis: Long = 10_000): List<StreamChunk> =
    runBlocking { withTimeout(timeoutMillis) { this@collectChunks.toList() } }
