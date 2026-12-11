package dev.teutonstudio.ccvisual.project

import dev.teutonstudio.ccvisual.graph.*
import net.minecraft.nbt.Tag
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.squiddev.cobalt.LuaState
import org.squiddev.cobalt.LuaThread
import org.squiddev.cobalt.compiler.LoadState
import org.squiddev.cobalt.lib.CoreLibraries
import java.util.UUID

class CardHierarchyTest {
    private val outer = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val inner = UUID.fromString("00000000-0000-0000-0000-000000000002")
    private val sibling = UUID.fromString("00000000-0000-0000-0000-000000000003")

    private fun project(): LuaProject {
        var project = LuaProject.create()
        project = ProjectOperations.update(project,
            ProjectDocuments.editLua(project.files.documents.single(), "local value = ...\nreturn value, { ok = true }\n"))
        project = ProjectOperations.addGroup(project, "System", id = outer)
        project = ProjectOperations.addGroup(project, "Steuerung", outer, inner)
        project = ProjectOperations.addGroup(project, "Anzeige", outer, sibling)
        return ProjectOperations.moveDocument(project, project.files.entrypoint, inner)
    }

    @Test fun `scripts and nested groups retain an independent arbitrary hierarchy`() {
        val project = project()
        val script = project.files.entrypoint
        assertEquals(listOf(outer, sibling, inner, script), ProjectCardHierarchy.rows(project.files).map { it.id })
        assertEquals(listOf(0, 1, 1, 2), ProjectCardHierarchy.rows(project.files).map { it.depth })
        assertEquals(listOf(outer), ProjectCardHierarchy.rows(project.files, setOf(outer)).map { it.id })
        assertEquals(listOf(outer, inner), ProjectCardHierarchy.ancestors(project.files, inner).map { it.id })
        val moved = ProjectOperations.moveGroup(project, inner, sibling)
        assertEquals(listOf(outer, sibling, inner), ProjectCardHierarchy.ancestors(moved.files, inner).map { it.id })
        assertEquals(project.files.documents, moved.files.documents)
        assertEquals("main.lua", moved.files.documents.single().path)
    }

    @Test fun `cycle moves missing parents and card identity collisions are refused`() {
        val project = project()
        assertThrows(IllegalArgumentException::class.java) { ProjectOperations.moveGroup(project, outer, inner) }
        assertThrows(IllegalArgumentException::class.java) { ProjectOperations.moveGroup(project, inner, inner) }
        assertThrows(IllegalArgumentException::class.java) { ProjectOperations.moveDocument(project, project.files.entrypoint, UUID.randomUUID()) }
        assertThrows(IllegalArgumentException::class.java) { ProjectOperations.addGroup(project, "collision", id = project.files.entrypoint) }
        assertThrows(IllegalArgumentException::class.java) { ProjectOperations.addGroup(project, "duplicate", id = outer) }
        assertThrows(IllegalArgumentException::class.java) { ProjectOperations.renameGroup(project, outer, " ") }
        assertEquals(listOf(outer, inner), ProjectCardHierarchy.ancestors(project.files, inner).map { it.id })
    }

    @Test fun `removing groups lifts their children and never removes Lua scripts`() {
        val project = project()
        val removedInner = ProjectOperations.deleteGroup(project, inner)
        assertEquals(outer, removedInner.files.documentGroups[project.files.entrypoint])
        val removedOuter = ProjectOperations.deleteGroup(removedInner, outer)
        assertNull(removedOuter.files.documentGroups[project.files.entrypoint])
        assertNull(removedOuter.files.cardGroups.single().parentId)
        assertEquals(project.files.documents, removedOuter.files.documents)
        ProjectCodec.validate(removedOuter)
    }

    @Test fun `overview navigation cards persist positions but cannot mutate execution`() {
        val project = project()
        val graph = ProjectCardHierarchy.graph(project.files, inner)
        assertEquals("card.script", graph.nodes.single().type.value)
        assertEquals(project.files.entrypoint, graph.nodes.single().params["documentId"])
        val moved = graph.copy(nodes = graph.nodes.map { it.copy(position = Vec2(-230.0, 510.0)) })
        val layout = ProjectOperations.layoutCards(project, inner, moved)
        assertEquals(moved, ProjectCardHierarchy.graph(layout.files, inner))
        assertEquals(project.files.documents, layout.files.documents)
        assertEquals(layout, ProjectOperations.moveDocument(layout, layout.files.entrypoint, inner))
        assertThrows(IllegalArgumentException::class.java) {
            ProjectOperations.layoutCards(project, inner, graph.copy(nodes = graph.nodes.map { it.copy(params = it.params + ("code" to "print('wrong')")) }))
        }
        val root = ProjectCardHierarchy.graph(layout.files)
        assertEquals("card.group", root.nodes.single().type.value)
        val groupLayout = ProjectOperations.layoutCards(layout, null, root.copy(nodes = root.nodes.map { it.copy(position = Vec2(700.0, 20.0)) }))
        assertEquals(Vec2(700.0, 20.0), groupLayout.files.cardGroups.single { it.id == outer }.position)
        assertEquals(groupLayout, ProjectCodec.copy(groupLayout))
    }

    @Test fun `history and codec retain hierarchy and restore a complete frozen layout`() {
        val project = ProjectOperations.version(project(), "geordnet", 12)
        val renamed = ProjectOperations.renameGroup(project, outer, "Neu")
        val moved = ProjectOperations.moveDocument(renamed, project.files.entrypoint, sibling)
        val restored = ProjectOperations.restore(ProjectCodec.copy(moved), project.versions.single().id)
        assertEquals(project.files, restored.files)
        assertEquals(project.versions, restored.versions)
        assertTrue(ProjectOperations.compare(moved.files, project.files).contains("Kartenhierarchie"))
        assertFalse(ProjectOperations.compare(moved.files, project.files).contains("Lua:"))
    }

    @Test fun `deleting a script also removes hierarchy assignments and layout`() {
        var project = ProjectOperations.addFile(project(), "other.lua", inner)
        val other = project.files.documents.single { it.path == "other.lua" }
        project = ProjectOperations.layoutCards(project, inner, ProjectCardHierarchy.graph(project.files, inner))
        val deleted = ProjectOperations.delete(project, other.id)
        assertFalse(other.id in deleted.files.documentGroups)
        assertFalse(other.id in deleted.files.cardPositions)
        ProjectCodec.validate(deleted)
    }

    @Test fun `legacy schema two starts at root and reencodes in the current schema`() {
        val project = project()
        val encoded = ProjectCodec.encode(project)
        encoded.putInt("schema", 2)
        val files = encoded.getCompound("files")
        files.remove("cardGroups"); files.remove("documentGroups"); files.remove("cardPositions")
        val migrated = ProjectCodec.decode(encoded)
        assertTrue(migrated.files.cardGroups.isEmpty())
        assertTrue(migrated.files.documentGroups.isEmpty())
        assertEquals(project.files.documents, migrated.files.documents)
        assertEquals(ProjectCodec.SCHEMA, ProjectCodec.encode(migrated).getInt("schema"))
    }

    @Test fun `malformed hierarchy metadata fails instead of silently moving cards`() {
        val project = project()
        val encoded = ProjectCodec.encode(project)
        val groups = encoded.getCompound("files").getList("cardGroups", Tag.TAG_COMPOUND.toInt())
        groups.getCompound(0).putUUID("parent", inner)
        assertThrows(IllegalArgumentException::class.java) { ProjectCodec.decode(encoded) }
        val malformed = ProjectCodec.encode(project)
        malformed.getCompound("files").getList("cardGroups", Tag.TAG_COMPOUND.toInt()).getCompound(0).putString("parent", "wrong")
        assertThrows(IllegalArgumentException::class.java) { ProjectCodec.decode(malformed) }
        val missing = ProjectCodec.encode(project)
        missing.getCompound("files").remove("documentGroups")
        assertThrows(IllegalArgumentException::class.java) { ProjectCodec.decode(missing) }
    }

    @Test fun `Lua packages preserve duplicate names escaped labels and lazy script factories`() {
        var project = project()
        project = ProjectOperations.renameGroup(project, inner, "Gruppe \"A\"\n\\")
        project = ProjectOperations.renameGroup(project, sibling, "Gruppe \"A\"\n\\")
        project = ProjectOperations.addFile(project, "other.lua", sibling)
        val other = project.files.documents.single { it.path == "other.lua" }
        project = ProjectOperations.update(project, ProjectDocuments.editLua(other, "error('must stay lazy') -- final comment"))
        val lua = ProjectCardHierarchy.lua(project.files)
        assertNull(LuaSource.syntaxError(lua))
        assertTrue(project.files.documents.all { it.source in lua })
        val check = """
            local package = (function()
            $lua
            end)()
            assert(package.kind == 'group' and #package.cards == 1)
            local system = package.cards[1]
            assert(#system.cards == 2 and system.cards[1].name == system.cards[2].name)
            local scripts = {}
            for _, group in ipairs(system.cards) do
              for _, script in ipairs(group.cards) do scripts[script.path] = script end
            end
            local value, result = scripts['main.lua'].run(73)
            assert(value == 73 and result.ok)
        """.trimIndent()
        val state = LuaState()
        CoreLibraries.standardGlobals(state)
        val closure = LoadState.load(state, check.byteInputStream(), "@hierarchy-package-test", state.globals())
        LuaThread.runMain(state, closure)
        assertNull(LuaSource.syntaxError(ProjectCardHierarchy.lua(project.files, inner)))
    }
}
