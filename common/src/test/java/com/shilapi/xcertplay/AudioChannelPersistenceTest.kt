package com.shilapi.xcertplay

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class AudioChannelPersistenceTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val prefs get() = context.getSharedPreferences("xcertplay_airplay", Context.MODE_PRIVATE)

    @Before fun clearPreferences() {
        prefs.edit().clear().apply()
    }

    @Test fun navigationDuckingKeepsPresetAndExistingRoutesWhenDisabled() {
        assertEquals(30, AirPlayPersistence.effectiveNavigationMusicPercent(context))
        AirPlayPersistence.saveMediaAudioChannel(context, 3)
        AirPlayPersistence.saveNavigationAudioChannel(context, 14)
        for (level in listOf(10, 30, 50, 70)) {
            AirPlayPersistence.saveNavigationMusicPercent(context, level)
            AirPlayPersistence.saveNavigationDucking(context, false)
            assertEquals(100, AirPlayPersistence.effectiveNavigationMusicPercent(context))
            AirPlayPersistence.saveNavigationDucking(context, true)
            assertEquals(level, AirPlayPersistence.effectiveNavigationMusicPercent(context))
        }
        assertEquals(3, AirPlayPersistence.loadMediaAudioChannel(context))
        assertEquals(14, AirPlayPersistence.loadNavigationAudioChannel(context))
    }

    @Test fun invalidDuckingSettingDoesNotMuteMusic() {
        prefs.edit().putInt("navigation_music_percent", 0).apply()
        assertEquals(30, AirPlayPersistence.navigationMusicPercent(context))
    }

    @Test fun gainAndBufferPresetsSurviveAnUpgrade() {
        assertEquals(6, AirPlayPersistence.callGainDb(context))
        assertEquals(com.shilapi.xcertplay.media.MediaAudioBuffer.AUTO, AirPlayPersistence.loadMediaBufferMillis(context))
        for (preset in listOf(300, 500, 1000, 0)) {
            AirPlayPersistence.saveMediaBufferMillis(context, preset)
            assertEquals(preset, AirPlayPersistence.loadMediaBufferMillis(context))
        }
        AirPlayPersistence.saveMediaBufferMillis(context, 300)
        for (gain in listOf(0, 3, 6, 9)) {
            AirPlayPersistence.saveCallGainDb(context, gain)
            assertEquals(gain, AirPlayPersistence.callGainDb(context))
        }
        assertEquals(300, AirPlayPersistence.loadMediaBufferMillis(context))
        AirPlayPersistence.saveCallGainDb(context, 99)
        assertEquals(6, AirPlayPersistence.callGainDb(context))
    }

    @Test fun freshInstallUsesAutomaticRouting() {
        assertEquals(0, AirPlayPersistence.loadMediaAudioChannel(context))
        assertEquals(0, AirPlayPersistence.loadNavigationAudioChannel(context))
        assertEquals(0, AirPlayPersistence.loadPhoneAudioChannel(context))
    }

    @Test fun phoneChannelDoesNotChangeMusicOrNavigationRouting() {
        AirPlayPersistence.saveMediaAudioChannel(context, 3)
        AirPlayPersistence.saveNavigationAudioChannel(context, 14)
        AirPlayPersistence.savePhoneAudioChannel(context, 15)
        assertEquals(3, AirPlayPersistence.loadMediaAudioChannel(context))
        assertEquals(14, AirPlayPersistence.loadNavigationAudioChannel(context))
        assertEquals(15, AirPlayPersistence.loadPhoneAudioChannel(context))
    }

    @Test fun legacyNavigationChannelIsInheritedWithoutChangingMedia() {
        AirPlayPersistence.saveNavigationStreamType(context, 15)
        assertEquals(15, AirPlayPersistence.loadNavigationAudioChannel(context))
        assertEquals(0, AirPlayPersistence.loadMediaAudioChannel(context))
    }

    @Test fun explicitNavigationChannelTakesPrecedenceOverLegacySetting() {
        AirPlayPersistence.saveNavigationStreamType(context, 14)
        AirPlayPersistence.saveNavigationAudioChannel(context, 15)
        assertEquals(15, AirPlayPersistence.loadNavigationAudioChannel(context))
    }

    @Test fun explicitAutomaticRoutingTakesPrecedenceOverLegacySetting() {
        AirPlayPersistence.saveNavigationStreamType(context, 15)
        AirPlayPersistence.saveNavigationAudioChannel(context, 0)
        assertEquals(0, AirPlayPersistence.loadNavigationAudioChannel(context))
    }

    @Test fun extendedChannelsCanBeSavedForMediaAndNavigation() {
        for (channel in listOf(11, 14, 15, 20)) {
            AirPlayPersistence.saveMediaAudioChannel(context, channel)
            AirPlayPersistence.saveNavigationAudioChannel(context, channel)
            assertEquals(channel, AirPlayPersistence.loadMediaAudioChannel(context))
            assertEquals(channel, AirPlayPersistence.loadNavigationAudioChannel(context))
        }
    }

    @Test fun existingExtendedChannelsRemainAvailable() {
        prefs.edit().putInt("media_audio_channel", 15).putInt("navigation_audio_channel", 15).apply()
        assertEquals(15, AirPlayPersistence.loadMediaAudioChannel(context))
        assertEquals(15, AirPlayPersistence.loadNavigationAudioChannel(context))
    }

    @Test fun invalidSavedChannelsUseAutomaticRouting() {
        for (channel in listOf(-1, 21)) {
            AirPlayPersistence.saveMediaAudioChannel(context, channel)
            AirPlayPersistence.saveNavigationAudioChannel(context, channel)
            assertEquals(0, AirPlayPersistence.loadMediaAudioChannel(context))
            assertEquals(0, AirPlayPersistence.loadNavigationAudioChannel(context))
        }
    }

    @Test fun invalidStoredChannelsUseAutomaticRouting() {
        AirPlayPersistence.saveNavigationStreamType(context, 15)
        for (channel in listOf(-1, 21)) {
            prefs.edit().putInt("media_audio_channel", channel).putInt("navigation_audio_channel", channel).apply()
            assertEquals(0, AirPlayPersistence.loadMediaAudioChannel(context))
            assertEquals(0, AirPlayPersistence.loadNavigationAudioChannel(context))
        }
    }

    @Test fun invalidLegacyChannelUsesAutomaticRouting() {
        AirPlayPersistence.saveNavigationStreamType(context, 21)
        assertEquals(0, AirPlayPersistence.loadNavigationAudioChannel(context))
    }
}
