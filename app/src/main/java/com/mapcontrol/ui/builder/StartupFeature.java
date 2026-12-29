package com.mapcontrol.ui.builder;

import android.content.SharedPreferences;
import com.mapcontrol.R;

/** The same startup preferences and confirmations are used by setup and Drive Memory. */
public enum StartupFeature {
    ISS("issSetting", 0, R.string.assist_card_iss, R.string.assist_status_iss, R.drawable.ic_mdi_restart),
    SPEED("spdLimitSetting", 2, R.string.assist_card_spd_limit, R.string.assist_status_spd, R.drawable.ic_mdi_speedometer),
    LDW("ldwSetting", 2, R.string.assist_card_ldw, R.string.assist_status_ldw, R.drawable.ic_mdi_road_variant),
    LDP("ldpSetting", 2, R.string.assist_card_ldp, R.string.assist_status_ldp, R.drawable.ic_mdi_shield_car),
    FCW("fcwSetting", 2, R.string.assist_card_fcw, R.string.assist_status_fcw, R.drawable.ic_mdi_car_brake_alert),
    AEB("aebSetting", 2, R.string.assist_card_aeb, R.string.assist_status_aeb, R.drawable.ic_mdi_car_brake_abs),
    CPD("cpdSetting", 2, R.string.assist_card_cpd, R.string.assist_status_cpd, R.drawable.ic_mdi_car_seat),
    CHILD_LOCK("childLockSetting", 1, R.string.assist_card_child_lock, R.string.assist_status_child_lock, R.drawable.ic_vehicle_lock);

    public final String key;
    public final int title;
    public final int icon;
    private final int selectedValue;
    private final int status;

    StartupFeature(String key, int selectedValue, int title, int status, int icon) {
        this.key = key;
        this.selectedValue = selectedValue;
        this.title = title;
        this.status = status;
        this.icon = icon;
    }

    public int statusText(boolean selected) {
        return selected ? status : R.string.assist_status_not_set;
    }

    public boolean needsConfirmation(boolean selected) {
        return selected && (this == FCW || this == AEB);
    }

    public int value(boolean selected) {
        return selected ? selectedValue : -1;
    }

    public boolean isSelected(SharedPreferences prefs) {
        return prefs.getInt(key, -1) == selectedValue
                || (this == CHILD_LOCK && prefs.getBoolean("childWindowLockAutoEnable", false));
    }

    public SharedPreferences.Editor write(SharedPreferences.Editor editor, boolean selected) {
        if (this == CHILD_LOCK) editor.remove("childWindowLockAutoEnable");
        return editor.putInt(key, value(selected));
    }
}
