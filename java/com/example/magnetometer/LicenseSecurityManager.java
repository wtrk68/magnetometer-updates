package com.example.magnetometer;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.provider.Settings;

import androidx.annotation.NonNull;

import com.example.magnetometer.license.LicenseConstants;
import com.example.magnetometer.license.LicenseLocalStore;
import com.google.firebase.Timestamp;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.firestore.Transaction;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class LicenseSecurityManager {

    public static final String PREFS_NAME = "AppPrefs";
    public static final String KEY_LICENSED = "is_licensed";
    public static final String KEY_SAVED_KEY = "saved_license_key";

    private static final String COLLECTION_LICENSES = "licenses";
    private static final String COLLECTION_LICENSE_EVENTS = "license_events";

    public interface LicenseCallback {
        void onSuccess(String message);
        void onFailure(String message);
    }

    public interface StatusCallback {
        void onValid();
        void onInvalid(String message);
        void onNoLicenseFound();
    }

    public static String getDeviceId(Context context) {
        String androidId = Settings.Secure.getString(
                context.getContentResolver(),
                Settings.Secure.ANDROID_ID
        );

        String safe = (androidId == null || androidId.trim().isEmpty())
                ? "UNKNOWNDEVICE"
                : androidId.trim().toUpperCase(Locale.US);

        return safe.substring(0, Math.min(16, safe.length()));
    }

    public static void activateLicense(Context context, String licenseKey, LicenseCallback callback) {
        if (callback == null) return;

        FirebaseFirestore db = FirebaseFirestore.getInstance();
        String deviceId = getDeviceId(context);
        String cleanKey = normalizeKey(licenseKey);

        if (cleanKey.isEmpty()) {
            logLicenseEvent(cleanKey, deviceId, "INVALID_LICENSE", "Empty license key submitted", "blocked");
            callback.onFailure("License key cannot be empty.");
            return;
        }

        if (!hasInternetConnection(context)) {
            LicenseLocalStore localStore = new LicenseLocalStore(context);
            long now = System.currentTimeMillis();

            if (localStore.isLicensed()
                    && !localStore.isBanned()
                    && cleanKey.equalsIgnoreCase(localStore.getLicenseKey())
                    && now <= localStore.getGraceUntil()) {
                callback.onSuccess("Offline mode: cached license is still valid.");
            } else {
                callback.onFailure("Internet connection is required for first activation.");
            }
            return;
        }

        DocumentReference ref = db.collection(COLLECTION_LICENSES).document(cleanKey);

        db.runTransaction((Transaction.Function<String>) transaction -> {
            DocumentSnapshot snapshot = transaction.get(ref);

            if (!snapshot.exists()) {
                return "INVALID_LICENSE";
            }

            String status = getSafeString(snapshot, "status");
            String boundDeviceId = getSafeString(snapshot, "boundDeviceId");
            String bannedReason = getSafeString(snapshot, "bannedReason");

            Long violationCount = snapshot.getLong("violationCount");
            if (violationCount == null) violationCount = 0L;

            Long maxDevicesLong = snapshot.getLong("maxDevices");
            int maxDevices = maxDevicesLong != null ? maxDevicesLong.intValue() : LicenseConstants.DEFAULT_MAX_DEVICES;

            List<String> activeDeviceIds = getStringList(snapshot, "activeDeviceIds");

            if (status.isEmpty()) {
                status = "inactive";
            }

            if ("banned".equalsIgnoreCase(status)) {
                return "LICENSE_BANNED";
            }

            if (!"active".equalsIgnoreCase(status)) {
                return "LICENSE_INACTIVE";
            }

            Map<String, Object> updates = new HashMap<>();
            updates.put("lastSeenAt", Timestamp.now());
            updates.put("maxDevices", maxDevices);

            if (!boundDeviceId.isEmpty() && !activeDeviceIds.contains(boundDeviceId)) {
                activeDeviceIds.add(boundDeviceId);
            }

            if (activeDeviceIds.contains(deviceId)) {
                updates.put("activeDeviceIds", activeDeviceIds);
                transaction.set(ref, updates, SetOptions.merge());
                return "VALID_SAME_DEVICE";
            }

            if (activeDeviceIds.size() < maxDevices) {
                activeDeviceIds.add(deviceId);
                updates.put("activeDeviceIds", activeDeviceIds);

                if (boundDeviceId.isEmpty()) {
                    updates.put("boundDeviceId", deviceId);
                    updates.put("activatedAt", Timestamp.now());
                }

                transaction.set(ref, updates, SetOptions.merge());
                return "ACTIVATED_NEW_DEVICE";
            }

            updates.put("violationCount", violationCount + 1);
            updates.put("lastDeniedDeviceId", deviceId);
            updates.put("lastDeniedAt", Timestamp.now());
            updates.put("bannedReason", bannedReason);
            transaction.set(ref, updates, SetOptions.merge());

            return "DEVICE_LIMIT_REACHED";
        }).addOnSuccessListener(result -> {
            switch (result) {
                case "VALID_SAME_DEVICE":
                case "ACTIVATED_NEW_DEVICE":
                    saveLicenseLocally(context, cleanKey);
                    saveLicenseToOfflineCache(context, cleanKey, deviceId, false);
                    callback.onSuccess("License verified successfully.");
                    break;

                case "INVALID_LICENSE":
                    clearLocalLicense(context);
                    clearOfflineLicense(context);
                    logLicenseEvent(cleanKey, deviceId, "INVALID_LICENSE", "License key not found", "blocked");
                    callback.onFailure("Invalid license key.");
                    break;

                case "LICENSE_INACTIVE":
                    clearLocalLicense(context);
                    clearOfflineLicense(context);
                    logLicenseEvent(cleanKey, deviceId, "LICENSE_INACTIVE", "Inactive license attempted", "blocked");
                    callback.onFailure("This license is not active.");
                    break;

                case "LICENSE_BANNED":
                    clearLocalLicense(context);
                    saveLicenseToOfflineCache(context, cleanKey, deviceId, true);
                    logLicenseEvent(cleanKey, deviceId, "LICENSE_BANNED", "Banned license attempted", "blocked");
                    callback.onFailure("This license is disabled.");
                    break;

                case "DEVICE_LIMIT_REACHED":
                    clearLocalLicense(context);
                    clearOfflineLicense(context);
                    logLicenseEvent(cleanKey, deviceId, "DEVICE_LIMIT_REACHED", "Third device activation blocked", "blocked");
                    callback.onFailure("This license has reached the maximum device limit.");
                    break;

                default:
                    clearLocalLicense(context);
                    clearOfflineLicense(context);
                    logLicenseEvent(cleanKey, deviceId, "LICENSE_VERIFICATION_FAILED", "Unknown verification failure", "failed");
                    callback.onFailure("License verification failed.");
                    break;
            }
        }).addOnFailureListener(e -> {
            LicenseLocalStore localStore = new LicenseLocalStore(context);
            long now = System.currentTimeMillis();

            if (localStore.isLicensed()
                    && !localStore.isBanned()
                    && cleanKey.equalsIgnoreCase(localStore.getLicenseKey())
                    && now <= localStore.getGraceUntil()) {
                callback.onSuccess("Offline mode: cached license is still valid.");
            } else {
                logLicenseEvent(cleanKey, deviceId, "CONNECTION_ERROR", e.getMessage(), "failed");
                callback.onFailure("Connection error: " + e.getMessage());
            }
        });
    }

    public static void validateSavedLicense(Context context, StatusCallback callback) {
        if (callback == null) return;

        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String savedKey = normalizeKey(prefs.getString(KEY_SAVED_KEY, ""));

        LicenseLocalStore localStore = new LicenseLocalStore(context);

        if (savedKey.isEmpty()) {
            if (localStore.isLicensed()
                    && !localStore.isBanned()
                    && System.currentTimeMillis() <= localStore.getGraceUntil()) {
                callback.onValid();
            } else {
                clearLocalLicense(context);
                clearOfflineLicense(context);
                callback.onNoLicenseFound();
            }
            return;
        }

        if (!hasInternetConnection(context)) {
            long now = System.currentTimeMillis();

            if (localStore.isLicensed()
                    && !localStore.isBanned()
                    && savedKey.equalsIgnoreCase(localStore.getLicenseKey())
                    && now <= localStore.getGraceUntil()) {
                callback.onValid();
            } else {
                callback.onInvalid("Internet required to refresh license.");
            }
            return;
        }

        FirebaseFirestore db = FirebaseFirestore.getInstance();
        String deviceId = getDeviceId(context);
        DocumentReference ref = db.collection(COLLECTION_LICENSES).document(savedKey);

        db.runTransaction((Transaction.Function<String>) transaction -> {
            DocumentSnapshot snapshot = transaction.get(ref);

            if (!snapshot.exists()) {
                return "INVALID_LICENSE";
            }

            String status = getSafeString(snapshot, "status");
            String boundDeviceId = getSafeString(snapshot, "boundDeviceId");
            String bannedReason = getSafeString(snapshot, "bannedReason");

            Long violationCount = snapshot.getLong("violationCount");
            if (violationCount == null) violationCount = 0L;

            Long maxDevicesLong = snapshot.getLong("maxDevices");
            int maxDevices = maxDevicesLong != null ? maxDevicesLong.intValue() : LicenseConstants.DEFAULT_MAX_DEVICES;

            List<String> activeDeviceIds = getStringList(snapshot, "activeDeviceIds");

            if (status.isEmpty()) {
                status = "inactive";
            }

            if ("banned".equalsIgnoreCase(status)) {
                return "LICENSE_BANNED";
            }

            if (!"active".equalsIgnoreCase(status)) {
                return "LICENSE_INACTIVE";
            }

            Map<String, Object> updates = new HashMap<>();
            updates.put("lastSeenAt", Timestamp.now());
            updates.put("maxDevices", maxDevices);

            if (!boundDeviceId.isEmpty() && !activeDeviceIds.contains(boundDeviceId)) {
                activeDeviceIds.add(boundDeviceId);
            }

            if (activeDeviceIds.contains(deviceId)) {
                updates.put("activeDeviceIds", activeDeviceIds);
                transaction.set(ref, updates, SetOptions.merge());
                return "VALID";
            }

            if (activeDeviceIds.size() < maxDevices) {
                activeDeviceIds.add(deviceId);
                updates.put("activeDeviceIds", activeDeviceIds);

                if (boundDeviceId.isEmpty()) {
                    updates.put("boundDeviceId", deviceId);
                    updates.put("activatedAt", Timestamp.now());
                }

                transaction.set(ref, updates, SetOptions.merge());
                return "VALID_NEW_DEVICE";
            }

            updates.put("violationCount", violationCount + 1);
            updates.put("lastDeniedDeviceId", deviceId);
            updates.put("lastDeniedAt", Timestamp.now());
            updates.put("bannedReason", bannedReason);
            transaction.set(ref, updates, SetOptions.merge());

            return "DEVICE_LIMIT_REACHED";
        }).addOnSuccessListener(result -> {
            switch (result) {
                case "VALID":
                case "VALID_NEW_DEVICE":
                    prefs.edit().putBoolean(KEY_LICENSED, true).apply();
                    saveLicenseToOfflineCache(context, savedKey, deviceId, false);
                    callback.onValid();
                    break;

                case "INVALID_LICENSE":
                    clearLocalLicense(context);
                    clearOfflineLicense(context);
                    logLicenseEvent(savedKey, deviceId, "INVALID_LICENSE", "Saved license not found", "blocked");
                    callback.onInvalid("Invalid license.");
                    break;

                case "DEVICE_LIMIT_REACHED":
                    clearLocalLicense(context);
                    clearOfflineLicense(context);
                    logLicenseEvent(savedKey, deviceId, "DEVICE_LIMIT_REACHED", "Saved license blocked by max device limit", "blocked");
                    callback.onInvalid("Maximum device limit reached.");
                    break;

                case "LICENSE_BANNED":
                    clearLocalLicense(context);
                    saveLicenseToOfflineCache(context, savedKey, deviceId, true);
                    logLicenseEvent(savedKey, deviceId, "LICENSE_BANNED", "Saved license is banned", "blocked");
                    callback.onInvalid("This license is disabled.");
                    break;

                case "LICENSE_INACTIVE":
                    clearLocalLicense(context);
                    clearOfflineLicense(context);
                    logLicenseEvent(savedKey, deviceId, "LICENSE_INACTIVE", "Saved license is inactive", "blocked");
                    callback.onInvalid("This license is not active.");
                    break;

                default:
                    clearLocalLicense(context);
                    clearOfflineLicense(context);
                    logLicenseEvent(savedKey, deviceId, "LICENSE_VERIFICATION_FAILED", "Saved license verification failed", "failed");
                    callback.onInvalid("License verification failed.");
                    break;
            }
        }).addOnFailureListener(e -> {
            long now = System.currentTimeMillis();

            if (localStore.isLicensed()
                    && !localStore.isBanned()
                    && savedKey.equalsIgnoreCase(localStore.getLicenseKey())
                    && now <= localStore.getGraceUntil()) {
                callback.onValid();
            } else {
                logLicenseEvent(savedKey, deviceId, "CONNECTION_ERROR", e.getMessage(), "failed");
                callback.onInvalid("Internet required to refresh license.");
            }
        });
    }

    public static void saveLicenseLocally(Context context, String key) {
        String cleanKey = normalizeKey(key);

        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_LICENSED, true)
                .putString(KEY_SAVED_KEY, cleanKey)
                .apply();
    }

    public static void clearLocalLicense(Context context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_LICENSED, false)
                .remove(KEY_SAVED_KEY)
                .apply();
    }

    private static void saveLicenseToOfflineCache(Context context, String licenseKey, String deviceId, boolean banned) {
        long now = System.currentTimeMillis();
        long graceUntil = now + LicenseConstants.GRACE_PERIOD_MS;

        LicenseLocalStore localStore = new LicenseLocalStore(context);
        localStore.saveLicense(
                licenseKey,
                deviceId,
                !banned,
                banned ? "banned" : "active",
                now,
                graceUntil,
                LicenseConstants.DEFAULT_MAX_DEVICES,
                banned
        );
    }

    private static void clearOfflineLicense(Context context) {
        LicenseLocalStore localStore = new LicenseLocalStore(context);
        localStore.clear();
    }

    private static void logLicenseEvent(String licenseKey, String deviceId, String eventType, String message, String status) {
        FirebaseFirestore db = FirebaseFirestore.getInstance();

        Map<String, Object> event = new HashMap<>();
        event.put("licenseKey", normalizeKey(licenseKey));
        event.put("deviceId", deviceId == null ? "" : deviceId);
        event.put("eventType", eventType == null ? "" : eventType);
        event.put("message", message == null ? "" : message);
        event.put("createdAt", Timestamp.now());
        event.put("status", status == null ? "unknown" : status);

        db.collection(COLLECTION_LICENSE_EVENTS).add(event);
    }

    private static boolean hasInternetConnection(Context context) {
        try {
            ConnectivityManager cm =
                    (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);

            if (cm == null) return false;

            Network network = cm.getActiveNetwork();
            if (network == null) return false;

            NetworkCapabilities caps = cm.getNetworkCapabilities(network);
            if (caps == null) return false;

            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (Exception e) {
            return false;
        }
    }

    private static String normalizeKey(String key) {
        return key == null ? "" : key.trim().toUpperCase(Locale.US);
    }

    @NonNull
    private static String getSafeString(DocumentSnapshot snapshot, String field) {
        String value = snapshot.getString(field);
        return value == null ? "" : value.trim();
    }

    @NonNull
    private static List<String> getStringList(DocumentSnapshot snapshot, String field) {
        List<String> result = new ArrayList<>();
        Object raw = snapshot.get(field);

        if (raw instanceof List<?>) {
            List<?> rawList = (List<?>) raw;
            for (Object item : rawList) {
                if (item instanceof String) {
                    result.add(((String) item).trim().toUpperCase(Locale.US));
                }
            }
        }

        return result;
    }
}