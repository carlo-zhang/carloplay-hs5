package com.shilapi.xcertplay

/** Bound both text length and rendered height on older automotive TextViews. */
internal class DiagnosticReportPages(private val report: String) {
    private val ends = buildList {
        var start = 0
        while (start < report.length) {
            var end = minOf(start + 4000, report.length)
            var lines = 0
            for (index in start until end) {
                if (report[index] == '\n' && ++lines == 80) {
                    end = index + 1
                    break
                }
            }
            if (end < report.length && report[end - 1].isHighSurrogate() && report[end].isLowSurrogate()) end--
            add(end)
            start = end
        }
        if (isEmpty()) add(0)
    }
    val count: Int get() = ends.size
    fun page(index: Int): String = report.substring(if (index == 0) 0 else ends[index - 1], ends[index])
}
