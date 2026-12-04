package me.rerere.rikkahub.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.rerere.mediagen.model.MediaGenerationTask
import me.rerere.rikkahub.data.model.MediaCreationStatus
import kotlin.math.roundToInt
import kotlin.uuid.Uuid

/**
 * 一条生成任务当前对外可见的进度。
 *
 * [stage] 是粗粒度阶段（复用记录状态），[percent] 是真实百分比：厂商任务里带进度时用厂商的，
 * 下载阶段按已读字节算；拿不到可靠数字时为 null，界面只显示阶段，不编造百分比。
 *
 * [detail] 给多产出场景用，例如 `2/3`，不参与本地化。
 */
data class MediaTaskProgress(
    val stage: MediaCreationStatus,
    val percent: Int? = null,
    val detail: String? = null,
) {
    init {
        require(percent == null || percent in 0..100) { "percent must be within 0..100, was $percent" }
    }
}

/**
 * 进行中任务的进度快照。记录本身仍然以数据库为准（重启后进度消失、状态还在），
 * 这里只保存「下一次轮询/下载推进到哪」这种高频、可丢的瞬时值。
 */
class MediaTaskProgressTracker {
    private val _progress = MutableStateFlow<Map<Uuid, MediaTaskProgress>>(emptyMap())
    val progress: StateFlow<Map<Uuid, MediaTaskProgress>> = _progress.asStateFlow()

    fun report(recordId: Uuid, progress: MediaTaskProgress) {
        _progress.update { it + (recordId to progress) }
    }

    fun clear(recordId: Uuid) {
        _progress.update { it - recordId }
    }

    fun clearAll() {
        _progress.update { emptyMap() }
    }
}

/** 厂商任务里带的进度；没有可靠字段时返回 null。 */
internal fun MediaGenerationTask.progressPercent(): Int? = progressPercentFromMetadata(metadata)

/**
 * 从厂商任务元数据里找进度。各家的字段名不统一（[PROGRESS_KEYS]），也有的嵌一层 `data`，
 * 这里按「先本层、再一层嵌套对象」查找，找到的第一个数字按 0..100 归一：
 * `0..1` 视为比例（0.42 → 42），其余按百分数，四舍五入后夹在 0..100。
 */
internal fun progressPercentFromMetadata(metadata: JsonObject): Int? {
    fun JsonObject.progressValue(): Double? = PROGRESS_KEYS.firstNotNullOfOrNull { key ->
        (this[key] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
    }

    val raw = metadata.progressValue()
        ?: metadata.values.filterIsInstance<JsonObject>().firstNotNullOfOrNull { it.progressValue() }
        ?: return null
    return normalizePercent(raw)
}

internal fun normalizePercent(raw: Double): Int {
    val percent = if (raw <= 1.0) raw * 100 else raw
    return percent.roundToInt().coerceIn(0, 100)
}

/**
 * 下载阶段的整体百分比：第 [index] 个产出下到 [fraction]（0..1），共 [count] 个。
 * 下载完成的 100% 留给「记录已经 SUCCEEDED」，这里最多 99。
 */
internal fun downloadPercent(index: Int, count: Int, fraction: Double): Int {
    if (count <= 0 || index !in 0 until count) return 0
    val overall = (index + fraction.coerceIn(0.0, 1.0)) / count
    return (overall * 100).roundToInt().coerceIn(0, 99)
}

private val PROGRESS_KEYS = listOf(
    "progress",
    "percent",
    "percentage",
    "progress_percent",
    "progressPercent",
)
