package com.shilapi.xcertplay

import org.junit.Assert.*
import org.junit.Test

class DiagnosticLogFilterTest {
    @Test fun firstScreenKeepsLatestPlaybackOfEachTypeAndNoPayloads() {
        val summary = AudioReportSummary.describe(sequenceOf(
            "19:00:00.000  audio stats audioType=media rx=2",
            "19:00:01.000  Audio: play audioType=default channel=NAVIGATION bytes=512",
            "19:00:02.000  audio stats audioType=media rx=41 writtenFrames=4096 routeType=2 payload=private",
            "19:00:03.000  Audio: telephony stage=microphone-stop mode=0 sco=false",
            "19:00:04.000  Audio: renderer failed audioType=media stage=decoder-input error=IllegalStateException",
        ))
        assertTrue(summary.contains("media 19:00:02.000 routeType=2 rx=41 writtenFrames=4096"))
        assertTrue(summary.contains("default 19:00:01.000 play channel=NAVIGATION"))
        assertTrue(summary.contains("stage=microphone-stop mode=0"))
        assertTrue(summary.contains("stage=decoder-input error=IllegalStateException"))
        assertFalse(summary.contains("rx=2"))
        assertFalse(summary.contains("private"))
        assertTrue(AudioReportSummary.describe(emptySequence()).contains("media no entry"))
    }

    @Test fun callsIncludeKeyEventsAndMicrophoneButNotStandaloneMusic() {
        val lines = List(250) { "line $it" }.toMutableList()
        lines[0] = "audio stats audioType=media"
        lines[100] = "Audio: telephony key source=qisi"
        lines[115] = "Microphone: stats type=telephony allSilent=true"
        assertEquals(lines.subList(50, 166), DiagnosticLogFilter.CALLS.select(lines).drop(1))
    }

    @Test fun duckingSummaryShowsLatestTargetWithoutOtherFields() {
        val summary = AudioReportSummary.describe(sequenceOf(
            "Audio: navigation duck musicPercent=30 rampMs=120",
            "Audio: navigation duck musicPercent=100 rampMs=400 extra=private",
        ))
        assertTrue(summary.contains("navigation duck musicPercent=100 rampMs=400"))
        assertFalse(summary.contains("private"))
        assertFalse(summary.contains("musicPercent=30"))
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
