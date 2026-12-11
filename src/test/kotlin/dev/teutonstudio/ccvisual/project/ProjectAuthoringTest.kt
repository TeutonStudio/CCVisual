package dev.teutonstudio.ccvisual.project

import dev.teutonstudio.ccvisual.graph.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.squiddev.cobalt.LuaState
import org.squiddev.cobalt.LuaThread
import org.squiddev.cobalt.compiler.LoadState
import org.squiddev.cobalt.lib.CoreLibraries

class ProjectAuthoringTest {
    @Test fun `starters preserve existing files and their editable graph across disk codec`() {
        val original = LuaProject.create()
        for (starter in ProjectAuthoring.starters) {
            val updated = ProjectAuthoring.addStarter(original, starter.id, "examples/${starter.id}.lua")
            val document = updated.files.documents.last()
            assertEquals(original.id, updated.id)
            assertEquals(original.files.documents.first(), updated.files.documents.first())
            assertEquals(original.files.entrypoint, updated.files.entrypoint)
            assertTrue(GraphValidator.isValid(document.graph, NodeTypeRegistry()), starter.id)
            assertNull(LuaSource.syntaxError(document.source), document.source)
            assertFalse(document.graph.nodes.any { it.type.value == "raw.lua" })
            assertEquals(updated, ProjectCodec.copy(updated))
            assertThrows(IllegalArgumentException::class.java) { ProjectAuthoring.addStarter(updated, starter.id, document.path) }
        }
    }

    @Test fun `event starter pulls exactly once per iteration and shares its result`() {
        val project = ProjectAuthoring.addStarter(LuaProject.create(), "events", "events.lua")
        val source = project.files.documents.last().source
        val test = """
            local pulls, prints = 0, 0
            os = { pullEvent = function()
                pulls = pulls + 1
                if pulls > 3 then error("finished") end
                return "redstone"
            end }
            print = function(value) assert(value == "redstone"); prints = prints + 1 end
            local function program()
            $source
            end
            local ok, problem = pcall(program)
            assert(not ok and tostring(problem):find("finished"))
            assert(pulls == 4 and prints == 3)
        """.trimIndent()
        val state = LuaState()
        CoreLibraries.standardGlobals(state)
        LuaThread.runMain(state, LoadState.load(state, test.byteInputStream(), "@starter", state.globals()))
    }

    @Test fun `creating a visual function keeps existing source and exposes sockets`() {
        val original = ProjectDocuments.editLua(ProjectDocument(path = "main.lua"), "-- Existing\nprint('hello')\n")
        val document = ProjectAuthoring.addFunction(original, "calculate", listOf("a", "b"), listOf("answer", "remainder"))
        assertTrue(document.source.endsWith(original.source))
        val card = document.functionCards.single()
        assertEquals(listOf("a", "b"), card.parameters.map { it.codeName })
        assertEquals(listOf("answer", "remainder"), card.returns.map { it.displayName })
        assertTrue(card.returns.all { it.dataType == DataType.ANY })
        assertEquals(setOf("function.input", "function.output"), card.graph.nodes.map { it.type.value }.toSet())
        val registry = NodeTypeRegistry(functionCards = document.functionCards)
        val call = registry.creatable().single { it.id.value == "function.card.${card.id}" }
        assertEquals(4, call.pins.filterIsInstance<DataPin>().size)
        assertNull(LuaSource.syntaxError(document.source))
        assertEquals(document, ProjectCodec.copy(LuaProject(files = ProjectFiles(listOf(document), document.id))).files.documents.single())
    }

    @Test fun `function names and socket names reject ambiguous or invalid declarations`() {
        val document = ProjectDocument(path = "main.lua")
        for (name in listOf("end", "a.b", "", "hello world", "1name")) {
            assertThrows(IllegalArgumentException::class.java) { ProjectAuthoring.addFunction(document, name, emptyList(), emptyList()) }
        }
        assertThrows(IllegalArgumentException::class.java) { ProjectAuthoring.addFunction(document, "f", listOf("x", "x"), emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { ProjectAuthoring.addFunction(document, "f", emptyList(), listOf("end")) }
        val used = ProjectDocuments.editLua(document, "local f = 42\n")
        assertThrows(IllegalArgumentException::class.java) { ProjectAuthoring.addFunction(used, "f", emptyList(), emptyList()) }
        val created = ProjectAuthoring.addFunction(document, "f", emptyList(), emptyList())
        assertThrows(IllegalArgumentException::class.java) { ProjectAuthoring.addFunction(created, "f", emptyList(), emptyList()) }
    }

    @Test fun `adding a function preserves authored nodes positions and wires`() {
        val project = ProjectAuthoring.addStarter(LuaProject.create(), "events", "events.lua")
        val original = project.files.documents.last()
        val updated = ProjectAuthoring.addFunction(original, "helper", listOf("event"), listOf("message"))
        assertEquals(original.graph.nodes, updated.graph.nodes.drop(1))
        assertEquals(original.graph.execConnections, updated.graph.execConnections)
        assertEquals(original.graph.dataConnections, updated.graph.dataConnections)
        val generated = LuaCodeGenerator(NodeTypeRegistry(functionCards = updated.functionCards)).generate(updated.graph)
        assertNull(LuaSource.syntaxError(generated), generated)
        assertTrue(generated.indexOf("local function helper") < generated.indexOf("while true"))
        assertTrue(GraphValidator.isValid(updated.graph, NodeTypeRegistry(functionCards = updated.functionCards)))
    }
}
