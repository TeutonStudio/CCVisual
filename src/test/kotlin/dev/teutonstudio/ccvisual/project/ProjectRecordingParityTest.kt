package dev.teutonstudio.ccvisual.project

import dev.teutonstudio.ccvisual.graph.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ProjectRecordingParityTest {
    private fun project() = LuaProjectImporter.import("Aufzeichnungen", mapOf("main.lua" to """
        function echo(value)
            return value
        end
        function render(message)
            echo(message)
        end
        echo("main")
    """.trimIndent() + "\n"), "main.lua")

    @Test fun `main and function calls expose and persist the same dynamic data points`() {
        var project = project()
        val original = project.files.documents.single()
        val registry = NodeTypeRegistry(functionCards = FunctionCardProject.cards(project))
        val mainCall = original.graph.nodes.single { it.params["callSymbol"] == "echo" }
        val functionCall = original.functionCards.single { it.symbol == "render" }.graph.nodes.single { it.params["callSymbol"] == "echo" }
        assertEquals(ProjectDocuments.dataPoints(mainCall, registry), ProjectDocuments.dataPoints(functionCall, registry))
        assertTrue("arg.value" in ProjectDocuments.dataPoints(functionCall, registry))
        assertTrue("return.0" in ProjectDocuments.dataPoints(functionCall, registry))
        var recorded = ProjectDocuments.record(original, mainCall.id, "arg.value", Recording(log = true), registry)
        recorded = ProjectDocuments.record(recorded, functionCall.id, "arg.value", Recording(debug = true), registry)
        recorded = ProjectDocuments.record(recorded, functionCall.id, "return.0", Recording(true, true), registry)
        project = ProjectOperations.update(project, recorded)
        assertEquals(recorded.recordings, ProjectCodec.copy(project).files.documents.single().recordings)
        assertThrows(IllegalArgumentException::class.java) {
            ProjectDocuments.record(recorded, functionCall.id, "missing", Recording(log = true), registry)
        }
    }

    @Test fun `function recordings survive unrelated Lua edits layout edits and call property edits`() {
        var project = project()
        var document = project.files.documents.single()
        val card = document.functionCards.single { it.symbol == "render" }
        val call = card.graph.nodes.single { it.params["callSymbol"] == "echo" }
        document = ProjectDocuments.record(document, call.id, "arg.value", Recording(true, true))
        val expected = document.recordings
        document = ProjectDocuments.editLua(document, "-- behalten\n" + document.source)
        assertEquals(expected, document.recordings)
        document = ProjectDocuments.editGraph(document, document.graph.copy(nodes = document.graph.nodes.map { it.copy(position = Vec2(600.0, 300.0)) }))
        assertEquals(expected, document.recordings)
        val currentCard = document.functionCards.single { it.id == card.id }
        val registry = NodeTypeRegistry(functionCards = document.functionCards)
        document = ProjectDocuments.editFunctionGraph(document, card.id, currentCard.graph.copy(nodes = currentCard.graph.nodes.map {
            if (it.id == call.id) it.copy(params = it.params + ("rawArguments" to "message .. '!'")) else it
        }), registry)
        assertEquals(expected, document.recordings)
        assertTrue(document.detached.isEmpty())
        project = ProjectOperations.update(project, document)
        assertEquals(expected, ProjectCodec.copy(project).files.documents.single().recordings)
    }

    @Test fun `changed function calls keep detached settings that can be reassigned to dynamic pins`() {
        var project = project()
        var document = project.files.documents.single()
        val call = document.functionCards.single { it.symbol == "render" }.graph.nodes.single { it.params["callSymbol"] == "echo" }
        document = ProjectDocuments.record(document, call.id, "arg.value", Recording(log = true))
        document = ProjectDocuments.editLua(document, document.source.replace("echo(message)", "echo(message .. '!')"))
        assertTrue(document.recordings.isEmpty())
        assertEquals("echo(message)", document.detached.single().source)
        project = ProjectOperations.update(project, document)
        document = ProjectCodec.copy(project).files.documents.single()
        val target = document.functionCards.single { it.symbol == "render" }.graph.nodes.single { it.params["callSymbol"] == "echo" }
        document = ProjectDocuments.reattach(document, document.detached.single().id, target.id)
        assertEquals(Recording(log = true), document.recordings[target.id]?.get("arg.value"))
        assertTrue(document.detached.isEmpty())
    }

    @Test fun `creation palette excludes derived cards while retaining callable project functions`() {
        val card = FunctionCardDefinition(path = "main.lua", symbol = "echo", displayName = "Ausgeben")
        val registry = NodeTypeRegistry(functionCards = listOf(card))
        val derived = setOf("function.definition", "function.external", "flow.condition", "flow.loop", "raw.section")
        assertTrue(registry.all().any { it.id.value in derived })
        assertTrue(registry.creatable().none { it.id.value in derived })
        assertTrue(registry.creatable().any { it.id.value == "function.card.${card.id}" })
        assertTrue(registry.creatable().any { it.id.value == "raw.lua" })
    }

    @Test fun `function graphs accept editable topology but require their card boundaries`() {
        val document = project().files.documents.single()
        val card = document.functionCards.single { it.symbol == "render" }
        assertTrue(card.graph.execConnections.isNotEmpty())
        val changed = ProjectDocuments.editFunctionGraph(document, card.id, card.graph.copy(execConnections = emptyList()))
        assertTrue(changed.functionCards.single { it.id == card.id }.graph.execConnections.isEmpty())
        assertNull(LuaSource.syntaxError(changed.source))
        val input = card.graph.nodes.single { it.type.value == "function.input" }
        assertThrows(IllegalArgumentException::class.java) {
            ProjectDocuments.editFunctionGraph(document, card.id, card.graph.copy(nodes = card.graph.nodes.filterNot { it.id == input.id },
                execConnections = card.graph.execConnections.filterNot { it.from.nodeId == input.id || it.to.nodeId == input.id }))
        }
    }

    @Test fun `recordings survive deletion of their entire function definition`() {
        val project = project()
        val document = project.files.documents.single()
        val call = document.functionCards.single { it.symbol == "render" }.graph.nodes.single { it.params["callSymbol"] == "echo" }
        val recorded = ProjectDocuments.record(document, call.id, "arg.value", Recording(log = true))
        // The call remains, while the registry no longer contains the definition of its pins.
        val withoutDefinition = recorded.source.replace("function echo(value)\n    return value\nend\n", "")
        val updated = ProjectOperations.update(project, ProjectDocuments.editLua(recorded, withoutDefinition))
        val roundtrip = ProjectCodec.copy(updated).files.documents.single()
        assertNull(roundtrip.recordings[call.id]?.get("arg.value"))
        assertEquals(Recording(log = true), roundtrip.detached.single().recordings["arg.value"])
        // A later removal of all code must still preserve the detached snapshot.
        val empty = ProjectOperations.update(updated, ProjectDocuments.editLua(roundtrip, ""))
        assertEquals(roundtrip.detached, ProjectCodec.copy(empty).files.documents.single().detached)
    }
}
