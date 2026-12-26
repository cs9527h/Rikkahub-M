package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4RichProtocol411Test {
    private fun doc(vararg blocks: Rm4RichBlock) = Rm4RichDocument(blocks = blocks.toList())

    @Test
    fun `dual axis chart validates axis aliases y2 labels and series unit`() {
        val ok = doc(
            Rm4RichBlock(
                type = "chart", kind = "line", yLabel = "电压", yUnit = "V", y2Label = "电流", y2Unit = "A",
                series = listOf(
                    Rm4Series(name = "电压 U", values = listOf(12.0, 10.0)),
                    Rm4Series(name = "电流 I", values = listOf(3.0, 2.5), axis = "right", unit = "A"),
                    Rm4Series(name = "功率 P", values = listOf(36.0, 25.0), axis = "y2"),
                ),
            )
        )
        assertNull(Rm4RichProtocol.validate(ok))
        val bad = doc(
            Rm4RichBlock(
                type = "chart", kind = "line",
                series = listOf(Rm4Series(name = "A", values = listOf(1.0), axis = "top")),
            )
        )
        assertNotNull(Rm4RichProtocol.validate(bad))
        val tooMany = doc(
            Rm4RichBlock(
                type = "chart", kind = "line",
                series = List(9) { Rm4Series(name = "S$it", values = listOf(it.toDouble())) },
            )
        )
        assertNotNull(Rm4RichProtocol.validate(tooMany))
    }

    @Test
    fun `stages validate two to eight stage items and reject nesting`() {
        fun stage(title: String) = Rm4RichBlock(type = "stage", title = title, text = "说明", expression = "a+b")
        assertNull(Rm4RichProtocol.validate(doc(Rm4RichBlock(type = "stages", items = listOf(stage("导通"), stage("关断"))))))
        assertNotNull(Rm4RichProtocol.validate(doc(Rm4RichBlock(type = "stages", items = listOf(stage("唯一"))))))
        assertNotNull(Rm4RichProtocol.validate(doc(Rm4RichBlock(type = "stages", items = listOf(stage("A"), Rm4RichBlock(type = "text", text = "x"))))))
        assertNotNull(Rm4RichProtocol.validate(doc(Rm4RichBlock(type = "stages", items = listOf(stage("A"), stage(""))))))
        assertNotNull(Rm4RichProtocol.validate(doc(Rm4RichBlock(type = "stages", items = listOf(stage("A"), Rm4RichBlock(type = "stage", title = "B", items = listOf(Rm4RichBlock(type = "stages", items = listOf(stage("C"), stage("D"))))))))))
    }

    @Test
    fun `explicit parameter ids validate and survive serialization`() {
        val json = """{"version":1,"blocks":[{"type":"science_calc","expression":"U/R","variables":[{"name":"R","id":"load_r","label":"电阻","unit":"Ω","min":1,"max":10,"default":4,"step":1}],"outputs":[{"name":"I","expression":"U/R","unit":"A","digits":4}]}]}"""
        val parsed = Rm4RichProtocol.parse("```rm4-ui\n$json\n```")
        val block = parsed.segments.filterIsInstance<Rm4RichSegment.Component>().single().document.blocks.single()
        assertEquals("load_r", block.variables.single().id)
        assertNull(Rm4RichProtocol.validate(doc(block)))
        val badId = block.copy(variables = listOf(block.variables.single().copy(id = "bad id")))
        assertNotNull(Rm4RichProtocol.validate(doc(badId)))
        val dupId = block.copy(variables = listOf(
            block.variables.single(),
            block.variables.single().copy(name = "R2"),
        ))
        assertNotNull(Rm4RichProtocol.validate(doc(dupId)))
        val plot = Rm4RichBlock(
            type = "science_plot", kind = "function", plotExpressions = listOf("k*x"),
            parameters = listOf(Rm4Parameter(name = "k", id = "gain", min = 0.1, max = 5.0, default = 1.0, step = 0.1)),
        )
        assertNull(Rm4RichProtocol.validate(doc(plot)))
        assertNotNull(Rm4RichProtocol.validate(doc(plot.copy(parameters = listOf(plot.parameters.single().copy(id = "1bad"))))))
    }

    @Test
    fun `semantic layout separates same name parameters by explicit id and joins by shared id`() {
        val a = Rm4RichBlock(
            type = "science_calc", group = "g", expression = "U/R",
            variables = listOf(Rm4ScienceVariable(name = "R", id = "r_a", default = 4.0, min = 1.0, max = 10.0, step = 1.0)),
            outputs = listOf(Rm4ScienceOutput(name = "I", expression = "U/R", unit = "A", digits = 4)),
        )
        val b = a.copy(variables = listOf(a.variables.single().copy(id = "r_b", default = 8.0)))
        val separated = Rm4SemanticLayout.organizeBlocks(listOf(a, b), "t")
        assertEquals(2, separated.groups.single().controls.size)
        assertEquals(setOf("r_a", "r_b"), separated.groups.single().controls.map { it.stateKey }.toSet())
        assertNull(Rm4SemanticLayout.organizeBlocks(listOf(a, b), "t").let { Rm4RichProtocol.validate(doc(a, b)) })

        val c = a.copy(id = "other", expression = "V/I", outputs = listOf(a.outputs.single().copy(expression = "12/R")))
        val shared = Rm4SemanticLayout.organizeBlocks(listOf(a, c), "t")
        assertEquals(1, shared.groups.single().controls.size)
        assertEquals("r_a", shared.groups.single().controls.single().stateKey)

        val x = Rm4RichBlock(
            type = "science_plot", kind = "function", plotExpressions = listOf("k*x"),
            parameters = listOf(Rm4Parameter(name = "k", id = "gain", min = 0.1, max = 5.0, default = 1.0, step = 0.1)),
        )
        val y = x.copy(id = "plot2", plotExpressions = listOf("gain*x"))
        val joined = Rm4SemanticLayout.organizeBlocks(listOf(x, y), "t")
        assertEquals(1, joined.groups.size)
        assertEquals(2, joined.groups.single().blocks.size)
    }

    @Test
    fun `prompt documents general chart axis semantics shared ids stages and stays within budget`() {
        val prompt = Rm4RichUiPrompt.build()
        assertTrue("length=${prompt.length}", prompt.length <= 5000)
        assertTrue(prompt.contains("y2Label"))
        assertTrue(prompt.contains("\"axis\":\"left|right\""))
        assertTrue(prompt.contains("id"))
        assertTrue(prompt.contains("stages"))
        assertTrue(prompt.contains("阶段式教学"))
        assertTrue(prompt.contains("不要只写 x/4"))
        assertTrue(prompt.contains("整数"))
    }
}
