package me.rerere.rikkahub.data.feedback

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * 「我的反馈」本地索引的编解码。
 *
 * 只存编号 + 查询凭证 + 摘要（分类、正文开头、提交时间、保留期），不存正文全文也不存截图：
 * 正文在服务端，凭证是唯一的读入口。
 * 纯函数，JVM 单测直接覆盖往返与脏数据兜底。
 */
internal object FeedbackEntriesCodec {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(MyFeedbackEntry.serializer())

    fun encode(entries: List<MyFeedbackEntry>): String =
        json.encodeToString(serializer, entries)

    fun decode(raw: String?): List<MyFeedbackEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        // 盘上数据坏掉时退回空列表：本地索引只是索引，丢掉最多让「我的」变空，
        // 但绝不能因为一条损坏记录让整个页面刷不出来。
        return runCatching { json.decodeFromString(serializer, raw) }.getOrElse { emptyList() }
    }
}

/**
 * 我的反馈本地存储（#695）。
 *
 * 用模块自己的 DataStore 文件（`feedback.preferences_pb`），键统一 `feedback_` 前缀，
 * 不接入整份 Settings：设置那份要跟着备份/迁移走，`query_token` 跟着备份跑出去反而不是好事。
 *
 * **凭证绝不写日志**：这个类不打印 [MyFeedbackEntry.queryToken]，也不把凭证拼进任何异常消息。
 */
class FeedbackLocalStore internal constructor(
    private val dataStore: DataStore<Preferences>,
) {
    /** 本机提交过的反馈，新的在前。 */
    val entries: Flow<List<MyFeedbackEntry>> = dataStore.data.map { preferences ->
        FeedbackEntriesCodec.decode(preferences[KEY_MY_ENTRIES])
    }

    /** 当前快照，非 Flow 场景（比如提交成功后回写）用。 */
    suspend fun current(): List<MyFeedbackEntry> = entries.first()

    /** 写回一条记录。同一个编号只保留一份。 */
    suspend fun add(entry: MyFeedbackEntry) {
        dataStore.edit { preferences ->
            val existing = FeedbackEntriesCodec.decode(preferences[KEY_MY_ENTRIES])
            val updated = (listOf(entry) + existing.filterNot { it.publicId == entry.publicId })
                .sortedByDescending { it.submittedAt }
            preferences[KEY_MY_ENTRIES] = FeedbackEntriesCodec.encode(updated)
        }
    }

    /** 用户删掉服务端那条反馈后，本地索引也一起清掉。 */
    suspend fun remove(publicId: String) {
        dataStore.edit { preferences ->
            val existing = FeedbackEntriesCodec.decode(preferences[KEY_MY_ENTRIES])
            preferences[KEY_MY_ENTRIES] =
                FeedbackEntriesCodec.encode(existing.filterNot { it.publicId == publicId })
        }
    }

    suspend fun clear() {
        dataStore.edit { preferences -> preferences.remove(KEY_MY_ENTRIES) }
    }

    companion object {
        /** 文件与键前缀固定 `feedback_`，和 `data/datastore` 的 Settings 文件区分开。 */
        private const val STORE_NAME = "feedback"
        internal val KEY_MY_ENTRIES = stringPreferencesKey("feedback_my_entries")

        @Volatile
        private var store: DataStore<Preferences>? = null

        /** 进程内单例：同一个文件只能存在一个 DataStore 实例，重复创建会抛异常。 */
        fun create(context: Context): FeedbackLocalStore {
            val dataStore = store ?: synchronized(this) {
                store ?: PreferenceDataStoreFactory.create(
                    produceFile = {
                        context.applicationContext.preferencesDataStoreFile(STORE_NAME)
                    },
                ).also { store = it }
            }
            return FeedbackLocalStore(dataStore)
        }
    }
}
