package com.mapcontrol.dvr.ipc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * :cam surecinde istemcinin (ana surec) actigi kaynaklari izler; istemci olunce
 * birakilacaklari verir. Saf Java, binder yok. Tek istemci varsayilir.
 */
public final class CameraClients {
    /** Istemci olunce uygulanacak temizlik. */
    public static final class Cleanup {
        public final List<String> releaseTags;
        public final boolean clearPreview;
        public final boolean clearAux;

        Cleanup(List<String> releaseTags, boolean clearPreview, boolean clearAux) {
            this.releaseTags = releaseTags;
            this.clearPreview = clearPreview;
            this.clearAux = clearAux;
        }
    }

    private final Set<String> tags = new LinkedHashSet<>();
    private boolean preview;
    private boolean aux;

    public synchronized void onAcquire(String tag) {
        if (tag != null) tags.add(tag);
    }

    public synchronized void onRelease(String tag) {
        tags.remove(tag);
    }

    public synchronized void onPreviewSet() {
        preview = true;
    }

    public synchronized void onPreviewCleared() {
        preview = false;
    }

    public synchronized void onAuxSet() {
        aux = true;
    }

    public synchronized void onAuxCleared() {
        aux = false;
    }

    public synchronized Cleanup onClientDied() {
        Cleanup c = new Cleanup(Collections.unmodifiableList(new ArrayList<>(tags)), preview, aux);
        tags.clear();
        preview = false;
        aux = false;
        return c;
    }
}
