package me.rerere.rikkahub.data.ai.transformers

import android.content.Context
import android.os.BatteryManager
import android.os.Build
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toInstant
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.model.Assistant
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.Temporal
import java.util.Locale
import java.util.TimeZone
import kotlin.time.toJavaInstant

data class PlaceholderCtx(
    val context: Context,
    val settingsStore: SettingsStore,
    val model: Model,
    val assistant: Assistant,
    /**
     * 这条消息按哪一天渲染。取消息自己的发送时间，不取当前时间：
     * 历史消息不能因为跨天被重新渲染，否则整段历史前缀都会变，提示词缓存随之失效。
     */
    val date: LocalDate,
)

interface PlaceholderProvider {
    val placeholders: Map<String, PlaceholderInfo>
}

data class PlaceholderInfo(
    val displayName: @Composable () -> Unit,
    val resolver: (PlaceholderCtx) -> String
)

class PlaceholderBuilder {
    private val placeholders = mutableMapOf<String, PlaceholderInfo>()

    fun placeholder(
        key: String,
        displayName: @Composable () -> Unit,
        resolver: (PlaceholderCtx) -> String
    ) {
        placeholders[key] = PlaceholderInfo(displayName, resolver)
    }

    fun build(): Map<String, PlaceholderInfo> = placeholders.toMap()
}

fun buildPlaceholders(block: PlaceholderBuilder.() -> Unit): Map<String, PlaceholderInfo> {
    return PlaceholderBuilder().apply(block).build()
}

object DefaultPlaceholderProvider : PlaceholderProvider {
    override val placeholders: Map<String, PlaceholderInfo> = buildPlaceholders {
        placeholder("cur_date", { Text(stringResource(R.string.placeholder_current_date)) }) {
            it.date.toDateString()
        }

        placeholder("model_id", { Text(stringResource(R.string.placeholder_model_id)) }) {
            it.model.modelId
        }

        placeholder("model_name", { Text(stringResource(R.string.placeholder_model_name)) }) {
            it.model.displayName
        }

        placeholder("locale", { Text(stringResource(R.string.placeholder_locale)) }) {
            Locale.getDefault().displayName
        }

        placeholder("timezone", { Text(stringResource(R.string.placeholder_timezone)) }) {
            TimeZone.getDefault().displayName
        }

        placeholder("system_version", { Text(stringResource(R.string.placeholder_system_version)) }) {
            "Android SDK v${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE})"
        }

        placeholder("device_info", { Text(stringResource(R.string.placeholder_device_info)) }) {
            "${Build.BRAND} ${Build.MODEL}"
        }

        placeholder("battery_level", { Text(stringResource(R.string.placeholder_battery_level)) }) {
            it.context.batteryLevel().toString()
        }

        placeholder("nickname", { Text(stringResource(R.string.placeholder_nickname)) }) {
            it.settingsStore.settingsFlow.value.displaySetting.userNickname.ifBlank { "user" }
        }

        placeholder("char", { Text(stringResource(R.string.placeholder_char)) }) {
            it.assistant.name.ifBlank { "assistant" }
        }

        placeholder("user", { Text(stringResource(R.string.placeholder_user)) }) {
            it.settingsStore.settingsFlow.value.displaySetting.userNickname.ifBlank { "user" }
        }
    }

    private fun Temporal.toDateString() = DateTimeFormatter
        .ofLocalizedDate(FormatStyle.MEDIUM)
        .withLocale(Locale.getDefault())
        .format(this)

    private fun Context.batteryLevel(): Int {
        val batteryManager = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }
}

object PlaceholderTransformer : InputMessageTransformer, KoinComponent {
    private val defaultProvider = DefaultPlaceholderProvider

    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        val settingsStore = get<SettingsStore>()
        return messages.map { message ->
            message.copy(
                parts = message.parts.map { part ->
                    if (part is UIMessagePart.Text) {
                        val messageCtx = PlaceholderCtx(
                            context = ctx.context,
                            settingsStore = settingsStore,
                            model = ctx.model,
                            assistant = ctx.assistant,
                            date = placeholderDate(message.createdAt),
                        )
                        part.copy(
                            text = applyPlaceholders(
                                text = part.text,
                                ctx = messageCtx,
                                placeholders = defaultProvider.placeholders,
                            )
                        )
                    } else {
                        part
                    }
                }
            )
        }
    }
}

/** 消息按哪天渲染：与 TemplateTransformer 一样取消息自己的发送时间，不取当前时间 */
internal fun placeholderDate(
    createdAt: LocalDateTime,
    zone: kotlinx.datetime.TimeZone = kotlinx.datetime.TimeZone.currentSystemDefault(),
): LocalDate = createdAt.toInstant(zone).toJavaInstant().atZone(ZoneId.of(zone.id)).toLocalDate()

/**
 * 替换文本里出现的占位符。
 *
 * 只解析真正出现在文本里的键：电量这类要读系统服务的占位符没必要每条消息都查一遍，
 * 也让「没写占位符就不该有副作用」可以被用例断言。
 */
internal fun applyPlaceholders(
    text: String,
    ctx: PlaceholderCtx,
    placeholders: Map<String, PlaceholderInfo>,
): String {
    var result = text
    placeholders.forEach { (key, placeholderInfo) ->
        val doubleBraced = "{{$key}}"
        val singleBraced = "{$key}"
        if (!result.contains(doubleBraced, ignoreCase = true) && !result.contains(singleBraced, ignoreCase = true)) {
            return@forEach
        }
        val value = placeholderInfo.resolver(ctx)
        result = result
            .replace(oldValue = doubleBraced, newValue = value, ignoreCase = true)
            .replace(oldValue = singleBraced, newValue = value, ignoreCase = true)
    }
    return result
}
