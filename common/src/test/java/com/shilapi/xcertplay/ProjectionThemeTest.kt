package com.shilapi.xcertplay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.shilapi.xcertplay.airplay.CarPlayClusterDisplay
import com.shilapi.xcertplay.airplay.ClusterTurnCardOverlay
import com.shilapi.xcertplay.host.R
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "zh-rCN")
class ProjectionThemeTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val prefs get() = CarPlayPicture.preferences(context)

    @Before fun clear() {
        prefs.edit().clear().commit()
        context.getSharedPreferences("xcertplay_airplay", Context.MODE_PRIVATE).edit().clear().commit()
        CarPlayPicture.showOriginal(false)
    }

    @Test fun presetsPreserveCustomSettingsAndNightPolicy() {
        assertEquals(CarPlayPicture.Theme.ORIGINAL, CarPlayPicture.theme(prefs))
        AirPlayPersistence.saveCarPlayNightMode(context, CarPlayNightMode.NIGHT)
        prefs.edit().putInt(CarPlayPicture.CONTRAST, 123).putInt(CarPlayPicture.WARMTH, -16).commit()
        assertNull(CarPlayPicture.theme(prefs))
        for (preset in CarPlayPicture.Theme.entries) {
            CarPlayPicture.select(prefs, preset)
            assertEquals(preset, CarPlayPicture.theme(prefs))
            assertEquals(CarPlayNightMode.NIGHT, AirPlayPersistence.loadCarPlayNightMode(context))
            assertTrue(CarPlayPicture.matrix(prefs).array.all { it.isFinite() })
        }
        CarPlayPicture.restoreCustom(prefs)
        assertEquals(123, CarPlayPicture.value(prefs, CarPlayPicture.CONTRAST))
        assertEquals(-16, CarPlayPicture.value(prefs, CarPlayPicture.WARMTH))
        assertNull(CarPlayPicture.theme(prefs))
    }

    private fun tree(view: View): List<View> = listOf(view) + if (view is ViewGroup) {
        (0 until view.childCount).flatMap { tree(view.getChildAt(it)) }
    } else emptyList()

    @Test fun compactPanelUpdatesSlidersAndRespectsOriginalComparison() {
        val panel = CarPlayPicturePanel(context) {}
        val views = tree(panel)
        val original = views.filterIsInstance<Switch>().single()
        val glacier = views.filterIsInstance<TextView>().single { it.text == context.getString(R.string.projection_blue) }
        original.isChecked = true
        assertFalse(glacier.isEnabled)
        glacier.performClick()
        assertEquals(CarPlayPicture.Theme.ORIGINAL, CarPlayPicture.theme(prefs))
        original.isChecked = false
        glacier.performClick()
        assertEquals(CarPlayPicture.Theme.GLACIER, CarPlayPicture.theme(prefs))
        assertTrue(glacier.isSelected)
        val levels = views.filterIsInstance<SeekBar>().mapIndexed { i, bar ->
            bar.progress + CarPlayPicture.range(CarPlayPicture.keys[i]).first
        }
        assertEquals(CarPlayPicture.Theme.GLACIER.values, levels)
    }

    @Test fun previewRendersAtHeadUnitSizeAndResetOnlyChangesCardPlacement() {
        val details = CarPlayClusterDisplay.Content.MAP_WITH_CUSTOM_CARD
        AirPlayPersistence.saveClusterContent(context, details)
        AirPlayPersistence.saveClusterMarkerHorizontalStep(context, -1)
        AirPlayPersistence.saveClusterTurnCardOverlayXPercent(context, 24)
        AirPlayPersistence.saveClusterTurnCardOverlayYPercent(context, 48)
        AirPlayPersistence.saveClusterTurnCardOpacityPercent(context, 50)
        AirPlayPersistence.saveClusterTurnCardOverlaySizePercent(context, 80)
        val preview = Hs5NavigationPreview(context)
        preview.layout(0, 0, 960, 360)
        preview.draw(Canvas(Bitmap.createBitmap(960, 360, Bitmap.Config.ARGB_8888)))
        assertEquals(24, AirPlayPersistence.loadClusterTurnCardOverlayXPercent(context))
        AirPlayPersistence.resetNavigationCard(context)
        preview.update()
        assertEquals(ClusterTurnCardOverlay.DEFAULT_X_PERCENT, AirPlayPersistence.loadClusterTurnCardOverlayXPercent(context))
        assertEquals(ClusterTurnCardOverlay.DEFAULT_Y_PERCENT, AirPlayPersistence.loadClusterTurnCardOverlayYPercent(context))
        assertEquals(ClusterTurnCardOverlay.DEFAULT_OPACITY_PERCENT, AirPlayPersistence.loadClusterTurnCardOpacityPercent(context))
        assertEquals(ClusterTurnCardOverlay.DEFAULT_SIZE_PERCENT, AirPlayPersistence.loadClusterTurnCardOverlaySizePercent(context))
        assertEquals(details, AirPlayPersistence.loadClusterContent(context))
        assertEquals(-1, AirPlayPersistence.loadClusterMarkerHorizontalStep(context))
        assertEquals(CarPlayClusterDisplay.Content.MAP.url, details.url)
    }

    @Test fun newReturnIconIsSquareAndUsesTheExistingHongqiLabel() {
        val png = context.resources.openRawResource(R.raw.ic_car_home).use { it.readBytes() }
        val image = android.graphics.BitmapFactory.decodeByteArray(png, 0, png.size)
        assertEquals(192, image.width)
        assertEquals(192, image.height)
        assertEquals("红旗", AirPlayPersistence.loadOemLabel(context))
    }
}
