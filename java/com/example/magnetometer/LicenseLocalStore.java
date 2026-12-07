package com.example.magnetometer.license;

import android.content.Context;
import android.content.SharedPreferences;

public class LicenseLocalStore {

    private static final String PREF_NAME = "license_cache";

    private static final String KEY_LICENSE_KEY = "license_key";
    private static final String KEY_DEVICE_ID = "device_id";
    private static final String KEY_LICENSED = "licensed";
    private static final String KEY_LICENSE_STATUS = "license_status";
    private static final String KEY_LAST_VERIFIED_AT = "last_verified_at";
    private static final String KEY_GRACE_UNTIL = "grace_until";
    private static final String KEY_MAX_DEVICES = "max_devices";
    private static final String KEY_BANNED = "banned";

    private final SharedPreferences prefs;

    public LicenseLocalStore(Context context) {
        prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public void saveLicense(
            String licenseKey,
            String deviceId,
            boolean licensed,
            String status,
            long lastVerifiedAt,
            long graceUntil,
            int maxDevices,
            boolean banned
    ) {
        prefs.edit()
                .putString(KEY_LICENSE_KEY, licenseKey)
                .putString(KEY_DEVICE_ID, deviceId)
                .putBoolean(KEY_LICENSED, licensed)
                .putString(KEY_LICENSE_STATUS, status)
                .putLong(KEY_LAST_VERIFIED_AT, lastVerifiedAt)
                .putLong(KEY_GRACE_UNTIL, graceUntil)
                .putInt(KEY_MAX_DEVICES, maxDevices)
                .putBoolean(KEY_BANNED, banned)
                .apply();
    }

    public boolean isLicensed() {
        return prefs.getBoolean(KEY_LICENSED, false);
    }

    public boolean isBanned() {
        return prefs.getBoolean(KEY_BANNED, false);
    }

    public String getLicenseKey() {
        return prefs.getString(KEY_LICENSE_KEY, "");
    }

    public String getDeviceId() {
        return prefs.getString(KEY_DEVICE_ID, "");
    }

    public long getLastVerifiedAt() {
        return prefs.getLong(KEY_LAST_VERIFIED_AT, 0L);
    }

    public long getGraceUntil() {
        return prefs.getLong(KEY_GRACE_UNTIL, 0L);
    }

    public int getMaxDevices() {
        return prefs.getInt(KEY_MAX_DEVICES, 1);
    }

    public String getLicenseStatus() {
        return prefs.getString(KEY_LICENSE_STATUS, "inactive");
    }

    public void clear() {
        prefs.edit().clear().apply();
    }
}