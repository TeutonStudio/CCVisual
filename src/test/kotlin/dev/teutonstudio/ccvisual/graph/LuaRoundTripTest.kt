package dev.teutonstudio.ccvisual.graph

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LuaRoundTripTest {
    private val registry = NodeTypeRegistry()
    private val generator = LuaCodeGenerator(registry)
    private val parser = LuaGraphParser()

    @Test fun `five representative programs survive Lua round trip`() {
        val programs = listOf(
            "if ready then\n    print(\"yes\")\nelse\n    print(\"no\")\nend",
            "while running do\n    os.sleep(1)\nend",
            "counter = counter + 1",
            "monitor.write(\"hello\")",
            "draw_status(ready)",
        )
        programs.forEach { lua ->
            val graph = parser.parse(lua)
            assertEquals(normalize(lua), normalize(generator.generate(graph)))
        }
    }

    @Test fun `unsupported syntax becomes raw lua instead of failing`() {
        val graph = parser.parse("repeat\n  coroutine.yield()\nuntil done")
        assertEquals(NodeTypeId("raw.lua"), graph.nodes.first().type)
    }

    private fun normalize(lua: String) = lua.trim().lines().joinToString("\n") { it.trimEnd() }
}
