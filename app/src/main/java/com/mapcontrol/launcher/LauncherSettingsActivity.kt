package com.mapcontrol.launcher

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.ScrollView
import com.mapcontrol.R
import com.mapcontrol.ui.activity.MainActivity
import com.mapcontrol.ui.menu.MenuTabs
import com.mapcontrol.ui.setup.SetupAssistant
import com.mapcontrol.ui.theme.UiStyles
import com.mapcontrol.util.ApkSessionInstaller
import com.mapcontrol.util.DialogHelper

/** HOME görevinin ayarlar sayfası. Sekme içerikleri ve izin/kurulum sonuçları MapControl ile ortak. */
class LauncherSettingsActivity : MainActivity(), UiStyles.LocalTheme {
    private enum class Page(val tab: Int, val label: Int, val icon: Int) {
        HOME(MenuTabs.HOME_SCREEN, R.string.launcher_home_settings, R.drawable.ic_mdi_view_grid),
        WIFI(MenuTabs.WIFI, R.string.side_rail_wifi, R.drawable.ic_mdi_wifi),
        DISPLAY(MenuTabs.PROJECTION, R.string.side_rail_projection, R.drawable.ic_mdi_map),
        DRIVE(MenuTabs.DRIVE_MODE, R.string.side_rail_drive_mode, R.drawable.ic_mdi_car),
        TRANSFER(MenuTabs.FILE, R.string.side_rail_web, R.drawable.ic_mdi_web),
        AUDIO(MenuTabs.EQUALIZER, R.string.side_rail_equalizer, R.drawable.ic_mdi_equalizer),
        SPLIT(MenuTabs.SPLIT_SCREEN, R.string.side_rail_split_screen, R.drawable.ic_mdi_view_split),
        APPS(MenuTabs.APPS, R.string.dialog_app_mgmt_title, R.drawable.ic_mdi_cellphone),
    }

    private lateinit var content: FrameLayout
    private val menuStyles = ThemeBindings()
    private var selected: Page? = null
    private val buttons = mutableMapOf<Page, LinearLayout>()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LauncherScale.wrap(newBase))
    }

    override fun nightModeBits() = if (LauncherTheme.night) Configuration.UI_MODE_NIGHT_YES
        else Configuration.UI_MODE_NIGHT_NO

    override fun onThemePreferenceChanged() {
        val night = when (ThemeMode.read(this)) {
            ThemeMode.DAY -> false
            ThemeMode.NIGHT -> true
            ThemeMode.AUTO -> LauncherTheme.isNight(applicationContext.resources.configuration.uiMode)
        }
        if (night != LauncherTheme.night) recreate()
    }

    override fun createSettingsUi(savedInstanceState: Bundle?) {
        if (requiresSetup(SetupAssistant.pendingInstall(this))) {
            // İlk kurulum ve yarım kalan kurulum işlemleri tam uygulamada sürer.
            openAdvanced()
            return
        }
        LauncherTheme.applyFrom(applicationContext.resources.configuration, ThemeMode.read(this))
        val config = resources.configuration
        val stacked = config.orientation == Configuration.ORIENTATION_PORTRAIT || config.screenWidthDp < 1000
        // Kısa yatay panellerde dokunma alanlarını koruyup kenar boşluklarını azalt.
        val compact = !stacked && resources.displayMetrics.heightPixels < dp(660)
        val root = LinearLayout(this).apply {
            orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            setBackgroundColor(LauncherTheme.GROUND)
            val pad = dp(if (compact) 8 else 16)
            setPadding(pad, pad, pad, pad)
            setOnApplyWindowInsetsListener { _, insets ->
                val bottom = LauncherSafeArea.bottomInsetPx(context, insets, LauncherSafeArea.oemBarForced(context, insets))
                setPadding(pad, pad, pad, pad + bottom)
                insets
            }
        }
        val rail = card(this, paddingDp = if (compact) 8 else 12)
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(iconButton(context, R.drawable.ic_mdi_arrow_left, getString(R.string.launcher_fn_split_back)) { finish() })
            addView(gap(context, 20))
            addView(text(context, LauncherTheme.SECTION_SP, bold = true).apply { setText(R.string.launcher_settings) })
        }
        rail.addView(header, MATCH_PARENT, WRAP_CONTENT)
        val menu = buildMenu(columns = if (stacked) 3 else 1, compact = compact)
        if (stacked) {
            rail.addView(menu, MATCH_PARENT, WRAP_CONTENT)
            root.addView(rail, MATCH_PARENT, WRAP_CONTENT)
        } else {
            rail.addView(ScrollView(this).apply { addView(menu, MATCH_PARENT, WRAP_CONTENT) }, weightLp(1f, vertical = true))
            root.addView(rail, dp(380), MATCH_PARENT)
        }
        root.addView(gap(this, 12, vertical = stacked))
        content = FrameLayout(this)
        root.addView(content, weightLp(1f, vertical = stacked))
        setContentView(root)

        val initialTab = savedInstanceState?.getInt(STATE_TAB)
            ?: intent.getIntExtra(EXTRA_OPEN_TAB,
                if (intent.action == ApkSessionInstaller.ACTION_SESSION_RESULT) MenuTabs.APPS else MenuTabs.HOME_SCREEN)
        select(tabPage(initialTab))
        val scroll = savedInstanceState?.getInt(STATE_SCROLL) ?: 0
        if (scroll > 0) {
            val body = content.getChildAt(0) as? ScrollView
            body?.post { body.scrollTo(0, scroll) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (::content.isInitialized && intent.hasExtra(EXTRA_OPEN_TAB)) {
            select(tabPage(intent.getIntExtra(EXTRA_OPEN_TAB, MenuTabs.HOME_SCREEN)))
        }
    }

    private fun tabPage(tab: Int) = Page.values().firstOrNull { it.tab == tab } ?: Page.HOME

    private fun select(page: Page) {
        if (page == selected) return
        when (page) {
            Page.APPS -> withAppManagementConsent { display(page) }
            Page.SPLIT -> DialogHelper.withSplitScreenConsent(this) { display(page) }
            else -> display(page)
        }
        // Doğrudan kısayoldan açılan uyarı reddedilirse sayfa boş kalmasın.
        if (selected == null) display(Page.HOME)
    }

    private fun display(page: Page) {
        showLauncherTab(content, page.tab)
        selected = page
        content.accessibilityPaneTitle = getString(page.label)
        menuStyles.reapply()
        buttons[page]?.let { button ->
            button.post {
                if (button.isSelected) button.requestRectangleOnScreen(Rect(0, 0, button.width, button.height), true)
            }
        }
    }

    private fun buildMenu(columns: Int, compact: Boolean): LinearLayout {
        val menu = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val pages = Page.values()
        // 720 dp yatayda tüm seçenekler sığar. Daha kısa ekranlarda liste kaydırılır.
        val height = if (columns == 1) {
            ((resources.configuration.screenHeightDp - 128) / (pages.size + 1) - 4)
                .coerceIn(56, LauncherTheme.TOUCH_MIN_DP)
        } else LauncherTheme.TOUCH_MIN_DP
        val items = pages.map { page ->
            menuItem(page.icon, page.label, page, height) { select(page) }.also { buttons[page] = it }
        } + menuItem(R.drawable.ic_mdi_cog, R.string.launcher_advanced_settings, null, height, ::openAdvanced)
        items.chunked(columns).forEach { group ->
            val row = LinearLayout(this)
            group.forEach { row.addView(it, LayoutParams(0, MATCH_PARENT, 1f)) }
            menu.addView(row, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(if (compact) 2 else 4) })
        }
        return menu
    }

    private fun menuItem(iconRes: Int, label: Int, page: Page?, heightDp: Int, click: () -> Unit) =
        LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(heightDp)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            isFocusable = true
            val glyph = icon(context, iconRes, 32)
            val title = text(context, LauncherTheme.LABEL_SP, medium = true, maxLines = 2).apply { setText(label) }
            addView(glyph)
            addView(gap(context, 16))
            addView(title, LayoutParams(0, WRAP_CONTENT, 1f))
            if (page == null) addView(icon(context, R.drawable.ic_mdi_open_in_new, 24, LauncherTheme.TEXT_SECONDARY))
            menuStyles.bind {
                isSelected = page != null && page == selected
                background = if (isSelected) rounded(context, LauncherTheme.ACCENT, 16f) else null
                val tint = if (isSelected) LauncherTheme.ON_ACCENT else LauncherTheme.TEXT
                glyph.setTint(tint)
                title.setTextColor(tint)
            }
            setOnClickListener { click() }
            pressFeedback()
        }

    private fun openAdvanced() {
        LauncherEdition.openSettings(this)
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        selected?.let { outState.putInt(STATE_TAB, it.tab) }
        if (::content.isInitialized) {
            outState.putInt(STATE_SCROLL, content.getChildAt(0)?.scrollY ?: 0)
        }
        super.onSaveInstanceState(outState)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() = finish()

    private companion object {
        const val STATE_SCROLL = "launcher_settings_scroll"
        const val STATE_TAB = "launcher_settings_tab"
    }
}
