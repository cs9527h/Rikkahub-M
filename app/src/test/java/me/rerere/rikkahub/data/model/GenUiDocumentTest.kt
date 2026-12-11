package me.rerere.rikkahub.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GenUiDocumentTest {
    private val valid = """
        {
          "version": 1,
          "title": "项目表单",
          "root": {
            "type": "column", "id": "root",
            "children": [
              {"type": "text", "id": "t", "text": "请填写"},
              {"type": "input", "id": "name", "label": "名称", "required": true},
              {"type": "select", "id": "priority", "label": "优先级",
               "options": [{"value":"high","label":"高"}]},
              {"type": "button", "id": "submit", "label": "提交"},
              {"type": "chart", "id": "chart", "chart": {"labels":["A"],"values":[1.0]}},
              {"type": "flow", "id": "flow", "flow": {
                "nodes": [{"id":"a","label":"开始"},{"id":"b","label":"结束"}],
                "edges": [{"from":"a","to":"b"}]
              }},
              {"type": "future-control", "id": "legacy", "text": "旧控件"}
            ]
          }
        }
    """.trimIndent()

    @Test
    fun parsesKnownControlsAndDegradesUnknownOnes() {
        val result = GenUiDocumentCodec.parse(valid)
        assertTrue(result is GenUiParseResult.Success)
        val doc = (result as GenUiParseResult.Success).document
        assertEquals("项目表单", doc.title)
        assertEquals(GenUiNodeKind.UNKNOWN, doc.root.children[6].kind)
        assertEquals("旧控件", doc.root.children[6].text)
    }

    @Test
    fun rejectsOversizeDuplicateDepthAndChartMismatch() {
        val huge = valid.replace("请填写", "x".repeat(GenUiDocumentCodec.MAX_STRING + 1))
        assertTrue(GenUiDocumentCodec.parse(huge) is GenUiParseResult.Failure)

        val duplicate = valid.replace("\"id\": \"t\"", "\"id\": \"root\"")
        assertTrue(GenUiDocumentCodec.parse(duplicate) is GenUiParseResult.Failure)

        val mismatch = valid.replace("\"values\":[1.0]", "\"values\":[]")
        assertTrue(GenUiDocumentCodec.parse(mismatch) is GenUiParseResult.Failure)

        var nested = """{"type":"text","id":"leaf","text":"x"}"""
        repeat(GenUiDocumentCodec.MAX_DEPTH) {
            nested = """{"type":"column","id":"n$it","children":[$nested]}"""
        }
        val deep = """{"version":1,"root":$nested}"""
        assertTrue(GenUiDocumentCodec.parse(deep) is GenUiParseResult.Failure)
    }

    @Test
    fun formStateValidationAndCommitAreDeterministic() {
        val doc = (GenUiDocumentCodec.parse(valid) as GenUiParseResult.Success).document
        val state = GenUiFormState()
        assertEquals(listOf("名称"), state.validate(doc))
        state.set("name", "Rikka")
        assertEquals(emptyList<String>(), state.validate(doc))
        val snapshot = state.snapshot()
        assertEquals("Rikka", snapshot["name"])
        state.set("name", "x".repeat(GenUiDocumentCodec.MAX_STRING + 10))
        assertEquals(GenUiDocumentCodec.MAX_STRING, state.value("name").length)
        assertEquals(mapOf("name" to "Rikka"), snapshot)
    }
}
