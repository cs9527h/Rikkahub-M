package me.rerere.rikkahub.data.feedback

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 「我的反馈」本地索引。
 *
 * 这里只存**自己提交过**的编号、查询凭证与摘要：凭证只在本机应用私有目录里，
 * 用来向服务端证明「这条反馈是我的」。删掉本地记录不会删服务端数据，
 * 因此删除入口在详情页里，仍然带凭证走服务端接口。
 */
@Serializable
data class MyFeedback(
    val publicId: String,
    val token: String,
    val category: String,
    val summary: String,
    val createdAt: String,
    val status: String = "open",
)

object MyFeedbackStore {
    private const val PREFS = "my_feedback"
    private const val KEY = "records"
    private const val MAX_RECORDS = 50

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun load(context: Context): List<MyFeedback> {
        val raw = prefs(context).getString(KEY, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<MyFeedback>>(raw) }.getOrDefault(emptyList())
    }

    fun save(context: Context, records: List<MyFeedback>) {
        prefs(context).edit { putString(KEY, json.encodeToString(records.take(MAX_RECORDS))) }
    }

    fun add(context: Context, record: MyFeedback): List<MyFeedback> =
        upsert(load(context), record).also { save(context, it) }

    fun updateStatus(context: Context, publicId: String, status: String): List<MyFeedback> =
        load(context)
            .map { if (it.publicId == publicId) it.copy(status = status) else it }
            .also { save(context, it) }

    fun remove(context: Context, publicId: String): List<MyFeedback> =
        without(load(context), publicId).also { save(context, it) }

    fun find(context: Context, publicId: String): MyFeedback? =
        load(context).firstOrNull { it.publicId == publicId }

    /** 按编号去重、新记录在前、最多 50 条——纯函数，JVM 单测直接跑。 */
    fun upsert(records: List<MyFeedback>, record: MyFeedback): List<MyFeedback> =
        (listOf(record) + records.filterNot { it.publicId == record.publicId }).take(MAX_RECORDS)

    fun without(records: List<MyFeedback>, publicId: String): List<MyFeedback> =
        records.filterNot { it.publicId == publicId }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
