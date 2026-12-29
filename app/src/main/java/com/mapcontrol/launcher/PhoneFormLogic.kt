package com.mapcontrol.launcher

/**
 * Telefon panelinin boyut biçimine ([CardForm]) göre ne göstereceği (saf; JVM'de sınanır). Kart bilgi katmanlarıyla büyür:
 *  - COMPACT (4×2): tek satır — son arama çipi + en çok 2 favori + (ayar açıksa) sesli asistan düğmesi; "Tümü" yer varsa.
 *  - STANDARD (4×4): bugünkü panel (değişmedi).
 *  - EXPANDED (4×6): STANDARD + altında en çok [EXPANDED_RECENTS] ek son arama satırı.
 */
internal object PhoneFormLogic {
    /** Desteklenen biçimler; [CardFormSupport] kaydıyla aynı olmalı. */
    val SUPPORTED: Set<CardForm> = setOf(CardForm.COMPACT, CardForm.STANDARD, CardForm.EXPANDED)

    /** EXPANDED'da favorilerin altındaki son arama satırı sayısı. */
    const val EXPANDED_RECENTS = 2

    /** COMPACT tek satırı, yalnız içerik varken (bağlı değil / izin / yükleniyor / boş durumlar mesaj görünümü kullanır). */
    fun usesMiniRow(form: CardForm, state: PhoneUiLogic.PanelState): Boolean =
        form == CardForm.COMPACT && state == PhoneUiLogic.PanelState.CONTENT

    /** Asistan şeridi: COMPACT'ta şerit yok (düğme satırın içinde), diğerlerinde ayar ne diyorsa. */
    fun showAssistantStrip(form: CardForm, settingOn: Boolean): Boolean = settingOn && form != CardForm.COMPACT

    /** COMPACT satırında asistan düğmesi: yalnız ayar açıksa. */
    fun showMiniAssistant(form: CardForm, settingOn: Boolean): Boolean = settingOn && form == CardForm.COMPACT

    /** COMPACT satırındaki favori sayısı: son arama çipi ve asistan düğmesi yer tuttukça azalır (1–3). */
    fun miniFavoriteCount(hasLast: Boolean, assistant: Boolean): Int = when {
        hasLast && assistant -> 1
        hasLast || assistant -> 2
        else -> 3
    }

    /** COMPACT satırında "Tümü" hücresi: çip + asistan + favori zaten genişliği doldurduysa yok. */
    fun miniShowAll(hasLast: Boolean, assistant: Boolean): Boolean = !(hasLast && assistant)

    /** EXPANDED'da gösterilecek ek son aramalar: "Son arama" kartındaki kayıt tekrar edilmez. */
    fun extraRecents(form: CardForm, recents: List<PhoneRecent>, last: PhoneRecent?): List<PhoneUiLogic.RecentRow> =
        if (form != CardForm.EXPANDED) emptyList()
        else PhoneUiLogic.recentRows(recents.filter { it != last }, EXPANDED_RECENTS)
}
