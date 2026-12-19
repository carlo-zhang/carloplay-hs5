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
        private val calls = Regex("telephony|Phone: key|\\b(HFP|SCO)\\b|通话|接听", RegexOption.IGNORE_CASE)
        private val audio = Regex("audio|microphone|telephony|\\b(HFP|SCO|A2DP)\\b|underrun|音频|通话", RegexOption.IGNORE_CASE)
    }
}
