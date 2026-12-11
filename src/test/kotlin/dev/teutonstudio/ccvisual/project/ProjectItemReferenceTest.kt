package dev.teutonstudio.ccvisual.project

import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtIo
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.UUID

class ProjectItemReferenceTest {
    @Test fun `item reference survives NBT serialization without copying project contents`() {
        val id = UUID.randomUUID()
        val encoded = ProjectItemReference.encode(id)
        assertEquals(setOf(ProjectItemReference.KEY), encoded.allKeys)
        val bytes = ByteArrayOutputStream()
        NbtIo.write(encoded, DataOutputStream(bytes))
        val decoded = NbtIo.read(DataInputStream(ByteArrayInputStream(bytes.toByteArray())))
        assertEquals(id, ProjectItemReference.decode(decoded))
    }

    @Test fun `empty or malformed custom data never creates a project reference`() {
        assertNull(ProjectItemReference.decode(CompoundTag()))
        assertNull(ProjectItemReference.decode(CompoundTag().also { it.putString(ProjectItemReference.KEY, UUID.randomUUID().toString()) }))
        assertNull(ProjectItemReference.decode(CompoundTag().also { it.putIntArray(ProjectItemReference.KEY, intArrayOf(1, 2, 3)) }))
    }
}
