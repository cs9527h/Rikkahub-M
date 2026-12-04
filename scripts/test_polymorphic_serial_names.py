#!/usr/bin/env python3
"""`check_polymorphic_serial_names.py` 的契约测试。

护栏只在「真的能拦住漏写 @SerialName 的子类」时才有意义，所以这里既断言当前仓库是干净的，
也断言检查器对一份故意写坏的源码会报错——避免它退化成一个恒真的脚本。

写成 `unittest.TestCase`：`release.yml` 的 `unittest discover` 与本地 `pytest scripts` 都能跑。
"""

from __future__ import annotations

import importlib.util
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location(
    "check_polymorphic_serial_names", ROOT / "scripts" / "check_polymorphic_serial_names.py"
)
checker = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(checker)

BROKEN = """
package demo

import kotlinx.serialization.Serializable

@Serializable
sealed class Avatar {
    @Serializable
    data object Dummy : Avatar()

    @Serializable
    @SerialName("demo.Avatar.Emoji")
    data class Emoji(val content: String) : Avatar()
}
"""

FIXED = """
package demo

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName

@Serializable
sealed class Avatar {
    @Serializable
    @SerialName("demo.Avatar.Dummy")
    data object Dummy : Avatar()

    @Serializable
    @SerialName("demo.Avatar.Emoji")
    data class Emoji(val content: String) : Avatar()
}
"""


def sources(text: str, name: str = "demo/Avatar.kt") -> dict[Path, str]:
    return {Path(name): checker.strip_comments(text)}


class PolymorphicSerialNameGuardTest(unittest.TestCase):
    def test_current_tree_has_no_missing_discriminators(self) -> None:
        self.assertEqual(
            checker.check(),
            [],
            "存在没有写 @SerialName 的持久化多态子类，R8 repackage 会破坏数据兼容",
        )

    def test_allowlist_has_no_stale_entries(self) -> None:
        self.assertEqual(checker.stale_allowlist(), [])

    def test_missing_serial_name_is_reported(self) -> None:
        problems = checker.check_sources(sources(BROKEN))
        self.assertEqual(len(problems), 1, problems)
        self.assertIn("Avatar.Dummy", problems[0])
        self.assertIn("demo/Avatar.kt:9", problems[0])

    def test_complete_hierarchy_passes(self) -> None:
        self.assertEqual(checker.check_sources(sources(FIXED)), [])

    def test_comments_and_strings_do_not_create_false_positives(self) -> None:
        text = """
package demo

import kotlinx.serialization.Serializable

// 示例：data class Ghost : Avatar()
/** 块注释里的 class Phantom : Avatar() 不能被当成声明 */
@Serializable
sealed class Avatar {
    @Serializable
    @SerialName("demo.Avatar.Dummy")
    data object Dummy : Avatar()

    val note: String = "class Fake : Avatar()"

    // data class Hidden : Avatar()
    @Serializable
    @SerialName("demo.Avatar.Emoji")
    data class Emoji(val content: String) : Avatar()
}
"""
        self.assertEqual(checker.check_sources(sources(text)), [])

    def test_property_types_are_not_inheritance(self) -> None:
        text = """
package demo

import kotlinx.serialization.Serializable

@Serializable
sealed class Avatar {
    @Serializable
    @SerialName("demo.Avatar.Dummy")
    data object Dummy : Avatar()
}

@Serializable
data class Holder(val avatar: Avatar = Avatar.Dummy, val other: Avatar? = null)
"""
        self.assertEqual(checker.check_sources(sources(text)), [])

    def test_generic_subclass_and_multiline_supertype_are_detected(self) -> None:
        text = """
package demo

import kotlinx.serialization.Serializable

@Serializable
sealed class Avatar

@Serializable
data class Framed<T>(
    val inner: T? = null,
) : Avatar()

@Serializable
data class Cropped(
    val height: Int = 0,
    val width: Int = 0,
) : Avatar()
"""
        problems = checker.check_sources(sources(text))
        self.assertEqual(len(problems), 2, problems)
        self.assertTrue(any("Framed" in problem for problem in problems))
        self.assertTrue(any("Cropped" in problem for problem in problems))

    def test_allowlisted_hierarchy_is_skipped_with_a_reason(self) -> None:
        original = dict(checker.ALLOWED_WITHOUT_SERIAL_NAME)
        checker.ALLOWED_WITHOUT_SERIAL_NAME["Avatar"] = "故意豁免的用例"
        try:
            self.assertEqual(checker.check_sources(sources(BROKEN)), [])
        finally:
            checker.ALLOWED_WITHOUT_SERIAL_NAME.clear()
            checker.ALLOWED_WITHOUT_SERIAL_NAME.update(original)


if __name__ == "__main__":
    unittest.main()
