#!/usr/bin/env python3
"""`check_polymorphic_serial_names.py` 的契约测试。

护栏只在「真的能拦住漏写 @SerialName 的子类」时才有意义，所以这里既断言当前仓库是干净的，
也断言检查器对一份故意写坏的源码会报错——避免它退化成一个恒真的脚本。
"""

from __future__ import annotations

import importlib.util
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location(
    "check_polymorphic_serial_names", ROOT / "scripts/check_polymorphic_serial_names.py"
)
checker = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(checker)


def test_current_tree_has_no_missing_discriminators() -> None:
    assert checker.check() == [], "存在没有写 @SerialName 的持久化多态子类，R8 repackage 会破坏数据兼容"


def test_allowlist_has_no_stale_entries() -> None:
    assert checker.stale_allowlist() == []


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


def _sources(text: str, name: str = "demo/Avatar.kt") -> dict[Path, str]:
    return {Path(name): checker.strip_comments(text)}


def test_missing_serial_name_is_reported() -> None:
    problems = checker.check_sources(_sources(BROKEN))
    assert len(problems) == 1, problems
    assert "Avatar.Dummy" in problems[0]
    assert "demo/Avatar.kt:9" in problems[0]


def test_complete_hierarchy_passes() -> None:
    assert checker.check_sources(_sources(FIXED)) == []


def test_comments_and_strings_do_not_create_false_positives() -> None:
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
    assert checker.check_sources(_sources(text)) == []


def test_only_inheritance_counts_not_property_types() -> None:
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
    assert checker.check_sources(_sources(text)) == []


def test_generic_subclass_and_multiline_supertype_are_detected() -> None:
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
    problems = checker.check_sources(_sources(text))
    assert len(problems) == 2, problems
    assert any("Framed" in problem for problem in problems)
    assert any("Cropped" in problem for problem in problems)
