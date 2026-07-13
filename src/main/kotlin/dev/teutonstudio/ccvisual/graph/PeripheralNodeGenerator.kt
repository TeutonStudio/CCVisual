package dev.teutonstudio.ccvisual.graph

import dan200.computercraft.api.lua.IArguments
import dan200.computercraft.api.lua.ILuaContext
import dan200.computercraft.api.lua.LuaFunction
import dan200.computercraft.api.lua.MethodResult
import dan200.computercraft.api.peripheral.IComputerAccess
import dan200.computercraft.api.peripheral.IPeripheral
import java.lang.reflect.Method
import java.lang.reflect.Parameter
import java.util.Optional

object PeripheralNodeGenerator {
    fun discover(peripheral: IPeripheral, instanceId: String): List<NodeTypeDefinition> =
        peripheral.javaClass.methods
            .filter { it.isAnnotationPresent(LuaFunction::class.java) }
            .flatMap { method -> names(method).map { name -> definition(peripheral, instanceId, name, method) } }
            .sortedBy { it.id.value }

    private fun names(method: Method): List<String> =
        method.getAnnotation(LuaFunction::class.java).value.toList().ifEmpty { listOf(method.name) }

    private fun definition(peripheral: IPeripheral, instanceId: String, luaName: String, method: Method): NodeTypeDefinition {
        val inputPins = method.parameters.mapIndexedNotNull { index, parameter -> parameterPin(index, parameter) }
        val outputPins = returnPins(method.returnType)
        val pins = buildList {
            add(ExecPin("in", "In", PinDirection.INPUT))
            add(DataPin("handle", "${peripheral.type} Handle", PinDirection.INPUT, DataType.PERIPHERAL_HANDLE))
            addAll(inputPins)
            addAll(outputPins)
            add(ExecPin("next", "Next", PinDirection.OUTPUT))
        }
        return NodeTypeDefinition(
            NodeTypeId("peripheral.$instanceId.$luaName"),
            "${peripheral.type}.$luaName",
            "Peripherals/${peripheral.type}",
            pins,
            "{{handle}}.$luaName({{arguments}})\n{{next}}",
            "Generated from ${method.declaringClass.name}#${method.name}",
        )
    }

    private fun parameterPin(index: Int, parameter: Parameter): DataPin? {
        if (parameter.type in setOf(ILuaContext::class.java, IComputerAccess::class.java, IArguments::class.java)) return null
        val name = if (parameter.isNamePresent) parameter.name else "arg${index + 1}"
        return DataPin(name, name, PinDirection.INPUT, javaType(parameter.type))
    }

    private fun returnPins(type: Class<*>): List<DataPin> = when {
        type == Void.TYPE -> emptyList()
        type == MethodResult::class.java || type.isArray -> listOf(DataPin("result", "Results", PinDirection.OUTPUT, DataType.ANY))
        else -> listOf(DataPin("result", "Result", PinDirection.OUTPUT, javaType(type)))
    }

    private fun javaType(type: Class<*>): DataType = when {
        type == String::class.java || CharSequence::class.java.isAssignableFrom(type) -> DataType.STRING
        type == Boolean::class.java || type == Boolean::class.javaPrimitiveType -> DataType.BOOLEAN
        Number::class.java.isAssignableFrom(type) || type.isPrimitive && type != Boolean::class.javaPrimitiveType -> DataType.NUMBER
        Map::class.java.isAssignableFrom(type) -> DataType.TABLE
        Optional::class.java.isAssignableFrom(type) -> DataType.ANY
        type == Void.TYPE -> DataType.NIL
        else -> DataType.ANY
    }
}
