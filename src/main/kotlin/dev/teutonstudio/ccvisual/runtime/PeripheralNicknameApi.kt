package dev.teutonstudio.ccvisual.runtime

import dan200.computercraft.api.lua.IComputerSystem
import dan200.computercraft.api.lua.ILuaAPI
import dan200.computercraft.api.lua.LuaException
import dan200.computercraft.api.lua.LuaFunction
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/** Resolve display nicknames without changing CC:Tweaked's stable peripheral addresses. */
internal class PeripheralNicknameApi(
    private val system: IComputerSystem,
    private val sources: (IComputerSystem) -> Map<String, String> = TeutonLibPeripheralNicknames::sources,
) : ILuaAPI {
    override fun getNames() = arrayOf("ccvisual_peripherals")
    override fun getModuleName() = "ccvisual.peripherals"

    @LuaFunction(mainThread = true)
    fun resolveNickname(nickname: String): String {
        val wanted = nickname.trim()
        if (wanted.isEmpty()) throw LuaException("Spitzname darf nicht leer sein")
        val matches = sources(system).filterValues { it == wanted }.keys
        return when (matches.size) {
            0 -> throw LuaException("Kein erreichbares Peripheral mit Spitzname '$wanted'")
            1 -> matches.single()
            else -> throw LuaException("Spitzname '$wanted' ist mehrdeutig; bitte eindeutige Spitznamen vergeben")
        }
    }
}

/** Optional bridge: load TeutonLib only when this computer actually resolves a nickname. */
private object TeutonLibPeripheralNicknames {
    private data class Access(val active: Method, val system: Method, val peripherals: Method, val nickname: Method)

    private val access: Access by lazy {
        val integration = Class.forName("de.TeutonStudio.TeutonLib.integration.computer.ComputerIntegration")
        val runtime = Class.forName("de.TeutonStudio.TeutonLib.integration.computer.ComputerRuntime")
        Access(integration.getMethod("active"), runtime.getMethod("system"), runtime.getMethod("peripherals"),
            runtime.getMethod("sourceNickname", String::class.java))
    }

    fun sources(system: IComputerSystem): Map<String, String> {
        try {
            val api = access
            val runtimes = api.active.invoke(null) as? Iterable<*> ?: emptyList<Any>()
            val runtime = runtimes.firstOrNull {
                (api.system.invoke(it) as? IComputerSystem)?.mainThreadMonitor === system.mainThreadMonitor
            } ?: throw LuaException("TeutonLib-Spitznamen sind für diesen Computer nicht verfügbar")
            val peripherals = api.peripherals.invoke(runtime) as? Map<*, *> ?: emptyMap<Any, Any>()
            return buildMap {
                peripherals.keys.filterIsInstance<String>().forEach { address ->
                    val nickname = api.nickname.invoke(runtime, address) as? String
                    if (!nickname.isNullOrBlank()) put(address, nickname)
                }
            }
        } catch (failure: InvocationTargetException) {
            throw LuaException(failure.targetException.message ?: "TeutonLib-Quellen sind nicht verfügbar")
        } catch (_: ReflectiveOperationException) {
            throw LuaException("Spitznamen benötigen TeutonLib mit Unterstützung für Quellen-Spitznamen")
        } catch (_: LinkageError) {
            throw LuaException("TeutonLib-Unterstützung für Quellen-Spitznamen konnte nicht geladen werden")
        }
    }
}
