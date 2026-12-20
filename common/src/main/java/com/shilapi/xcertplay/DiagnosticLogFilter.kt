package com.shilapi.xcertplay

internal enum class DiagnosticLogFilter {
    ERRORS, WARNINGS, AUDIO, CALLS, ALL;

    /** Context is inclusive; overlapping windows appear once and keep their original order. */
    fun select(lines: List<String>): List<String> {
        if (this == ALL) return lines
        val windows = mutableListOf<IntRange>()
        lines.forEachIndexed { index, line ->
            if (matches(line)) {
                val start = (index - 50).coerceAtLeast(0)
                val end = (index + 50).coerceAtMost(lines.lastIndex)
                val last = windows.lastOrNull()
                if (last != null && start <= last.last + 1) windows[windows.lastIndex] = last.first..end
                else windows.add(start..end)
            }
        }
        if (windows.isEmpty()) return listOf("[No matching log entries in this file]")
        return buildList {
            for (window in windows) {
                add("[Context: lines ${window.first + 1}-${window.last + 1}]")
                for (index in window) add(lines[index])
            }
        }
    }

    private fun matches(line: String): Boolean = when (this) {
        ERRORS -> error.containsMatchIn(line)
        WARNINGS -> error.containsMatchIn(line) || warning.containsMatchIn(line)
        AUDIO -> audio.containsMatchIn(line)
        CALLS -> calls.containsMatchIn(line)
        ALL -> true
    }

    companion object {
        private val error = Regex("\\b(error|fatal|exception|crash|crashed|failed|failure|FATAL_EXCEPTION)\\b|(?:^|\\s)E[/ :]|错误|异常|崩溃|失败", RegexOption.IGNORE_CASE)
        private val warning = Regex("\\b(warn|warning)\\b|(?:^|\\s)W[/ :]|警告", RegexOption.IGNORE_CASE)
        private val calls = Regex("telephony|Phone: key|\\b(HFP|SCO|A2DP)\\b|通话|接听", RegexOption.IGNORE_CASE)
        private val audio = Regex("audio|microphone|telephony|\\b(HFP|SCO|A2DP)\\b|underrun|音频|通话", RegexOption.IGNORE_CASE)
    }
}

/** Compact first-screen evidence from the current projection log only. Never copy arbitrary lines. */
internal object AudioReportSummary {
    private val audioTypes = setOf("media", "default", "alert", "compatibility", "telephony", "speechrecognition")
    private val field = Regex("""\b([A-Za-z]+)=([A-Za-z0-9_+().=-]+)""")
    private val timestamp = Regex("""^\d\d:\d\d:\d\d\.\d{3}(?=\s)""")
    private val feedbackModes = setOf("head", "waiting", "estimated")
    private val numericFields = setOf("targetMs", "queuedMs", "reordered", "duplicates", "missing", "late", "resets",
        "rx", "underruns", "dropped", "maxGapMs", "maxWriteMs", "rebuffers", "writeErrors", "decoderDroppedTotal",
        "inputDroppedTotal", "retriesTotal", "writtenFrames", "playbackHeadFrames")

    fun describe(lines: Sequence<String>): String {
        val latest = linkedMapOf<String, String>()
        var focus = ""
        var ducking = ""
        var decoder = ""
        var timing = ""
        var anomaly = ""
        // A rotated file may begin mid-stream. In that case the first total is a baseline.
        val totals = mutableMapOf<String, Long>()
        var mode = ""
        var mic = ""
        for (line in lines) {
            if ("Audio:" !in line && "audio stats " !in line && "Microphone: stats " !in line) continue
            val fields = field.findAll(line).associate { it.groupValues[1] to it.groupValues[2].take(36) }
            val time = timestamp.find(line)?.value.orEmpty()
            fun pick(vararg keys: String) = keys.mapNotNull { key ->
                val value = fields[key] ?: return@mapNotNull null
                if (key in numericFields && value.toLongOrNull() == null) return@mapNotNull null
                if (key == "feedback" && value !in feedbackModes) return@mapNotNull null
                "$key=$value"
            }.joinToString(" ")
            if ("Audio: music timing " in line) {
                timing = pick("targetMs", "queuedMs", "reordered", "duplicates", "missing", "late", "resets", "feedback")
                continue
            }
            if ("Audio: telephony stage=" in line) mode = pick("stage", "mode", "sco")
            if ("Audio: decoder stats audioType=media " in line) decoder = pick("inputDroppedTotal", "retriesTotal")
            if ("Audio: navigation duck " in line) ducking = pick("musicPercent", "rampMs")
            if ("Audio: media focus " in line) focus = pick("event", "granted", "change")
            if ("Microphone: stats type=telephony" in line) mic = pick("routedDeviceType", "allSilent", "udpSent")
            val type = fields["audioType"] ?: continue
            if (type !in audioTypes) continue
            if (type == "media" && "Audio: starting " in line) {
                totals["rebuffers"] = 0
                totals["decoderDroppedTotal"] = 0
                decoder = ""
                timing = ""
            }
            if (type == "media" && "audio stats " in line) {
                fun increased(key: String): Boolean {
                    val current = fields[key]?.toLongOrNull() ?: return false
                    val previous = totals.put(key, current) ?: return false
                    return current > previous
                }
                // Update both baselines even when the same window has multiple symptoms.
                val rebuffered = increased("rebuffers")
                val decoderDropped = increased("decoderDroppedTotal")
                fun count(key: String) = fields[key]?.toLongOrNull() ?: 0L
                if (rebuffered || decoderDropped || count("underruns") > 0 || count("dropped") > 0 ||
                    count("writeErrors") > 0 || count("maxGapMs") >= 250) {
                    anomaly = "$time " + pick("maxGapMs", "underruns", "rebuffers", "dropped",
                        "writeErrors", "maxWriteMs", "decoderDroppedTotal")
                }
            }
            when {
                "Audio: setup " in line || "Audio: starting " in line -> latest[type] = "$time setup " + pick("codec", "rate")
                "Audio: ready " in line -> latest[type] = "$time ready " + pick("codec", "route", "startMs")
                "Audio: play " in line -> latest[type] = "$time play " + pick("channel", "routeType", "bytes")
                "audio stats " in line -> latest[type] = "$time " + pick("channel", "codec", "routeType", "rx",
                    "writtenFrames", "playbackHeadFrames", "playing", "writeErrors", "ended",
                    "dropped", "underruns", "maxGapMs", "maxWriteMs", "rebuffers")
            }
            if ("failed" in line || "unavailable" in line) {
                latest["error"] = "$time $type " + pick("stage", "error", "code", "minBufferResult")
            }
        }
        return buildString {
            if (anomaly.isNotBlank()) appendLine("music anomaly ${anomaly.trim()}")
            if (timing.isNotEmpty()) appendLine("music timing $timing")
            for (type in listOf("media", "default", "alert", "compatibility", "telephony", "speechrecognition", "error")) {
                val status = latest[type] ?: if (type == "media" || type == "default") "no entry" else continue
                appendLine("$type $status")
            }
            if (decoder.isNotEmpty()) appendLine("media decoder $decoder")
            if (ducking.isNotEmpty()) appendLine("navigation duck $ducking")
            if (focus.isNotEmpty()) appendLine("focus $focus")
            if (mode.isNotEmpty()) appendLine("call $mode")
            if (mic.isNotEmpty()) appendLine("mic $mic")
        }
    }
}
