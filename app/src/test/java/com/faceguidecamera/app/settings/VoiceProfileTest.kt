package com.faceguidecamera.app.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceProfileTest {

    @Test
    fun voiceProfileCyclesThroughAllProfiles() {
        assertEquals(VoiceProfile.NIWAT_NEURAL, VoiceProfile.PREMWADEE_NEURAL.next())
        assertEquals(VoiceProfile.ANDROID_SYSTEM, VoiceProfile.NIWAT_NEURAL.next())
        assertEquals(VoiceProfile.PREMWADEE_NEURAL, VoiceProfile.ANDROID_SYSTEM.next())
    }

    @Test
    fun blinkGuardModeCyclesThroughAllOptions() {
        assertEquals(BlinkGuardMode.BACK_CAMERA_ONLY, BlinkGuardMode.OFF.next())
        assertEquals(BlinkGuardMode.ALWAYS, BlinkGuardMode.BACK_CAMERA_ONLY.next())
        assertEquals(BlinkGuardMode.OFF, BlinkGuardMode.ALWAYS.next())
    }
}
