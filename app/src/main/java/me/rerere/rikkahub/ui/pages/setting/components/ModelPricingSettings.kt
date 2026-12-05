package me.rerere.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import me.rerere.ai.provider.Currency
import me.rerere.ai.provider.ModelPricing
import me.rerere.rikkahub.ui.theme.RmSpace
import kotlin.uuid.Uuid

/**
 * 模型价格编辑：每百万 Token 的输入/缓存读/缓存写/输出/推理单价 + 币种。
 *
 * 只影响统计页的费用估算，不参与请求；四项全 0 视为未配置，费用显示为「未知」而不是 0。
 */
@Composable
fun ModelPricingSettings(
    modelId: Uuid,
    pricing: ModelPricing?,
    onChange: (ModelPricing) -> Unit,
) {
    // 切换模型时重建输入框，避免把上一个模型的价格文本留在框里
    key(modelId) {
        PricingBody(pricing = pricing ?: ModelPricing(), onChange = onChange)
    }
}

@Composable
private fun PricingBody(
    pricing: ModelPricing,
    onChange: (ModelPricing) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value)) {
        Text("费用（可选）", style = MaterialTheme.typography.titleMedium)
        Text(
            "每百万 Token 的单价，仅用于统计页估算；不会改变请求内容。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PriceField(
            label = "输入（未命中缓存）",
            value = pricing.inputPerMillion,
            onValue = { onChange(pricing.copy(inputPerMillion = it)) },
        )
        PriceField(
            label = "缓存读取",
            value = pricing.cacheReadPerMillion,
            onValue = { onChange(pricing.copy(cacheReadPerMillion = it)) },
        )
        PriceField(
            label = "缓存写入",
            value = pricing.cacheWritePerMillion,
            onValue = { onChange(pricing.copy(cacheWritePerMillion = it)) },
        )
        PriceField(
            label = "输出（不含推理）",
            value = pricing.outputPerMillion,
            onValue = { onChange(pricing.copy(outputPerMillion = it)) },
        )
        PriceField(
            label = "推理（思考）Token",
            value = pricing.reasoningPerMillion,
            onValue = { onChange(pricing.copy(reasoningPerMillion = it)) },
        )
        Text(
            "推理 Token 已含在输出里，这里只决定它按什么单价算；留空则按输出价。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("币种", style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            Currency.entries.forEachIndexed { index, currency ->
                SegmentedButton(
                    selected = pricing.currency == currency,
                    onClick = { onChange(pricing.copy(currency = currency)) },
                    shape = SegmentedButtonDefaults.itemShape(index, Currency.entries.size),
                ) {
                    Text("${currency.code} ${currency.symbol}")
                }
            }
        }
        if (!pricing.isConfigured) {
            Text(
                "全部填 0 视为未配置，统计页不会为该模型估算费用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PriceField(
    label: String,
    value: Double,
    onValue: (Double) -> Unit,
) {
    var text by remember { mutableStateOf(value.toEditableText()) }
    OutlinedTextField(
        value = text,
        onValueChange = { input ->
            // 允许中途出现 ""、"0." 这类不能直接 toDouble 的输入
            if (input.isEmpty() || input.matches(Regex("^\\d{0,9}(\\.\\d{0,6})?$"))) {
                text = input
                if (input.isEmpty()) {
                    onValue(0.0)
                } else {
                    input.toDoubleOrNull()?.let(onValue)
                }
            }
        },
        label = { Text(label) },
        suffix = { Text("/ 1M") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun Double.toEditableText(): String =
    if (this <= 0.0) "" else {
        val asInt = toInt()
        if (asInt.toDouble() == this) asInt.toString() else toString()
    }
