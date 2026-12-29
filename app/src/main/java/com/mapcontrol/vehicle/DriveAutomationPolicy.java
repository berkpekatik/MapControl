package com.mapcontrol.vehicle;

import com.mapcontrol.vehicle.DriveAutomationProfiles.Rule;

import java.util.ArrayList;
import java.util.List;

/**
 * Sürüş Otomasyonu karar mantığı (Android bağımlılığı yok). Motor her tick'te hız ve okunan modu
 * verir, bu sınıf ne yapılacağını söyler. Zaman monoton milisaniye (ör. elapsedRealtime).
 *
 * - Yukarı geçiş: eşik aynen; geri sayım > 0 ise bildirimli geri sayım, 0 ise 2 sn eşik üstü sonra direkt.
 * - Aşağı geçiş: kuralın dönüş hızı (varsayılan eşik − 5 km/s) altına inince geri sayım > 0 ise bildirimli
 *   geri sayım (hız dönüş hızının üstüne çıkarsa iptal), 0 ise 5 sn kalınca sessiz.
 * - İki değişiklik arası en az 15 sn.
 * - Okunan mod son yazılandan farklıysa (3 sn okuma payından sonra): yazma öncesi moddaysa araç
 *   reddetmiştir (bir kez yeniden dene, sonra vazgeç); başka moddaysa sürücü elle değiştirmiştir
 *   (kontak yeniden açılana kadar dur). Arazi modu her zaman elle sayılır.
 * - Serbest aralık: araca yazılmaz; sürücü modu değiştirirse duraklama olmaz, yalnız izlenir.
 * - adoptCurrentMode: kontak açıkken ayar değişince aracın o anki modu esas alınır, hemen yazılmaz.
 */
public final class DriveAutomationPolicy {

    public static final long DOWN_HOLD_MS = 5000;
    public static final long DIRECT_UP_HOLD_MS = 2000;
    public static final long MIN_GAP_MS = 15000;
    public static final long READBACK_GRACE_MS = 3000;
    public static final int UNKNOWN = Integer.MIN_VALUE;

    public enum Kind { NONE, START_COUNTDOWN, CANCEL_COUNTDOWN, APPLY, PAUSED_MANUAL, REJECTED }

    public static final class Decision {
        public final Kind kind;
        public final int mode;
        public final long deadlineMs;

        Decision(Kind kind, int mode, long deadlineMs) {
            this.kind = kind;
            this.mode = mode;
            this.deadlineMs = deadlineMs;
        }
    }

    private static final Decision NONE = new Decision(Kind.NONE, UNKNOWN, 0);

    private final List<Rule> rules;
    private final long countdownMs;

    private int activeBand;
    private int applyingBand;
    private int lastTickMode;
    private int lastSentMode;
    private int modeBeforeWrite;
    private boolean hasApplied;
    private long lastAppliedAt;
    private boolean awaitingReadback;
    private boolean retried;
    private boolean paused;
    private int rejectedBand;
    private int dismissedBand;
    private int pendingBand;
    private long pendingDeadline;
    private boolean pendingDown;
    private int upBandSeen;
    private long upSince;
    private long downSince;
    private boolean adopting;

    public DriveAutomationPolicy(List<Rule> rules, int countdownSec) {
        this.rules = new ArrayList<>(rules);
        this.countdownMs = Math.max(0, countdownSec) * 1000L;
        reset();
    }

    /**
     * Sürüş sırasında ayar değişti: sıfırdan başla ama ilk tick'te yazma; aracın o anki modunu
     * esas al. Yeni kurallar bir sonraki eşik geçişinde devreye girer.
     */
    public void adoptCurrentMode() {
        reset();
        adopting = true;
    }

    /** Kontak açılışı: her şey sıfırdan. */
    public void reset() {
        adopting = false;
        activeBand = -1;
        applyingBand = -1;
        lastTickMode = UNKNOWN;
        lastSentMode = UNKNOWN;
        modeBeforeWrite = UNKNOWN;
        hasApplied = false;
        lastAppliedAt = 0;
        awaitingReadback = false;
        retried = false;
        paused = false;
        rejectedBand = -1;
        dismissedBand = -1;
        clearPending();
        clearHolds();
    }

    public Decision onTick(long nowMs, int speedKmh, int currentMode) {
        if (paused) return NONE;
        if (speedKmh < 0 || currentMode == UNKNOWN) {
            clearHolds();
            if (pendingBand != -1) {
                clearPending();
                return new Decision(Kind.CANCEL_COUNTDOWN, UNKNOWN, 0);
            }
            return NONE;
        }
        lastTickMode = currentMode;

        if (DriveAutomationProfiles.isTerrainMode(currentMode)) return pause();

        boolean inKeep = activeBand != -1 && isKeep(activeBand);
        if (inKeep && !(hasApplied && nowMs - lastAppliedAt < READBACK_GRACE_MS)) {
            // Serbest aralıkta sürücünün seçimi izlenir, elle değişiklik sayılmaz.
            lastSentMode = currentMode;
            awaitingReadback = false;
            retried = false;
        }

        if (lastSentMode != UNKNOWN) {
            if (currentMode == lastSentMode) {
                awaitingReadback = false;
            } else {
                if (hasApplied && nowMs - lastAppliedAt < READBACK_GRACE_MS) return NONE;
                if (awaitingReadback && currentMode == modeBeforeWrite) {
                    if (!retried) {
                        retried = true;
                        return apply(activeBand, nowMs);
                    }
                    awaitingReadback = false;
                    retried = false;
                    lastSentMode = currentMode;
                    rejectedBand = activeBand;
                    clearPending();
                    return new Decision(Kind.REJECTED, rules.get(activeBand).mode, 0);
                }
                return pause();
            }
        }

        if (activeBand == -1) {
            int band = DriveAutomationProfiles.bandFor(rules, speedKmh);
            int target = rules.get(band).mode;
            if (adopting || target == DriveAutomationProfiles.MODE_KEEP || currentMode == target) {
                adopting = false;
                activeBand = band;
                lastSentMode = currentMode;
                return NONE;
            }
            return apply(band, nowMs);
        }

        int upBand = DriveAutomationProfiles.bandFor(rules, speedKmh);
        int downBand = activeBand;
        while (downBand > 0 && speedKmh < DriveAutomationProfiles.returnKmh(rules, downBand)) downBand--;
        boolean gapOk = !hasApplied || nowMs - lastAppliedAt >= MIN_GAP_MS;
        if (dismissedBand != -1 && upBand != dismissedBand) dismissedBand = -1;

        if (pendingBand != -1 && pendingDown) {
            if (downBand >= activeBand) {
                clearPending();
                return new Decision(Kind.CANCEL_COUNTDOWN, UNKNOWN, 0);
            }
            if (downBand < pendingBand && rules.get(downBand).mode != rules.get(pendingBand).mode) {
                return silentTo(downBand, currentMode) ? cancelTo(downBand) : startCountdown(downBand, nowMs, true);
            }
            if (nowMs >= pendingDeadline) return apply(pendingBand, nowMs);
            return NONE;
        }

        if (pendingBand != -1) {
            if (upBand < pendingBand) {
                clearPending();
                return new Decision(Kind.CANCEL_COUNTDOWN, UNKNOWN, 0);
            }
            if (upBand > pendingBand && isKeep(upBand)) {
                clearPending();
                setActiveBand(upBand);
                return new Decision(Kind.CANCEL_COUNTDOWN, UNKNOWN, 0);
            }
            if (upBand > pendingBand && rules.get(upBand).mode != rules.get(pendingBand).mode) {
                return startCountdown(upBand, nowMs, false);
            }
            if (nowMs >= pendingDeadline) return apply(pendingBand, nowMs);
            return NONE;
        }

        if (upBand > activeBand) {
            downSince = -1;
            if (silentTo(upBand, currentMode)) {
                setActiveBand(upBand);
                return NONE;
            }
            if (upBand == dismissedBand || !gapOk) return NONE;
            if (countdownMs > 0) return startCountdown(upBand, nowMs, false);
            if (upSince == -1 || upBandSeen != upBand) {
                upSince = nowMs;
                upBandSeen = upBand;
                return NONE;
            }
            return nowMs - upSince >= DIRECT_UP_HOLD_MS ? apply(upBand, nowMs) : NONE;
        }
        upSince = -1;

        if (downBand < activeBand) {
            if (silentTo(downBand, currentMode)) {
                setActiveBand(downBand);
                return NONE;
            }
            if (countdownMs > 0) {
                if (downBand == dismissedBand || !gapOk) return NONE;
                return startCountdown(downBand, nowMs, true);
            }
            if (downSince == -1) {
                downSince = nowMs;
                return NONE;
            }
            return nowMs - downSince >= DOWN_HOLD_MS && gapOk ? apply(downBand, nowMs) : NONE;
        }
        downSince = -1;
        return NONE;
    }

    /** Motor modu araca yazdıktan sonra çağırır. */
    public void onApplied(int mode, long nowMs) {
        if (applyingBand != -1 && applyingBand != activeBand) {
            setActiveBand(applyingBand);
            retried = false;
        }
        applyingBand = -1;
        lastSentMode = mode;
        modeBeforeWrite = lastTickMode;
        hasApplied = true;
        lastAppliedAt = nowMs;
        awaitingReadback = true;
        clearPending();
        clearHolds();
    }

    /** Orta ekran kartındaki "İptal". */
    public void onUserCancel() {
        if (pendingBand == -1) return;
        dismissedBand = pendingBand;
        clearPending();
    }

    public boolean isPaused() {
        return paused;
    }

    public boolean isRejected() {
        return rejectedBand != -1 && rejectedBand == activeBand;
    }

    public int activeBand() {
        return activeBand;
    }

    public int pendingMode() {
        return pendingBand == -1 ? UNKNOWN : rules.get(pendingBand).mode;
    }

    /** Bekleyen geri sayım düşüş yönünde mi (kartta ↓). */
    public boolean pendingIsDown() {
        return pendingBand != -1 && pendingDown;
    }

    public long pendingDeadlineMs() {
        return pendingBand == -1 ? 0 : pendingDeadline;
    }

    private Decision apply(int band, long nowMs) {
        applyingBand = band;
        clearPending();
        return new Decision(Kind.APPLY, rules.get(band).mode, nowMs);
    }

    private Decision startCountdown(int band, long nowMs, boolean down) {
        pendingBand = band;
        pendingDown = down;
        pendingDeadline = nowMs + countdownMs;
        return new Decision(Kind.START_COUNTDOWN, rules.get(band).mode, pendingDeadline);
    }

    private Decision pause() {
        paused = true;
        clearPending();
        clearHolds();
        return new Decision(Kind.PAUSED_MANUAL, UNKNOWN, 0);
    }

    private boolean isKeep(int band) {
        return rules.get(band).mode == DriveAutomationProfiles.MODE_KEEP;
    }

    /** Yazmadan geçilen aralık: Serbest, aynı kural modu ya da araç zaten hedef modda. */
    private boolean silentTo(int band, int currentMode) {
        int target = rules.get(band).mode;
        return target == DriveAutomationProfiles.MODE_KEEP
                || target == rules.get(activeBand).mode
                || target == currentMode;
    }

    private void setActiveBand(int band) {
        if (band != activeBand) rejectedBand = -1;
        activeBand = band;
    }

    /** Geri sayım sürerken hedef sessiz geçilebilir hale geldi (Serbest / araç zaten o modda). */
    private Decision cancelTo(int band) {
        clearPending();
        setActiveBand(band);
        return new Decision(Kind.CANCEL_COUNTDOWN, UNKNOWN, 0);
    }

    private void clearPending() {
        pendingDown = false;
        pendingBand = -1;
        pendingDeadline = 0;
    }

    private void clearHolds() {
        upSince = -1;
        upBandSeen = -1;
        downSince = -1;
    }
}
