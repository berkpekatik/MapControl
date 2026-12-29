package com.mapcontrol.nav

import android.app.Notification
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.os.Process
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.View
import android.widget.RemoteViews
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mapcontrol.launcher.GoogleManeuverIcon
import com.mapcontrol.launcher.NavManeuver
import com.mapcontrol.launcher.NavNotificationReader
import com.mapcontrol.launcher.NavParse
import com.mapcontrol.launcher.NavigationSource
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class GlassTurnRenderingTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    @Test fun onlyGlassReservesSpaceAndMirrorsTheTurn() {
        instrumentation.runOnMainSync {
            for (style in ClusterNavOverlayOffsets.Style.values()) {
                val card = ClusterNavCardStyle.createNavCard(context, style)
                if (style != ClusterNavOverlayOffsets.Style.GLASS) {
                    assertNull(card.arrow)
                    continue
                }
                val arrow = card.arrow
                assertEquals(View.GONE, arrow.visibility)
                card.distance.text = "123,4 km"
                card.street.text = "Atatürk Cd."
                card.etaDistance.value.text = "18 km"
                card.etaArrival.value.text = "14:52"
                card.etaTime.value.text = "23 dk"
                val width = ClusterNavCardStyle.dp(context, ClusterNavCardStyle.CARD_WIDTH_DP)
                fun layout() {
                    card.card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), 0)
                    card.card.layout(0, 0, width, card.card.measuredHeight)
                }
                layout()
                val fullWidth = card.distance.width
                val start = card.distance.left
                arrow.visibility = View.VISIBLE
                layout()
                assertEquals(fullWidth, card.distance.width)
                assertEquals(start, card.distance.left)
                assertTrue(start >= arrow.right)
                assertEquals(0, card.distance.layout.getEllipsisCount(0))
                assertTrue(arrow.width > 0 && arrow.width == arrow.height)
                fun draw(turn: NavManeuver): Bitmap {
                    arrow.set(turn, null)
                    return Bitmap.createBitmap(arrow.width, arrow.height, Bitmap.Config.ARGB_8888)
                        .also { arrow.draw(Canvas(it)) }
                }
                val left = draw(NavManeuver.LEFT)
                val right = draw(NavManeuver.RIGHT)
                assertFalse(draw(NavManeuver.STRAIGHT).sameAs(draw(NavManeuver.UNKNOWN)))
                val tipX = arrow.width / 6
                val tipY = arrow.height * 44 / 100
                assertTrue(left.getPixel(tipX, tipY) != 0 && right.getPixel(tipX, tipY) == 0)
                assertTrue(right.getPixel(arrow.width - 1 - tipX, tipY) != 0)
                arrow.visibility = View.GONE
                layout()
                assertEquals(fullWidth, card.distance.width)
            }
        }
    }

    private fun drainNotifications() {
        val done = CountDownLatch(1)
        NavigationSource.parsingHandler.post { done.countDown() }
        assertTrue(done.await(5, TimeUnit.SECONDS))
        instrumentation.waitForIdleSync()
    }

    @Test fun removalAndDisconnectClearTheArrowWithoutWaitingForText() {
        val service = object : NotificationListenerService() {
            init { attachBaseContext(instrumentation.targetContext) }
            override fun getActiveNotifications() = emptyArray<StatusBarNotification>()
        }
        val pkg = NavigationSource.GOOGLE_MAPS
        val notification = Notification.Builder(context, "test").setCategory(Notification.CATEGORY_NAVIGATION)
            .setContentTitle("300 m").setContentText("Turn right").setSubText("4 dk · 1 km").build()
        val now = System.currentTimeMillis()
        fun post(at: Long) = StatusBarNotification(pkg, pkg, 42, null, 0, 0, 0, notification, Process.myUserHandle(), at)
        lateinit var card: ClusterNavCardStyle.NavCard
        lateinit var binding: GlassTurnBinding
        instrumentation.runOnMainSync {
            card = ClusterNavCardStyle.createNavCard(context, ClusterNavOverlayOffsets.Style.GLASS)
            binding = GlassTurnBinding(card.arrow)
            NavigationSource.onListenerConnected(service)
            binding.onViewAttachedToWindow(card.arrow)
        }
        try {
            drainNotifications()
            fun publish(sbn: StatusBarNotification, alreadyVisible: Boolean = false) {
                instrumentation.runOnMainSync {
                    binding.bind(GoogleMapsNavNotificationParser.parse(sbn))
                    if (alreadyVisible) assertEquals(View.VISIBLE, card.arrow.visibility)
                    NavigationSource.onNotificationPosted(service, sbn)
                }
                drainNotifications()
                assertEquals(View.VISIBLE, card.arrow.visibility)
            }
            publish(post(now - 100))
            val repost = post(now)
            publish(repost, alreadyVisible = true)
            NavigationSource.onNotificationRemoved(service, repost)
            drainNotifications()
            assertEquals(View.GONE, card.arrow.visibility)
            publish(repost)
            NavigationSource.onListenerDisconnected()
            drainNotifications()
            assertEquals(View.GONE, card.arrow.visibility)
        } finally {
            instrumentation.runOnMainSync {
                binding.onViewDetachedFromWindow(card.arrow)
                NavigationSource.onListenerDisconnected()
            }
        }
    }

    // Cihazda varsa iki uygulamanın kendi kaynaklarını örnek bildirimlerle dene.
    private fun resource(pkg: String, name: String, type: String = "drawable"): Int {
        val res = runCatching { context.packageManager.getResourcesForApplication(pkg) }.getOrNull()
        assumeTrue("$pkg kurulu değil", res != null)
        val id = res!!.getIdentifier(name, type, pkg)
        assertNotEquals(name, 0, id)
        return id
    }

    @Test fun installedGoogleIconsWithUnchangedText() {
        val pkg = NavigationSource.GOOGLE_MAPS
        for ((name, turn) in listOf("left" to NavManeuver.LEFT, "right" to NavManeuver.RIGHT)) {
            val icon = Icon.createWithResource(pkg, resource(pkg, "maneuver_turn_normal_$name"))
            val notification = Notification.Builder(context, "test").setLargeIcon(icon)
                .setContentTitle("300 m").setContentText("Atatürk Cd.").setSubText("4 dk · 1 km").build()
            val pixels = GoogleManeuverIcon.pixels(context, notification)!!
            val match = GoogleManeuverIcon.classify(context, pixels).glassMatch
            assertEquals("size=${pixels.w} score=${match?.score} runner=${match?.runnerUp} name=${match?.name}", turn, GlassTurn.google("300 m", "Atatürk Cd.", true, match))
        }
    }

    @Test fun installedYandexPrimaryIcon() {
        val pkg = NavigationSource.YANDEX_MAPS
        val view = RemoteViews(pkg, android.R.layout.simple_list_item_1)
        view.setImageViewResource(resource(pkg, "primaryIcon", "id"), resource(pkg, "notification_right_sdl"))
        val notification = Notification.Builder(context, "test").setContentTitle("300 m")
            .setContentText("Atatürk Cd.").setCustomContentView(view).build()
        val sbn = StatusBarNotification(pkg, pkg, 42, null, 0, 0, 0, notification, Process.myUserHandle(), System.currentTimeMillis())
        val input = NavNotificationReader.read(context, sbn)
        assertEquals(NavManeuver.RIGHT, GlassTurn.yandex(input, NavParse.parse(input)!!))
    }

    @Test fun yandexBroadcastAloneUpdatesTheGlassArrow() {
        val data = Intent(YandexClusterFeed.ACTION).putExtra("version", 1).putExtra("active", true)
            .putExtra("step_distance", 300.0).putExtra("step_distance_unit", 1)
        fun frame(age: Long = 0) = YandexClusterFeed.frameFromIntent(data, Locale.US, SystemClock.elapsedRealtime() - age)
        instrumentation.runOnMainSync {
            val card = ClusterNavCardStyle.createNavCard(context, ClusterNavOverlayOffsets.Style.GLASS)
            val binding = GlassTurnBinding(card.arrow)
            data.putExtra("maneuver_type", 7)
            val first = frame()
            assertEquals(NavManeuver.LEFT, first.turn)
            binding.bind(first.snapshot, first)
            assertEquals(View.VISIBLE, card.arrow.visibility)
            data.putExtra("maneuver_type", 8)
            val second = frame()
            assertTrue(first.snapshot.contentEquals(second.snapshot))
            assertEquals(NavManeuver.RIGHT, second.turn)
            binding.bind(first.snapshot, second)
            assertEquals(View.VISIBLE, card.arrow.visibility)
            binding.bind(first.snapshot, frame(5_001L))
            assertEquals(View.GONE, card.arrow.visibility)
            data.putExtra("version", 2)
            binding.bind(first.snapshot, frame())
            assertEquals(View.GONE, card.arrow.visibility)
            data.putExtra("version", 1).removeExtra("maneuver_type")
            val missing = frame()
            assertEquals(NavManeuver.UNKNOWN, missing.turn)
            binding.bind(first.snapshot, missing)
            assertEquals(View.VISIBLE, card.arrow.visibility)
            data.putExtra("maneuver_type", 34)
            binding.bind(first.snapshot, frame())
            assertEquals(View.GONE, card.arrow.visibility)
            data.putExtra("maneuver_type", 8).putExtra("active", false)
            binding.bind(first.snapshot, frame())
            assertEquals(View.GONE, card.arrow.visibility)
        }
    }
}
