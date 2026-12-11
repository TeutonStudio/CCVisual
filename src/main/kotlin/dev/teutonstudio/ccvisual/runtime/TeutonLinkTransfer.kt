package dev.teutonstudio.ccvisual.runtime

import dan200.computercraft.api.peripheral.IPeripheral
import dev.teutonstudio.ccvisual.CCVisual
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import net.minecraft.world.level.block.entity.BlockEntity
import net.neoforged.fml.ModList
import java.lang.reflect.Proxy

/** The bridge lives behind TeutonLib's optional mod boundary. */
internal object TeutonLinkTransfer {
    private const val PACKAGE = "de.TeutonStudio.TeutonLib."
    private val logger = org.slf4j.LoggerFactory.getLogger(CCVisual::class.java)
    private data class Api(
        val validate: java.lang.reflect.Method,
        val connections: java.lang.reflect.Method,
        val peripheral: java.lang.reflect.Method,
        val name: java.lang.reflect.Method,
        val link: java.lang.reflect.Method,
        val nickname: java.lang.reflect.Method,
    )
    private var api: Api? = null

    fun register() {
        if (!ModList.get().isLoaded("teutonlib")) return
        runCatching {
            val provider = Class.forName(PACKAGE + "api.computer.peripheral.PeripheralTargetProvider")
            val providers = Class.forName(PACKAGE + "api.computer.peripheral.PeripheralProviders")
            val registry = Class.forName(PACKAGE + "integration.peripheral.LinkRegistry")
            val connection = Class.forName(PACKAGE + "integration.peripheral.LinkRegistry\$Connection")
            val link = Class.forName(PACKAGE + "integration.peripheral.PeripheralLinkBlockEntity")
            val implementation = Proxy.newProxyInstance(provider.classLoader, arrayOf(provider)) { self, method, args ->
                val station = args?.firstOrNull() as? ScriptComputerBlockEntity
                when (method.name) {
                    "owner" -> station?.takeIf { it.runtimeAvailable && !it.isRemoved }
                    "supports" -> station != null
                    "equals" -> self === args?.firstOrNull()
                    "hashCode" -> System.identityHashCode(self)
                    "toString" -> "CCVisual Peripheral Link target"
                    else -> error("Unbekannte TeutonLib-Zielmethode")
                }
            }
            providers.getMethod("registerTargets", provider).invoke(null, implementation)
            api = Api(registry.getMethod("validate"), registry.getMethod("connections", BlockEntity::class.java),
                connection.getMethod("peripheral"), connection.getMethod("name"), connection.getMethod("link"), link.getMethod("nickname"))
        }.onFailure { logger.warn("Peripheral Link transfer API unavailable", it) }
    }

    fun peripherals(owners: Iterable<BlockEntity>): Map<String, IPeripheral> {
        val api = api ?: return emptyMap()
        return runCatching {
            api.validate.invoke(null)
            buildMap {
                owners.forEach { owner ->
                    val connections = api.connections.invoke(null, owner) as? Iterable<*> ?: return@forEach
                    connections.forEach { connection ->
                        val address = api.name.invoke(connection) as String
                        val label = (api.nickname.invoke(api.link.invoke(connection)) as String).ifBlank { address }
                        val peripheral = api.peripheral.invoke(connection) as IPeripheral
                        put("$label ($address)", peripheral)
                    }
                }
            }
        }.getOrElse { problem ->
            logger.debug("Could not read Peripheral Link targets", problem)
            emptyMap()
        }
    }
}
