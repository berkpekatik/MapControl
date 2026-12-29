package com.mapcontrol.api

import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KadranConsentActivityTest {
    @Test fun blockedTapWarnsOnceAndNextClearTapIsAccepted() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            var warnings = 0
            val button = KadranConsentActivity.approvalButton(instrumentation.targetContext) { warnings++ }
            fun allowed(action: Int, flags: Int): Boolean {
                val event = MotionEvent.obtain(0L, 0L, action, 1,
                    arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }),
                    arrayOf(MotionEvent.PointerCoords()), 0, 0, 1f, 1f, 0, 0,
                    InputDevice.SOURCE_TOUCHSCREEN, flags)
                return try { button.onFilterTouchEventForSecurity(event) } finally { event.recycle() }
            }
            assertFalse(allowed(MotionEvent.ACTION_DOWN, MotionEvent.FLAG_WINDOW_IS_OBSCURED))
            assertFalse(allowed(MotionEvent.ACTION_UP, MotionEvent.FLAG_WINDOW_IS_OBSCURED))
            assertEquals(1, warnings)
            assertTrue(allowed(MotionEvent.ACTION_DOWN, 0))
            assertTrue(allowed(MotionEvent.ACTION_UP, 0))
            assertEquals(1, warnings)
        }
    }
}
