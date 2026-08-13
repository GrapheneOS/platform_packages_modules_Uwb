/*
 * Copyright (C) 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.ranging;

import static android.Manifest.permission.BLUETOOTH_ADVERTISE;
import static android.Manifest.permission.BLUETOOTH_CONNECT;
import static android.Manifest.permission.BLUETOOTH_SCAN;
import static android.Manifest.permission.RANGING;
import static android.bluetooth.BluetoothDevice.BOND_BONDED;
import static android.permission.PermissionManager.PERMISSION_GRANTED;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.AppOpsManager;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.AttributionSource;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.os.UserHandle;
import android.permission.PermissionManager;
import android.ranging.RangingCapabilities;
import android.ranging.RangingPreference;
import android.ranging.SessionConfig;
import android.ranging.SessionHandle;
import android.ranging.oob.OobInitiatorRangingConfig;
import android.util.Log;

import com.android.server.ranging.CapabilitiesProvider.CapabilitiesAdapter;
import com.android.server.ranging.blerssi.BleRssiAdapter;
import com.android.server.ranging.blerssi.BleRssiCapabilitiesAdapter;
import com.android.server.ranging.blerssi.BleRssiConfigSelector;
import com.android.server.ranging.common.NoOpRangingAdapter;
import com.android.server.ranging.cs.CsAdapter;
import com.android.server.ranging.cs.CsCapabilitiesAdapter;
import com.android.server.ranging.cs.CsConfigSelector;
import com.android.server.ranging.fusion.SensorFusionAlgorithmRegistry;
import com.android.server.ranging.location.LocationAdapter;
import com.android.server.ranging.location.LocationCapabilitiesAdapter;
import com.android.server.ranging.location.LocationConfigSelector;
import com.android.server.ranging.oob.OobController;
import com.android.server.ranging.oob.packets.DeviceType;
import com.android.server.ranging.rtt.RttAdapter;
import com.android.server.ranging.rtt.RttCapabilitiesAdapter;
import com.android.server.ranging.rtt.RttConfigSelector;
import com.android.server.ranging.rtt.RttStationCapabilitiesAdapter;
import com.android.server.ranging.rtt.RttStationConfigSelector;
import com.android.server.ranging.session.ConfigurationManager;
import com.android.server.ranging.telemetry.TelemetryManager;
import com.android.server.ranging.uwb.UwbAdapter;
import com.android.server.ranging.uwb.UwbCapabilitiesAdapter;
import com.android.server.ranging.uwb.UwbConfigSelector;
import com.android.server.ranging.wifipd.WifiPdAdapter;
import com.android.server.ranging.wifipd.WifiPdCapabilitiesAdapter;
import com.android.server.ranging.wifipd.WifiPdConfigSelector;

import com.google.common.util.concurrent.ListeningExecutorService;

import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

public class RangingInjector {

    private static final String TAG = "RangingInjector";

    private static final int APP_INFO_FLAGS_SYSTEM_APP =
            ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP;

    private final Context mContext;
    private final RangingServiceManager mRangingServiceManager;
    private final OobController mOobController;
    private final TelemetryManager mTelemetryManager;

    private final CapabilitiesProvider mCapabilitiesProvider;
    private final PermissionManager mPermissionManager;
    private final AppOpsManager mAppOpsManager;

    private final Looper mLooper;

    private final Handler mAlarmHandler;
    private final DeviceConfigFacade mDeviceConfigFacade;
    private final SensorFusionAlgorithmRegistry mSensorFusionAlgorithmRegistry;

    public RangingInjector(@NonNull Context context) {
        HandlerThread rangingHandlerThread = new HandlerThread("RangingServiceHandler");
        rangingHandlerThread.start();
        mLooper = rangingHandlerThread.getLooper();
        mContext = context;
        mCapabilitiesProvider = new CapabilitiesProvider(this);
        mRangingServiceManager = new RangingServiceManager(this,
                mContext.getSystemService(ActivityManager.class),
                mLooper);
        mOobController = new OobController(this);
        mTelemetryManager = new TelemetryManager(this);
        mPermissionManager = context.getSystemService(PermissionManager.class);
        mAppOpsManager = context.getSystemService(AppOpsManager.class);
        mAlarmHandler = new Handler(mLooper);
        mDeviceConfigFacade = new DeviceConfigFacade(new Handler(mLooper), mContext);
        mSensorFusionAlgorithmRegistry =
                new SensorFusionAlgorithmRegistry(mContext, Executors.newSingleThreadExecutor());
    }

    /**
     * @param method name of the method to call in {@link com.android.ranging.flags.Flags}.
     */
    public static boolean isFlagEnabled(String method) {
        Class<com.android.ranging.flags.Flags> c = com.android.ranging.flags.Flags.class;
        return RangingInjector.isFlagEnabled(c, method);
    }

    public static <C> boolean isFlagEnabled(Class<C> c, String method) {
        try {
            return (boolean) c.getDeclaredMethod(method).invoke(null);
        } catch (NoSuchMethodException e) {
            Log.w(TAG, "Could not find flag " + c + "#" + method);
            return false;
        } catch (InvocationTargetException | IllegalAccessException e) {
            Log.e(TAG, "Could not access flag " + c + "#" + method + ": " + e);
            return false;
        }
    }

    public Context getContext() {
        return mContext;
    }

    public CapabilitiesProvider getCapabilitiesProvider() {
        return mCapabilitiesProvider;
    }

    public RangingServiceManager getRangingServiceManager() {
        return mRangingServiceManager;
    }

    public OobController getOobController() {
        return mOobController;
    }

    public SensorFusionAlgorithmRegistry getSensorFusionAlgorithmRegistry() {
        return mSensorFusionAlgorithmRegistry;
    }

    public Handler getAlarmHandler() {
        return mAlarmHandler;
    }

    public DeviceConfigFacade getDeviceConfigFacade() {
        return mDeviceConfigFacade;
    }

    public TelemetryManager getTelemetryManager() {
        return mTelemetryManager;
    }

    /**
     * Create a new adapter for a technology.
     */
    public @NonNull RangingAdapter createAdapter(
            @NonNull AttributionSource attributionSource,
            @NonNull ConfigurationManager.TechnologyConfig config,
            @NonNull ListeningExecutorService executor,
            @NonNull Object lock
    ) {
        return switch (config.getTechnology()) {
            case UWB, UWB_4AB_NB_MMS ->
                    new UwbAdapter(
                            mContext,
                            this,
                            attributionSource,
                            executor,
                            lock,
                            config.getDeviceRole(),
                            config.getTechnology());
            case CS ->
                    config.getDeviceRole() == RangingPreference.DEVICE_ROLE_INITIATOR
                            ? new CsAdapter(mContext, this, lock)
                            : new NoOpRangingAdapter(RangingTechnology.CS, lock);
            case RTT, RTT_STATION ->
                    new RttAdapter(
                            mContext,
                            this,
                            executor,
                            lock,
                            config.getDeviceRole(),
                            config.getTechnology());
            case RSSI ->
                    config.getDeviceRole() == RangingPreference.DEVICE_ROLE_INITIATOR
                            ? new BleRssiAdapter(mContext, this, lock)
                            : new NoOpRangingAdapter(RangingTechnology.RSSI, lock);
            case WIFI_PD ->
                    new WifiPdAdapter(
                            mContext,
                            this,
                            attributionSource,
                            executor,
                            lock,
                            config.getDeviceRole());
            case LOCATION -> new LocationAdapter(mContext, this, attributionSource);
            default ->
                    throw new IllegalArgumentException(
                            "Adapter does not exist for technology " + config.getTechnology());
        };
    }

    public @NonNull CapabilitiesAdapter createCapabilitiesAdapter(
            @NonNull RangingTechnology technology,
            @NonNull CapabilitiesProvider.TechnologyAvailabilityListener listener
    ) {
        switch (technology) {
            case UWB:
            case UWB_4AB_NB_MMS:
                return new UwbCapabilitiesAdapter(mContext, technology, listener, this);
            case CS:
                return new CsCapabilitiesAdapter(mContext, listener, this);
            case RTT:
                return new RttCapabilitiesAdapter(mContext, listener, this);
            case RSSI:
                return new BleRssiCapabilitiesAdapter(mContext, listener, this);
            case RTT_STATION:
                return new RttStationCapabilitiesAdapter(mContext, listener, this);
            case WIFI_PD:
                return new WifiPdCapabilitiesAdapter(mContext, listener, this);
            case LOCATION:
                return new LocationCapabilitiesAdapter(mContext, listener, this);
            default:
                throw new IllegalArgumentException(
                        "CapabilitiesAdapter does not exist for technology " + technology);
        }
    }

    public @NonNull ConfigurationManager.ConfigSelector createConfigSelector(
            @NonNull RangingTechnology technology, @NonNull SessionHandle sessionHandle,
            @NonNull SessionConfig sessionConfig, @NonNull OobInitiatorRangingConfig oobConfig
    ) {
        RangingCapabilities capabilities = getCapabilitiesProvider().getCapabilities();
        return switch (technology) {
            case RangingTechnology.UWB, RangingTechnology.UWB_4AB_NB_MMS ->
                    new UwbConfigSelector(
                            technology,
                            sessionConfig,
                            oobConfig,
                            sessionHandle,
                            capabilities.getUwbCapabilities(),
                            getDeviceType(),
                            this);
            case RangingTechnology.CS ->
                    new CsConfigSelector(
                            sessionConfig, oobConfig, capabilities.getCsCapabilities());
            case RangingTechnology.RTT ->
                    new RttConfigSelector(
                            sessionConfig, oobConfig, capabilities.getRttRangingCapabilities());
            case RangingTechnology.RSSI -> new BleRssiConfigSelector(sessionConfig, oobConfig);
            case RangingTechnology.RTT_STATION ->
                    new RttStationConfigSelector(
                            sessionConfig,
                            oobConfig,
                            capabilities.getRttStationRangingCapabilities());
            case RangingTechnology.WIFI_PD ->
                    new WifiPdConfigSelector(
                            sessionConfig, oobConfig, capabilities.getWifiPdRangingCapabilities());
            case RangingTechnology.LOCATION -> new LocationConfigSelector(sessionConfig, oobConfig);
        };
    }

    public void enforceRangingPermissionForPreflight(@NonNull AttributionSource attributionSource) {
        if (!attributionSource.checkCallingUid()) {
            throw new SecurityException(
                    "Invalid attribution source "
                            + attributionSource
                            + ", callingUid: "
                            + Binder.getCallingUid());
        }
        int permissionCheckResult =
                mPermissionManager.checkPermissionForPreflight(RANGING, attributionSource);
        if (permissionCheckResult != PERMISSION_GRANTED) {
            throw new SecurityException("Caller does not hold RANGING permission");
        }
    }

    public boolean checkRangingPermissionForStartDataDelivery(
            @NonNull AttributionSource attributionSource, @NonNull String message) {
        int permissionCheckResult =
                mPermissionManager.checkPermissionForStartDataDelivery(
                        RANGING, attributionSource, message);
        return permissionCheckResult == PERMISSION_GRANTED;
    }

    public boolean checkLocationPermissionForStartDataDelivery(
            @NonNull AttributionSource attributionSource, @NonNull String message) {
        int permissionCheckResult =
                mPermissionManager.checkPermissionForStartDataDelivery(
                        android.Manifest.permission.ACCESS_FINE_LOCATION,
                        attributionSource,
                        message);
        return permissionCheckResult == PERMISSION_GRANTED;
    }

    public void finishRangingPermissionForDataDelivery(
            @NonNull AttributionSource attributionSource) {
        mPermissionManager.finishDataDelivery(RANGING, attributionSource);
    }

    public void finishLocationPermissionForDataDelivery(
            @NonNull AttributionSource attributionSource) {
        mPermissionManager.finishDataDelivery(
                android.Manifest.permission.ACCESS_FINE_LOCATION, attributionSource);
    }

    public void enforceLocationPermissionForPreflight(
            @NonNull AttributionSource attributionSource) {
        if (!attributionSource.checkCallingUid()) {
            throw new SecurityException(
                    "Invalid attribution source "
                            + attributionSource
                            + ", callingUid: "
                            + Binder.getCallingUid());
        }
        int permissionCheckResult =
                mPermissionManager.checkPermissionForPreflight(
                        android.Manifest.permission.ACCESS_FINE_LOCATION, attributionSource);
        Log.i(
                TAG,
                "enforceLocationPermissionForPreflight: permissionCheckResult = "
                        + permissionCheckResult
                        + " for pkg: "
                        + attributionSource.getPackageName()
                        + " uid: "
                        + attributionSource.getUid());
        if (permissionCheckResult != PERMISSION_GRANTED) {
            throw new SecurityException("Caller does not hold ACCESS_FINE_LOCATION permission");
        }
        String op = AppOpsManager.permissionToOp(android.Manifest.permission.ACCESS_FINE_LOCATION);
        if (op != null) {
            int opMode =
                    mAppOpsManager.checkOpNoThrow(
                            op, attributionSource.getUid(), attributionSource.getPackageName());
            if (opMode != AppOpsManager.MODE_ALLOWED && opMode != AppOpsManager.MODE_DEFAULT) {
                throw new SecurityException("Caller location AppOp is not allowed");
            }
        }
    }

    public void enforceBackgroundLocationPermissionForPreflight(
            @NonNull AttributionSource attributionSource) {
        if (!attributionSource.checkCallingUid()) {
            throw new SecurityException(
                    "Invalid attribution source "
                            + attributionSource
                            + ", callingUid: "
                            + Binder.getCallingUid());
        }
        int permissionCheckResult = mPermissionManager.checkPermissionForPreflight(
                android.Manifest.permission.ACCESS_BACKGROUND_LOCATION, attributionSource);
        Log.i(TAG, "enforceBackgroundLocationPermissionForPreflight: permissionCheckResult = "
                + permissionCheckResult
                + " for pkg: " + attributionSource.getPackageName()
                + " uid: " + attributionSource.getUid());
        if (permissionCheckResult != PERMISSION_GRANTED) {
            throw new SecurityException(
                    "Caller does not hold ACCESS_BACKGROUND_LOCATION permission");
        }
        String op = AppOpsManager.permissionToOp(android.Manifest.permission.ACCESS_FINE_LOCATION);
        if (op != null) {
            int opMode = mAppOpsManager.checkOpNoThrow(op, attributionSource.getUid(),
                    attributionSource.getPackageName());
            if (opMode != AppOpsManager.MODE_ALLOWED && opMode != AppOpsManager.MODE_DEFAULT) {
                throw new SecurityException("Caller location AppOp is not allowed in background");
            }
        }
    }

    public boolean checkBtScanPermissionForStartDataDelivery(
            @NonNull AttributionSource attributionSource, @NonNull String message) {
        if (!attributionSource.checkCallingUid()) {
            throw new SecurityException(
                    "Invalid attribution source "
                            + attributionSource
                            + ", callingUid: "
                            + Binder.getCallingUid());
        }
        int permissionCheckResult =
                mPermissionManager.checkPermissionForStartDataDelivery(
                        BLUETOOTH_SCAN, attributionSource, message);
        return permissionCheckResult == PERMISSION_GRANTED;
    }

    public void finishBtScanPermissionForDataDelivery(
            @NonNull AttributionSource attributionSource) {
        mPermissionManager.finishDataDelivery(BLUETOOTH_SCAN, attributionSource);
    }

    public boolean checkBtAdvertisePermissionForStartDataDelivery(
            @NonNull AttributionSource attributionSource, @NonNull String message) {
        if (!attributionSource.checkCallingUid()) {
            throw new SecurityException(
                    "Invalid attribution source "
                            + attributionSource
                            + ", callingUid: "
                            + Binder.getCallingUid());
        }
        int permissionCheckResult =
                mPermissionManager.checkPermissionForStartDataDelivery(
                        BLUETOOTH_ADVERTISE, attributionSource, message);
        return permissionCheckResult == PERMISSION_GRANTED;
    }

    public void finishBtAdvertisePermissionForDataDelivery(
            @NonNull AttributionSource attributionSource) {
        mPermissionManager.finishDataDelivery(BLUETOOTH_ADVERTISE, attributionSource);
    }

    public boolean checkBtConnectPermissionForStartDataDelivery(
            @NonNull AttributionSource attributionSource, @NonNull String message) {
        if (!attributionSource.checkCallingUid()) {
            throw new SecurityException(
                    "Invalid attribution source "
                            + attributionSource
                            + ", callingUid: "
                            + Binder.getCallingUid());
        }
        int permissionCheckResult =
                mPermissionManager.checkPermissionForStartDataDelivery(
                        BLUETOOTH_CONNECT, attributionSource, message);
        return permissionCheckResult == PERMISSION_GRANTED;
    }

    public void finishBtConnectPermissionForDataDelivery(
            @NonNull AttributionSource attributionSource) {
        mPermissionManager.finishDataDelivery(BLUETOOTH_CONNECT, attributionSource);
    }

    /**
     * Create a RangingShellCommand instance.
     */
    public RangingShellCommand makeRangingShellCommand(RangingServiceImpl rangingService) {
        return new RangingShellCommand(this, rangingService, mContext);
    }

    /** Helper method to check if the app is a system app. */
    public boolean isSystemApp(int uid, @NonNull String packageName) {
        try {
            ApplicationInfo info = createPackageContextAsUser(uid)
                    .getPackageManager()
                    .getApplicationInfo(packageName, 0);
            return (info.flags & APP_INFO_FLAGS_SYSTEM_APP) != 0;
        } catch (PackageManager.NameNotFoundException e) {
            // In case of exception, assume unknown app (more strict checking)
            // Note: This case will never happen since checkPackage is
            // called to verify validity before checking App's version.
            Log.e(TAG, "Failed to get the app info", e);
        }
        return false;
    }

    /**
     * Helper method creating a context based on the app's uid (to deal with multi user scenarios)
     */
    @Nullable
    private Context createPackageContextAsUser(int uid) {
        Context userContext;
        try {
            userContext = mContext.createPackageContextAsUser(mContext.getPackageName(), 0,
                    UserHandle.getUserHandleForUid(uid));
        } catch (PackageManager.NameNotFoundException e) {
            Log.e(TAG, "Unknown package name");
            return null;
        }
        if (userContext == null) {
            Log.e(TAG, "Unable to retrieve user context for " + uid);
            return null;
        }
        return userContext;
    }

    @Nullable
    public AttributionSource getAnyNonPrivilegedAppInAttributionSource(AttributionSource source) {
        // Iterate attribution source chain to ensure that there is no non-fg 3p app in the
        // request.
        AttributionSource attributionSource = source;
        while (attributionSource != null) {
            int uid = attributionSource.getUid();
            String packageName = attributionSource.getPackageName();
            if (!isPrivilegedApp(uid, packageName)) {
                return attributionSource;
            }
            attributionSource = attributionSource.getNext();
        }
        return null;
    }

    /** Whether the uid is signed with the same key as the platform. */
    public boolean isAppSignedWithPlatformKey(int uid) {
        return mContext.getPackageManager().checkSignatures(uid, Process.SYSTEM_UID)
                == PackageManager.SIGNATURE_MATCH;
    }

    /** Helper method to check if the app is from foreground app/service. */
    public static boolean isForegroundAppOrServiceImportance(int importance) {
        return importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE;
    }

    /** Helper method to check if the app or service is no longer running. */
    public static boolean isNonExistentAppOrService(int importance) {
        return importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_GONE;
    }

    public boolean isPrivilegedApp(int uid, String packageName) {
        return isSystemApp(uid, packageName) || isAppSignedWithPlatformKey(uid);
    }

    /** Helper method to check if the app is from foreground app/service. */
    public boolean isForegroundAppOrService(int uid, @NonNull String packageName) {
        long identity = Binder.clearCallingIdentity();
        try {
            return isForegroundAppOrServiceImportance(getPackageImportance(uid, packageName));
        } catch (SecurityException e) {
            Log.e(TAG, "Failed to retrieve the app importance", e);
            return false;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    /** Helper method to retrieve app importance. */
    private int getPackageImportance(int uid, @NonNull String packageName) {
        if (sOverridePackageImportance.containsKey(packageName)) {
            Log.w(TAG, "Overriding package importance for testing");
            return sOverridePackageImportance.get(packageName);
        }
        try {
            return createPackageContextAsUser(uid)
                    .getSystemService(ActivityManager.class)
                    .getPackageImportance(packageName);
        } catch (SecurityException e) {
            Log.e(TAG, "Failed to retrieve the app importance", e);
            return ActivityManager.RunningAppProcessInfo.IMPORTANCE_GONE;
        }
    }

    private static Map<String, Integer> sOverridePackageImportance = new HashMap();

    // Use this if we have adb shell command support
    public void setOverridePackageImportance(String packageName, int importance) {
        sOverridePackageImportance.put(packageName, importance);
    }

    public void resetOverridePackageImportance(String packageName) {
        sOverridePackageImportance.remove(packageName);
    }

    /**
     * Valid Bluetooth hardware addresses must be upper case, in big endian byte order, and in a
     * format such as "00:11:22:33:AA:BB".
     */
    public boolean isRemoteDeviceBluetoothBonded(String btAddress) {
        long identity = Binder.clearCallingIdentity();
        try {
            return mContext.getSystemService(BluetoothManager.class)
                    .getAdapter()
                    .getRemoteDevice(btAddress)
                    .getBondState() == BOND_BONDED;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    /**
     * Check whether the given {@link BluetoothDevice} is bonded or not.
     * @param device to check
     * @return true if bonded, false otherwise
     */
    public boolean isRemoteDeviceBluetoothBonded(@Nullable BluetoothDevice device) {
        if (device == null) return false;
        return device.getBondState() == BOND_BONDED;
    }

    public boolean isRangingTechnologyEnabled(RangingTechnology rangingTechnology) {
        return Arrays.asList(getDeviceConfigFacade().getTechnologyPreferenceList()).contains(
                rangingTechnology.toString());
    }

    public List<RangingTechnology> getTechnologyRanking() {
        return Arrays.stream(mDeviceConfigFacade.getTechnologyPreferenceList())
                .map(RangingTechnology::fromName)
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    public DeviceType getDeviceType() {
        PackageManager pm = mContext.getPackageManager();
        if (pm.hasSystemFeature(PackageManager.FEATURE_WATCH)) {
            return DeviceType.Wearable;
        } else if (pm.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE)
                || pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
        ) {
            return DeviceType.Phone;
        } else if (isTablet()) {
            return DeviceType.Tablet;
        } else {
            return DeviceType.Unknown;
        }
    }

    private boolean isTablet() {
        Configuration c = mContext.getResources().getConfiguration();
        boolean isTablet = (c.screenLayout & Configuration.SCREENLAYOUT_SIZE_MASK)
                > Configuration.SCREENLAYOUT_SIZE_LARGE;
        boolean isSmallTablet = c.smallestScreenWidthDp > 600;
        return isTablet || isSmallTablet;
    }

    public int getDeviceTypePowerRank(DeviceType deviceType) {
        if (deviceType == DeviceType.Tablet) return 0;
        if (deviceType == DeviceType.Phone) return 1;
        if (deviceType == DeviceType.Wearable) return 2;
        if (deviceType == DeviceType.Hearable) return 3;
        if (deviceType == DeviceType.Tag) return 4;
        return 5;
    }
}
