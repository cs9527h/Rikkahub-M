"""4.1.1 原生富媒体体验升级源码级契约守卫（补充行为测试）。

行为测试：
- app/src/test/java/me/rerere/rikkahub/data/ai/rm4/Rm4DisplayFormatTest.kt
- app/src/test/java/me/rerere/rikkahub/data/ai/rm4/Rm4ChartSemanticsTest.kt
- app/src/test/java/me/rerere/rikkahub/data/ai/rm4/Rm4RichProtocol411Test.kt
- app/src/androidTest/java/me/rerere/rikkahub/ui/components/rm4/Rm4RichMedia411AcceptanceTest.kt
"""
from __future__ import annotations

import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
APP = ROOT / "app/src/main/java/me/rerere/rikkahub"
RM4 = APP / "data/ai/rm4"
DISPLAY = RM4 / "Rm4DisplayFormat.kt"
SEMANTICS = RM4 / "Rm4ChartSemantics.kt"
PROTOCOL = RM4 / "Rm4RichProtocol.kt"
LAYOUT = RM4 / "Rm4SemanticLayout.kt"
PROMPT = RM4 / "Rm4RichUiPrompt.kt"
RENDERER = APP / "ui/components/rm4/Rm4RichRenderer.kt"
ANDROID_TEST = ROOT / "app/src/androidTest/java/me/rerere/rikkahub/ui/components/rm4/Rm4RichMedia411AcceptanceTest.kt"
WORKFLOW = ROOT / ".github/workflows/daily-build.yml"


def read(path: Path) -> str:
    return path.read_text(encoding="utf-8")


class NativeRichMedia411ContractsTest(unittest.TestCase):
    def test_display_format_covers_unified_number_system(self):
        text = read(DISPLAY)
        for symbol in (
            "fun number(value: Double, digits: Int = 4)",
            "fun fixed(", "fun percent(", "fun percentValue(",
            "fun scientific(", "fun engineering(", "fun siPrefix(",
            "fun localized(", "fun approximate(", "fun quantity(",
            "RoundingMode.HALF_UP", "BigDecimal.valueOf(value)",
        ):
            self.assertIn(symbol, text)
        # 整数直出且不在 1e7 以下使用科学计数法，避免 1195 -> 1.195E3 类回归。
        self.assertIn("value == value.toLong().toDouble()", text)
        renderer = read(RENDERER)
        self.assertIn("Rm4DisplayFormat.percentValue(progress.percent, 1, trim = true)", renderer)
        self.assertIn("Rm4DisplayFormat.number(value)", renderer)

    def test_generic_dual_axis_legend_and_axis_semantics_are_wired(self):
        for path in (SEMANTICS, PROTOCOL, RENDERER):
            self.assertTrue(path.is_file(), path)
        semantics = read(SEMANTICS)
        for symbol in ("enum class Rm4ChartAxisSide", "fun seriesMeta(", "fun axisRange(", "looksLikeExpressionName", "axisLabelWithUnit"):
            self.assertIn(symbol, semantics)
        protocol = read(PROTOCOL)
        self.assertIn("val y2Label: String = \"\"", protocol)
        self.assertIn("val y2Unit: String = \"\"", protocol)
        self.assertIn("val axis: String = \"\"", protocol)
        renderer = read(RENDERER)
        self.assertIn("Rm4ChartSemantics.seriesMeta(block)", renderer)
        self.assertIn("hasSecondaryAxis", renderer)
        self.assertIn("rightYTicks", renderer)
        self.assertIn("Rm4ChartAxisSide.RIGHT", renderer)
        self.assertIn("右轴", semantics)

    def test_shared_parameter_ids_are_validated_and_used_by_state_controller(self):
        protocol = read(PROTOCOL)
        layout = read(LAYOUT)
        renderer = read(RENDERER)
        self.assertIn("val id: String = \"\"", protocol)
        self.assertIn("stateKey", layout)
        self.assertIn("control.stateKey", renderer)
        self.assertIn("stateKeys[name]", renderer)
        self.assertIn("科学公式参数 ID 不合法", protocol)
        self.assertIn("科学绘图参数 ID 不合法", protocol)

    def test_generic_stages_component_and_lightweight_formula_copy(self):
        protocol = read(PROTOCOL)
        renderer = read(RENDERER)
        self.assertIn('"stages"', protocol)
        self.assertIn('"stage"', protocol)
        self.assertIn("阶段式教学组件需要 2-8 个阶段", protocol)
        self.assertIn("private fun RichStages(block: Rm4RichBlock)", renderer)
        self.assertIn("rm4-stages-", renderer)
        # 阶段标题只展示一次（选中标签），内容区使用“阶段 N/M”进度标记与选中状态语义。
        self.assertIn("rm4-stage-content-", renderer)
        self.assertIn("selected = i == index", renderer)
        self.assertNotIn('Text("${index + 1}. ${stage.title}"', renderer)
        # 公式复制保持轻量可点按/长按，同时保留无障碍语义与全屏查看入口。
        self.assertIn("combinedClickable(", renderer)
        self.assertIn("onLongClick = copyLatex", renderer)
        self.assertIn("复制 LaTeX", renderer)
        self.assertNotIn('TextButton(onClick = {\n                val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager\n                manager?.setPrimaryClip(ClipData.newPlainText("LaTeX", latex))\n            }) { Text(rm4UiText("复制 LaTeX", "Copy LaTeX")) }', renderer)

    def test_prompt_documents_new_generic_capabilities_within_budget(self):
        prompt = read(PROMPT)
        m = re.search(r'fun build\(\): String = """(.*?)"""\.trimIndent\(\)', prompt, re.S)
        self.assertIsNotNone(m)
        body = m.group(1).strip()
        self.assertLessEqual(len(body), 5000)
        for token in ('"axis":"left|right"', "y2Label/y2Unit", "id", "stages", "阶段式教学", "不要只写 x/4", "整数"):
            self.assertIn(token, body)
        # 不依赖新的工具调用或二次模型请求。
        self.assertNotIn("function_call", body.lower())

    def test_renderer_composable_copy_is_precomputed_outside_semantics_lambdas(self):
        """semantics { } 不是 @Composable 上下文，rm4UiText 必须提前求值，否则 Compose 编译失败。"""
        renderer = read(RENDERER)
        self.assertNotIn("contentDescription = rm4UiText(", renderer)
        self.assertIn("val copyDescription = rm4UiText(\"复制 LaTeX\", \"Copy LaTeX\")", renderer)
        self.assertIn("contentDescription = copyDescription", renderer)
        self.assertIn("val stagesDescription = rm4UiText(", renderer)
        self.assertIn("val currentStageDescription = rm4UiText(", renderer)
        self.assertIn("contentDescription = stagesDescription", renderer)
        self.assertIn("contentDescription = currentStageDescription", renderer)

    def test_411_instrumentation_is_registered_in_ci_batch(self):
        self.assertTrue(ANDROID_TEST.is_file())
        workflow = read(WORKFLOW)
        self.assertIn("me.rerere.rikkahub.ui.components.rm4.Rm4RichMedia411AcceptanceTest", workflow)
        self.assertGreaterEqual(workflow.count("me.rerere.rikkahub.ui.components.rm4.Rm4RichMedia411AcceptanceTest"), 2)
        # 防止 whitespace 分隔的期望类参数误写成逗号（会被 verify 脚本当成一个不存在的类名，证据门禁必失败）。
        batch_lines = [line for line in workflow.splitlines() if "run_instrumented_test_batch.sh rm4-surface" in line]
        self.assertEqual(1, len(batch_lines))
        batch_line = batch_lines[0]
        expected_part = batch_line.split("'")[2].split()
        class_part = batch_line.split("'")[1].split(",")
        self.assertTrue(all("," not in item for item in expected_part))
        self.assertEqual(class_part, expected_part)
        test_src = read(ANDROID_TEST)
        self.assertIn("48.9%", test_src)
        self.assertIn("右纵轴", test_src)
        self.assertIn("2. 关断", test_src)
        self.assertIn("复制 LaTeX", test_src)
        self.assertIn("rm4-stage-content-teaching", test_src)
        self.assertIn("SemanticsProperties.Selected", test_src)
        # 411 截图必须同步导出公共 Pictures（connectedAndroidTest 卸载会清掉 filesDir，否则 CI artifact 无图可审）。
        self.assertIn("MediaStore.Images.Media.EXTERNAL_CONTENT_URI", test_src)
        self.assertIn('Environment.DIRECTORY_PICTURES + "/RikkaM-RM4"', test_src)
        # 触摸提示与图例共用语义名称“电阻（Ω）”，不得退回旧裸系列名断言。
        ux402 = read(ROOT / "app/src/androidTest/java/me/rerere/rikkahub/ui/components/rm4/Rm4Ux402AcceptanceTest.kt")
        self.assertIn("电阻（Ω） =", ux402)
        self.assertNotIn('onAllNodesWithText("电阻 =", substring = true)', ux402)


if __name__ == "__main__":
    unittest.main()
