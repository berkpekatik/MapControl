package com.mapcontrol.ext;

import android.app.Activity;
import android.app.Service;
import android.content.Context;
import android.view.View;

/**
 * Yalnız bazı derlemelerde bulunan ek özellikler için uzantı noktası. Uygulama bunu {@link DevExtensionsLoader}
 * ile bulur; uygulayan sınıf derlemede yoksa hiçbir şey olmaz (ek sekme görünmez, servis kancası çağrılmaz).
 */
public interface DevExtensions {
    /** Yan menüdeki ek sekmenin başlığı; null ise sekme yok. */
    String extraTabTitle(Context context);

    /** Ek sekmenin içeriği; her açılışta yeniden kurulur. */
    View buildExtraTab(Activity activity);

    /** Uzun ömürlü servis açıldı (MapControlService). */
    void onServiceCreate(Service service);

    void onServiceDestroy(Service service);
}
