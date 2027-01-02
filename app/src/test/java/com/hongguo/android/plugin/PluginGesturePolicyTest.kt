// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.plugin

import com.hongguo.android.LandscapeVerticalGesture
import com.hongguo.android.PlayerGestureSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PluginGesturePolicyTest {
    @Test fun singleVideoKeepsUserVolumeAndBrightnessZones() {
        val settings = PlayerGestureSettings(
            leftVertical = LandscapeVerticalGesture.SWITCH_EPISODE,
            middleVertical = LandscapeVerticalGesture.VOLUME,
            rightVertical = LandscapeVerticalGesture.BRIGHTNESS,
        )
        val single = pluginGestureSettingsFor(settings, locked = false, panelVisible = false)!!
        assertEquals(LandscapeVerticalGesture.NONE, single.leftVertical)
        assertEquals(LandscapeVerticalGesture.VOLUME, single.middleVertical)
        assertEquals(LandscapeVerticalGesture.BRIGHTNESS, single.rightVertical)
    }

    @Test fun episodeDragNeverWrapsOrSwitchesAfterAnAutomaticTransition() {
        assertEquals(2, pluginDragTarget(1, 1, 1, 3))
        assertEquals(0, pluginDragTarget(1, 1, -1, 3))
        assertNull(pluginDragTarget(0, 0, -1, 3))
        assertNull(pluginDragTarget(2, 2, 1, 3))
        assertNull(pluginDragTarget(1, 1, 0, 3))
        assertNull(pluginDragTarget(0, 1, 1, 3))
        assertNull(pluginDragTarget(null, 0, 1, 3))
    }
}
