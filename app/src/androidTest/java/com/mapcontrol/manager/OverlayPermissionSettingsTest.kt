package com.mapcontrol.manager

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OverlayPermissionSettingsTest {
    @Test fun missingAutomotiveSettingsDoesNotThrowAndTriesAppDetailsLast() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val attempted = mutableListOf<Intent>()
        val context = object : ContextWrapper(instrumentation.targetContext) {
            override fun getApplicationContext(): Context = this
            override fun startActivity(intent: Intent) {
                attempted += intent
                throw ActivityNotFoundException("Automotive settings has no matching activity")
            }
        }
        instrumentation.runOnMainSync {
            val constructor = FloatingBackButtonManager::class.java.getDeclaredConstructor(Context::class.java)
                .apply { isAccessible = true }
            // An isolated manager avoids replacing the running overlay singleton.
            constructor.newInstance(context).requestOverlayPermission()
        }
        assertEquals(listOf(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Settings.ACTION_APPLICATION_DETAILS_SETTINGS),
            attempted.map { it.action })
        assertEquals("package:${context.packageName}", attempted.first().dataString)
        assertNull(attempted[1].data)
    }
}
