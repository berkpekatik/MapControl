package com.mapcontrol.ui.menu

import android.content.Context
import android.content.SharedPreferences
import com.mapcontrol.trip.AppBackup

/** Yan menü sekme kimlikleri (MainActivity / SideRailBuilder ile aynı sayılar). */
object MenuTabs {
    const val WIFI = 0
    const val FILE = 1
    const val PROJECTION = 3
    const val APPS = 5
    const val DRIVE_MODE = 6
    const val SETTINGS = 7
    const val WELCOME_SOUND = 8
    const val VEHICLE_INFO = 9
    const val EQUALIZER = 11
    const val CLIMATE_AUTOMATION = 12
    const val FACE_RECOGNITION = 13
    const val CAMERA_360 = 14
    const val SPLIT_SCREEN = 15
    const val SUNROOF_AUTOMATION = 16
    const val HOME_SCREEN = 17
    const val WALLPAPER = 18
    const val FILE_BROWSER = 19
    const val ABOUT = 20
    const val DRIVE_AUTOMATION = 21
    const val EXTRA = 22
}

/**
 * Menü tercihleri kurulum ve Ayarlar tarafından paylaşılır.
 * Kart adı prefs'e yazılır; yeniden adlandırılırsa eski seçim kaybolur.
 */
enum class MenuCard(val tabs: Set<Int>) {
    LAUNCHER(setOf(MenuTabs.HOME_SCREEN)),
    /** Yalnız duvar kağıdını destekleyen ekranlarda sorulur (bkz. WallpaperThemeCatalog.isSupportedScreen). */
    WALLPAPER(setOf(MenuTabs.WALLPAPER)),
    // MAP eskiden göstergeyi de içeriyordu. Gösterge artık sabit.
    MAP(setOf(MenuTabs.SPLIT_SCREEN)),
    SOUND(setOf(MenuTabs.EQUALIZER)),
    WELCOME(setOf(MenuTabs.WELCOME_SOUND)),
    AUTOMATION(setOf(MenuTabs.CLIMATE_AUTOMATION)),
    SUNROOF(setOf(MenuTabs.SUNROOF_AUTOMATION)),
    DRIVE_AUTOMATION(setOf(MenuTabs.DRIVE_AUTOMATION)),
    MEMORY(setOf(MenuTabs.DRIVE_MODE)),
    FILES(setOf(MenuTabs.FILE_BROWSER)),
    /** Eskiden yüz tanımayla tek karttı; ad korunur ki kayıtlı seçim 360° kamerada kalsın. */
    CAMERA(setOf(MenuTabs.CAMERA_360)),
    FACE(setOf(MenuTabs.FACE_RECOGNITION)),
    TECH(setOf(MenuTabs.VEHICLE_INFO)),
    ABOUT(setOf(MenuTabs.ABOUT)),
    EXTRA(setOf(MenuTabs.EXTRA)),
}

/**
 * Menü görünürlüğü. Yalnız menü satırlarını gizler; hiçbir özelliğin ayarını değiştirmez.
 * Kayıt yoksa (güncellemeyle gelen kullanıcı, anketi atlayan) her şey görünür.
 */
object MenuProfile {

    const val KEY_CARDS = "menuCards"

    /** Kayıt anında var olan kart adları: sonradan eklenen kartlar eski seçimde "seçilmedi" sayılmasın. */
    const val KEY_CARDS_KNOWN = "menuCardsKnown"

    /** [KEY_CARDS_KNOWN] öncesi kayıtların bildiği kartlar. */
    private val LEGACY_KNOWN = setOf("LAUNCHER", "MAP", "SOUND", "WELCOME", "AUTOMATION", "MEMORY", "CAMERA", "TECH")

    /** Ankete bakılmaksızın her zaman görünen menüler. */
    @JvmField
    val ALWAYS: Set<Int> = setOf(MenuTabs.WIFI, MenuTabs.APPS, MenuTabs.FILE, MenuTabs.PROJECTION,
        MenuTabs.DRIVE_MODE, MenuTabs.HOME_SCREEN, MenuTabs.SETTINGS)

    // Keep the original card keys in saved profiles for compatibility with earlier versions.
    val fixedCards = MenuCard.values().filterTo(linkedSetOf()) { ALWAYS.containsAll(it.tabs) }
    val optionalCards = MenuCard.values().toSet() - fixedCards

    /** [cards] null: hepsi. Hiçbir karta ait olmayan sekmeler (ör. günlük) her zaman görünür. */
    @JvmStatic
    fun isVisible(tab: Int, cards: Set<MenuCard>?): Boolean {
        if (cards == null || tab in ALWAYS) return true
        val owners = MenuCard.values().filter { tab in it.tabs }
        return owners.isEmpty() || owners.any { it in cards }
    }

    /** Bütün kartlar seçildiyse "hepsi" (null) saklanır: sonradan eklenen menüler de görünür. */
    @JvmStatic
    fun normalize(cards: Set<MenuCard>?): Set<MenuCard>? =
        if (cards == null || cards.containsAll(MenuCard.values().toList())) null else cards

    @JvmStatic
    fun encode(cards: Set<MenuCard>): Set<String> = cards.mapTo(LinkedHashSet()) { it.name }

    /**
     * Bilinmeyen adlar (eski/yeni sürüm) yok sayılır. Kayıt anında olmayan kartlar ([known] dışında) seçili sayılır;
     * Ayrılan menüler eski grubun seçimini devralır.
     * [known] null: [KEY_CARDS_KNOWN] öncesi kayıt.
     */
    @JvmStatic
    @JvmOverloads
    fun decode(raw: Set<String>?, known: Set<String>? = null): Set<MenuCard>? {
        if (raw == null) return null
        val seen = known ?: LEGACY_KNOWN
        return MenuCard.values().filterTo(LinkedHashSet()) { card ->
            when {
                card.name in seen -> card.name in raw
                card == MenuCard.FACE -> MenuCard.CAMERA.name in raw
                card == MenuCard.SUNROOF || card == MenuCard.DRIVE_AUTOMATION -> MenuCard.AUTOMATION.name in raw
                else -> true
            }
        }
    }

    @JvmStatic
    fun cards(context: Context): Set<MenuCard>? {
        val p = prefs(context)
        return decode(p.getStringSet(KEY_CARDS, null), p.getStringSet(KEY_CARDS_KNOWN, null))
    }

    @JvmStatic
    fun save(context: Context, cards: Set<MenuCard>?) {
        write(prefs(context).edit(), cards).apply()
    }

    fun write(edit: SharedPreferences.Editor, cards: Set<MenuCard>?): SharedPreferences.Editor {
        val normalized = normalize(cards?.plus(fixedCards))
        if (normalized == null) {
            edit.remove(KEY_CARDS).remove(KEY_CARDS_KNOWN)
        } else {
            edit.putStringSet(KEY_CARDS, encode(normalized))
                .putStringSet(KEY_CARDS_KNOWN, encode(MenuCard.values().toSet()))
        }
        return edit
    }

    @JvmStatic
    fun isTabVisible(context: Context, tab: Int): Boolean = isVisible(tab, cards(context))

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(AppBackup.FILE_MAIN, Context.MODE_PRIVATE)
}
