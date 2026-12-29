package com.mapcontrol.launcher

import androidx.annotation.DrawableRes
import com.mapcontrol.R

/** Sürüş modu kutucuğunun biçimi: 2x2 mevcut düzen, 4x2 tek sıra, 4x4 ızgara. */
internal enum class DriveTileForm { COMPACT, ROW, GRID }

/** Bir mod düğmesinin durumu: seçili (araç okudu), bekleyen (dokunuldu, okuma bekleniyor), normal ya da soluk. */
internal enum class DriveButtonState { SELECTED, PENDING, IDLE, DISABLED }

/**
 * Sürüş modu kutucuğunun saf mantığı (JVM'de sınanır): hangi mod hangi biçimde gösterilir, kaç düğme sığar,
 * hangi düğme vurgulanır. Mod listesi [DriveModes.available]'dan gelir; araçta olmayan mod asla önerilmez.
 */
internal object DriveModeTileLogic {
    /** Tek sıradaki düğmenin en küçük genişliği (dp): 22sp "Normal" yazısı sığsın; dokunma hedefi ≥ 64dp'nin üstünde. */
    const val MIN_BUTTON_DP = 80
    const val BUTTON_GAP_DP = 8
    const val ROW_PADDING_DP = 12

    /** Genişlik henüz ölçülmediyse kullanılan varsayılan (dikey araçtaki 4 sütun, en dar durum). */
    const val DEFAULT_WIDTH_DP = 398

    /**
     * Önem sırası (kısalırken ilk korunanlar): Normal, Spor, Eko, Kar, Arazi, Kum, Çamur.
     */
    private val PRIORITY = listOf(
        DriveMode.NORMAL, DriveMode.SPORT, DriveMode.ECO, DriveMode.SNOW,
        DriveMode.OFFROAD, DriveMode.SAND, DriveMode.MUD,
    )

    fun formFor(span: Span): DriveTileForm = when {
        span.w < 4 -> DriveTileForm.COMPACT
        span.h >= 4 -> DriveTileForm.GRID
        else -> DriveTileForm.ROW
    }

    /** [widthDp] genişlikli kutuda tek sıraya sığan düğme sayısı (en az 1). */
    fun maxFit(widthDp: Float): Int {
        val inner = widthDp - 2 * ROW_PADDING_DP
        return ((inner + BUTTON_GAP_DP) / (MIN_BUTTON_DP + BUTTON_GAP_DP)).toInt().coerceAtLeast(1)
    }

    /**
     * Tek sırada gösterilecek modlar: hepsi sığıyorsa [available] aynen; sığmıyorsa önem sırasına göre en çok [maxFit]
     * tanesi, [current] (okunan ya da bekleyen mod) listede varsa HER ZAMAN görünür. Sonuç [available] sırasındadır.
     */
    fun rowModes(available: List<DriveMode>, current: DriveMode?, maxFit: Int): List<DriveMode> {
        val fit = maxFit.coerceAtLeast(1)
        if (available.size <= fit) return available
        val keep = LinkedHashSet<DriveMode>()
        if (current != null && current in available) keep.add(current)
        for (m in PRIORITY) {
            if (keep.size >= fit) break
            if (m in available) keep.add(m)
        }
        return available.filter { it in keep }
    }

    /** Izgara sütunu: 1-3 mod kendi sayısı kadar, 4 mod 2x2, daha fazlası 3 sütun. */
    fun gridColumns(count: Int): Int = when {
        count <= 3 -> count.coerceAtLeast(1)
        count == 4 -> 2
        else -> 3
    }

    /** Bir modun düğme durumu. Bilinmiyor/bağlantı yok ([enabled] false): hepsi soluk. */
    fun buttonState(mode: DriveMode, read: DriveMode?, pending: DriveMode?, enabled: Boolean): DriveButtonState = when {
        !enabled -> DriveButtonState.DISABLED
        pending != null -> if (mode == pending) DriveButtonState.PENDING else DriveButtonState.IDLE
        mode == read -> DriveButtonState.SELECTED
        else -> DriveButtonState.IDLE
    }

    @DrawableRes
    fun iconFor(mode: DriveMode): Int = when (mode) {
        DriveMode.ECO -> R.drawable.ic_mdi_leaf
        DriveMode.NORMAL -> R.drawable.ic_mdi_car
        DriveMode.SPORT -> R.drawable.ic_mdi_speedometer
        DriveMode.SNOW -> R.drawable.ic_mdi_snowflake
        DriveMode.MUD -> R.drawable.ic_drive_mode_mud
        DriveMode.OFFROAD -> R.drawable.ic_mdi_terrain
        DriveMode.SAND -> R.drawable.ic_drive_mode_sand
    }
}
