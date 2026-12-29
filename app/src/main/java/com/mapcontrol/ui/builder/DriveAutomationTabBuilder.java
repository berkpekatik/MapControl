package com.mapcontrol.ui.builder;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.widget.AppCompatImageView;

import com.mapcontrol.R;
import com.mapcontrol.ui.theme.UiStyles;
import com.mapcontrol.vehicle.DriveAutomationEngine;
import com.mapcontrol.vehicle.DriveAutomationPolicy;
import com.mapcontrol.vehicle.DriveAutomationProfiles;
import com.mapcontrol.vehicle.DriveAutomationProfiles.Profile;
import com.mapcontrol.vehicle.DriveAutomationProfiles.Rule;
import com.mapcontrol.vehicle.DriveAutomationStore;
import com.mapcontrol.vehicle.DriveModeNoticeOverlay;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Sürüş Otomasyonu sekmesi (araç ekranı düzeni): üstte renkli hız şeridi ve anlık hız işaretçisi,
 * altta her kural için büyük kart. Eşikler − / + ile 5 km/s adımla değişir (klavye yok), karta
 * dokunmak modu Eco → Normal → Sport → Serbest çevirir (Serbest: o aralıkta mod ellenmez). Her değişiklik anında kaydedilir; düğmeler geçersiz
 * profil üretemez. Şeridin altındaki geçiş rozetine dokununca o geçişin geri dönüş hızı ayarlanır;
 * eşik ile dönüş hızı arasındaki bölge şeritte açık renkle gösterilir.
 */
public class DriveAutomationTabBuilder implements DriveAutomationEngine.Listener {

    public interface Callback {
        void log(String message);
    }

    private static final int COLOR_ECO = Color.rgb(0x34, 0xC7, 0x7B);
    private static final int COLOR_NORMAL = Color.rgb(0x3D, 0x8B, 0xFD);
    private static final int COLOR_SPORT = Color.rgb(0xFF, 0x5A, 0x4E);
    private static final int COLOR_KEEP = Color.rgb(0x8A, 0x94, 0xA3);

    private final Context context;
    private final Callback callback;
    private final DriveAutomationEngine engine;
    private final float density;

    private boolean portrait;
    private LinearLayout profileRow;
    private LinearLayout band;
    private FrameLayout bandFrame;
    private View marker;
    private TextView markerLabel;
    private LinearLayout keys;
    private TextView statusView;
    private TextView countdownValue;
    private FrameLayout handleRow;
    private final List<View> returnShades = new ArrayList<>();
    private final List<View> handles = new ArrayList<>();
    private LinearLayout returnEditor;
    private int editingReturn = -1;
    private final Runnable closeEditor = () -> {
        editingReturn = -1;
        renderReturnUi();
    };

    private final List<Rule> rules = new ArrayList<>();
    private String profileId;
    private String profileName;
    private DriveAutomationEngine.Status lastStatus;

    public DriveAutomationTabBuilder(Context context, Callback callback) {
        this.context = context;
        this.callback = callback;
        this.engine = DriveAutomationEngine.getInstance(context);
        this.density = context.getResources().getDisplayMetrics().density;
    }

    public View build() {
        engine.removeListener(this);
        portrait = context.getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(12), dp(24), dp(32));

        root.addView(buildTopRow());
        root.addView(buildBand(), matchWrap(dp(18)));
        handleRow = new FrameLayout(context);
        handleRow.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> positionReturnUi());
        root.addView(handleRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(64)));
        returnEditor = new LinearLayout(context);
        returnEditor.setOrientation(LinearLayout.HORIZONTAL);
        returnEditor.setGravity(Gravity.CENTER_VERTICAL);
        returnEditor.setPadding(dp(24), dp(14), dp(16), dp(14));
        returnEditor.setVisibility(View.GONE);
        root.addView(returnEditor, matchWrap(dp(10)));
        keys = new LinearLayout(context);
        keys.setOrientation(LinearLayout.VERTICAL);
        root.addView(keys, matchWrap(dp(18)));
        root.addView(buildBottomRow(), matchWrap(dp(18)));
        root.addView(buildNoticePosRow(), matchWrap(dp(14)));
        root.addView(buildCloseOemRow(), matchWrap(dp(14)));

        Profile active = DriveAutomationStore.getActiveProfile(context);
        load(active);
        lastStatus = engine.getStatus();
        engine.addListener(this);
        return root;
    }

    /** Sekmeden çıkarken motor dinleyicisini bırakır. */
    public void detach() {
        engine.removeListener(this);
        if (returnEditor != null) returnEditor.removeCallbacks(closeEditor);
    }

    @Override
    public void onDriveAutomationStatus(DriveAutomationEngine.Status s) {
        lastStatus = s;
        if (statusView != null) statusView.setText(statusText(s));
        positionMarker();
    }

    // ---- Üst satır: başlık, profiller, anahtar ----

    private View buildTopRow() {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(context);
        title.setText(R.string.drive_auto_title);
        title.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.setTextSize(title, R.dimen.text_size_title);
        UiStyles.setFontStyle(title, Typeface.BOLD);
        title.setPadding(0, 0, dp(24), 0);
        row.addView(title);

        profileRow = new LinearLayout(context);
        profileRow.setOrientation(LinearLayout.HORIZONTAL);
        profileRow.setGravity(Gravity.CENTER_VERTICAL);
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(profileRow);
        row.addView(scroll, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        CompoundButton sw = UiStyles.createLargeSwitch(context);
        sw.setChecked(DriveAutomationStore.isEnabled(context));
        sw.setOnCheckedChangeListener((b, on) -> {
            DriveAutomationStore.setEnabled(context, on);
            callback.log("Sürüş Otomasyonu: " + (on ? "Açık" : "Kapalı"));
        });
        row.addView(sw);
        return row;
    }

    private void renderProfiles() {
        profileRow.removeAllViews();
        for (Profile p : DriveAutomationStore.getProfiles(context)) {
            profileRow.addView(chip(p.name, p.id.equals(profileId), v -> {
                DriveAutomationStore.setActiveProfileId(context, p.id);
                callback.log("Sürüş Otomasyonu profili: " + p.name);
                load(p);
            }));
        }
        profileRow.addView(chip(context.getString(R.string.drive_auto_new_profile), false, v -> newProfile()));
    }

    // ---- Hız şeridi ----

    private View buildBand() {
        bandFrame = new FrameLayout(context);
        band = new LinearLayout(context);
        band.setOrientation(LinearLayout.HORIZONTAL);
        band.setClipToOutline(true);
        GradientDrawable clip = new GradientDrawable();
        clip.setCornerRadius(dp(24));
        clip.setColor(Color.TRANSPARENT);
        band.setBackground(clip);
        bandFrame.addView(band, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(portrait ? 110 : 120)));

        marker = new View(context);
        marker.setBackgroundColor(Color.WHITE);
        marker.setElevation(dp(4));
        bandFrame.addView(marker, new FrameLayout.LayoutParams(dp(7), dp(portrait ? 110 : 120)));

        markerLabel = new TextView(context);
        markerLabel.setTextColor(Color.rgb(0x10, 0x13, 0x17));
        markerLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        markerLabel.setTypeface(Typeface.DEFAULT_BOLD);
        markerLabel.setPadding(dp(12), dp(2), dp(12), dp(2));
        GradientDrawable lb = new GradientDrawable();
        lb.setColor(Color.WHITE);
        lb.setCornerRadius(dp(10));
        markerLabel.setBackground(lb);
        markerLabel.setElevation(dp(5));
        bandFrame.addView(markerLabel, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        bandFrame.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            positionMarker();
            positionReturnUi();
        });
        return bandFrame;
    }

    private void renderBand() {
        band.removeAllViews();
        int max = DriveAutomationProfiles.bandScaleMax(rules);
        for (int i = 0; i < rules.size(); i++) {
            Rule r = rules.get(i);
            int to = i + 1 < rules.size() ? rules.get(i + 1).fromKmh : max;
            LinearLayout seg = new LinearLayout(context);
            seg.setOrientation(LinearLayout.VERTICAL);
            seg.setGravity(Gravity.CENTER_VERTICAL);
            seg.setPadding(dp(20), 0, dp(8), 0);
            seg.setBackgroundColor(darken(modeColor(r.mode)));

            TextView name = new TextView(context);
            name.setText(ruleModeName(r.mode));
            name.setTextColor(Color.WHITE);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setSingleLine(true);
            seg.addView(name);

            TextView range = new TextView(context);
            range.setText(i + 1 < rules.size() ? r.fromKmh + " – " + to : r.fromKmh + "+");
            range.setTextColor(Color.argb(220, 255, 255, 255));
            range.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
            range.setSingleLine(true);
            seg.addView(range);

            band.addView(seg, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT,
                    Math.max(1, to - r.fromKmh)));
        }
        positionMarker();
        renderReturnUi();
    }

    // ---- Geri dönüş: şeritteki açık bölge, rozetler, ayar paneli ----

    private void renderReturnUi() {
        for (View v : returnShades) bandFrame.removeView(v);
        returnShades.clear();
        handles.clear();
        handleRow.removeAllViews();
        if (editingReturn >= rules.size()) editingReturn = -1;
        for (int i = 1; i < rules.size(); i++) {
            int index = i;
            View shade = new View(context);
            shade.setBackgroundColor(Color.argb(editingReturn == i ? 110 : 60, 255, 255, 255));
            bandFrame.addView(shade, 1, new FrameLayout.LayoutParams(0, dp(portrait ? 110 : 120)));
            returnShades.add(shade);

            TextView handle = new TextView(context);
            handle.setText(DriveAutomationProfiles.hasReturn(rules, i)
                    ? "↓" + DriveAutomationProfiles.returnKmh(rules, i) : "↓—");
            boolean on = editingReturn == i;
            handle.setTextColor(on ? Color.rgb(0x10, 0x13, 0x17) : UiStyles.color(context, R.color.textPrimary));
            handle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
            handle.setTypeface(Typeface.DEFAULT_BOLD);
            handle.setGravity(Gravity.CENTER);
            handle.setPadding(dp(18), 0, dp(18), 0);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(on ? Color.WHITE : UiStyles.color(context, R.color.surfaceCardInner));
            bg.setCornerRadius(dp(28));
            bg.setStroke(dp(2), modeColor(rules.get(i - 1).mode));
            handle.setBackground(bg);
            handle.setClickable(true);
            handle.setOnClickListener(v -> {
                editingReturn = editingReturn == index ? -1 : index;
                renderReturnUi();
            });
            handleRow.addView(handle, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, dp(56), Gravity.TOP));
            handles.add(handle);
        }
        renderReturnEditor();
        positionReturnUi();
        handleRow.post(this::positionReturnUi);
    }

    private void positionReturnUi() {
        if (bandFrame == null || rules.isEmpty()) return;
        int width = bandFrame.getWidth();
        if (width == 0) return;
        float max = DriveAutomationProfiles.bandScaleMax(rules);
        for (int i = 1; i < rules.size() && i - 1 < returnShades.size(); i++) {
            float from = rules.get(i).fromKmh / max * width;
            float back = (DriveAutomationProfiles.hasReturn(rules, i)
                    ? DriveAutomationProfiles.returnKmh(rules, i) : rules.get(i - 1).fromKmh) / max * width;
            View shade = returnShades.get(i - 1);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) shade.getLayoutParams();
            int w = Math.max(dp(3), Math.round(from - back));
            if (lp.width != w) {
                lp.width = w;
                shade.setLayoutParams(lp);
            }
            shade.setTranslationX(back);

            View handle = handles.get(i - 1);
            float x = from - handle.getWidth() / 2f;
            handle.setTranslationX(Math.max(0, Math.min(width - handle.getWidth(), x)));
        }
    }

    private void renderReturnEditor() {
        returnEditor.removeCallbacks(closeEditor);
        returnEditor.removeAllViews();
        if (editingReturn < 1) {
            returnEditor.setVisibility(View.GONE);
            return;
        }
        int index = editingReturn;
        Rule rule = rules.get(index);
        Rule prev = rules.get(index - 1);
        returnEditor.setVisibility(View.VISIBLE);
        GradientDrawable bg = cardBackground();
        bg.setStroke(dp(2), modeColor(prev.mode));
        returnEditor.setBackground(bg);

        LinearLayout text = new LinearLayout(context);
        text.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(context);
        title.setText(context.getString(R.string.drive_auto_return_title,
                ruleModeName(rule.mode), ruleModeName(prev.mode)));
        title.setTextColor(UiStyles.color(context, R.color.textPrimary));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        text.addView(title);
        TextView hint = new TextView(context);
        hint.setText(context.getString(R.string.drive_auto_return_hint, rule.fromKmh));
        hint.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        text.addView(hint);
        returnEditor.addView(text, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        returnEditor.addView(stepper("−", false, v -> stepReturn(index, -1)));
        TextView value = new TextView(context);
        value.setText(DriveAutomationProfiles.hasReturn(rules, index)
                ? context.getString(R.string.drive_auto_return_value, DriveAutomationProfiles.returnKmh(rules, index))
                : context.getString(R.string.drive_auto_return_none));
        value.setTextColor(UiStyles.color(context, R.color.textPrimary));
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 34);
        value.setTypeface(Typeface.DEFAULT_BOLD);
        value.setGravity(Gravity.CENTER);
        returnEditor.addView(value, new LinearLayout.LayoutParams(dp(260), LinearLayout.LayoutParams.WRAP_CONTENT));
        returnEditor.addView(stepper("+", false, v -> stepReturn(index, +1)));

        TextView close = new TextView(context);
        close.setText("✕");
        close.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        close.setGravity(Gravity.CENTER);
        close.setClickable(true);
        close.setOnClickListener(v -> closeEditor.run());
        returnEditor.addView(close, new LinearLayout.LayoutParams(dp(72), dp(72)));

        returnEditor.postDelayed(closeEditor, 10000);
    }

    private void stepReturn(int index, int direction) {
        int next = DriveAutomationProfiles.stepReturn(rules, index, direction);
        if (next != DriveAutomationProfiles.returnKmh(rules, index)) {
            rules.set(index, rules.get(index).withReturnKmh(next));
            saveAndRender();
        } else {
            renderReturnEditor();
        }
    }

    private void positionMarker() {
        if (marker == null || bandFrame == null || rules.isEmpty()) return;
        DriveAutomationEngine.Status s = lastStatus;
        boolean show = s != null && s.ignitionOn && s.speedKmh >= 0;
        marker.setVisibility(show ? View.VISIBLE : View.GONE);
        markerLabel.setVisibility(show ? View.VISIBLE : View.GONE);
        int width = bandFrame.getWidth();
        if (!show || width == 0) return;
        int max = DriveAutomationProfiles.bandScaleMax(rules);
        float x = Math.min(1f, s.speedKmh / (float) max) * (width - marker.getWidth());
        marker.setTranslationX(x);
        markerLabel.setText(String.valueOf(s.speedKmh));
        float labelX = x + dp(14);
        if (labelX + markerLabel.getWidth() > width) labelX = x - dp(14) - markerLabel.getWidth();
        markerLabel.setTranslationX(labelX);
        markerLabel.setTranslationY(dp(8));
    }

    // ---- Kural kartları ----

    private void renderKeys() {
        keys.removeAllViews();
        int perRow = portrait ? 3 : DriveAutomationProfiles.MAX_RULES + 1;
        int count = rules.size() + (rules.size() < DriveAutomationProfiles.MAX_RULES ? 1 : 0);
        int slots = portrait ? perRow : Math.max(4, count);
        LinearLayout row = null;
        for (int i = 0; i < count; i++) {
            if (row == null || (portrait && i % perRow == 0)) {
                row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setBaselineAligned(false);
                keys.addView(row, matchWrap(keys.getChildCount() == 0 ? 0 : dp(14)));
            }
            View card = i < rules.size() ? buildKey(i) : buildAddKey();
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(portrait ? 300 : 330), 1f);
            if ((portrait ? i % perRow : i) > 0) lp.leftMargin = dp(14);
            row.addView(card, lp);
        }
        // Az kart varken kartlar dev olmasın: boş yer tutucularla satırı doldur.
        if (row != null) {
            int inRow = row.getChildCount();
            for (int i = inRow; i < slots; i++) {
                View filler = new View(context);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1f);
                lp.leftMargin = dp(14);
                row.addView(filler, lp);
            }
        }
    }

    private View buildKey(int index) {
        Rule rule = rules.get(index);
        int color = modeColor(rule.mode);

        FrameLayout frame = new FrameLayout(context);
        frame.setBackground(cardBackground());
        frame.setClipToOutline(true);
        frame.setClickable(true);
        frame.setOnClickListener(v -> {
            rules.set(index, rule.withMode(DriveAutomationProfiles.nextRuleMode(rule.mode)));
            saveAndRender();
        });

        View stripe = new View(context);
        stripe.setBackgroundColor(color);
        frame.addView(stripe, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(10)));

        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(12), dp(26), dp(12), dp(18));

        AppCompatImageView icon = new AppCompatImageView(context);
        icon.setImageResource(modeIcon(rule.mode));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setImageTintList(ColorStateList.valueOf(color));
        col.addView(icon, new LinearLayout.LayoutParams(dp(52), dp(52)));

        TextView name = new TextView(context);
        name.setText(ruleModeName(rule.mode));
        name.setTextColor(color);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setGravity(Gravity.CENTER);
        col.addView(name);

        TextView from = new TextView(context);
        from.setText(String.valueOf(rule.fromKmh));
        from.setTextColor(UiStyles.color(context, R.color.textPrimary));
        from.setTextSize(TypedValue.COMPLEX_UNIT_SP, 46);
        from.setTypeface(Typeface.DEFAULT_BOLD);
        from.setGravity(Gravity.CENTER);
        from.setIncludeFontPadding(false);
        col.addView(from);

        TextView unit = new TextView(context);
        unit.setText(context.getString(R.string.drive_auto_kmh) + "+");
        unit.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
        unit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        unit.setGravity(Gravity.CENTER);
        col.addView(unit);

        if (index > 0) {
            TextView back = new TextView(context);
            back.setText(DriveAutomationProfiles.hasReturn(rules, index)
                    ? context.getString(R.string.drive_auto_return_short, DriveAutomationProfiles.returnKmh(rules, index))
                    : context.getString(R.string.drive_auto_return_none_short));
            back.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
            back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            back.setGravity(Gravity.CENTER);
            back.setPadding(0, dp(4), 0, 0);
            col.addView(back);
        }

        View spacer = new View(context);
        col.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1f));

        LinearLayout steps = new LinearLayout(context);
        steps.setOrientation(LinearLayout.HORIZONTAL);
        steps.setGravity(Gravity.CENTER);
        boolean locked = index == 0;
        steps.addView(stepper("−", locked, v -> step(index, -1)));
        View gap = new View(context);
        steps.addView(gap, new LinearLayout.LayoutParams(dp(12), 1));
        steps.addView(stepper("+", locked, v -> step(index, +1)));
        col.addView(steps);

        frame.addView(col, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        if (index != 0) {
            TextView remove = new TextView(context);
            remove.setText("✕");
            remove.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
            remove.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
            remove.setGravity(Gravity.CENTER);
            remove.setClickable(true);
            remove.setOnClickListener(v -> {
                rules.remove(index);
                saveAndRender();
            });
            FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.TOP | Gravity.END);
            rlp.topMargin = dp(12);
            frame.addView(remove, rlp);
        }
        return frame;
    }

    private View buildAddKey() {
        TextView add = new TextView(context);
        add.setText(R.string.drive_auto_add_rule);
        add.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
        add.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        add.setTypeface(Typeface.DEFAULT_BOLD);
        add.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(24));
        bg.setColor(Color.TRANSPARENT);
        bg.setStroke(dp(2), UiStyles.color(context, R.color.automationCardStroke), dp(12), dp(8));
        add.setBackground(bg);
        add.setClickable(true);
        add.setOnClickListener(v -> {
            if (rules.size() >= DriveAutomationProfiles.MAX_RULES) return;
            rules.add(DriveAutomationProfiles.newRuleAfter(rules));
            saveAndRender();
        });
        return add;
    }

    private void step(int index, int direction) {
        int next = DriveAutomationProfiles.stepThreshold(rules, index, direction);
        if (next == rules.get(index).fromKmh) return;
        rules.set(index, rules.get(index).withFrom(next));
        saveAndRender();
    }

    // ---- Alt satır: bildirim süresi, durum, profil silme ----

    private View buildBottomRow() {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), dp(14), dp(20), dp(14));
        row.setBackground(cardBackground());

        LinearLayout countdown = new LinearLayout(context);
        countdown.setOrientation(LinearLayout.VERTICAL);
        TextView label = new TextView(context);
        label.setText(R.string.drive_auto_countdown);
        label.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.setTextSize(label, R.dimen.text_size_medium);
        UiStyles.setFontStyle(label, Typeface.BOLD);
        countdown.addView(label);
        TextView hint = new TextView(context);
        hint.setText(R.string.drive_auto_countdown_hint);
        hint.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
        UiStyles.setTextSize(hint, R.dimen.text_size_small);
        countdown.addView(hint);
        row.addView(countdown);

        LinearLayout stepRow = new LinearLayout(context);
        stepRow.setOrientation(LinearLayout.HORIZONTAL);
        stepRow.setGravity(Gravity.CENTER_VERTICAL);
        stepRow.setPadding(dp(20), 0, dp(20), 0);
        stepRow.addView(stepper("−", false, v -> changeCountdown(-1)));
        countdownValue = new TextView(context);
        countdownValue.setTextColor(UiStyles.color(context, R.color.textPrimary));
        countdownValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 34);
        countdownValue.setTypeface(Typeface.DEFAULT_BOLD);
        countdownValue.setGravity(Gravity.CENTER);
        stepRow.addView(countdownValue, new LinearLayout.LayoutParams(dp(110), LinearLayout.LayoutParams.WRAP_CONTENT));
        stepRow.addView(stepper("+", false, v -> changeCountdown(+1)));
        row.addView(stepRow);
        refreshCountdown();

        statusView = new TextView(context);
        statusView.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
        UiStyles.setTextSize(statusView, R.dimen.text_size_medium);
        statusView.setPadding(dp(12), 0, dp(12), 0);
        statusView.setText(statusText(engine.getStatus()));
        row.addView(statusView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        row.addView(chip(context.getString(R.string.drive_auto_delete_profile), false, v -> deleteProfile()));
        return row;
    }

    // ---- Aracın sürüş modu penceresini kapat (DriveModeWindowDismisser) ----

    private View buildCloseOemRow() {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), dp(14), dp(20), dp(14));
        row.setBackground(cardBackground());

        LinearLayout text = new LinearLayout(context);
        text.setOrientation(LinearLayout.VERTICAL);
        TextView label = new TextView(context);
        label.setText(R.string.drive_auto_close_oem);
        label.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.setTextSize(label, R.dimen.text_size_medium);
        UiStyles.setFontStyle(label, Typeface.BOLD);
        text.addView(label);
        TextView hint = new TextView(context);
        hint.setText(R.string.drive_auto_close_oem_hint);
        hint.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
        UiStyles.setTextSize(hint, R.dimen.text_size_small);
        text.addView(hint);
        row.addView(text, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        CompoundButton sw = UiStyles.createLargeSwitch(context);
        sw.setChecked(DriveAutomationStore.isCloseOemDialog(context));
        sw.setOnCheckedChangeListener((b, on) -> {
            DriveAutomationStore.setCloseOemDialog(context, on);
            callback.log("Aracın sürüş modu ekranını kapat: " + (on ? "Açık" : "Kapalı"));
        });
        row.addView(sw);
        return row;
    }

    // ---- Bildirim kartı konumu: ekran maketi üzerinde 3×2 seçim ----

    private LinearLayout noticePosGrid;

    private View buildNoticePosRow() {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), dp(14), dp(20), dp(14));
        row.setBackground(cardBackground());

        LinearLayout text = new LinearLayout(context);
        text.setOrientation(LinearLayout.VERTICAL);
        TextView label = new TextView(context);
        label.setText(R.string.drive_auto_notice_pos);
        label.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.setTextSize(label, R.dimen.text_size_medium);
        UiStyles.setFontStyle(label, Typeface.BOLD);
        text.addView(label);
        TextView hint = new TextView(context);
        hint.setText(R.string.drive_auto_notice_pos_hint);
        hint.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
        UiStyles.setTextSize(hint, R.dimen.text_size_small);
        text.addView(hint);
        row.addView(text, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        noticePosGrid = new LinearLayout(context);
        noticePosGrid.setOrientation(LinearLayout.VERTICAL);
        noticePosGrid.setPadding(dp(8), dp(8), dp(8), dp(8));
        GradientDrawable screen = new GradientDrawable();
        screen.setColor(UiStyles.color(context, R.color.surfaceCardInner));
        screen.setCornerRadius(dp(16));
        screen.setStroke(dp(2), UiStyles.color(context, R.color.automationCardStroke));
        noticePosGrid.setBackground(screen);
        row.addView(noticePosGrid);
        renderNoticePos();
        return row;
    }

    private void renderNoticePos() {
        noticePosGrid.removeAllViews();
        int selected = DriveAutomationStore.getNoticePos(context);
        // Satırlar ekrandaki sırayla: üst (0–2), orta (6–8), alt (3–5).
        int[] rowStart = {0, 6, 3};
        for (int r = 0; r < 3; r++) {
            LinearLayout line = new LinearLayout(context);
            line.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 3; c++) {
                int pos = rowStart[r] + c;
                View cell = new View(context);
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(dp(10));
                if (pos == selected) {
                    bg.setColor(UiStyles.color(context, R.color.oemAccent));
                } else {
                    bg.setColor(Color.TRANSPARENT);
                    bg.setStroke(dp(2), UiStyles.color(context, R.color.automationCardStroke), dp(6), dp(5));
                }
                cell.setBackground(bg);
                cell.setClickable(true);
                cell.setOnClickListener(v -> {
                    DriveAutomationStore.setNoticePos(context, pos);
                    renderNoticePos();
                    DriveModeNoticeOverlay.getInstance(context).preview(previewMode());
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(96), dp(52));
                lp.setMargins(dp(5), dp(5), dp(5), dp(5));
                line.addView(cell, lp);
            }
            noticePosGrid.addView(line);
        }
    }

    /** Önizlemede gösterilecek mod: profildeki en yüksek hızlı, Serbest olmayan mod. */
    private int previewMode() {
        for (int i = rules.size() - 1; i >= 0; i--) {
            if (rules.get(i).mode != DriveAutomationProfiles.MODE_KEEP) return rules.get(i).mode;
        }
        return DriveAutomationProfiles.MODE_NORMAL;
    }

    private void changeCountdown(int delta) {
        DriveAutomationStore.setCountdownSec(context, DriveAutomationStore.getCountdownSec(context) + delta);
        refreshCountdown();
    }

    private void refreshCountdown() {
        countdownValue.setText(context.getString(R.string.drive_auto_countdown_value,
                DriveAutomationStore.getCountdownSec(context)));
    }

    private String statusText(DriveAutomationEngine.Status s) {
        if (s == null || !s.enabled) return context.getString(R.string.drive_auto_status_off);
        if (!s.ignitionOn) return context.getString(R.string.drive_auto_status_waiting);
        if (s.paused) return context.getString(R.string.drive_auto_status_paused);
        StringBuilder sb = new StringBuilder();
        if (s.rejected) sb.append(context.getString(R.string.drive_auto_status_rejected));
        if (s.pendingMode != DriveAutomationPolicy.UNKNOWN) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(context.getString(R.string.drive_auto_status_pending,
                    DriveModeNoticeOverlay.modeName(s.pendingMode), s.pendingSecondsLeft));
        }
        if (s.lastAction != null) {
            if (sb.length() > 0) sb.append('\n');
            String time = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(s.lastActionTimeMs));
            sb.append(context.getString(R.string.drive_auto_status_last, time, s.lastAction));
        }
        if (sb.length() == 0 && s.currentMode != DriveAutomationPolicy.UNKNOWN) {
            sb.append(DriveModeNoticeOverlay.modeName(s.currentMode));
        }
        return sb.toString();
    }

    // ---- Profil işlemleri ----

    private void load(Profile p) {
        profileId = p.id;
        profileName = p.name;
        editingReturn = -1;
        rules.clear();
        rules.addAll(p.rules);
        renderProfiles();
        renderBand();
        renderKeys();
    }

    /** Düğmeler geçersiz kural üretemez; yine de doğrulanmazsa yazılmaz. */
    private void saveAndRender() {
        if (DriveAutomationProfiles.validate(rules) == null) {
            List<Profile> all = new ArrayList<>(DriveAutomationStore.getProfiles(context));
            boolean replaced = false;
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).id.equals(profileId)) {
                    all.set(i, new Profile(profileId, profileName, rules));
                    replaced = true;
                }
            }
            if (!replaced) all.add(new Profile(profileId, profileName, rules));
            DriveAutomationStore.saveProfiles(context, all);
            DriveAutomationStore.setActiveProfileId(context, profileId);
        }
        renderBand();
        renderKeys();
    }

    private void newProfile() {
        List<Profile> all = new ArrayList<>(DriveAutomationStore.getProfiles(context));
        String id = "p" + System.currentTimeMillis();
        Profile p = new Profile(id, context.getString(R.string.drive_auto_new_profile_name, all.size() + 1),
                DriveAutomationProfiles.defaultProfile().rules);
        all.add(p);
        DriveAutomationStore.saveProfiles(context, all);
        DriveAutomationStore.setActiveProfileId(context, id);
        callback.log("Sürüş Otomasyonu: yeni profil " + p.name);
        load(p);
    }

    private void deleteProfile() {
        List<Profile> all = new ArrayList<>(DriveAutomationStore.getProfiles(context));
        if (all.size() <= 1) return;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id.equals(profileId)) {
                all.remove(i);
                break;
            }
        }
        DriveAutomationStore.saveProfiles(context, all);
        DriveAutomationStore.setActiveProfileId(context, all.get(0).id);
        callback.log("Sürüş Otomasyonu: profil silindi " + profileName);
        load(all.get(0));
    }

    // ---- Görsel yardımcılar ----

    private static int modeColor(int mode) {
        switch (mode) {
            case DriveAutomationProfiles.MODE_NORMAL: return COLOR_NORMAL;
            case DriveAutomationProfiles.MODE_SPORT: return COLOR_SPORT;
            case DriveAutomationProfiles.MODE_KEEP: return COLOR_KEEP;
            default: return COLOR_ECO;
        }
    }

    private static int modeIcon(int mode) {
        switch (mode) {
            case DriveAutomationProfiles.MODE_NORMAL: return R.drawable.ic_mdi_car;
            case DriveAutomationProfiles.MODE_SPORT: return R.drawable.ic_mdi_car_sports;
            case DriveAutomationProfiles.MODE_KEEP: return R.drawable.ic_mdi_lock_open_variant;
            default: return R.drawable.ic_mdi_leaf;
        }
    }

    private String ruleModeName(int mode) {
        return mode == DriveAutomationProfiles.MODE_KEEP
                ? context.getString(R.string.drive_auto_mode_keep)
                : DriveModeNoticeOverlay.modeName(mode);
    }

    private static int darken(int color) {
        return Color.rgb(Color.red(color) * 7 / 10, Color.green(color) * 7 / 10, Color.blue(color) * 7 / 10);
    }

    private GradientDrawable cardBackground() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(UiStyles.color(context, R.color.automationPanel));
        bg.setCornerRadius(dp(24));
        bg.setStroke(dp(1), UiStyles.color(context, R.color.automationCardStroke));
        return bg;
    }

    private TextView stepper(String label, boolean disabled, View.OnClickListener onClick) {
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextColor(UiStyles.color(context, R.color.textPrimary));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 40);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setIncludeFontPadding(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(UiStyles.color(context, R.color.surfaceCardInner));
        bg.setCornerRadius(dp(20));
        tv.setBackground(bg);
        tv.setLayoutParams(new LinearLayout.LayoutParams(dp(84), dp(84)));
        if (disabled) {
            tv.setAlpha(0.25f);
        } else {
            tv.setClickable(true);
            tv.setOnClickListener(onClick);
        }
        return tv;
    }

    private TextView chip(String label, boolean selected, View.OnClickListener onClick) {
        TextView tv = new TextView(context);
        tv.setText(label);
        UiStyles.setTextSize(tv, R.dimen.text_size_large);
        UiStyles.setFontStyle(tv, selected ? Typeface.BOLD : Typeface.NORMAL);
        tv.setTextColor(selected ? Color.WHITE : UiStyles.color(context, R.color.textPrimary));
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(24), dp(14), dp(24), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(selected ? UiStyles.color(context, R.color.oemAccent)
                : UiStyles.color(context, R.color.surfaceCardInner));
        bg.setCornerRadius(dp(18));
        tv.setBackground(bg);
        tv.setClickable(true);
        tv.setOnClickListener(onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(12);
        tv.setLayoutParams(lp);
        return tv;
    }

    private LinearLayout.LayoutParams matchWrap(int topMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topMargin;
        return lp;
    }

    private int dp(int v) {
        return Math.round(v * density);
    }
}
