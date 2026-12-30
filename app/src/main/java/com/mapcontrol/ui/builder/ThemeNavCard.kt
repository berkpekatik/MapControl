package com.mapcontrol.ui.builder

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import com.mapcontrol.R
import com.mapcontrol.media.LauncherMediaController
import com.mapcontrol.nav.ThemeNavManager
import com.mapcontrol.ui.theme.UiStyles

/** Yansıtma sekmesindeki "yol tarifini kadran temasına gönder" ayarı. */
object ThemeNavCard {
    @JvmStatic
    fun create(context: Context): LinearLayout {
        val card = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        // Kart gizleme yalnız gönderim açıkken anlamlı; kapalıyken satır görünmez.
        val hideRow = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun showHideRow(sending: Boolean) {
            hideRow.visibility = if (sending) View.VISIBLE else View.GONE
        }
        val on = context.getString(R.string.common_on)
        val off = context.getString(R.string.common_off)
        val description = context.getString(R.string.theme_nav_description)
        UiStyles.addBinarySegmentedControl(
            context, card, context.getString(R.string.theme_nav_title), on, off,
            description, description, ThemeNavManager.isEnabled(context),
        ) { sending ->
            ThemeNavManager.setEnabled(context, sending)
            showHideRow(sending)
            if (sending && !LauncherMediaController.isNotificationAccessEnabled(context)) {
                LauncherMediaController(context).openNotificationAccessSettings()
            }
        }
        val hideHelp = context.getString(R.string.theme_nav_hide_card_help)
        UiStyles.addBinarySegmentedControl(
            context, hideRow, context.getString(R.string.theme_nav_hide_card), on, off,
            hideHelp, hideHelp, ThemeNavManager.isCardHidden(context),
        ) { hidden -> ThemeNavManager.setCardHidden(context, hidden) }
        card.addView(hideRow)
        showHideRow(ThemeNavManager.isEnabled(context))
        return card
    }
}
