package com.mapcontrol.launcher

import android.content.Context
import android.graphics.drawable.Drawable
import androidx.annotation.StringRes
import com.mapcontrol.R

/**
 * Ana ekran kart stili. [CLASSIC] bugünkü opak cam ([GlassDrawable]); [GLASS] arkadaki zeminin bulanık kopyasını
 * gösteren buzlu cam ([FrostedGlassDrawable]). Varsayılan [CLASSIC]: seçilmedikçe hiçbir ekran değişmez.
 */
enum class CardStyle(val key: String, @StringRes val label: Int) {
    CLASSIC("classic", R.string.launcher_card_style_classic),
    GLASS("glass", R.string.launcher_card_style_glass);

    companion object {
        fun fromKey(key: String?): CardStyle = values().firstOrNull { it.key == key } ?: CLASSIC
    }
}

/** Cam stilinde zemine eklenen renk: sürüş modunun vurgusu, sabit renkli lekeler ya da yalnız seçili arka plan rengi. */
enum class GlassGround(val key: String, @StringRes val label: Int) {
    DRIVE("drive", R.string.launcher_glass_ground_drive),
    COLORFUL("colorful", R.string.launcher_glass_ground_colorful),
    BACKGROUND("background", R.string.launcher_glass_ground_background);

    companion object {
        fun fromKey(key: String?): GlassGround = values().firstOrNull { it.key == key } ?: DRIVE
    }
}

/** Cam saydamlığı: [LOW] az saydam (daha opak, en okunur), [HIGH] çok saydam. */
enum class GlassLevel(val key: String, @StringRes val label: Int) {
    LOW("low", R.string.launcher_glass_level_low),
    MEDIUM("medium", R.string.launcher_glass_level_medium),
    HIGH("high", R.string.launcher_glass_level_high);

    companion object {
        fun fromKey(key: String?): GlassLevel = values().firstOrNull { it.key == key } ?: MEDIUM
    }
}

/**
 * Kart stili tercihleri (profil başına, [ThemeMode] ile aynı dosya). Değerler [load] ile belleğe alınır: çizim sırasında
 * SharedPreferences okunmaz. [load] etkinlik kurulurken ve her tema yenilemesinde çağrılır.
 */
object CardStylePrefs {
    private const val PREFS_NAME = "launcher_settings"
    private const val KEY_STYLE = "card_style"
    private const val KEY_GROUND = "glass_ground"
    private const val KEY_LEVEL = "glass_level"

    var style: CardStyle = CardStyle.CLASSIC
        private set
    var ground: GlassGround = GlassGround.DRIVE
        private set
    var level: GlassLevel = GlassLevel.MEDIUM
        private set

    val isGlass: Boolean get() = style == CardStyle.GLASS

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(context: Context) {
        val p = prefs(context)
        style = CardStyle.fromKey(p.getString(Profiles.key(context, KEY_STYLE), null))
        ground = GlassGround.fromKey(p.getString(Profiles.key(context, KEY_GROUND), null))
        level = GlassLevel.fromKey(p.getString(Profiles.key(context, KEY_LEVEL), null))
    }

    fun setStyle(context: Context, value: CardStyle) {
        style = value
        prefs(context).edit().putString(Profiles.key(context, KEY_STYLE), value.key).apply()
    }

    fun setGround(context: Context, value: GlassGround) {
        ground = value
        prefs(context).edit().putString(Profiles.key(context, KEY_GROUND), value.key).apply()
    }

    fun setLevel(context: Context, value: GlassLevel) {
        level = value
        prefs(context).edit().putString(Profiles.key(context, KEY_LEVEL), value.key).apply()
    }
}

/**
 * Doğrudan zeminin üstünde duran kapların (yan paneller, başlık kapsülleri, alt çubuk) yüzeyi. Klasik stilde birebir
 * bugünkü [GlassDrawable]; Cam stilinde [FrostedGlassDrawable]. İç içe duran küçük parçalar bunu kullanmaz: buzlu cam
 * zemini örnekler, altındaki paneli değil.
 */
internal fun containerGlass(
    context: Context,
    radiusDp: Float = Sahne.PANEL_RADIUS_DP,
    shadow: Float = 1f,
    control: Boolean = false,
): Drawable =
    if (CardStylePrefs.isGlass) FrostedGlassDrawable(context, radiusDp, shadow, control)
    else GlassDrawable(context, radiusDp, shadow = shadow, control = control)
