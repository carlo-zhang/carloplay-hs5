package com.shilapi.xcertplay

import org.junit.Assert.*
import org.junit.Test

class DiagnosticLogFilterTest {
    @Test fun callsIncludeKeyEventsAndMicrophoneButNotStandaloneMusic() {
        val lines = List(250) { "line $it" }.toMutableList()
        lines[0] = "audio stats audioType=media"
        lines[100] = "Audio: telephony key source=qisi"
        lines[115] = "Microphone: stats type=telephony allSilent=true"
        assertEquals(lines.subList(50, 166), DiagnosticLogFilter.CALLS.select(lines).drop(1))
    }

    @Test fun errorsIncludeExactlyFiftyLinesOnEitherSide() {
        val lines = (0..200).map { if (it == 100) "ERROR: write failed" else "line $it" }
        val selected = DiagnosticLogFilter.ERRORS.select(lines)
        assertEquals(lines.subList(50, 151), selected.drop(1))
    }
    @Test fun overlappingContextsAreMergedAndClamped() {
        val lines = (0..180).map { if (it == 0 || it == 70 || it == 180) "Exception at $it" else "line $it" }
        val selected = DiagnosticLogFilter.ERRORS.select(lines)
        assertEquals(lines.take(121) + lines.drop(130), selected.filterNot { it.startsWith("[Context:") })
        assertEquals(2, selected.count { it.startsWith("[Context:") })
    }
    @Test fun filtersDistinguishAudioWarningsAndFullLogs() {
        val lines = listOf("Audio: telephony ready", "normal", "WARN: packet delayed")
        assertTrue(DiagnosticLogFilter.ERRORS.select(lines).single().contains("No matching"))
        assertEquals(lines, DiagnosticLogFilter.AUDIO.select(lines).drop(1))
        assertEquals(lines, DiagnosticLogFilter.WARNINGS.select(lines).drop(1))
        assertEquals(lines, DiagnosticLogFilter.ALL.select(lines))
    }
}
