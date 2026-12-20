package com.shilapi.xcertplay

import android.view.View
import com.shilapi.xcertplay.host.R
import com.shilapi.xcertplay.hud.ClusterTurnGuidance
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], manifest = Config.NONE, qualifiers = "zh-rCN")
class ClusterTurnCardViewTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val turn = ClusterTurnGuidance(11, 2, 170, "人民大街", 1760000000L, 29L, 480L)

    @Test fun roundaboutKeepsRoadWithSeparateTurnAndTripDistances() {
        val card = ClusterTurnCardView(context)
        card.setGuidance(turn)
        val text = card.contentDescription.toString()
        assertTrue(text.contains("人民大街"))
        assertTrue(text.contains(context.getString(R.string.turn_card_distance_m, 170)))
        val remaining = context.getString(R.string.turn_card_distance_m, 480)
        assertTrue(text.contains(context.getString(R.string.turn_card_remaining, remaining)))
        assertTrue(text.contains(context.getString(R.string.turn_card_info_duration_m, 1)))
        val arrival = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(1760000000000L))
        assertTrue(text.contains(context.getString(R.string.turn_card_info_arrival, arrival)))
        card.setNightMode(true)
        assertEquals(text, card.contentDescription.toString())
        card.setGuidance(null)
        assertEquals(View.GONE, card.visibility)
        assertTrue(card.contentDescription.isNullOrEmpty())
    }

    @Test fun absentDistanceDoesNotAnnounceAnImmediateTurn() {
        val card = ClusterTurnCardView(context)
        card.setGuidance(ClusterTurnGuidance(2, 0, null, "南街"))
        assertEquals("南街", card.contentDescription.toString())
        card.setGuidance(ClusterTurnGuidance(2, 0, 0, ""))
        assertEquals(context.getString(R.string.turn_card_now), card.contentDescription.toString())
        card.setGuidance(ClusterTurnGuidance(0, 0, null, ""))
        assertEquals(View.GONE, card.visibility)
    }

    @Test fun largeCardAndInfoStripStayAboveSongRowWithoutOverlapping() {
        val view = ClusterTurnCardView(context)
        view.setGuidance(turn)
        view.layout(0, 0, 1920, 720)
        view.setLayout(90, 72, 95)
        assertTrue(view.setSongInset(144))
        val p = view.placement()
        assertTrue(p.stripTop > p.card.top + p.card.height)
        assertTrue(p.stripTop + p.stripHeight <= 720 - 144)
        assertTrue(p.card.top >= 0)
        assertFalse(view.setSongInset(710))
        assertTrue(view.placement().stripTop + p.stripHeight <= 720)
        view.setGuidance(null)
        assertTrue(view.setSongInset(710))
    }
}
