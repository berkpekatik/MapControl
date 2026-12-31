package com.mapcontrol.nav

import android.content.Context
import android.util.Log
import com.desaysv.ivi.vdb.client.VDBus
import com.desaysv.ivi.vdb.event.VDEvent
import com.desaysv.ivi.vdb.event.id.carlan.VDEventCarLan
import com.desaysv.ivi.vdb.event.id.carlan.bean.VDDistNaviContent
import com.desaysv.ivi.vdb.event.id.carlan.bean.VDNaviDigitalInfo
import com.desaysv.ivi.vdb.event.id.carlan.bean.VDNaviRoadInfo
import com.desaysv.ivi.vdb.event.id.carlan.bean.VDNaviRoadInfo2

/**
 * [ThemeNavTransport]'un araçtaki karşılığı: CarLan navigasyon olayları. Araç servisi olmayan cihazda (telefon,
 * emülatör) gönderim sessizce düşer.
 */
internal class ThemeNavCarTransport(context: Context) : ThemeNavTransport {
    private val app = context.applicationContext
    private var opened = false

    override fun guidance(active: Boolean) {
        val info = VDNaviDigitalInfo()
        info.naviStatus = if (active) STATUS_GUIDING else STATUS_IDLE
        send(VDNaviDigitalInfo.createEvent(VDEventCarLan.NAVIGATION_DIGITAL_INFO, info))
    }

    override fun textCard(arrow: Int, distance: String, trip: String, road: String) {
        val info = VDNaviRoadInfo2()
        info.segRemainDis = distance
        info.segRemainDisUnit = trip
        info.roadType = NO_ROAD_TYPE
        info.roadIcon = arrow
        info.roadName = road
        send(VDNaviRoadInfo2.createEvent(VDEventCarLan.NAVIGATION_ROAD_INFO2, info))
    }

    override fun cardMode(text: Boolean) {
        val info = VDDistNaviContent()
        info.distNaviContent = if (text) CARD_TEXT else CARD_NUMERIC
        send(VDDistNaviContent.createEvent(VDEventCarLan.NAVIGATION_DIST_NAVI_CONTENT, info))
    }

    override fun numericCard(arrow: Int, meters: Int, road: String) {
        val info = VDNaviRoadInfo()
        info.segRemainDis = meters
        info.roadType = NO_ROAD_TYPE
        info.roadIcon = arrow
        info.roadName = road
        info.nextRoadName = road
        send(VDNaviRoadInfo.createEvent(VDEventCarLan.NAVIGATION_ROAD_INFO, info))
    }

    private fun send(event: VDEvent) {
        try {
            if (!opened) {
                // VDBus çağıran ipliğin Looper'ını ister; burası ana iş parçacığı. Yeniden açmak zararsızdır.
                VDBus.getDefault().init(app)
                opened = true
            }
            VDBus.getDefault().set(event)
        } catch (e: RuntimeException) {
            Log.w("ThemeNav", "Göstergeye yol tarifi gönderilemedi", e)
        }
    }

    private companion object {
        const val STATUS_IDLE = 0
        const val STATUS_GUIDING = 3
        const val CARD_NUMERIC = 0
        const val CARD_TEXT = 1
        const val NO_ROAD_TYPE = -1
    }
}
