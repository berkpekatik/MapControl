package com.mapcontrol.launcher

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.desaysv.ivi.extra.project.carinfo.NewEnergyID
import com.desaysv.ivi.extra.project.carinfo.proxy.CarInfoProxy
import com.desaysv.ivi.vdb.event.id.carinfo.VDEventCarInfo
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.mapcontrol.R
import com.mapcontrol.vehicle.VehicleMetricsRepository
import com.mapcontrol.vehicle.VehicleMetricsSnapshot

/**
 * Yalnızca durum gösteren araç kutucukları: veriyi [VehicleMetricsRepository] anlık görüntüsünden okur,
 * araca hiçbir komut göndermez. Sinyal gelmezse "Okunamıyor" der, tahmin yürütmez.
 */
internal abstract class MetricsTile(
    context: Context,
    @DrawableRes iconRes: Int,
    @StringRes labelRes: Int,
) : CenteredTile(context, iconRes, labelRes) {

    private val metrics = VehicleMetricsRepository.getInstance(context.applicationContext)
    protected var snapshot: VehicleMetricsSnapshot = current()
        private set
    private val listener = VehicleMetricsRepository.Listener {
        if (LauncherDemo.enabled) return@Listener
        snapshot = it
        bind()
    }

    private fun current() = if (LauncherDemo.enabled) LauncherDemo.vehicle() else metrics.currentSnapshot()

    override fun onVisible() {
        snapshot = current()
        bind()
        metrics.addListener(listener)
    }

    override fun onHidden() {
        metrics.removeListener(listener)
    }

    override fun release() {
        // Ortak örnek: release() çağrılmaz, yalnızca dinleyici çıkar.
        metrics.removeListener(listener)
    }

    override fun bindDetail() = bind()

    /** Değeri ve (geniş boyutta) ikinci satırı [snapshot]'tan yeniden kurar. */
    protected abstract fun bind()
}

/**
 * Sürüş modu: Eko, Normal, Spor ve arazi modları. İkon rengi aracın mod rengini alır. Dokunuş (kutucuk, şerit ve panel)
 * araçta seçilebilen sıradaki moda geçer ([DriveModes.next]; liste CarConfig 109'dan, okunamazsa Eko/Normal/Spor). Yazma
 * NewEnergy 4 ← modun değeri (okuma = yazma), [WidgetWriter] beyaz listesinden; sürüşte de gider (park kapısı yalnız bagajda). Hedef araç okuyana kadar ([CONFIRM_MS]) iyimser gösterilir.
 * Değişimden sonra açılan OEM sürüş modu penceresi [DriveModeRequests] üzerinden kapatılır ([OemDriveDialogCloser]).
 *
 * Boyut: 2x2 yukarıdaki dokunuşla dönen kutucuktur (şerit de aynı). 4x2'de başlık + araçta seçilebilen modların tek sıra
 * düğmesi, 4x4'te ikonlu büyük düğme ızgarası görünür; düğme DOĞRUDAN o moda yazar (döngü yok). Hangi modların
 * gösterileceği [DriveModeTileLogic]'te saftır. Boyut değişimi dinleyici ya da yoklamayı yeniden başlatmaz.
 */
internal class DriveModeTile(context: Context) :
    MetricsTile(context, R.drawable.ic_mdi_car_sports, R.string.launcher_widget_drive_mode) {

    private val main = Handler(Looper.getMainLooper())
    private val io = LauncherIo.serial()

    /** İyimser hedef: araç okuyana kadar gösterilir; [CONFIRM_MS] sonra okunan moda dönülür. */
    private var pending: DriveMode? = null
    private val clearPending = Runnable { pending = null; bind() }

    // --- 4x2 / 4x4 görünümü: 2x2 kutucuğu ([super.view]) ile aynı sarmalayıcıda, biçime göre biri görünür ---
    private val wrapper = FrameLayout(context)
    private val bigCard: LinearLayout = card(context, LinearLayout.VERTICAL, paddingDp = ROW_PAD_DP)
    private val bigIcon: ImageView = icon(context, R.drawable.ic_mdi_car_sports, 28)
    private val bigTitle: TextView = text(context, LauncherTheme.LABEL_SP).apply { setText(R.string.launcher_widget_drive_mode) }
    private val bigStatus: TextView = text(context, LauncherTheme.LABEL_SP).apply { visibility = View.GONE }
    private val bigContent = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var form = DriveTileForm.COMPACT
    private var fit = DriveModeTileLogic.maxFit(DriveModeTileLogic.DEFAULT_WIDTH_DP.toFloat())
    private var builtKey: Pair<DriveTileForm, List<DriveMode>>? = null
    private val buttons = ArrayList<ModeButton>()

    private class ModeButton(val mode: DriveMode, val root: LinearLayout, val icon: ImageView, val label: TextView)

    override val view: View get() = wrapper

    init {
        WidgetWriter.attach(context)
        CarFeatures.init(context)
        super.view.isClickable = true
        super.view.isFocusable = true
        super.view.setOnClickListener { cycle() }
        super.view.pressFeedback()

        theme.bind {
            // Büyük biçim yalnız ızgarada cam panel içinde çizilir ([SahneGrid.usesOwnView]): kendi kart zemini çift çerçeve yapar.
            bigCard.background = null
            bigTitle.setTextColor(LauncherTheme.TEXT_SECONDARY)
            bigStatus.setTextColor(LauncherTheme.TEXT_SECONDARY)
            bigIcon.setTint(LauncherTheme.TEXT_SECONDARY)
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(bigIcon)
            addView(gap(context, 10))
            addView(bigTitle)
            addView(bigStatus, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = context.dp(12) })
        }
        bigStatus.gravity = Gravity.END
        bigCard.addView(header, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        bigCard.addView(gap(context, 10, vertical = true))
        bigCard.addView(bigContent, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        bigCard.visibility = View.GONE
        wrapper.addView(super.view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        wrapper.addView(bigCard, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // Gerçek genişlik ölçülünce tek sıraya sığan düğme sayısı yeniden hesaplanır (yalnız sayı değişirse çizilir).
        bigCard.addOnLayoutChangeListener { v, l, _, r, _, _, _, _, _ ->
            val widthDp = (r - l) / context.resources.displayMetrics.density
            val f = DriveModeTileLogic.maxFit(widthDp)
            if (v.width > 0 && f != fit) { fit = f; if (form == DriveTileForm.ROW) bind() }
        }
    }

    override fun applySpan(span: Span) {
        form = DriveModeTileLogic.formFor(span)
        val big = form != DriveTileForm.COMPACT
        // Gizli 2x2 ağacı kendi kademesinde kalır (şerit ve geri dönüş için); yalnızca görünürlük değişir.
        super.applySpan(if (big) Span(2, 2) else span)
        super.view.visibility = if (big) View.GONE else View.VISIBLE
        bigCard.visibility = if (big) View.VISIBLE else View.GONE
    }

    override fun stripTap(part: Int) = cycle()

    private fun cycle() {
        val current = pending ?: if (snapshot.connected && snapshot.hasDriveMode()) DriveModes.fromRead(snapshot.driveMode) else null
        val to = DriveModes.next(current, DriveModes.available(CarFeatures.config109)) ?: return
        send(to)
    }

    /** 4x2 / 4x4 düğmesi: o moda doğrudan yazar; zaten o moddaysa (okunan ya da bekleyen) hiçbir şey göndermez. */
    private fun select(to: DriveMode) {
        val current = pending ?: if (snapshot.connected && snapshot.hasDriveMode()) DriveModes.fromRead(snapshot.driveMode) else null
        if (current == null || to == current) return
        send(to)
    }

    private fun send(to: DriveMode) {
        if (LauncherDemo.enabled) return
        pending = to
        bind()
        main.removeCallbacks(clearPending)
        main.postDelayed(clearPending, CONFIRM_MS)
        DriveModeRequests.mark(SystemClock.elapsedRealtime())
        io.runSafely {
            val sent = LauncherEdition.sendItemValue(CarInfoProxy.getInstance(), VDEventCarInfo.MODULE_NEW_ENERGY, NewEnergyID.ID_DRIVE_MODE, to.value)
            // Yazma reddedildiyse (neden gösterildi) iyimser hedef hemen bırakılır.
            if (!sent) main.post { main.removeCallbacks(clearPending); pending = null; bind() }
        }
    }

    override fun onHidden() {
        super.onHidden()
        main.removeCallbacks(clearPending)
        pending = null
    }

    override fun bind() {
        val read = if (snapshot.connected && snapshot.hasDriveMode()) DriveModes.fromRead(snapshot.driveMode) else null
        // Araç hedefe geçtiyse bekleme biter.
        if (pending != null && read == pending) { pending = null; main.removeCallbacks(clearPending) }
        val shown = pending ?: read
        if (form != DriveTileForm.COMPACT) renderBig(read, shown)
        if (shown == null) {
            setIcon(R.drawable.ic_mdi_car_sports, LauncherTheme.TEXT_SECONDARY)
            showMissing()
            return
        }
        val mode = shown.value
        // Normal modda ikon ikincil renkte kalır; diğer modlarda tema açıksa vurgu, kapalıysa modun kendi rengi.
        val tint = when {
            mode == DriveAccent.NORMAL -> LauncherTheme.TEXT_SECONDARY
            DriveAccent.enabled(context) -> LauncherTheme.ACCENT
            else -> DriveAccent.accentFor(mode, LauncherTheme.night) ?: LauncherTheme.TEXT_SECONDARY
        }
        setIcon(R.drawable.ic_mdi_car_sports, tint)
        // 2x2'de ortada büyük mod ikonu (vurgu renginde), altında mod adı.
        setHeroIcon(R.drawable.ic_mdi_car_sports, tint)
        setValue(context.getString(shown.label), LauncherTheme.TEXT)
        showDetail(null)
    }

    /** 4x2 / 4x4: düğmeleri (yalnız mod listesi ya da biçim değişince yeniden kurarak) kurar ve durum renklerini verir. */
    private fun renderBig(read: DriveMode?, shown: DriveMode?) {
        val enabled = shown != null
        val available = DriveModes.available(CarFeatures.config109)
        // Araç seçiciyi gizliyorsa (boş liste) yalnız mevcut mod, tıklanamaz biçimde gösterilir.
        val modes = when {
            available.isEmpty() -> listOfNotNull(shown)
            form == DriveTileForm.ROW -> DriveModeTileLogic.rowModes(available, shown, fit)
            else -> available
        }
        bigStatus.visibility = if (enabled) View.GONE else View.VISIBLE
        if (!enabled) bigStatus.setText(R.string.launcher_waiting_data)
        val key = form to modes
        if (key != builtKey) { builtKey = key; buildButtons(modes) }
        val pendingMode = pending
        buttons.forEach { b ->
            val st = DriveModeTileLogic.buttonState(b.mode, read, pendingMode, enabled)
            val accent = LauncherTheme.ACCENT
            val (fill, stroke, fg, ic) = when (st) {
                DriveButtonState.SELECTED -> Style(accent, 0, LauncherTheme.ON_ACCENT, LauncherTheme.ON_ACCENT)
                DriveButtonState.PENDING -> Style((accent and 0x00FFFFFF) or 0x66000000, accent, LauncherTheme.TEXT, LauncherTheme.TEXT)
                DriveButtonState.IDLE -> Style(LauncherTheme.CONTROL, 0, LauncherTheme.TEXT, LauncherTheme.TEXT_SECONDARY)
                DriveButtonState.DISABLED -> Style(LauncherTheme.CONTROL, 0, LauncherTheme.TEXT_SECONDARY, LauncherTheme.TEXT_SECONDARY)
            }
            b.root.background = rounded(context, fill, BUTTON_RADIUS_DP, stroke)
            b.label.setTextColor(fg)
            b.icon.setTint(ic)
            b.root.alpha = if (st == DriveButtonState.DISABLED) 0.45f else 1f
            val canTap = enabled && b.mode in available
            b.root.isEnabled = canTap
            b.root.isClickable = canTap
        }
    }

    private data class Style(val fill: Int, val stroke: Int, val fg: Int, val ic: Int)

    private fun buildButtons(modes: List<DriveMode>) {
        bigContent.removeAllViews()
        buttons.clear()
        val grid = form == DriveTileForm.GRID
        val cols = if (grid) DriveModeTileLogic.gridColumns(modes.size) else modes.size.coerceAtLeast(1)
        val rows = modes.chunked(cols)
        rows.forEachIndexed { ri, chunk ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in 0 until cols) {
                val mode = chunk.getOrNull(i)
                val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { if (i > 0) marginStart = context.dp(BUTTON_GAP_DP) }
                if (mode == null) { row.addView(View(context), lp); continue }
                val b = modeButton(mode, grid)
                buttons.add(b)
                row.addView(b.root, lp)
            }
            bigContent.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { if (ri > 0) topMargin = context.dp(BUTTON_GAP_DP) })
        }
    }

    private fun modeButton(mode: DriveMode, grid: Boolean): ModeButton {
        val ic = icon(context, DriveModeTileLogic.iconFor(mode), if (grid) 44 else 32)
        val name = context.getString(mode.label)
        val label = text(context, if (grid) LauncherTheme.BODY_SP else LauncherTheme.LABEL_SP, medium = true).apply {
            text = name
            gravity = Gravity.CENTER
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumHeight = context.dp(LauncherTheme.TOUCH_MIN_DP)
            contentDescription = name
            isFocusable = true
            setPadding(context.dp(4), context.dp(6), context.dp(4), context.dp(6))
            addView(ic)
            addView(gap(context, 4, vertical = true))
            addView(label, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            setOnClickListener { select(mode) }
            pressFeedback()
        }
        return ModeButton(mode, root, ic, label)
    }

    private companion object {
        /** Araç yeni modu bu süre içinde okumazsa iyimser hedef bırakılır (ComfortTile.CONFIRM_MS gibi). */
        const val CONFIRM_MS = 2_500L
        const val ROW_PAD_DP = DriveModeTileLogic.ROW_PADDING_DP
        const val BUTTON_GAP_DP = DriveModeTileLogic.BUTTON_GAP_DP
        const val BUTTON_RADIUS_DP = 16f
    }
}
