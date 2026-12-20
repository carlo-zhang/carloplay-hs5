package com.shilapi.xcertplay

import org.junit.Assert.*
import org.junit.Test

class DiagnosticLogFilterTest {
    @Test fun latestMusicProblemSurvivesNormalWindowsAndOtherAudioStreams() {
        val summary = AudioReportSummary.describe(sequenceOf(
            "12:00:00.000  audio stats audioType=media maxGapMs=999",
            "12:00:05.000  audio stats audioType=media maxGapMs=48 underruns=+1 rebuffers=2 dropped=0 " +
                "writeErrors=0 maxWriteMs=26 decoderDroppedTotal=1 payload=private",
            "12:00:10.000  audio stats audioType=media maxGapMs=32 underruns=+0 rebuffers=2 decoderDroppedTotal=1",
            "12:00:15.000  audio stats audioType=telephony underruns=+1",
        ))
        assertEquals("music anomaly 12:00:05.000 maxGapMs=48 underruns=+1 rebuffers=2 dropped=0 " +
            "writeErrors=0 maxWriteMs=26 decoderDroppedTotal=1", summary.lineSequence().first())
        assertTrue(summary.contains("media 12:00:10.000"))
        assertFalse(summary.contains("maxGapMs=999"))
        assertFalse(summary.contains("private"))
    }

    @Test fun cumulativeProblemsOnlyCountWhenTheyIncrease() {
        for (counter in listOf("rebuffers", "decoderDroppedTotal")) {
            val normal = sequenceOf("audio stats audioType=media $counter=3", "audio stats audioType=media $counter=3")
            assertFalse(AudioReportSummary.describe(normal).contains("music anomaly"))
            val summary = AudioReportSummary.describe(sequenceOf(
                "12:01:00.000 audio stats audioType=media $counter=3",
                "12:01:05.000 audio stats audioType=media $counter=4",
                "12:01:10.000 audio stats audioType=media $counter=4",
            ))
            assertTrue(summary.contains("music anomaly 12:01:05.000 $counter=4"))
            assertTrue(AudioReportSummary.describe(sequenceOf(
                "Audio: starting api=28 audioType=media", "audio stats audioType=media $counter=1",
            )).contains("music anomaly $counter=1"))
        }
    }

    @Test fun musicGapDropsAndWriteErrorsAreCapturedIndependently() {
        for (signal in listOf("maxGapMs=250", "dropped=2", "writeErrors=1")) {
            val summary = AudioReportSummary.describe(sequenceOf(
                "audio stats audioType=media $signal",
                "audio stats audioType=media maxGapMs=249 dropped=0 writeErrors=0",
            ))
            assertTrue(summary.contains("music anomaly $signal"))
        }
    }

    @Test fun timingShowsOnlyLatestWhitelistedCountersAndFeedback() {
        val summary = AudioReportSummary.describe(sequenceOf(
            "Audio: music timing targetMs=300 queuedMs=64 feedback=estimated",
            "Audio: music timing targetMs=500 queuedMs=90 reordered=12 duplicates=2 missing=1 " +
                "late=0 resets=0 feedback=head peer=private",
        ))
        assertEquals("music timing targetMs=500 queuedMs=90 reordered=12 duplicates=2 missing=1 " +
            "late=0 resets=0 feedback=head", summary.lineSequence().first())
        assertFalse(summary.contains("targetMs=300"))
        assertFalse(summary.contains("private"))
        val invalid = AudioReportSummary.describe(sequenceOf(
            "Audio: music timing targetMs=private feedback=private",
            "audio stats audioType=media underruns=+1 maxGapMs=private",
        ))
        assertFalse(invalid.contains("private"))
    }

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
