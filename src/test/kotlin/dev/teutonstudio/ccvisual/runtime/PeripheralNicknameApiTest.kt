package dev.teutonstudio.ccvisual.runtime

import dan200.computercraft.api.lua.IComputerSystem
import dan200.computercraft.api.lua.LuaException
import dan200.computercraft.api.lua.LuaFunction
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy

class PeripheralNicknameApiTest {
    private fun system(): IComputerSystem = Proxy.newProxyInstance(IComputerSystem::class.java.classLoader,
        arrayOf(IComputerSystem::class.java)) { _, method, _ -> error("Unexpected system access: ${method.name}") } as IComputerSystem

    @Test fun `nickname lookup returns stable addresses and preserves exact case and unicode`() {
        val api = PeripheralNicknameApi(system()) { mapOf("left" to "Pumpe", "teutonlib:link_123" to "Öl \"oben\"") }
        assertEquals("left", api.resolveNickname("  Pumpe  "))
        assertEquals("teutonlib:link_123", api.resolveNickname("Öl \"oben\""))
        assertThrows(LuaException::class.java) { api.resolveNickname("pumpe") }
        assertThrows(LuaException::class.java) { api.resolveNickname("left") }
        assertEquals("ccvisual.peripherals", api.getModuleName())
        assertTrue(PeripheralNicknameApi::class.java.getMethod("resolveNickname", String::class.java)
            .getAnnotation(LuaFunction::class.java).mainThread)
    }

    @Test fun `duplicate and missing nicknames fail instead of choosing an arbitrary device`() {
        val api = PeripheralNicknameApi(system()) { mapOf("left" to "Pumpe", "teutonlib:link_123" to "Pumpe") }
        assertTrue(assertThrows(LuaException::class.java) { api.resolveNickname("Pumpe") }.message.orEmpty().contains("mehrdeutig"))
        assertTrue(assertThrows(LuaException::class.java) { api.resolveNickname("Monitor") }.message.orEmpty().contains("Kein erreichbares"))
        val blank = PeripheralNicknameApi(system()) { error("Empty nicknames must not scan sources") }
        assertThrows(LuaException::class.java) { blank.resolveNickname("  ") }
    }

    @Test fun `lookup refreshes changed nicknames and removed devices on each request`() {
        var sources = mapOf("teutonlib:link_123" to "Pumpe")
        val api = PeripheralNicknameApi(system()) { sources }
        assertEquals("teutonlib:link_123", api.resolveNickname("Pumpe"))
        sources = mapOf("teutonlib:link_123" to "Motor")
        assertThrows(LuaException::class.java) { api.resolveNickname("Pumpe") }
        assertEquals("teutonlib:link_123", api.resolveNickname("Motor"))
        sources = emptyMap()
        assertThrows(LuaException::class.java) { api.resolveNickname("Motor") }
    }

    @Test fun `missing optional TeutonLib reports an actionable Lua error`() {
        val failure = assertThrows(LuaException::class.java) { PeripheralNicknameApi(system()).resolveNickname("Pumpe") }
        assertTrue(failure.message.orEmpty().contains("TeutonLib"), failure.message)
    }
}
