"""RM-061 源码清单脚本的契约测试。

清单是审计证据，错了会让人误判「哪个文件没人用」，所以这里只锁几条会直接改变结论的行为：

- 只认列 0 的顶层声明，缩进的成员不算（否则每个类都会把方法算成顶层声明）；
- 测试匹配只看命名约定，测试正文里提到某个通用类型名不算该文件有测试；
- 反向引用计数不把自己算进去；
- Markdown 同一输入必得同一输出，且包含每个文件；
- `--check` 在缺行时失败，在完整时通过。
"""
from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts" / "ci"))

import source_inventory as inventory  # noqa: E402


def write(root: Path, relative: str, content: str) -> None:
    path = root / relative
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")


class SourceInventoryTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        write(
            self.root,
            "demo/src/main/java/a/Foo.kt",
            "package a\n\nclass Foo\nfun bar() = 1\ninternal val moduleValue = 2\n\n"
            "class Outer {\n    fun member() = 3\n}\n",
        )
        write(self.root, "demo/src/main/java/a/User.kt", "package a\n\nfun useFoo(foo: Foo) = foo\n")
        write(self.root, "demo/src/main/java/a/Orphan.kt", "package a\n\nclass Orphan\n")
        write(self.root, "demo/src/main/java/a/Consumer.kt", "package a\n\nfun consume() = useFoo(Foo())\n")
        write(self.root, "demo/src/test/java/a/FooTest.kt", "package a\n\nclass FooTest {\n    fun fixture() = Orphan()\n}\n")
        write(self.root, "demo/src/test/java/a/UnrelatedTest.kt", "package a\n\nclass UnrelatedTest {\n    val label = \"Foo\"\n}\n")

    def tearDown(self):
        self.temp.cleanup()

    def rows(self):
        return {row.path: row for row in inventory.collect(self.root)}

    def test_top_level_declarations_exclude_members(self):
        foo = self.rows()["demo/src/main/java/a/Foo.kt"]
        self.assertEqual(("Foo", "bar", "moduleValue", "Outer"), foo.declarations)
        self.assertNotIn("member", foo.declarations)
        self.assertEqual("demo", foo.module)
        self.assertEqual("kt", foo.kind)

    def test_test_matching_uses_file_name_only(self):
        rows = self.rows()
        self.assertEqual(("demo/src/test/java/a/FooTest.kt",), rows["demo/src/main/java/a/Foo.kt"].test_files)
        self.assertEqual((), rows["demo/src/main/java/a/Orphan.kt"].test_files)

    def test_inbound_refs_do_not_count_the_file_itself(self):
        rows = self.rows()
        self.assertEqual(2, rows["demo/src/main/java/a/Foo.kt"].inbound_refs)
        self.assertEqual(0, rows["demo/src/main/java/a/Orphan.kt"].inbound_refs)

    def test_conclusions_are_derived_from_evidence_only(self):
        rows = self.rows()
        self.assertEqual("无引用且无测试，待人工确认", rows["demo/src/main/java/a/Orphan.kt"].conclusion)
        self.assertEqual("无测试，被其他代码引用", rows["demo/src/main/java/a/User.kt"].conclusion)
        self.assertEqual("有同名/匹配测试", rows["demo/src/main/java/a/Foo.kt"].conclusion)

    def test_markdown_is_deterministic_and_lists_every_file(self):
        first = inventory.to_markdown(inventory.collect(self.root))
        second = inventory.to_markdown(inventory.collect(self.root))
        self.assertEqual(first, second)
        for name in ("Foo.kt", "User.kt", "Orphan.kt"):
            self.assertIn(name, first)
        self.assertIn("无引用且无测试（优先人工确认是否死代码）", first)

    def test_check_passes_on_complete_inventory(self):
        self.assertEqual(0, inventory.check(inventory.collect(self.root), self.root))

    def test_check_fails_when_a_file_is_missing(self):
        rows = [row for row in inventory.collect(self.root) if not row.path.endswith("Orphan.kt")]
        self.assertEqual(1, inventory.check(rows, self.root))


if __name__ == "__main__":
    unittest.main()
