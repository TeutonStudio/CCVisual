package dev.teutonstudio.ccvisual.project

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.UUID

class ProjectEditorSessionTest {
    @Test fun `conflicting snapshot preserves local files until explicit resolution`() {
        val initial = LuaProject.create()
        val session = ProjectEditorSession()
        session.receive(UUID.randomUUID(), true, initial, "loaded")
        val local = ProjectOperations.addFile(initial, "local.lua")
        session.edit(local)
        val remote = ProjectOperations.addFile(initial, "remote.lua").copy(revision = 1)
        session.receive(UUID(0, 0), true, remote, "updated")
        assertTrue(session.conflict)
        assertEquals(local.files, session.draft!!.files)
        assertThrows(IllegalArgumentException::class.java) { session.beginSave(UUID.randomUUID()) }
        session.rebaseExplicitly()
        assertFalse(session.conflict)
        assertEquals(1, session.draft!!.revision)
        assertEquals(local.files, session.draft!!.files)
    }
    @Test fun `acknowledgement does not erase edits typed during save`() {
        val initial = LuaProject.create()
        val session = ProjectEditorSession()
        session.receive(UUID.randomUUID(), true, initial, "loaded")
        session.edit(ProjectOperations.addFile(initial, "one.lua"))
        val request = UUID.randomUUID()
        val sent = session.beginSave(request)
        session.edit(ProjectOperations.addFile(session.draft!!, "two.lua"))
        session.receive(request, true, sent.copy(revision = 1), "saved")
        assertEquals(3, session.draft!!.files.documents.size)
        assertEquals(1, session.draft!!.revision)
        assertTrue(session.dirty)
        assertFalse(session.conflict)
    }
    @Test fun `rejected saves keep local draft and ignore delayed older broadcasts`() {
        val session = ProjectEditorSession()
        val initial = LuaProject.create()
        session.receive(UUID.randomUUID(), true, initial, "loaded")
        session.edit(ProjectOperations.addFile(initial, "local.lua"))
        val request = UUID.randomUUID()
        val local = session.beginSave(request)
        session.receive(request, false, initial.copy(revision = 2), "conflict")
        session.receive(UUID(0, 0), true, initial.copy(revision = 1), "old")
        assertEquals(local.files, session.draft!!.files)
        assertEquals(2, session.remote!!.revision)
        assertTrue(session.conflict)
        assertNull(session.pending)
    }
    @Test fun `project history restores all files and clears redo after a new edit`() {
        val initial = LuaProject.create()
        val session = ProjectEditorSession()
        session.receive(UUID.randomUUID(), true, initial, "loaded")
        val added = ProjectOperations.addFile(initial, "helper.lua")
        session.edit(added)
        session.selectedDocument = added.files.documents.single { it.path == "helper.lua" }.id
        session.edit(added.copy(name = "Renamed"))
        assertTrue(session.undo())
        assertEquals(initial.name, session.draft!!.name)
        assertEquals(2, session.draft!!.files.documents.size)
        assertTrue(session.undo())
        assertEquals(initial, session.draft)
        assertEquals(initial.files.entrypoint, session.selectedDocument)
        assertFalse(session.dirty)
        assertTrue(session.redo())
        assertEquals(added, session.draft)
        session.edit(added.copy(name = "Different"))
        assertFalse(session.canRedo)
        assertFalse(session.redo())
    }
    @Test fun `history is locked during save and preserves acknowledged revision and versions`() {
        val initial = LuaProject.create()
        val session = ProjectEditorSession()
        session.receive(UUID.randomUUID(), true, initial, "loaded")
        session.edit(ProjectOperations.addFile(initial, "helper.lua"))
        val request = UUID.randomUUID()
        val sent = session.beginSave(request)
        assertFalse(session.canUndo)
        assertFalse(session.undo())
        val version = ProjectVersion(UUID.randomUUID(), "saved", 1, sent.files)
        val accepted = sent.copy(revision = 7, versions = listOf(version))
        session.receive(request, true, accepted, "saved")
        assertTrue(session.undo())
        assertEquals(initial.files, session.draft!!.files)
        assertEquals(7, session.draft!!.revision)
        assertEquals(listOf(version), session.draft!!.versions)
        assertTrue(session.dirty)
        assertTrue(session.redo())
        assertEquals(accepted, session.draft)
        assertFalse(session.dirty)
    }
    @Test fun `conflict resolution starts a fresh history and cannot resurrect discarded content`() {
        val initial = LuaProject.create()
        val session = ProjectEditorSession()
        session.receive(UUID.randomUUID(), true, initial, "loaded")
        session.edit(ProjectOperations.addFile(initial, "local.lua"))
        val server = ProjectOperations.addFile(initial, "server.lua").copy(revision = 2)
        session.receive(UUID(0, 0), true, server, "updated")
        assertFalse(session.canUndo)
        assertFalse(session.undo())
        session.useServerExplicitly()
        assertEquals(server, session.draft)
        assertFalse(session.canUndo)
        assertFalse(session.canRedo)
        session.edit(server.copy(name = "Local name"))
        assertTrue(session.undo())
        assertEquals(server, session.draft)
    }
    @Test fun `clean remote replacement clears history from earlier revision`() {
        val initial = LuaProject.create()
        val session = ProjectEditorSession()
        session.receive(UUID.randomUUID(), true, initial, "loaded")
        session.edit(initial.copy(name = "Temporary"))
        session.undo()
        assertTrue(session.canRedo)
        val server = initial.copy(name = "Remote name", revision = 1)
        session.receive(UUID(0, 0), true, server, "updated")
        assertEquals(server, session.draft)
        assertFalse(session.canRedo)
        assertFalse(session.canUndo)
    }
    @Test fun `history is bounded and identical edits do not add entries`() {
        val initial = LuaProject.create()
        val session = ProjectEditorSession()
        session.receive(UUID.randomUUID(), true, initial, "loaded")
        repeat(120) { session.edit(initial.copy(name = "Name $it")) }
        session.edit(session.draft!!)
        var restored = 0
        while (session.undo()) restored++
        assertEquals(100, restored)
        assertEquals("Name 19", session.draft!!.name)
    }
    @Test fun `undo preserves selected script card in hierarchy overview`() {
        val initial = LuaProject.create()
        val session = ProjectEditorSession()
        session.receive(UUID.randomUUID(), true, initial, "loaded")
        session.hierarchyOverview = true
        session.selectedNode = initial.files.entrypoint
        session.edit(initial.copy(name = "Changed"))
        assertTrue(session.undo())
        assertEquals(initial.files.entrypoint, session.selectedNode)
    }
}
