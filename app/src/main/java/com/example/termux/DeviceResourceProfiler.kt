package com.example.termux

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import java.util.Locale

enum class DevicePowerTier(val label: String) {
    LOW("Low"),
    MID("Mid"),
    HIGH("High")
}

data class DeviceResourceBudget(
    val tier: DevicePowerTier,
    val maxParallelJobs: Int,
    val maxHeapMb: Int,
    val recommendedNice: Int,
    val isConstrained: Boolean = false,
    val notes: List<String> = emptyList()
)

data class DeviceResourceProfile(
    val deviceName: String,
    val androidVersion: String,
    val chipset: String,
    val abi: String,
    val cpuCores: Int,
    val totalRamGb: Double,
    val availableRamGb: Double,
    val lowMemory: Boolean,
    val isLowRamDevice: Boolean = false,
    val freeStorageGb: Double,
    val totalStorageGb: Double,
    val batteryPercent: Int?,
    val isCharging: Boolean,
    val batteryTempC: Float?,
    val isPowerSaveMode: Boolean = false,
    val thermalStatusLabel: String = "Normal",
    val budget: DeviceResourceBudget
) {
    fun toPromptBlock(): String = buildString {
        appendLine("Device Hardware & Live Resource Profile (hard limits are also enforced in the shell env):")
        appendLine("- Device: $deviceName (Android $androidVersion)")
        appendLine("- Chipset: $chipset | ABI: $abi | CPU cores: $cpuCores")
        appendLine(
            String.format(
                Locale.US,
                "- Memory: %.1f GB total, %.1f GB free%s%s",
                totalRamGb,
                availableRamGb,
                if (isLowRamDevice) " [LOW-RAM DEVICE]" else "",
                if (lowMemory) " [LOW MEMORY WARNING]" else ""
            )
        )
        appendLine(
            String.format(
                Locale.US,
                "- Storage (data): %.1f GB free / %.1f GB total",
                freeStorageGb,
                totalStorageGb
            )
        )
        if (batteryPercent != null) {
            val chargingLabel = if (isCharging) "charging" else "on battery"
            val tempPart = batteryTempC?.let {
                String.format(Locale.US, ", %.1f°C", it)
            }.orEmpty()
            appendLine("- Battery: $batteryPercent% ($chargingLabel$tempPart)")
        }
        appendLine(
            "- OS Power & Thermal: Thermal=$thermalStatusLabel | Battery Saver=${if (isPowerSaveMode) "ON" else "OFF"}"
        )
        appendLine(
            "- Power budget: ${budget.tier.label} tier -> max ${budget.maxParallelJobs} parallel job(s), " +
                "max ~${budget.maxHeapMb} MB heap, nice=${budget.recommendedNice}."
        )
        budget.notes.forEach { note ->
            appendLine("- Caution: $note")
        }
    }.trimEnd()

    /** Compact single-line snapshot injected into model context between multi-step commands. */
    fun toLiveStatusLine(): String = buildString {
        append("[LIVE_DEVICE_STATE] ")
        append(String.format(Locale.US, "RAM free: %.1f GB", availableRamGb))
        if (batteryPercent != null) {
            val chargingLabel = if (isCharging) "charging" else "on battery"
            val tempPart = batteryTempC?.let {
                String.format(Locale.US, ", %.1f°C", it)
            }.orEmpty()
            append(" | Battery: $batteryPercent% ($chargingLabel$tempPart)")
        }
        append(" | Thermal: $thermalStatusLabel")
        if (isPowerSaveMode) append(" | Battery Saver: ON")
        if (lowMemory) append(" | LOW MEMORY")
        append(" | Active budget: max ${budget.maxParallelJobs} job(s), ${budget.maxHeapMb} MB heap, nice=${budget.recommendedNice}")
        if (budget.notes.isNotEmpty()) {
            append(" | ")
            append(budget.notes.joinToString("; "))
        }
    }
}

/**
 * Captures real Android device specs plus live battery/RAM/storage/OS thermal/power-save state
 * so both the model and the Termux shell enforce safe resource limits dynamically.
 */
object DeviceResourceProfiler {

    const val THERMAL_NONE = 0
    const val THERMAL_LIGHT = 1
    const val THERMAL_MODERATE = 2
    const val THERMAL_SEVERE = 3
    const val THERMAL_CRITICAL = 4
    const val THERMAL_EMERGENCY = 5
    const val THERMAL_SHUTDOWN = 6

    fun capture(context: Context): DeviceResourceProfile {
        val deviceName = formatDeviceName(Build.MANUFACTURER, Build.MODEL)
        val androidVersion = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        val chipset = resolveChipset()
        val abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty().ifBlank { "unknown" }
        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

        val memInfo = ActivityManager.MemoryInfo()
        var isLowRamDevice = false
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.getMemoryInfo(memInfo)
            isLowRamDevice = am?.isLowRamDevice == true
        }
        val totalRamGb = bytesToGb(memInfo.totalMem)
        val availRamGb = bytesToGb(memInfo.availMem)
        val lowMemory = memInfo.lowMemory

        val (freeStorageGb, totalStorageGb) = runCatching {
            val stat = StatFs(Environment.getDataDirectory().path)
            bytesToGb(stat.availableBytes) to bytesToGb(stat.totalBytes)
        }.getOrDefault(0.0 to 0.0)

        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

        val batteryPercent = batteryIntent?.let { intent ->
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else null
        }
        val batteryStatus = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = batteryStatus == BatteryManager.BATTERY_STATUS_CHARGING ||
            batteryStatus == BatteryManager.BATTERY_STATUS_FULL
        val batteryTempC = batteryIntent?.let { intent ->
            val tenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            if (tenths > -500 && tenths < 1500) tenths / 10f else null
        }

        val powerManager = runCatching {
            context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        }.getOrNull()
        val isPowerSaveMode = runCatching { powerManager?.isPowerSaveMode == true }.getOrDefault(false)
        val thermalStatusCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { powerManager?.currentThermalStatus ?: THERMAL_NONE }.getOrDefault(THERMAL_NONE)
        } else {
            THERMAL_NONE
        }
        val thermalStatusLabel = formatThermalStatus(thermalStatusCode)

        val budget = computeBudget(
            cpuCores = cpuCores,
            totalRamGb = totalRamGb,
            availableRamGb = availRamGb,
            lowMemory = lowMemory,
            isLowRamDevice = isLowRamDevice,
            freeStorageGb = freeStorageGb,
            batteryPercent = batteryPercent,
            isCharging = isCharging,
            batteryTempC = batteryTempC,
            isPowerSaveMode = isPowerSaveMode,
            thermalStatusCode = thermalStatusCode
        )

        return DeviceResourceProfile(
            deviceName = deviceName,
            androidVersion = androidVersion,
            chipset = chipset,
            abi = abi,
            cpuCores = cpuCores,
            totalRamGb = totalRamGb,
            availableRamGb = availRamGb,
            lowMemory = lowMemory,
            isLowRamDevice = isLowRamDevice,
            freeStorageGb = freeStorageGb,
            totalStorageGb = totalStorageGb,
            batteryPercent = batteryPercent,
            isCharging = isCharging,
            batteryTempC = batteryTempC,
            isPowerSaveMode = isPowerSaveMode,
            thermalStatusLabel = thermalStatusLabel,
            budget = budget
        )
    }

    internal fun computeBudget(
        cpuCores: Int,
        totalRamGb: Double,
        availableRamGb: Double,
        lowMemory: Boolean,
        freeStorageGb: Double,
        batteryPercent: Int?,
        isCharging: Boolean,
        batteryTempC: Float?,
        isLowRamDevice: Boolean = false,
        isPowerSaveMode: Boolean = false,
        thermalStatusCode: Int = THERMAL_NONE
    ): DeviceResourceBudget {
        val tier = when {
            isLowRamDevice || (totalRamGb > 0.0 && totalRamGb < 5.0) || cpuCores <= 4 -> DevicePowerTier.LOW
            (totalRamGb > 0.0 && totalRamGb < 8.5) || cpuCores <= 6 -> DevicePowerTier.MID
            else -> DevicePowerTier.HIGH
        }

        var maxJobs = when (tier) {
            DevicePowerTier.LOW -> 1
            DevicePowerTier.MID -> 2
            DevicePowerTier.HIGH -> (cpuCores / 2).coerceIn(2, 4)
        }
        var maxHeapMb = when (tier) {
            DevicePowerTier.LOW -> 256
            DevicePowerTier.MID -> 512
            DevicePowerTier.HIGH -> 1024
        }
        var niceLevel = if (tier == DevicePowerTier.LOW) 15 else 10
        var constrained = false
        val notes = mutableListOf<String>()

        if (isLowRamDevice) {
            constrained = true
            notes += "Android reports a low-RAM device — prefer lightweight single-threaded tools."
        }
        if (lowMemory || (availableRamGb > 0.0 && availableRamGb < 1.2)) {
            maxJobs = 1
            maxHeapMb = maxHeapMb.coerceAtMost(256)
            niceLevel = maxOf(niceLevel, 15)
            constrained = true
            notes += "Memory pressure detected — avoid parallel builds or RAM-heavy processes."
        }
        if (isPowerSaveMode) {
            maxJobs = 1
            niceLevel = maxOf(niceLevel, 15)
            constrained = true
            notes += "Android Battery Saver is ON — keep commands minimal and low-power."
        }
        if (thermalStatusCode >= THERMAL_MODERATE) {
            maxJobs = 1
            niceLevel = if (thermalStatusCode >= THERMAL_SEVERE) 18 else maxOf(niceLevel, 15)
            constrained = true
            notes += "OS thermal throttling active (${formatThermalStatus(thermalStatusCode)}) — avoid sustained CPU work."
        }
        if (batteryPercent != null && batteryPercent <= 20 && !isCharging) {
            maxJobs = 1
            niceLevel = maxOf(niceLevel, 15)
            constrained = true
            notes += "Battery is low ($batteryPercent%, not charging) — keep commands lightweight to reduce drain."
        }
        if (batteryTempC != null && batteryTempC >= 40f) {
            maxJobs = 1
            niceLevel = maxOf(niceLevel, 15)
            constrained = true
            notes += String.format(
                Locale.US,
                "Device is warm (%.1f°C) — avoid sustained CPU spikes and pace heavy steps.",
                batteryTempC
            )
        }
        if (freeStorageGb in 0.01..2.0) {
            constrained = true
            notes += String.format(
                Locale.US,
                "Low free storage (%.1f GB) — avoid large downloads/caches and clean up temp files.",
                freeStorageGb
            )
        }

        return DeviceResourceBudget(
            tier = tier,
            maxParallelJobs = maxJobs,
            maxHeapMb = maxHeapMb,
            recommendedNice = niceLevel,
            isConstrained = constrained,
            notes = notes
        )
    }

    internal fun formatThermalStatus(code: Int): String = when (code) {
        THERMAL_LIGHT -> "Light"
        THERMAL_MODERATE -> "Moderate"
        THERMAL_SEVERE -> "Severe"
        THERMAL_CRITICAL -> "Critical"
        THERMAL_EMERGENCY -> "Emergency"
        THERMAL_SHUTDOWN -> "Shutdown"
        else -> "Normal"
    }

    internal fun formatDeviceName(manufacturer: String?, model: String?): String {
        val mfg = manufacturer.orEmpty().trim()
        val mdl = model.orEmpty().trim()
        if (mfg.isEmpty() && mdl.isEmpty()) return "Android Device"
        if (mfg.isEmpty()) return mdl
        if (mdl.isEmpty()) return mfg
        return if (mdl.lowercase(Locale.US).startsWith(mfg.lowercase(Locale.US))) {
            mdl
        } else {
            "${mfg.replaceFirstChar { it.titlecase(Locale.US) }} $mdl"
        }
    }

    private fun resolveChipset(): String {
        val socParts = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Build.SOC_MANUFACTURER, Build.SOC_MODEL)
                .map { it.orEmpty().trim() }
                .filter { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
        } else {
            emptyList()
        }
        if (socParts.isNotEmpty()) return socParts.joinToString(" ")

        return listOf(Build.HARDWARE, Build.BOARD)
            .map { it.orEmpty().trim() }
            .firstOrNull { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
            ?: "unknown"
    }

    private fun bytesToGb(bytes: Long): Double {
        if (bytes <= 0L) return 0.0
        return bytes / (1024.0 * 1024.0 * 1024.0)
    }
}
