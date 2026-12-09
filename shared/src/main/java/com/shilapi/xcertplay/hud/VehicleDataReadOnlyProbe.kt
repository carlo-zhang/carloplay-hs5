package com.shilapi.xcertplay.hud

import android.content.Context
import java.lang.reflect.InvocationTargetException
import java.util.Locale

/**
 * Read-only vehicle-signal diagnostics for an Android Automotive head unit.
 *
 * android.car remains optional in the APK so CarloCar can still run on ordinary Android devices.
 * Reflection also lets the report distinguish a missing car framework, a missing property and a
 * permission denial without making any setProperty calls.
 */
object VehicleDataReadOnlyProbe {
    private const val CAR_PROPERTY_SERVICE = "property"
    private const val GLOBAL_AREA = 0

    fun diagnosticReport(context: Context): String = buildString {
        appendLine("hongqiQisi:")
        HongqiHudBridge.readOnlyVehicleDiagnosticReport(context).lineSequence().forEach {
            appendLine("  $it")
        }
        appendLine("androidVehicleHal:")
        vehicleHalReport(context).lineSequence().forEach { appendLine("  $it") }
    }.trimEnd()

    private fun vehicleHalReport(context: Context): String {
        val carClass = runCatching { Class.forName("android.car.Car") }.getOrElse {
            return "classAvailable=false (${describe(it)})"
        }
        val propertyIdsClass = runCatching { Class.forName("android.car.VehiclePropertyIds") }
            .getOrElse { return "classAvailable=true\npropertyIdsAvailable=false (${describe(it)})" }
        val car = runCatching {
            val create = carClass.methods.firstOrNull { method ->
                method.name == "createCar" && method.parameterTypes.size == 1 &&
                    Context::class.java.isAssignableFrom(method.parameterTypes[0])
            } ?: error("Car.createCar(Context) is not exposed")
            create.invoke(null, context.applicationContext)
                ?: error("Car.createCar returned null")
        }.getOrElse {
            return "classAvailable=true\nconnection=failed (${describe(it)})"
        }

        return try {
            runCatching { carClass.getMethod("connect").invoke(car) }
            val connected = runCatching {
                carClass.getMethod("isConnected").invoke(car) as? Boolean
            }.getOrNull()
            val manager = runCatching {
                carClass.getMethod("getCarManager", String::class.java)
                    .invoke(car, CAR_PROPERTY_SERVICE)
            }.getOrElse {
                return "classAvailable=true\nconnection=$connected\npropertyManager=failed (${describe(it)})"
            }
            if (manager == null) {
                return "classAvailable=true\nconnection=$connected\npropertyManager=unavailable"
            }
            buildString {
                appendLine("classAvailable=true")
                appendLine("connection=$connected")
                appendLine("propertyManager=${manager.javaClass.name}")
                appendLine(readFloatProperty(manager, propertyIdsClass, "PERF_VEHICLE_SPEED", speed = true))
                appendLine(readFloatProperty(manager, propertyIdsClass, "PERF_VEHICLE_SPEED_DISPLAY", speed = true))
                appendLine(readFloatProperty(manager, propertyIdsClass, "ENGINE_RPM", speed = false))
                appendLine(readGearProperty(manager, propertyIdsClass, "GEAR_SELECTION"))
                appendLine(readGearProperty(manager, propertyIdsClass, "CURRENT_GEAR"))
            }.trimEnd()
        } finally {
            runCatching { carClass.getMethod("disconnect").invoke(car) }
        }
    }

    private fun readFloatProperty(
        manager: Any,
        propertyIdsClass: Class<*>,
        name: String,
        speed: Boolean,
    ): String {
        val id = staticInt(propertyIdsClass, name)
            ?: return "$name=not-defined-by-framework"
        val result = runCatching {
            val method = manager.javaClass.getMethod(
                "getFloatProperty",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
            (method.invoke(manager, id, GLOBAL_AREA) as Number).toFloat()
        }
        return result.fold(
            onSuccess = { raw ->
                if (speed) {
                    "$name=${format(raw)} m/s (${format(raw * 3.6f)} km/h)"
                } else {
                    "$name=${format(raw)} rpm"
                }
            },
            onFailure = { "$name=unavailable (${describe(it)})" },
        )
    }

    private fun readGearProperty(manager: Any, propertyIdsClass: Class<*>, name: String): String {
        val id = staticInt(propertyIdsClass, name)
            ?: return "$name=not-defined-by-framework"
        val result = runCatching {
            val method = manager.javaClass.getMethod(
                "getIntProperty",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
            (method.invoke(manager, id, GLOBAL_AREA) as Number).toInt()
        }
        return result.fold(
            onSuccess = { raw -> "$name=$raw (${gearName(raw)})" },
            onFailure = { "$name=unavailable (${describe(it)})" },
        )
    }

    private fun gearName(raw: Int): String {
        val gearClass = runCatching { Class.forName("android.car.VehicleGear") }.getOrNull()
        if (gearClass != null) {
            val named = gearClass.fields.firstOrNull { field ->
                field.type == Int::class.javaPrimitiveType &&
                    runCatching { field.getInt(null) == raw }.getOrDefault(false)
            }?.name
            if (named != null) return named
        }
        return when (raw) {
            0 -> "GEAR_UNKNOWN"
            1 -> "GEAR_NEUTRAL"
            2 -> "GEAR_REVERSE"
            4 -> "GEAR_PARK"
            8 -> "GEAR_DRIVE"
            16 -> "GEAR_1"
            32 -> "GEAR_2"
            64 -> "GEAR_3"
            128 -> "GEAR_4"
            256 -> "GEAR_5"
            512 -> "GEAR_6"
            1024 -> "GEAR_7"
            2048 -> "GEAR_8"
            4096 -> "GEAR_9"
            else -> "unknown-enum"
        }
    }

    private fun staticInt(clazz: Class<*>, name: String): Int? =
        runCatching { clazz.getField(name).getInt(null) }.getOrNull()

    private fun format(value: Float): String = String.format(Locale.US, "%.2f", value)

    private fun describe(error: Throwable): String {
        var cause = error
        while (cause is InvocationTargetException && cause.targetException != null) {
            cause = cause.targetException
        }
        return buildString {
            append(cause.javaClass.simpleName.ifBlank { cause.javaClass.name })
            cause.message?.takeIf(String::isNotBlank)?.let { append(": ").append(it) }
        }
    }
}
