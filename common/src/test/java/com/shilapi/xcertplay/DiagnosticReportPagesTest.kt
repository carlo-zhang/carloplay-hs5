package com.shilapi.xcertplay

import org.junit.Assert.*
import org.junit.Test

class DiagnosticReportPagesTest {
    @Test fun multiMegabyteReportRetainsAllTextWithBoundedPages() {
        val report = "Audio: playback diagnostic\n".repeat(160000)
        val pages = DiagnosticReportPages(report)
        assertEquals(report, (0 until pages.count).joinToString("") { pages.page(it) })
        for (index in 0 until pages.count) {
            assertTrue(pages.page(index).length <= 4000)
            assertTrue(pages.page(index).count { it == '\n' } <= 80)
        }
    }

    @Test fun longLinesAndSurrogatesArePreserved() {
        val report = "a".repeat(3999) + "🚗" + "b".repeat(5000)
        val pages = DiagnosticReportPages(report)
        assertEquals(report, (0 until pages.count).joinToString("") { pages.page(it) })
        for (index in 0 until pages.count) assertFalse(pages.page(index).last().isHighSurrogate())
    }

    @Test fun emptyReportStillHasAPage() {
        val pages = DiagnosticReportPages("")
        assertEquals(1, pages.count)
        assertEquals("", pages.page(0))
    }
}
