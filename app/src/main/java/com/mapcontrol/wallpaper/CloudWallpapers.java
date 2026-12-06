package com.mapcontrol.wallpaper;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.mapcontrol.BuildConfig;
import com.mapcontrol.api.CloudApi;
import com.mapcontrol.api.CloudToken;
import com.mapcontrol.trip.TripRecorder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Üyenin hesabındaki duvar kağıtları (adbauth.web): araç token'ıyla yalnızca okunur
 * ({@code GET /api/cars/{vin}/wallpapers}, {@code GET /api/cars/{vin}/wallpapers/{id}/data}). Yükleme ve silme
 * web'den ya da mobil uygulamadan yapılır. Arka plan iş parçacığında çağrılır; hata fırlatmaz.
 * <p>Herkese açık galeri ({@code /api/public/wallpapers}): üyelerin paylaştığı görseller yalnızca GUID ile adreslenir.
 * Liste, önizleme ve indirme <b>hesapsızdır</b> (telefon eşleşmesi gerekmez); eşleşme varsa araç token'ı da gönderilir ki
 * "beğendin mi / senin mi" dolsun. Beğeni üyenin hesabına yazıldığı için eşleşme ister
 * ({@code PUT|DELETE /api/cars/{vin}/public-wallpapers/{guid}/vote}).
 */
public final class CloudWallpapers {

    /** Sunucu görsel başına 5 MB tutar; yanıtta küçük pay bırakılır. */
    static final int MAX_DOWNLOAD = 5 * 1024 * 1024 + 1024;
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 60_000;
    /** Araçtaki kopyanın öneki ({@code cloud_<id>_<ad>.jpg|png}); aynı görsel ikinci kez indirilmez. */
    public static final String FILE_PREFIX = "cloud_";
    /** Herkese açık galeriden indirilenlerin öneki ({@code pub_<guid12>_<ad>}). */
    public static final String PUBLIC_FILE_PREFIX = "pub_";
    /** Sunucu önizlemeyi en çok 300 KB tutar. */
    static final int MAX_THUMB = 300 * 1024 + 1024;
    public static final String SORT_TOP = "top";
    public static final String SORT_NEW = "new";

    public enum Status { OK, NO_ACCOUNT, OFFLINE, ERROR }

    public static final class Item {
        /** Hesap görselinde sunucu kimliği; herkese açık görselde 0. */
        public final int id;
        /** Herkese açık görselin GUID'i (tire yok); hesap görselinde {@code null}. */
        @Nullable
        public final String publicId;
        @NonNull
        public final String name;
        public final int bytes;
        public final int width;
        public final int height;
        /** Herkese açık görsel: maskeli paylaşan adı, beğeni, bu üye beğendi mi, kendisinin mi, önizleme var mı. */
        @NonNull
        public final String owner;
        public int votes;
        public boolean voted;
        public final boolean mine;
        public final boolean hasThumb;

        Item(int id, @NonNull String name, int bytes, int width, int height) {
            this(id, null, name, bytes, width, height, "", 0, false, false, false);
        }

        Item(int id, @Nullable String publicId, @NonNull String name, int bytes, int width, int height,
             @NonNull String owner, int votes, boolean voted, boolean mine, boolean hasThumb) {
            this.id = id;
            this.publicId = publicId;
            this.name = name;
            this.bytes = bytes;
            this.width = width;
            this.height = height;
            this.owner = owner;
            this.votes = votes;
            this.voted = voted;
            this.mine = mine;
            this.hasThumb = hasThumb;
        }

        public boolean isPublic() {
            return publicId != null;
        }

        /** Ekranda "şu an uygulanıyor" takibi için tek anahtar. */
        @NonNull
        public String key() {
            return publicId != null ? "p:" + publicId : "a:" + id;
        }

        @NonNull
        public String formatSize() {
            if (bytes >= 1024 * 1024) {
                return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
            }
            return Math.max(1, bytes / 1024) + " KB";
        }

        /**
         * SVWallpaper'daki kopyanın adı: {@code cloud_<id>_<ad>} (klasörde tanınsın diye ad da eklenir). İndirilen dosya
         * klasörde kalır; hesaptan silinse bile araçtaki kopya durur ve yerel galeride görünür.
         */
        @NonNull
        public String localBaseName() {
            StringBuilder safe = new StringBuilder();
            for (int i = 0; i < name.length() && safe.length() < 40; i++) {
                char c = name.charAt(i);
                if (Character.isLetterOrDigit(c) || c == '-' || c == '_') {
                    safe.append(c);
                } else if (c == ' ' && safe.length() > 0 && safe.charAt(safe.length() - 1) != '_') {
                    safe.append('_');
                }
            }
            return localPrefix() + safe;
        }

        /** Bu görselin araçtaki kopyasını adından bağımsız bulmak için önek: {@code cloud_<id>_} ya da {@code pub_<guid12>_}. */
        @NonNull
        public String localPrefix() {
            if (publicId != null) {
                return PUBLIC_FILE_PREFIX + publicId.substring(0, Math.min(12, publicId.length())) + "_";
            }
            return FILE_PREFIX + id + "_";
        }
    }

    public static final class ListResult {
        @NonNull
        public final Status status;
        @NonNull
        public final List<Item> items;
        public final int maxCount;

        ListResult(@NonNull Status status, @NonNull List<Item> items, int maxCount) {
            this.status = status;
            this.items = items;
            this.maxCount = maxCount;
        }
    }

    public static final class PublicListResult {
        @NonNull
        public final Status status;
        @NonNull
        public final List<Item> items;
        public final int total;
        /** Beğeni verilebilir mi (araç telefonla eşleşmiş, hesap token'ı var). */
        public final boolean canVote;

        PublicListResult(@NonNull Status status, @NonNull List<Item> items, int total, boolean canVote) {
            this.status = status;
            this.items = items;
            this.total = total;
            this.canVote = canVote;
        }
    }

    private CloudWallpapers() {
    }

    /** Hesap bağlantısı var mı (şase okunmuş ve telefon araç token'ını vermiş). */
    public static boolean ready(@NonNull Context context) {
        String vin = TripRecorder.get(context).vinOrEmpty();
        return !vin.isEmpty() && CloudToken.bearer(context, vin) != null;
    }

    @NonNull
    public static ListResult list(@NonNull Context context) {
        String vin = TripRecorder.get(context).vinOrEmpty();
        String bearer = vin.isEmpty() ? null : CloudToken.bearer(context, vin);
        if (bearer == null) {
            return new ListResult(Status.NO_ACCOUNT, Collections.emptyList(), 0);
        }
        HttpURLConnection conn = null;
        try {
            conn = open(vin, "", bearer);
            int code = conn.getResponseCode();
            if (code == 401) {
                CloudToken.clear(context); // telefon yenisini verene kadar denenmez
                return new ListResult(Status.NO_ACCOUNT, Collections.emptyList(), 0);
            }
            if (code / 100 != 2) {
                return new ListResult(Status.ERROR, Collections.emptyList(), 0);
            }
            JSONObject root = new JSONObject(new String(read(conn.getInputStream(), 256 * 1024), StandardCharsets.UTF_8));
            JSONArray array = root.optJSONArray("items");
            List<Item> items = new ArrayList<>();
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    JSONObject o = array.optJSONObject(i);
                    if (o == null || o.optInt("id", 0) <= 0) {
                        continue;
                    }
                    items.add(new Item(o.optInt("id"), o.optString("name", ""), o.optInt("bytes"),
                            o.optInt("width"), o.optInt("height")));
                }
            }
            return new ListResult(Status.OK, Collections.unmodifiableList(items), root.optInt("maxCount", 5));
        } catch (java.io.IOException e) {
            return new ListResult(Status.OFFLINE, Collections.emptyList(), 0);
        } catch (Exception e) {
            return new ListResult(Status.ERROR, Collections.emptyList(), 0);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /** Herkese açık galeri sayfası ({@code sort}: {@link #SORT_TOP} ya da {@link #SORT_NEW}). */
    @NonNull
    public static PublicListResult listPublic(@NonNull Context context, @NonNull String sort, int skip, int take) {
        String bearer = optionalBearer(context);
        boolean canVote = bearer != null;
        HttpURLConnection conn = null;
        try {
            conn = openPublic("/wallpapers?sort=" + (SORT_NEW.equals(sort) ? SORT_NEW : SORT_TOP)
                    + "&skip=" + Math.max(0, skip) + "&take=" + Math.max(1, take), bearer);
            int code = conn.getResponseCode();
            if (code / 100 != 2) {
                return new PublicListResult(Status.ERROR, Collections.emptyList(), 0, canVote);
            }
            JSONObject root = new JSONObject(new String(read(conn.getInputStream(), 512 * 1024), StandardCharsets.UTF_8));
            JSONArray array = root.optJSONArray("items");
            List<Item> items = new ArrayList<>();
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    JSONObject o = array.optJSONObject(i);
                    String pid = o == null ? "" : o.optString("id", "");
                    if (!isSafeId(pid)) {
                        continue;
                    }
                    items.add(new Item(0, pid, o.optString("name", ""), o.optInt("bytes"),
                            o.optInt("width"), o.optInt("height"), o.optString("owner", ""),
                            o.optInt("votes"), o.optBoolean("voted"), o.optBoolean("mine"), o.optBoolean("hasThumb")));
                }
            }
            return new PublicListResult(Status.OK, Collections.unmodifiableList(items),
                    root.optInt("total", items.size()), canVote);
        } catch (java.io.IOException e) {
            return new PublicListResult(Status.OFFLINE, Collections.emptyList(), 0, canVote);
        } catch (Exception e) {
            return new PublicListResult(Status.ERROR, Collections.emptyList(), 0, canVote);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /** Herkese açık görselin küçük önizlemesi (JPEG); yoksa {@code null}. */
    @Nullable
    public static byte[] downloadPublicThumb(@NonNull Context context, @NonNull String publicId) {
        return isSafeId(publicId) ? fetchPublic("/wallpapers/" + publicId + "/thumb", MAX_THUMB) : null;
    }

    /**
     * Beğeni ver ya da geri al. Dönüş: {@code {votes, voted ? 1 : 0}}; başarısızsa {@code null}.
     */
    @Nullable
    public static int[] vote(@NonNull Context context, @NonNull String publicId, boolean up) {
        String vin = TripRecorder.get(context).vinOrEmpty();
        String bearer = vin.isEmpty() ? null : CloudToken.bearer(context, vin);
        if (bearer == null || !isSafeId(publicId)) {
            return null;
        }
        HttpURLConnection conn = null;
        try {
            conn = openPath(vin, "/public-wallpapers/" + publicId + "/vote", bearer, up ? "PUT" : "DELETE");
            if (up) {
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(0);
                conn.getOutputStream().close();
            }
            int code = conn.getResponseCode();
            if (code == 401) {
                CloudToken.clear(context);
                return null;
            }
            if (code / 100 != 2) {
                return null;
            }
            JSONObject root = new JSONObject(new String(read(conn.getInputStream(), 16 * 1024), StandardCharsets.UTF_8));
            return new int[]{root.optInt("votes"), root.optBoolean("voted") ? 1 : 0};
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /** Görselin baytları (hesap ya da herkese açık); hesap yoksa, ağ yoksa ya da sunucu reddederse {@code null}. */
    @Nullable
    public static byte[] download(@NonNull Context context, @NonNull Item item) {
        if (item.publicId != null) {
            return isSafeId(item.publicId)
                    ? fetchPublic("/wallpapers/" + item.publicId + "/data", MAX_DOWNLOAD)
                    : null;
        }
        return download(context, item.id);
    }

    /** Eşleşme varsa araç token'ı (hesapsız uçlarda yalnızca kişiselleştirme için), yoksa {@code null}. */
    @Nullable
    private static String optionalBearer(@NonNull Context context) {
        String vin = TripRecorder.get(context).vinOrEmpty();
        return vin.isEmpty() ? null : CloudToken.bearer(context, vin);
    }

    /** Hesapsız herkese açık içerik ({@code /api/public/…}). */
    @Nullable
    private static byte[] fetchPublic(@NonNull String path, int max) {
        HttpURLConnection conn = null;
        try {
            conn = openPublic(path, null);
            int code = conn.getResponseCode();
            if (code / 100 != 2) {
                return null;
            }
            return read(conn.getInputStream(), max);
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /** Sunucudan gelen GUID yalnızca onaltılık olmalı (yola eklenir). */
    static boolean isSafeId(@Nullable String id) {
        if (id == null || id.length() != 32) {
            return false;
        }
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F'))) {
                return false;
            }
        }
        return true;
    }

    /** Hesap görselinin baytları; hesap yoksa, ağ yoksa ya da sunucu reddederse {@code null}. */
    @Nullable
    public static byte[] download(@NonNull Context context, int id) {
        String vin = TripRecorder.get(context).vinOrEmpty();
        String bearer = vin.isEmpty() ? null : CloudToken.bearer(context, vin);
        if (bearer == null) {
            return null;
        }
        HttpURLConnection conn = null;
        try {
            conn = open(vin, "/" + id + "/data", bearer);
            int code = conn.getResponseCode();
            if (code == 401) {
                CloudToken.clear(context);
                return null;
            }
            if (code / 100 != 2) {
                return null;
            }
            return read(conn.getInputStream(), MAX_DOWNLOAD);
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static HttpURLConnection open(String vin, String suffix, String bearer) throws java.io.IOException {
        return openPath(vin, "/wallpapers" + suffix, bearer, "GET");
    }

    private static HttpURLConnection openPublic(String path, @Nullable String bearer) throws java.io.IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(CloudApi.API_ROOT + "/api/public" + path).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        if (bearer != null) {
            conn.setRequestProperty("Authorization", "Bearer " + bearer);
        }
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("X-App-Version", BuildConfig.VERSION_NAME + "+" + BuildConfig.VERSION_CODE);
        return conn;
    }

    private static HttpURLConnection openPath(String vin, String path, String bearer, String method) throws java.io.IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(
                CloudApi.API_ROOT + "/api/cars/" + vin + path).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setRequestProperty("Authorization", "Bearer " + bearer);
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("X-App-Version", BuildConfig.VERSION_NAME + "+" + BuildConfig.VERSION_CODE);
        return conn;
    }

    private static byte[] read(InputStream in, int max) throws java.io.IOException {
        try (InputStream stream = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[32 * 1024];
            int n;
            while ((n = stream.read(buf)) > 0) {
                if (out.size() + n > max) {
                    throw new java.io.IOException("too large");
                }
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }
}
