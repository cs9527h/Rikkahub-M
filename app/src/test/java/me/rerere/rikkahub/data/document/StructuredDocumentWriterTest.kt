package me.rerere.rikkahub.data.document

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class StructuredDocumentWriterTest {
    @Test
    fun csvEscapesCommaQuoteAndNewline() {
        val text = StructuredDocumentWriter.csv(
            headers = listOf("name", "note"),
            rows = listOf(
                listOf("A,B", "say \"hi\""),
                listOf("line", "first\nsecond"),
            ),
        )
        assertEquals(
            "name,note\n\"A,B\",\"say \"\"hi\"\"\"\nline,\"first\nsecond\"",
            text,
        )
    }

    @Test
    fun markdownTableEscapesPipesAndPadsShortRows() {
        val text = StructuredDocumentWriter.markdownTable(
            title = "结果",
            headers = listOf("name", "value"),
            rows = listOf(listOf("a|b"), emptyList()),
        )
        assertEquals(
            "# 结果\n\n| name | value |\n| --- | --- |\n| a\\|b |  |\n|  |  |",
            text,
        )
    }

    @Test
    fun prettyJsonParsesAndIndents() {
        val text = StructuredDocumentWriter.prettyJson("""{"b":2,"a":[1,true]}""")
        assertEquals(
            "{\n    \"b\": 2,\n    \"a\": [\n        1,\n        true\n    ]\n}",
            text,
        )
    }

    @Test
    fun invalidJsonIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            StructuredDocumentWriter.prettyJson("{broken")
        }
    }
}
