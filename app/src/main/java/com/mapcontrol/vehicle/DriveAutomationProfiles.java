package com.mapcontrol.vehicle;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Sürüş Otomasyonu profilleri: hız alt sınırı → sürüş modu kuralları.
 * Kural yalnız alt sınır taşır; üst sınır bir sonraki kuralın alt sınırıdır, böylece
 * aralıklar arasında boşluk ya da çakışma oluşamaz. İlk kural her zaman 0 km/s.
 */
public final class DriveAutomationProfiles {

    public static final int MODE_ECO = 0;
    public static final int MODE_NORMAL = 1;
    public static final int MODE_SPORT = 2;
    /** Serbest: bu aralıkta mod değiştirilmez, sürücü istediği modda kalır. Araca hiç yazılmaz. */
    public static final int MODE_KEEP = -1;

    public static final int MAX_RULES = 6;

    private DriveAutomationProfiles() {
    }

    /** Varsayılan geri dönüş payı: eşiğin 5 km/s altı. */
    public static final int DEFAULT_RETURN_GAP_KMH = 5;
    /** "Geri dönme": hız ne kadar düşerse düşsün bir önceki moda dönülmez. */
    public static final int NO_RETURN_GAP = -1;

    /**
     * fromKmh: bu moda geçilen hız. returnGapKmh: hız (fromKmh − pay) altına inince bir önceki
     * moda dönülür. Pay eşikle birlikte taşınır; etkin dönüş hızı için {@link #returnKmh} kullan.
     */
    public static final class Rule {
        public final int fromKmh;
        public final int mode;
        public final int returnGapKmh;

        public Rule(int fromKmh, int mode) {
            this(fromKmh, mode, DEFAULT_RETURN_GAP_KMH);
        }

        public Rule(int fromKmh, int mode, int returnGapKmh) {
            this.fromKmh = fromKmh;
            this.mode = mode;
            this.returnGapKmh = returnGapKmh == NO_RETURN_GAP ? NO_RETURN_GAP : Math.max(0, returnGapKmh);
        }

        public Rule withFrom(int from) {
            return new Rule(from, mode, returnGapKmh);
        }

        public Rule withMode(int newMode) {
            return new Rule(fromKmh, newMode, returnGapKmh);
        }

        /** 0 ya da altı: geri dönme. */
        public Rule withReturnKmh(int returnKmh) {
            return new Rule(fromKmh, mode, returnKmh <= 0 ? NO_RETURN_GAP : fromKmh - returnKmh);
        }
    }

    public static final class Profile {
        public final String id;
        public final String name;
        public final List<Rule> rules;

        public Profile(String id, String name, List<Rule> rules) {
            this.id = id;
            this.name = name;
            this.rules = Collections.unmodifiableList(new ArrayList<>(rules));
        }
    }

    /** Kuralda seçilebilen modlar: Eco, Normal, Sport, Serbest. */
    public static boolean isRuleMode(int mode) {
        return mode == MODE_ECO || mode == MODE_NORMAL || mode == MODE_SPORT || mode == MODE_KEEP;
    }

    /** Arazi modları: Snow 3, Mud 4, Offroad 5, Sand 7. */
    public static boolean isTerrainMode(int mode) {
        return mode == 3 || mode == 4 || mode == 5 || mode == 7;
    }

    public static Profile defaultProfile() {
        List<Rule> rules = new ArrayList<>();
        rules.add(new Rule(0, MODE_ECO));
        rules.add(new Rule(60, MODE_NORMAL));
        return new Profile("default", "Şehir/Yol", rules);
    }

    /** @return null geçerliyse; değilse hata anahtarı. */
    public static String validate(List<Rule> rules) {
        if (rules == null || rules.isEmpty()) return "empty";
        if (rules.size() > MAX_RULES) return "too_many";
        if (rules.get(0).fromKmh != 0) return "first_not_zero";
        for (int i = 0; i < rules.size(); i++) {
            Rule r = rules.get(i);
            if (!isRuleMode(r.mode)) return "bad_mode";
            if (i > 0 && r.fromKmh <= rules.get(i - 1).fromKmh) return "not_increasing";
        }
        return null;
    }

    /** Hızın düştüğü aralığın indeksi: alt sınırı hıza eşit ya da altında olan son kural. */
    public static int bandFor(List<Rule> rules, int speedKmh) {
        int band = 0;
        for (int i = 0; i < rules.size(); i++) {
            if (rules.get(i).fromKmh <= speedKmh) band = i;
        }
        return band;
    }

    public static final int STEP_KMH = 5;
    public static final int MAX_THRESHOLD_KMH = 250;
    public static final int NEW_RULE_GAP_KMH = 40;

    /**
     * Kartın − / + düğmesi: eşiği 5 km/s kaydırır, komşu eşiklere 5 km/s'den fazla yaklaşmaz.
     * İlk kural (0 km/s) kilitlidir. Böylece düğmeler geçersiz profil üretemez.
     */
    public static int stepThreshold(List<Rule> rules, int index, int direction) {
        int current = rules.get(index).fromKmh;
        if (index == 0) return 0;
        int min = rules.get(index - 1).fromKmh + STEP_KMH;
        int max = index + 1 < rules.size() ? rules.get(index + 1).fromKmh - STEP_KMH : MAX_THRESHOLD_KMH;
        int next = current + Integer.signum(direction) * STEP_KMH;
        if (next < min || next > max) return current;
        return next;
    }

    /**
     * Kuralın etkin geri dönüş hızı: hız bunun altına inince bir önceki moda dönülür.
     * Önceki eşiğin en az 5 km/s üstünde, kendi eşiğinin üstünde değil. İlk kural ve "geri dönme"
     * için 0 (hız 0'ın altına inemeyeceğinden hiç dönülmez).
     */
    public static int returnKmh(List<Rule> rules, int index) {
        if (!hasReturn(rules, index)) return 0;
        Rule r = rules.get(index);
        int min = rules.get(index - 1).fromKmh + STEP_KMH;
        int value = r.fromKmh - r.returnGapKmh;
        return Math.max(Math.min(min, r.fromKmh), Math.min(r.fromKmh, value));
    }

    public static boolean hasReturn(List<Rule> rules, int index) {
        return index > 0 && rules.get(index).returnGapKmh != NO_RETURN_GAP;
    }

    /**
     * Dönüş tutamacının − / + düğmesi: 5 km/s kaydırır. En alt değerden bir − daha "geri dönme"
     * (0) yapar; oradan + en alt değere döner.
     */
    public static int stepReturn(List<Rule> rules, int index, int direction) {
        int current = returnKmh(rules, index);
        if (index <= 0) return current;
        int max = rules.get(index).fromKmh;
        int min = Math.min(max, rules.get(index - 1).fromKmh + STEP_KMH);
        if (!hasReturn(rules, index)) return direction > 0 ? min : 0;
        if (direction < 0 && current <= min) return 0;
        int next = current + Integer.signum(direction) * STEP_KMH;
        if (next < min || next > max) return current;
        return next;
    }

    /** Karta dokunma: Eco → Normal → Sport → Serbest → Eco. */
    public static int nextRuleMode(int mode) {
        switch (mode) {
            case MODE_ECO: return MODE_NORMAL;
            case MODE_NORMAL: return MODE_SPORT;
            case MODE_SPORT: return MODE_KEEP;
            default: return MODE_ECO;
        }
    }

    /** "+ Kural": son eşiğin 40 km/s üstü, bir sonraki mod. */
    public static Rule newRuleAfter(List<Rule> rules) {
        Rule last = rules.get(rules.size() - 1);
        int from = Math.min(MAX_THRESHOLD_KMH, last.fromKmh + NEW_RULE_GAP_KMH);
        return new Rule(from, nextRuleMode(last.mode));
    }

    /** Hız şeridinin sağ ucu: son eşik + 40, en az 160 km/s. */
    public static int bandScaleMax(List<Rule> rules) {
        return Math.max(160, rules.get(rules.size() - 1).fromKmh + NEW_RULE_GAP_KMH);
    }

    /**
     * Orta ekran bildirim kartı konumu: 0 üst sol, 1 üst orta, 2 üst sağ, 3 alt sol, 4 alt orta, 5 alt sağ,
     * 6 orta sol, 7 merkez, 8 orta sağ (orta satır sonradan eklendi; eski kayıtlar yerinde kalsın diye sonda).
     */
    public static final int NOTICE_POS_COUNT = 9;
    public static final int DEFAULT_NOTICE_POS = 2;

    public static int clampNoticePos(int pos) {
        return pos >= 0 && pos < NOTICE_POS_COUNT ? pos : DEFAULT_NOTICE_POS;
    }

    /** Konumun pencere gravity değeri (Gravity sabitleri derlemede gömülür, Android gerekmez). */
    public static int noticeGravity(int pos) {
        int p = clampNoticePos(pos);
        int vertical = p < 3 ? android.view.Gravity.TOP
                : p < 6 ? android.view.Gravity.BOTTOM : android.view.Gravity.CENTER_VERTICAL;
        switch (p % 3) {
            case 0: return vertical | android.view.Gravity.START;
            case 1: return vertical | android.view.Gravity.CENTER_HORIZONTAL;
            default: return vertical | android.view.Gravity.END;
        }
    }

    /** Üst/alt satırda kenardan 50 dp boşluk; orta satır tam ortada. */
    public static int noticeVerticalMarginDp(int pos) {
        return clampNoticePos(pos) >= 6 ? 0 : 50;
    }

    /** Sol/sağ sütunda kenardan 24 dp; orta sütun tam ortada. */
    public static int noticeHorizontalMarginDp(int pos) {
        return clampNoticePos(pos) % 3 == 1 ? 0 : 24;
    }

    public static String toJson(List<Profile> profiles) {
        try {
            JSONArray arr = new JSONArray();
            for (Profile p : profiles) {
                JSONObject o = new JSONObject();
                o.put("id", p.id);
                o.put("name", p.name);
                JSONArray rs = new JSONArray();
                for (Rule r : p.rules) {
                    JSONObject ro = new JSONObject();
                    ro.put("from", r.fromKmh);
                    ro.put("mode", r.mode);
                    ro.put("gap", r.returnGapKmh);
                    rs.put(ro);
                }
                o.put("rules", rs);
                arr.put(o);
            }
            return arr.toString();
        } catch (Exception e) {
            return "[]";
        }
    }

    /** Bozuk, boş ya da tamamen geçersizse yalnız varsayılan profil döner. */
    public static List<Profile> fromJson(String json) {
        List<Profile> out = new ArrayList<>();
        if (json != null && !json.isEmpty()) {
            try {
                JSONArray arr = new JSONArray(json);
                for (int i = 0; i < arr.length(); i++) {
                    try {
                        JSONObject o = arr.getJSONObject(i);
                        JSONArray rs = o.getJSONArray("rules");
                        List<Rule> rules = new ArrayList<>();
                        for (int j = 0; j < rs.length(); j++) {
                            JSONObject ro = rs.getJSONObject(j);
                            rules.add(new Rule(ro.getInt("from"), ro.getInt("mode"),
                                    ro.optInt("gap", DEFAULT_RETURN_GAP_KMH)));
                        }
                        if (validate(rules) != null) continue;
                        out.add(new Profile(o.getString("id"), o.getString("name"), rules));
                    } catch (Exception ignored) {
                        // tek profil bozuksa atla
                    }
                }
            } catch (Exception ignored) {
                // tüm JSON bozuk
            }
        }
        if (out.isEmpty()) out.add(defaultProfile());
        return out;
    }
}
