/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.server.uwb;

import static android.uwb.UwbManager.MESSAGE_TYPE_COMMAND;

import static com.android.server.uwb.data.UwbUciConstants.FIRA_VERSION_MAJOR_2;
import static com.android.server.uwb.data.UwbUciConstants.STATUS_CODE_OK;

import android.annotation.NonNull;
import android.bluetooth.BluetoothDevice.BluetoothAddress;
import android.content.AttributionSource;
import android.content.Context;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.PersistableBundle;
import android.os.PowerManager;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.Trace;
import android.util.ArraySet;
import android.util.Log;
import android.util.Pair;
import android.uwb.ChannelUsage;
import android.uwb.IChannelUsageCallback;
import android.uwb.IOnUwbActivityEnergyInfoListener;
import android.uwb.IUwbAdapterStateCallbacks;
import android.uwb.IUwbOemExtensionCallback;
import android.uwb.IUwbRangingCallbacks;
import android.uwb.IUwbVendorUciCallback;
import android.uwb.LogicalLinkConnectionParams;
import android.uwb.LogicalLinkCreationParams;
import android.uwb.RangingChangeReason;
import android.uwb.SessionHandle;
import android.uwb.StateChangeReason;
import android.uwb.UwbActivityEnergyInfo;
import android.uwb.UwbAddress;
import android.uwb.UwbManager.AdapterStateCallback;
import android.uwb.timesync.ITimesyncCallbackListener;
import android.uwb.timesync.TimesyncConfig;

import androidx.annotation.Nullable;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.uwb.data.UwbDeviceInfoResponse;
import com.android.server.uwb.data.UwbUciConstants;
import com.android.server.uwb.data.UwbVendorUciResponse;
import com.android.server.uwb.info.UwbPowerStats;
import com.android.server.uwb.jni.INativeUwbManager;
import com.android.server.uwb.jni.NativeUwbManager;
import com.android.uwb.flags.Flags;

import com.google.uwb.support.aliro.AliroOpenRangingParams;
import com.google.uwb.support.aliro.AliroParams;
import com.google.uwb.support.aliro.AliroRangingReconfiguredParams;
import com.google.uwb.support.aliro.AliroStartRangingParams;
import com.google.uwb.support.base.Params;
import com.google.uwb.support.ccc.CccOpenRangingParams;
import com.google.uwb.support.ccc.CccParams;
import com.google.uwb.support.ccc.CccRangingReconfiguredParams;
import com.google.uwb.support.ccc.CccStartRangingParams;
import com.google.uwb.support.fira.FiraControleeParams;
import com.google.uwb.support.fira.FiraOpenSessionParams;
import com.google.uwb.support.fira.FiraParams;
import com.google.uwb.support.fira.FiraRangingReconfigureParams;
import com.google.uwb.support.fira.FiraSpecificationParams;
import com.google.uwb.support.fira.FiraSuspendRangingParams;
import com.google.uwb.support.generic.GenericParams;
import com.google.uwb.support.generic.GenericSpecificationParams;
import com.google.uwb.support.oemextension.DeviceStatus;
import com.google.uwb.support.profile.UuidBundleWrapper;
import com.google.uwb.support.radar.RadarOpenSessionParams;
import com.google.uwb.support.radar.RadarParams;
import com.google.uwb.support.rftest.RfTestOpenSessionParams;
import com.google.uwb.support.rftest.RfTestParams;
import com.google.uwb.support.rftest.RfTestStartSessionParams;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeoutException;

/**
 * Core UWB stack.
 */
public class UwbServiceCore implements INativeUwbManager.DeviceNotification,
        INativeUwbManager.VendorNotification, UwbCountryCode.CountryCodeChangedListener {
    private static final String TAG = "UwbServiceCore";

    @VisibleForTesting
    public static final int TASK_ENABLE = 1;
    @VisibleForTesting
    public static final int TASK_DISABLE = 2;
    @VisibleForTesting
    public static final int TASK_RESTART = 3;
    @VisibleForTesting
    public static final int TASK_GET_POWER_STATS = 4;
    @VisibleForTesting
    public static final int TASK_HW_ENABLE = 5;
    @VisibleForTesting
    public static final int TASK_HW_DISABLE = 6;

    @VisibleForTesting
    public static final int WATCHDOG_MS = 10000;
    private static final int SEND_VENDOR_CMD_TIMEOUT_MS = 10000;

    private boolean mIsDiagnosticsEnabled = false;
    private byte mDiagramsFrameReportsFieldsFlags = 0;
    private volatile boolean mIsInitializingHw = false;

    private final PowerManager.WakeLock mUwbWakeLock;
    private final Context mContext;
    private final RemoteCallbackList<IUwbAdapterStateCallbacks>
            mAdapterStateCallbacksList = new RemoteCallbackList<>();
    private final UwbTask mUwbTask;

    private final UwbSessionManager mSessionManager;
    private final UwbConfigurationManager mConfigurationManager;
    private final NativeUwbManager mNativeUwbManager;
    private final UwbMetrics mUwbMetrics;
    private final UwbCountryCode mUwbCountryCode;
    private final UwbInjector mUwbInjector;
    private final Map<String, /* @UwbManager.AdapterStateCallback.State */ Integer>
            mChipIdToStateMap;

    private final UwbClientHwState mUwbClientHwState = new UwbClientHwState();
    private Map<String, UwbDeviceInfoResponse> mChipIdToDeviceInfoResponseMap = new HashMap<>();
    private @StateChangeReason int mLastAdapterStateChangedReason = StateChangeReason.UNKNOWN;
    private @AdapterStateCallback.State int mLastAdapterStateNotification = -1;
    private IUwbVendorUciCallback mCallBack = null;
    private IUwbOemExtensionCallback mOemExtensionCallback = null;
    private final Map<Integer, Integer> mChannelSessionCounter = Collections.synchronizedSortedMap(
            new TreeMap<>());
    private List<ChannelUsage> mLastChannelUsageList = new ArrayList<>();
    private final RemoteCallbackList<IChannelUsageCallback>
            mChannelUsageCbList = new RemoteCallbackList<>();
    private final Handler mHandler;
    private boolean mSetEnabled = false;
    private volatile boolean mIsUciPassthroughModeEnabled = false;
    private final Set<InitializationFailureListener> mListeners = new ArraySet<>();

    /**
     * Wrapper class to hold {@link AttributionSource} and override it's equals
     * to remove the check for token since we want to uniquely identify client (not different binder
     * tokens* from the same client).
     */
    private class AttributionSourceHolder implements IBinder.DeathRecipient {
        private final AttributionSource mAttributionSource;
        private final IBinder mBinder;

        AttributionSourceHolder(AttributionSource attributionSource, IBinder binder) {
            mAttributionSource = attributionSource;
            mBinder = binder;
        }

        public AttributionSource getAttributionSource() {
            return mAttributionSource;
        }

        public void linkToDeath() {
            try {
                mBinder.linkToDeath(this, 0);
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to register for death recipient for "
                        + mAttributionSource);
            }
        }

        public void unlinkToDeath() {
            try {
                mBinder.unlinkToDeath(this, 0);
            } catch (NoSuchElementException e) {
            }
        }

        @Override
        public boolean equals(@Nullable Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            AttributionSourceHolder that = (AttributionSourceHolder) o;
            return mAttributionSource.getUid() == that.mAttributionSource.getUid()
                    && Objects.equals(mAttributionSource.getPackageName(),
                    that.mAttributionSource.getPackageName())
                    && Objects.equals(mAttributionSource.getAttributionTag(),
                    that.mAttributionSource.getAttributionTag())
                    && Objects.equals(mAttributionSource.getNext(),
                    that.mAttributionSource.getNext());
        }

        @Override
        public int hashCode() {
            return Objects.hash(mAttributionSource.getUid(), mAttributionSource.getPackageName(),
                    mAttributionSource.getAttributionTag(), mAttributionSource.getNext());
        }

        @Override
        public String toString() {
            return mAttributionSource.toString();
        }

        @Override
        public void binderDied() {
            Log.i(TAG, "binderDied : reset hw enable for " + this);
            requestHwEnabled(false, mAttributionSource, mBinder);
        }
    }

    /**
     * Storing a map of {@link AttributionSource} to enable/disable state of each client.
     */
    private class UwbClientHwState {
        private final Map<AttributionSourceHolder, Boolean> mMap = new HashMap<>();

        public void setEnabled(AttributionSourceHolder attributionSourceHolder, boolean enable) {
            Boolean prevValue = mMap.put(attributionSourceHolder, Boolean.valueOf(enable));
            if (prevValue == null) prevValue = false;
            // If enabling, add link to death.
            if (!prevValue && enable) {
                attributionSourceHolder.linkToDeath();
            }
            // If disabling, remove link to death.
            if (prevValue && !enable) {
                attributionSourceHolder.unlinkToDeath();
            }
        }

        /**
         * We use AttributionSourceHolder to linkToDeath, so avoid creating duplicate objects in the
         * map for the same client.
         */
        public AttributionSourceHolder getOrCreate(
                AttributionSource attributionSource, IBinder binder) {
            // Check if attribution source is chained and has a 3p app in it, if so then
            // use that attribution source to check for hw enable state.
            AttributionSource nonPrivilegedAppAttrSource =
                    mUwbInjector.getAnyNonPrivilegedAppInAttributionSource(attributionSource);
            if (nonPrivilegedAppAttrSource != null) attributionSource = nonPrivilegedAppAttrSource;
            for (AttributionSourceHolder k : mMap.keySet()) {
                if (Objects.equals(k.getAttributionSource(), attributionSource)) {
                    return k;
                }
            }
            return new AttributionSourceHolder(attributionSource, binder);
        }

        public boolean isEnabled(AttributionSourceHolder attributionSourceHolder) {
            return mMap.getOrDefault(attributionSourceHolder, false);
        }

        /**
         * Check all the client states to figure out if we should enable the hardware.
         *
         * <li> If feature {@link DeviceConfigFacade#isHwIdleTurnOffEnabled()} is disabled -> true
         * </li>
         * <li> If there is at least 1 client vote to enable -> true </li>
         * <li> Else -> false </li>
         */
        public boolean shouldHwBeEnabled() {
            // If the feature is disabled, always return true.
            if (!mUwbInjector.getDeviceConfigFacade().isHwIdleTurnOffEnabled()) return true;
            // Unless all clients vote to disable the hardware, enable it.
            return mMap.values().stream().filter(v -> v).findAny().orElse(false);
        }

        @Override
        public String toString() {
            return "UwbClientHwState [" + mMap + "]";
        }
    }

    public UwbServiceCore(Context uwbApplicationContext, NativeUwbManager nativeUwbManager,
            UwbMetrics uwbMetrics, UwbCountryCode uwbCountryCode,
            UwbSessionManager uwbSessionManager, UwbConfigurationManager uwbConfigurationManager,
            UwbInjector uwbInjector, Looper serviceLooper) {
        mContext = uwbApplicationContext;

        Log.d(TAG, "Starting Uwb");

        mUwbWakeLock = mContext.getSystemService(PowerManager.class).newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "UwbServiceCore:mUwbWakeLock");

        mNativeUwbManager = nativeUwbManager;

        mNativeUwbManager.setDeviceListener(this);
        mNativeUwbManager.setVendorListener(this);
        mUwbMetrics = uwbMetrics;
        mUwbCountryCode = uwbCountryCode;
        mUwbCountryCode.addListener(this);
        mSessionManager = uwbSessionManager;
        mConfigurationManager = uwbConfigurationManager;
        mUwbInjector = uwbInjector;

        mChipIdToStateMap = new HashMap<>();
        mUwbInjector.getMultichipData().setOnInitializedListener(
                () -> {
                    for (String chipId : mUwbInjector.getMultichipData().getChipIds()) {
                        updateState(AdapterStateCallback.STATE_DISABLED, chipId);
                    }
                });

        mUwbTask = new UwbTask(serviceLooper);
        mHandler = new Handler(serviceLooper);
        mChannelSessionCounter.put(FiraParams.UWB_CHANNEL_9, 0);
        mChannelSessionCounter.put(FiraParams.UWB_CHANNEL_5, 0);
        mLastChannelUsageList = getChannelUsageState();
    }

    /**
     * Interface for external classes to listen for any initialization failures.
     * Added to avoid introducing circular dependency between UwbServiceCore & UwbServiceImpl.
     */
    public interface InitializationFailureListener {
        void onFailure();
    }

    public void addInitializationFailureListener(@NonNull InitializationFailureListener listener) {
        mListeners.add(listener);
    }

    public void removeInitializationFailureListener(
            @NonNull InitializationFailureListener listener) {
        mListeners.remove(listener);
    }

    public Handler getHandler() {
        return mHandler;
    }

    public synchronized boolean isOemExtensionCbRegistered() {
        return mOemExtensionCallback != null;
    }

    public synchronized IUwbOemExtensionCallback getOemExtensionCallback() {
        return mOemExtensionCallback;
    }

    private void updateState(int state, String chipId) {
        Log.d(TAG, "updateState(): state=" + state + ", chipId=" + chipId);
        synchronized (UwbServiceCore.this) {
            mChipIdToStateMap.put(chipId, state);
            Log.d(TAG, "chipIdToStateMap = " + mChipIdToStateMap);
        }
    }

    private boolean isUwbEnabled() {
        return getAdapterState() != AdapterStateCallback.STATE_DISABLED;
    }

    private boolean isUwbEnabledInternal() {
        synchronized (UwbServiceCore.this) {
            return getInternalAdapterState() != AdapterStateCallback.STATE_DISABLED;
        }
    }

    String getDeviceStateString(int state) {
        String ret = "";
        switch (state) {
            case UwbUciConstants.DEVICE_STATE_OFF:
                ret = "OFF";
                break;
            case UwbUciConstants.DEVICE_STATE_READY:
                ret = "READY";
                break;
            case UwbUciConstants.DEVICE_STATE_ACTIVE:
                ret = "ACTIVE";
                break;
            case UwbUciConstants.DEVICE_STATE_ERROR:
            case UwbUciConstants.DEVICE_STATE_INIT_ERROR:
                ret = "ERROR";
                break;
        }
        return ret;
    }

    @Override
    public void onVendorUciNotificationReceived(int gid, int oid, byte[] payload) {
        Log.i(TAG, "onVendorUciNotificationReceived");
        if (mCallBack != null) {
            try {
                mCallBack.onVendorNotificationReceived(gid, oid, payload);
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to send vendor notification", e);
            }
        }
    }

    @Override
    public void onDeviceStatusNotificationReceived(int deviceState, String chipId) {
        try {
            Log.d(TAG, "onDeviceStatusNotificationReceived(): deviceState = " + deviceState
                    + ", current country code = " + mUwbCountryCode.getCountryCode());

            // If error status is received, toggle UWB off to reset stack state.
            // TODO(b/227488208): Should we try to restart (like wifi) instead?
            if (!mUwbInjector.getMultichipData().getChipIds().contains(chipId)) {
                Log.e(TAG, "onDeviceStatusNotificationReceived with invalid chipId " + chipId
                        + ". Ignoring...");
                return;
            }

            if ((byte) deviceState == UwbUciConstants.DEVICE_STATE_ERROR) {
                Log.wtf(TAG, "Error device status received. Restarting...");
                mUwbMetrics.incrementDeviceStatusErrorCount();
                takeBugReportAfterDeviceError("UWB Bugreport: restarting UWB due to device error");
                mUwbTask.execute(TASK_RESTART);
                oemExtensionDeviceStatusUpdate(deviceState, chipId);
                return;
            }

            updateDeviceState(deviceState, chipId);

            if (!mIsInitializingHw) {
                mUwbTask.computeAndNotifyAdapterStateChange(
                        getReasonFromDeviceState(deviceState),
                        mUwbCountryCode.getCountryCode(),
                        mUwbCountryCode.getCountryCodeStatus());
            } else {
                Log.d(TAG, "Suppressing early adapter state notification ("
                        + getDeviceStateString(deviceState) + ") because "
                        + "initializeHw() is in progress");
            }
        } catch (Exception e) {
            Log.e(TAG, "Exception in onDeviceStatusNotificationReceived");
        }
    }

    void updateDeviceState(int deviceState, String chipId) {
        Log.i(TAG, "updateDeviceState(): deviceState = " + getDeviceStateString(deviceState)
                + ", current internal adapter state = " + getInternalAdapterState());

        updateState(getAdapterStateFromDeviceState(deviceState), chipId);
        oemExtensionDeviceStatusUpdate(deviceState, chipId);
    }

    void oemExtensionDeviceStatusUpdate(int deviceState, String chipId) {
        IUwbOemExtensionCallback oemExtensionCallback = getOemExtensionCallback();
        if (oemExtensionCallback != null) {
            PersistableBundle deviceStateBundle = new DeviceStatus.Builder()
                    .setDeviceState(deviceState)
                    .setChipId(chipId)
                    .build()
                    .toBundle();
            try {
                oemExtensionCallback.onDeviceStatusNotificationReceived(deviceStateBundle);
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to send status notification to oem", e);
            }
        }
    }

    void notifyAdapterState(int adapterState, int reason) {
        Log.d(TAG, "notifyAdapterState(): adapterState = " + adapterState + ", reason = " + reason);

        List<IUwbAdapterStateCallbacks> callbacksToNotify = new ArrayList<>();
        synchronized (mAdapterStateCallbacksList) {
            if (mAdapterStateCallbacksList.getRegisteredCallbackCount() > 0) {
                final int count = mAdapterStateCallbacksList.beginBroadcast();
                try {
                    for (int i = 0; i < count; i++) {
                        callbacksToNotify.add(mAdapterStateCallbacksList.getBroadcastItem(i));
                    }
                } finally {
                    mAdapterStateCallbacksList.finishBroadcast();
                }
            }
        }

        for (IUwbAdapterStateCallbacks callback : callbacksToNotify) {
            try {
                callback.onAdapterStateChanged(adapterState, reason);
            } catch (RemoteException e) {
                Log.e(TAG, "onAdapterStateChanged failed", e);
            } catch (Exception e) {
                Log.e(TAG, "Exception during onAdapterStateChanged", e);
            }
        }

        mLastAdapterStateNotification = adapterState;
        mLastAdapterStateChangedReason = reason;
    }

    int getAdapterStateFromDeviceState(int deviceState) {
        int adapterState = AdapterStateCallback.STATE_DISABLED;
        if (deviceState == UwbUciConstants.DEVICE_STATE_OFF) {
            adapterState = AdapterStateCallback.STATE_DISABLED;
        } else if (deviceState == UwbUciConstants.DEVICE_STATE_READY) {
            adapterState = AdapterStateCallback.STATE_ENABLED_INACTIVE;
        } else if (deviceState == UwbUciConstants.DEVICE_STATE_ACTIVE) {
            adapterState = AdapterStateCallback.STATE_ENABLED_ACTIVE;
        }
        return adapterState;
    }

    int getReasonFromDeviceState(int deviceState) {
        int reason = StateChangeReason.UNKNOWN;
        if (deviceState == UwbUciConstants.DEVICE_STATE_OFF) {
            reason = StateChangeReason.SYSTEM_POLICY;
        } else if (deviceState == UwbUciConstants.DEVICE_STATE_READY) {
            reason = StateChangeReason.SYSTEM_POLICY;
        } else if (deviceState == UwbUciConstants.DEVICE_STATE_ACTIVE) {
            reason = StateChangeReason.SESSION_STARTED;
        }
        return reason;
    }

    @Override
    public void onCoreGenericErrorNotificationReceived(int status, String chipId) {
        if (!mUwbInjector.getMultichipData().getChipIds().contains(chipId)) {
            Log.e(TAG, "onCoreGenericErrorNotificationReceived with invalid chipId "
                    + chipId + ". Ignoring...");
            return;
        }
        Log.e(TAG, "onCoreGenericErrorNotificationReceived status = " + status);
        mUwbMetrics.incrementUciGenericErrorCount();
    }

    @Override
    public void onCountryCodeChanged(int setCountryCodeStatus, @Nullable String countryCode) {
        Log.i(TAG, "Received onCountryCodeChanged() with countryCode = " + countryCode);

        // Notify the current UWB adapter state. For example:
        // - If UWB was earlier enabled and at that time the country code was not valid (so
        //   STATE_DISABLED was notified), can now notify STATE_ENABLED_INACTIVE.
        // - If UWB is in STATE_ENABLED_INACTIVE and country code is no longer valid, should
        //   notify STATE_DISABLED.
        mUwbTask.computeAndNotifyAdapterStateChange(
                getReasonFromDeviceState(getInternalAdapterState()),
                countryCode,
                Optional.of(setCountryCodeStatus));
        Log.d(TAG, "Resetting cached specifications");
        mNativeUwbManager.clearCapsInfoCache();
    }

    public void registerAdapterStateCallbacks(IUwbAdapterStateCallbacks adapterStateCallbacks)
            throws RemoteException {
        synchronized (mAdapterStateCallbacksList) {
            mAdapterStateCallbacksList.register(adapterStateCallbacks);
        }

        int adapterState = getAdapterState();
        Log.d(TAG, "registerAdapterStateCallbacks(): notify adapterState = " + adapterState
                + ", reason = " + mLastAdapterStateChangedReason);
        // We have a new listener being registered (there is no UWB event), so we send the current
        // adapter state with the last known StateChangeReason.
        adapterStateCallbacks.onAdapterStateChanged(adapterState, mLastAdapterStateChangedReason);
    }

    public void unregisterAdapterStateCallbacks(IUwbAdapterStateCallbacks callbacks) {
        synchronized (mAdapterStateCallbacksList) {
            mAdapterStateCallbacksList.unregister(callbacks);
        }
    }

    public void registerVendorExtensionCallback(IUwbVendorUciCallback callbacks) {
        Log.e(TAG, "Register the callback");
        mCallBack = callbacks;
    }

    public void unregisterVendorExtensionCallback(IUwbVendorUciCallback callbacks) {
        Log.e(TAG, "Unregister the callback");
        mCallBack = null;
    }

    public synchronized void registerOemExtensionCallback(IUwbOemExtensionCallback callback) {
        if (isOemExtensionCbRegistered()) {
            Log.w(TAG, "Oem extension callback being re-registered");
        }
        Log.e(TAG, "Register Oem Extension callback");
        mOemExtensionCallback = callback;
    }

    public synchronized void unregisterOemExtensionCallback(IUwbOemExtensionCallback callback) {
        Log.e(TAG, "Unregister Oem Extension callback");
        mOemExtensionCallback = null;
    }

    public synchronized void registerChannelUsageCallback(IChannelUsageCallback callback) {
        synchronized (mChannelUsageCbList) {
            mChannelUsageCbList.register(callback);
        }
        try {
            callback.onChannelUsageUpdated(getChannelUsageState());
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to update channel usage");
        }
    }

    public synchronized void unregisterChannelUsageCallback(IChannelUsageCallback callback) {
        synchronized (mChannelUsageCbList) {
            mChannelUsageCbList.unregister(callback);
        }
    }

    private List<ChannelUsage> getChannelUsageState() {
        List<ChannelUsage> channelUsageList = new ArrayList<>();
        for (Map.Entry<Integer, Integer> entry : mChannelSessionCounter.entrySet()) {
            channelUsageList.add(new ChannelUsage(entry.getKey(), (entry.getValue() != 0)));
        }
        return channelUsageList;
    }

    public synchronized void registerTimesyncCallback(ITimesyncCallbackListener callback,
            BluetoothAddress address)
            throws RemoteException {
        mUwbInjector.getUwbTimesyncManager().registerEventCallback(callback, address);
    }

    public synchronized void unregisterTimesyncCallback(ITimesyncCallbackListener callback,
            BluetoothAddress address)
            throws RemoteException {
        mUwbInjector.getUwbTimesyncManager().unregisterEventCallback(callback, address);
    }

    public TimesyncConfig getTimesyncConfig() {
        return new TimesyncConfig(
                mUwbInjector.getDeviceConfigFacade().isAospTimesyncSupported(),
                mUwbInjector.getDeviceConfigFacade().isTimesyncAccuracyVerified()
        );
    }

    public void updateChannelStateIfNeeded() {
        if (mLastChannelUsageList.equals(getChannelUsageState())) {
            return;
        }
        Log.i(TAG, "Channel usage status updated: " + getChannelUsageState()
                + ", previous: " + mLastChannelUsageList);
        mLastChannelUsageList = getChannelUsageState();
        List<IChannelUsageCallback> callbacksToNotify = new ArrayList<>();
        synchronized (mChannelUsageCbList) {
            if (mChannelUsageCbList.getRegisteredCallbackCount() > 0) {
                final int count = mChannelUsageCbList.beginBroadcast();
                for (int i = 0; i < count; i++) {
                    callbacksToNotify.add(mChannelUsageCbList.getBroadcastItem(i));
                }
                mChannelUsageCbList.finishBroadcast();
            }
        }
        for (IChannelUsageCallback callback : callbacksToNotify) {
            try {
                callback.onChannelUsageUpdated(mLastChannelUsageList);
            } catch (RemoteException e) {
                Log.e(TAG, "onChannelUsageUpdated failed");
            }
        }
    }

    public void updateChannelUsageOnRangingStartCalled(int channel) {
        mChannelSessionCounter.put(channel, mChannelSessionCounter.getOrDefault(channel, 0) + 1);
        updateChannelStateIfNeeded();
    }

    public void updateChannelUsageOnRangingStopped(int channel) {
        if (mChannelSessionCounter.containsKey(channel)
                && mChannelSessionCounter.get(channel) != 0) {
            mChannelSessionCounter.put(channel, mChannelSessionCounter.get(channel) - 1);
        }
        updateChannelStateIfNeeded();
    }

    /** Get specification params for the given Uwb ChipId. */
    @Nullable
    public GenericSpecificationParams getSpecificationParams(String chipId) {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }
        Trace.beginSection("UWB#getSpecificationInfo");
        // TODO(b/211445008): Consolidate to a single uwb thread.
        Pair<Integer, GenericSpecificationParams> specificationParams =
                mConfigurationManager.getCapsInfo(
                        GenericParams.PROTOCOL_NAME, GenericSpecificationParams.class, chipId,
                        mSessionManager.getUwbsFiraProtocolVersion(chipId));
        Trace.endSection();
        if (specificationParams.first != UwbUciConstants.STATUS_CODE_OK
                || specificationParams.second == null) {
            Log.e(TAG, "Failed to retrieve specification params");
            return null;
        }
        if (specificationParams.second.getFiraSpecificationParams() != null) {
            int uciVersion = Objects.requireNonNull(getCachedDeviceInfoResponse(
                    mUwbInjector.getMultichipData().getDefaultChipId())).mUciVersion;
            FiraSpecificationParams firaSpecificationParams =
                    new FiraSpecificationParams.Builder(
                            specificationParams.second.getFiraSpecificationParams())
                            .setBackgroundRangingSupport(mUwbInjector.getDeviceConfigFacade()
                                    .isBackgroundRangingEnabled())
                            .setUciVersionSupported(uciVersion > 100 ? 1 : uciVersion)
                            .setCountryCode(mUwbCountryCode.getCountryCode())
                            .setDlTdoaRangingIndexesUpdateSupport(mUwbInjector
                                    .getDeviceConfigFacade()
                                    .isDlTdoaRangingIndexesUpdateSupported())
                            .build();
            specificationParams.second.setFiraSpecificationParams(firaSpecificationParams);
        }
        return specificationParams.second;
    }

    /** Get cached specification params */
    public GenericSpecificationParams getCachedSpecificationParams(String chipId) {
        return getSpecificationParams(chipId);
    }

    /** Get cached CORE_GET_DEVICE_INFO response, for the given Uwb ChipId. */
    @Nullable
    public UwbDeviceInfoResponse getCachedDeviceInfoResponse(String chipId) {
        return mChipIdToDeviceInfoResponseMap.get(chipId);
    }

    /** Get specification info */
    public PersistableBundle getSpecificationInfo(String chipId) {
        GenericSpecificationParams specificationParams = getSpecificationParams(chipId);
        return specificationParams != null
                ? specificationParams.toBundle()
                : new PersistableBundle();
    }

    /**
     * Get the UWBS time
     */
    public long queryUwbsTimestampMicros() {
        String chipId = mUwbInjector.getMultichipData().getDefaultChipId();
        return mNativeUwbManager.queryUwbsTimestamp(chipId);
    }

    public long getTimestampResolutionNanos() {
        return mNativeUwbManager.getTimestampResolutionNanos();
    }

    /** Set whether diagnostics is enabled and set enabled fields */
    public void enableDiagnostics(boolean enabled, byte flags) {
        this.mIsDiagnosticsEnabled = enabled;
        this.mDiagramsFrameReportsFieldsFlags = flags;
    }

    public void openRanging(
            AttributionSource attributionSource,
            SessionHandle sessionHandle,
            IUwbRangingCallbacks rangingCallbacks,
            PersistableBundle params,
            String chipId) throws RemoteException {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }
        if (mIsUciPassthroughModeEnabled) {
            Log.e(TAG, "openRanging - Passthrough mode enabled");
            try {
                rangingCallbacks.onRangingOpenFailed(sessionHandle,
                        RangingChangeReason.SYSTEM_POLICY, new PersistableBundle());
            } catch (RemoteException e) {
            }
            return;
        }
        int sessionId = 0;
        int sessionType = 0;

        if (UuidBundleWrapper.isUuidBundle(params)) {
            UuidBundleWrapper uuidBundleWrapper = UuidBundleWrapper.fromBundle(params);
            mUwbInjector.getProfileManager().activateProfile(
                    attributionSource,
                    sessionHandle,
                    uuidBundleWrapper.getServiceInstanceID().get(),
                    rangingCallbacks,
                    chipId
            );
        } else if (FiraParams.isCorrectProtocol(params)) {
            FiraOpenSessionParams.Builder builder =
                    new FiraOpenSessionParams.Builder(FiraOpenSessionParams.fromBundle(params));
            UwbDeviceInfoResponse deviceInfo = getCachedDeviceInfoResponse(chipId);
            if ((deviceInfo != null && deviceInfo.mUciVersion >= 2)
                    || getCachedSpecificationParams(chipId)
                    .getFiraSpecificationParams().hasRssiReportingSupport()) {
                builder.setIsRssiReportingEnabled(true);
            }
            if (this.mIsDiagnosticsEnabled && getCachedSpecificationParams(chipId)
                    .getFiraSpecificationParams().hasDiagnosticsSupport()) {
                builder.setIsDiagnosticsEnabled(true);
                builder.setDiagramsFrameReportsFieldsFlags(mDiagramsFrameReportsFieldsFlags);
            }
            if (getCachedSpecificationParams(chipId).getAntennaModeCapabilities().isEmpty()) {
                // Antenna mode unsupported by the device, don't set the SET_APP_CONFIG TLV.
                builder.setAntennaMode((byte) FiraParams.ANTENNA_MODE_UNSET);
            }
            FiraOpenSessionParams firaOpenSessionParams = builder.build();
            sessionId = firaOpenSessionParams.getSessionId();
            sessionType = firaOpenSessionParams.getSessionType();
            mSessionManager.initSession(attributionSource, sessionHandle, sessionId,
                    (byte) sessionType, firaOpenSessionParams.getProtocolName(),
                    firaOpenSessionParams, rangingCallbacks, chipId);
        } else if (CccParams.isCorrectProtocol(params)) {
            CccOpenRangingParams cccOpenRangingParams = CccOpenRangingParams.fromBundle(params);
            if (mUwbInjector.getDeviceConfigFacade().isRandomHopmodekeySupported()
                    && cccOpenRangingParams.getHoppingConfigMode()
                    != CccParams.HOPPING_CONFIG_MODE_NONE
                    && cccOpenRangingParams.getHopModeKey() == CccParams.HOP_MODE_KEY_UNSET) {
                CccOpenRangingParams.Builder builder =
                        new CccOpenRangingParams.Builder(cccOpenRangingParams);
                builder.setHopModeKey(new Random().nextInt());
                cccOpenRangingParams = builder.build();
            }

            sessionId = cccOpenRangingParams.getSessionId();
            sessionType = cccOpenRangingParams.getSessionType();
            mSessionManager.initSession(attributionSource, sessionHandle, sessionId,
                    (byte) sessionType, cccOpenRangingParams.getProtocolName(),
                    cccOpenRangingParams, rangingCallbacks, chipId);
        } else if (AliroParams.isCorrectProtocol(params)) {
            AliroOpenRangingParams aliroOpenRangingParams =
                    AliroOpenRangingParams.fromBundle(params);
            if (mUwbInjector.getDeviceConfigFacade().isRandomHopmodekeySupported()
                    && aliroOpenRangingParams.getHoppingConfigMode()
                    != CccParams.HOPPING_CONFIG_MODE_NONE
                    && aliroOpenRangingParams.getHopModeKey() == CccParams.HOP_MODE_KEY_UNSET) {
                AliroOpenRangingParams.Builder builder =
                        new AliroOpenRangingParams.Builder(aliroOpenRangingParams);
                builder.setHopModeKey(new Random().nextInt());
                aliroOpenRangingParams = builder.build();
            }
            sessionId = aliroOpenRangingParams.getSessionId();
            sessionType = aliroOpenRangingParams.getSessionType();
            mSessionManager.initSession(attributionSource, sessionHandle, sessionId,
                    (byte) sessionType, aliroOpenRangingParams.getProtocolName(),
                    aliroOpenRangingParams, rangingCallbacks, chipId);
        } else if (RadarParams.isCorrectProtocol(params)) {
            RadarOpenSessionParams radarOpenSessionParams =
                    RadarOpenSessionParams.fromBundle(params);
            sessionId = radarOpenSessionParams.getSessionId();
            sessionType = radarOpenSessionParams.getSessionType();
            mSessionManager.initSession(attributionSource, sessionHandle, sessionId,
                    (byte) sessionType, radarOpenSessionParams.getProtocolName(),
                    radarOpenSessionParams, rangingCallbacks, chipId);
        } else if (RfTestParams.isCorrectProtocol(params)) {
            RfTestOpenSessionParams rfTestOpenSessionParams =
                    RfTestOpenSessionParams.fromBundle(params);
            sessionId = rfTestOpenSessionParams.getSessionId();
            sessionType = rfTestOpenSessionParams.getSessionType();
            mSessionManager.initSession(attributionSource, sessionHandle, sessionId,
                    (byte) sessionType, rfTestOpenSessionParams.getProtocolName(),
                    rfTestOpenSessionParams, rangingCallbacks, chipId);
        } else {
            Log.e(TAG, "openRanging - Wrong parameters");
            try {
                rangingCallbacks.onRangingOpenFailed(sessionHandle,
                        RangingChangeReason.BAD_PARAMETERS, new PersistableBundle());
            } catch (RemoteException e) {
            }
        }
    }

    public void startRanging(SessionHandle sessionHandle, PersistableBundle params)
            throws IllegalStateException {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }
        Params startRangingParams = null;
        if (CccParams.isCorrectProtocol(params)) {
            startRangingParams = CccStartRangingParams.fromBundle(params);
        } else if (AliroParams.isCorrectProtocol(params)) {
            startRangingParams = AliroStartRangingParams.fromBundle(params);
        } else if (RfTestParams.isCorrectProtocol(params)) {
            startRangingParams = RfTestStartSessionParams.fromBundle(params);
        }

        if (mUwbInjector.getProfileManager().hasSession(sessionHandle)) {
            mUwbInjector.getProfileManager().startRanging(sessionHandle);
        } else {
            mSessionManager.startRanging(sessionHandle, startRangingParams);
        }
    }

    public void reconfigureRanging(SessionHandle sessionHandle, PersistableBundle params) {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }
        Params reconfigureRangingParams = null;
        if (FiraParams.isCorrectProtocol(params)) {
            reconfigureRangingParams = FiraRangingReconfigureParams.fromBundle(params);
        } else if (CccParams.isCorrectProtocol(params)) {
            reconfigureRangingParams = CccRangingReconfiguredParams.fromBundle(params);
        } else if (AliroParams.isCorrectProtocol(params)) {
            reconfigureRangingParams = AliroRangingReconfiguredParams.fromBundle(params);
        }

        mSessionManager.reconfigure(sessionHandle, reconfigureRangingParams);
    }

    public void stopRanging(SessionHandle sessionHandle) {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }
        if (mUwbInjector.getProfileManager().hasSession(sessionHandle)) {
            mUwbInjector.getProfileManager().stopRanging(sessionHandle);
        } else {
            mSessionManager.stopRanging(sessionHandle);
        }
    }

    public void closeRanging(SessionHandle sessionHandle) {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }
        if (mUwbInjector.getProfileManager().hasSession(sessionHandle)) {
            mUwbInjector.getProfileManager().closeRanging(sessionHandle);
        } else {
            mSessionManager.deInitSession(sessionHandle);
        }
    }

    public void clearSessions(AttributionSource attributionSource) {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }
        mSessionManager.clearSessions(attributionSource);
    }

    public void addControlee(SessionHandle sessionHandle, PersistableBundle params) {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }
        Params reconfigureRangingParams = null;
        if (FiraParams.isCorrectProtocol(params)) {
            FiraControleeParams controleeParams = FiraControleeParams.fromBundle(params);
            reconfigureRangingParams = new FiraRangingReconfigureParams.Builder()
                    .setAction(controleeParams.getAction())
                    .setAddressList(controleeParams.getAddressList())
                    .setSubSessionIdList(controleeParams.getSubSessionIdList())
                    .setSubSessionKeyList(controleeParams.getSubSessionKeyList())
                    .build();
        }
        mSessionManager.reconfigure(sessionHandle, reconfigureRangingParams);
    }

    public void removeControlee(SessionHandle sessionHandle, PersistableBundle params) {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }
        Params reconfigureRangingParams = null;
        if (FiraParams.isCorrectProtocol(params)) {
            FiraControleeParams controleeParams = FiraControleeParams.fromBundle(params);
            reconfigureRangingParams = new FiraRangingReconfigureParams.Builder()
                    .setAction(controleeParams.getAction())
                    .setAddressList(controleeParams.getAddressList())
                    .setSubSessionIdList(controleeParams.getSubSessionIdList())
                    .setSubSessionKeyList(controleeParams.getSubSessionKeyList())
                    .build();
        }
        mSessionManager.reconfigure(sessionHandle, reconfigureRangingParams);
    }

    private void checkPauseOrResumeParams(
            PersistableBundle params, int expectedSuspendRangingRoundsValue) {
        if (!FiraParams.isCorrectProtocol(params)) {
            throw new IllegalStateException("Incorrect protocol type in given params");
        }
        FiraSuspendRangingParams suspendRangingParams =
                FiraSuspendRangingParams.fromBundle(params);
        if (suspendRangingParams.getSuspendRangingRounds() != expectedSuspendRangingRoundsValue) {
            throw new IllegalStateException(
                    "Incorrect SuspendRangingRound value "
                            + suspendRangingParams.getSuspendRangingRounds()
                            + ", expected value = " + expectedSuspendRangingRoundsValue);
        }
    }

    public void pause(SessionHandle sessionHandle, PersistableBundle params) {
        checkPauseOrResumeParams(params, FiraParams.SUSPEND_RANGING_ENABLED);
        pauseOrResumeSession(sessionHandle, params);
    }

    public void resume(SessionHandle sessionHandle, PersistableBundle params) {
        checkPauseOrResumeParams(params, FiraParams.SUSPEND_RANGING_DISABLED);
        pauseOrResumeSession(sessionHandle, params);
    }

    private void pauseOrResumeSession(SessionHandle sessionHandle, PersistableBundle params) {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }
        Params reconfigureRangingParams = null;
        if (FiraParams.isCorrectProtocol(params)) {
            FiraSuspendRangingParams suspendRangingParams =
                    FiraSuspendRangingParams.fromBundle(params);
            reconfigureRangingParams = new FiraRangingReconfigureParams.Builder()
                    .setSuspendRangingRounds(suspendRangingParams.getSuspendRangingRounds())
                    .build();
        }
        mSessionManager.reconfigure(sessionHandle, reconfigureRangingParams);
    }

    /** Send the payload data to a remote device in the UWB session */
    public void sendData(SessionHandle sessionHandle, UwbAddress remoteDeviceAddress,
            PersistableBundle params, byte[] data) throws RemoteException {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }

        mSessionManager.sendData(sessionHandle, remoteDeviceAddress, params, data);
    }

    /**
     * Configure's data transfer session
     */
    public void setDataTransferPhaseConfig(SessionHandle sessionHandle,
            PersistableBundle params) throws RemoteException {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }

        mSessionManager.setDataTransferPhaseConfig(sessionHandle, params);
    }

    /**
     * Get the UWB Adapter State.
     */
    public /* @UwbManager.AdapterStateCallback.State */ int getAdapterState() {
        return computeAdapterState(
                mUwbCountryCode.getCountryCode(), mUwbCountryCode.getCountryCodeStatus());
    }

    private int computeAdapterState(String countryCode, Optional<Integer> setCountryCodeStatus) {
        int internalAdapterState = getInternalAdapterState();
        if (internalAdapterState == AdapterStateCallback.STATE_DISABLED && mSetEnabled
                && !mUwbClientHwState.shouldHwBeEnabled()) {
            // If the UWB chip was disabled due to lack of vote for uwb hardware, then
            // send corresponding state.
            return AdapterStateCallback.STATE_ENABLED_HW_IDLE;
        }
        // When either the country code is not valid or setting it in UWBS failed with an error,
        // notify the UWB stack state as DISABLED (even though internally the UWB device state
        // may be stored as READY), so that applications wait for starting a ranging session.
        if (!UwbCountryCode.isValid(countryCode)
                || (setCountryCodeStatus.isPresent()
                && setCountryCodeStatus.get() != STATUS_CODE_OK)) {
            return AdapterStateCallback.STATE_DISABLED;
        }
        return internalAdapterState;
    }

    /**
     * Configure a Hybrid session controller.
     */
    public void setHybridSessionControllerConfiguration(SessionHandle sessionHandle,
            PersistableBundle params) {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }

        mSessionManager.setHybridSessionControllerConfiguration(sessionHandle, params);
    }

    /**
     * Configure a Hybrid session controlee.
     */
    public void setHybridSessionControleeConfiguration(SessionHandle sessionHandle,
            PersistableBundle params) {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }

        mSessionManager.setHybridSessionControleeConfiguration(sessionHandle, params);
    }

    private /* @UwbManager.AdapterStateCallback.State */ int getInternalAdapterState() {
        synchronized (UwbServiceCore.this) {
            if (mChipIdToStateMap.isEmpty()) {
                return AdapterStateCallback.STATE_DISABLED;
            }

            boolean isActive = false;
            for (int state : mChipIdToStateMap.values()) {
                if (state == AdapterStateCallback.STATE_DISABLED) {
                    return AdapterStateCallback.STATE_DISABLED;
                }
                if (state == AdapterStateCallback.STATE_ENABLED_ACTIVE) {
                    isActive = true;
                }
            }
            return isActive ? AdapterStateCallback.STATE_ENABLED_ACTIVE
                    : AdapterStateCallback.STATE_ENABLED_INACTIVE;
        }
    }

    public synchronized void setEnabled(boolean enabled) {
        int task = enabled ? TASK_ENABLE : TASK_DISABLE;
        Log.d(TAG, "setEnabled: " + enabled + "callingUid: " + Binder.getCallingUid());
        if (enabled && isUwbEnabledInternal()) {
            Log.w(TAG, "Uwb is already enabled");
        } else if (!enabled && !isUwbEnabledInternal()) {
            Log.w(TAG, "Uwb is already disabled");
        }

        mUwbTask.execute(task);
    }

    public synchronized void restart() {
        Log.d(TAG, "restart " + "callingUid: " + Binder.getCallingUid());
        mUwbTask.execute(TASK_RESTART);
    }

    public synchronized void requestHwEnabled(
            boolean enabled, AttributionSource attributionSource, IBinder binder) {
        int task = enabled ? TASK_HW_ENABLE : TASK_HW_DISABLE;
        AttributionSourceHolder attributionSourceHolder =
                mUwbClientHwState.getOrCreate(attributionSource, binder);
        Log.d(TAG, "requestHwEnabled: " + enabled + ", source: " + attributionSource);
        if (enabled && mUwbClientHwState.isEnabled(attributionSourceHolder)) {
            Log.w(TAG, "Uwb hardware is already enabled by " + attributionSource);
        } else if (!enabled && !mUwbClientHwState.isEnabled(attributionSourceHolder)) {
            Log.w(TAG, "Uwb hardware is already disabled by " + attributionSource);
        }
        mUwbTask.execute(task, attributionSourceHolder);
    }

    private void updateHwState(AttributionSourceHolder attributionSourceHolder, boolean enable) {
        Log.d(TAG, "updateHwState(): state=" + enable
                + ", attributionSource=" + attributionSourceHolder);
        synchronized (UwbServiceCore.this) {
            mUwbClientHwState.setEnabled(attributionSourceHolder, enable);
            Log.d(TAG, "mUwbClientHwState= " + mUwbClientHwState);
        }
    }

    public boolean isHwEnableRequested(AttributionSource attributionSource) {
        synchronized (UwbServiceCore.this) {
            AttributionSourceHolder attributionSourceHolder =
                    mUwbClientHwState.getOrCreate(attributionSource, null);
            return mUwbClientHwState.isEnabled(attributionSourceHolder);
        }
    }

    private void sendVendorUciResponse(int gid, int oid, byte[] payload) {
        Log.i(TAG, "onVendorUciResponseReceived");
        if (mCallBack != null) {
            try {
                mCallBack.onVendorResponseReceived(gid, oid, payload);
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to send vendor response", e);
            }
        }
    }

    /**
     * Send vendor UCI message
     *
     * @param chipId : Identifier of UWB chip for multi-HAL devices
     */
    public synchronized int sendVendorUciMessage(int mt, int gid, int oid, byte[] payload,
            String chipId) {
        if ((!isUwbEnabledInternal())) {
            Log.e(TAG, "sendRawVendor : Uwb is not enabled");
            return UwbUciConstants.STATUS_CODE_FAILED;
        }
        // Testing message type is only allowed in version FiRa 2.0 and above.
        if (mt != MESSAGE_TYPE_COMMAND && getCachedSpecificationParams(chipId)
                .getFiraSpecificationParams()
                .getMaxMacVersionSupported()
                .getMajor() < FIRA_VERSION_MAJOR_2) {
            Log.e(TAG, "Message Type  " + mt + " not supported in this FiRa version");
            return UwbUciConstants.STATUS_CODE_FAILED;
        }
        // TODO(b/211445008): Consolidate to a single uwb thread.
        FutureTask<Integer> sendVendorCmdTask = new FutureTask<>(
                () -> {
                    UwbVendorUciResponse response =
                            mNativeUwbManager.sendRawVendorCmd(mt, gid, oid, payload, chipId);
                    if (response.status == UwbUciConstants.STATUS_CODE_OK) {
                        sendVendorUciResponse(response.gid, response.oid, response.payload);
                    }
                    return Integer.valueOf(response.status);
                });
        int status = UwbUciConstants.STATUS_CODE_FAILED;
        try {
            status = mUwbInjector.runTaskOnSingleThreadExecutor(sendVendorCmdTask,
                    SEND_VENDOR_CMD_TIMEOUT_MS);
        } catch (TimeoutException e) {
            Log.i(TAG, "Failed to send vendor command - status : TIMEOUT");
        } catch (InterruptedException e) {
            e.printStackTrace();
        } catch (ExecutionException e) {
            e.printStackTrace();
        }
        return status;
    }

    public void rangingRoundsUpdateDtTag(SessionHandle sessionHandle,
            PersistableBundle params) throws RemoteException {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }
        mSessionManager.rangingRoundsUpdateDtTag(sessionHandle, params);
    }

    /**
     * Query max application data size that can be sent by UWBS in one ranging round.
     */
    public int queryMaxDataSizeBytes(SessionHandle sessionHandle) {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }

        return mSessionManager.queryMaxDataSizeBytes(sessionHandle);
    }

    /**
     * Query max application data size which can be sent by UWBS in one ranging round
     * during logical link data exchange.
     */
    public int queryLogicalLinkMaxDataSizeBytes(SessionHandle sessionHandle, int connectId) {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }

        return mSessionManager.queryLogicalLinkMaxDataSizeBytes(sessionHandle, connectId);
    }

    /**
     * Create a linker layer with remote device which is part of this ongoing session
     */
    public void createLogicalLink(SessionHandle sessionHandle, LogicalLinkCreationParams params)
            throws RemoteException {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }

        mSessionManager.createLogicalLink(sessionHandle, params);
    }

    /**
     * Sends a request to close an existing logical link identified by {@code connectId}.
     */
    public void closeLogicalLink(SessionHandle sessionHandle, int connectId) {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }
        mSessionManager.closeLogicalLink(sessionHandle, connectId);
    }

    /**
     * The Host shall use the get logical link param command to get the Logical Link parameters
     * associated with the LL_CONNECT_ID or SessionHandle.
     */
    public LogicalLinkConnectionParams getLogicalLinkCreationParams(SessionHandle sessionHandle,
            int connectId) {
        if (!isUwbEnabled()) {
            throw new IllegalStateException("Uwb is not enabled");
        }
        try {
            return mSessionManager.getLogicalLinkCreationParams(sessionHandle, connectId);
        } catch (Exception e) {
            Log.e(TAG, "Failed to get logical link parameters", e);
            return null;
        }
    }

    /**
     * Update the pose used by the filter engine to distinguish tag position changes from device
     * position changes.
     */
    public void updatePose(SessionHandle sessionHandle, PersistableBundle params) {
        mSessionManager.updatePose(sessionHandle, params);
    }

    private class UwbTask extends Handler {

        UwbTask(Looper looper) {
            super(looper);
        }

        @Override
        public void handleMessage(Message msg) {
            int type = msg.what;
            switch (type) {
                case TASK_ENABLE:
                    handleEnable();
                    break;

                case TASK_DISABLE:
                    handleDisable(false);
                    break;

                case TASK_HW_ENABLE:
                    handleHwEnable((AttributionSourceHolder) msg.obj);
                    break;

                case TASK_HW_DISABLE:
                    handleHwDisable((AttributionSourceHolder) msg.obj);
                    break;

                case TASK_RESTART:
                    handleDisable(true);
                    handleEnable();
                    break;

                case TASK_GET_POWER_STATS:
                    invokeUwbActivityEnergyInfoListener((IOnUwbActivityEnergyInfoListener) msg.obj);
                    break;

                default:
                    Log.d(TAG, "UwbTask : Undefined Task");
                    break;
            }
        }

        public void execute(int task) {
            Message msg = mUwbTask.obtainMessage();
            msg.what = task;
            this.sendMessage(msg);
        }

        public void execute(int task, int arg1, int arg2) {
            Message msg = mUwbTask.obtainMessage();
            msg.what = task;
            msg.arg1 = arg1;
            msg.arg2 = arg2;
            this.sendMessage(msg);
        }

        public void execute(int task, Object obj) {
            Message msg = mUwbTask.obtainMessage();
            msg.what = task;
            msg.obj = obj;
            this.sendMessage(msg);
        }

        private void executeUnique(int task, int arg1, int arg2) {
            mUwbTask.removeMessages(task);
            Message msg = mUwbTask.obtainMessage();
            msg.what = task;
            msg.arg1 = arg1;
            msg.arg2 = arg2;
            this.sendMessage(msg);
        }

        private void delayedExecute(int task, int arg1, int arg2, int delayMillis) {
            Message msg = mUwbTask.obtainMessage();
            msg.what = task;
            msg.arg1 = arg1;
            msg.arg2 = arg2;
            this.sendMessageDelayed(msg, delayMillis);
        }

        private void initializeHw() {
            try {
                mIsInitializingHw = true;
                WatchDogThread watchDog = new WatchDogThread("handleEnable", WATCHDOG_MS);
                watchDog.start();

                Log.i(TAG, "Initialization start ...");
                synchronized (mUwbWakeLock) {
                    mUwbWakeLock.acquire();
                }
                try {
                    Map<String, UwbDeviceInfoResponse> result = mNativeUwbManager.doInitialize();
                    if (result == null) {
                        Log.e(TAG, "Error enabling UWB");

                        // Capture a bug report only if the Listener list is empty. This acts as a
                        // proxy for this being the second initialization attempt, since currently
                        // there is only one listener (UwbServiceImpl), which is removed after the
                        // first retry attempt.
                        mUwbMetrics.logUwbStateChangeEvent(true, false, mListeners.isEmpty());
                        if (mListeners.isEmpty()) {
                            takeBugReportAfterDeviceError("UWB Bugreport: error enabling UWB");
                        }
                        for (String chipId : mUwbInjector.getMultichipData().getChipIds()) {
                            updateDeviceState(UwbUciConstants.DEVICE_STATE_INIT_ERROR, chipId);
                        }
                        for (InitializationFailureListener listener : mListeners) {
                            listener.onFailure();
                        }
                    } else {
                        mChipIdToDeviceInfoResponseMap = result;

                        Log.i(TAG, "Initialization success");
                        /* TODO : keep it until MW, FW fix b/196943897 */
                        mUwbMetrics.logUwbStateChangeEvent(true, true, false);

                        for (String chipId : mUwbInjector.getMultichipData().getChipIds()) {
                            Log.d(TAG, "enabling chip " + chipId);
                            updateDeviceState(UwbUciConstants.DEVICE_STATE_READY, chipId);
                        }

                        // Set country code on every enable (example: for the scenario when the
                        // country code was determined/changed while the UWB stack was disabled).
                        Pair<Integer, String> setCountryCodeResult =
                                mUwbCountryCode.setCountryCode(true);
                        Optional<Integer> setCountryCodeStatus =
                                Optional.of(setCountryCodeResult.first);
                        String countryCode = setCountryCodeResult.second;
                        Log.i(TAG, "Current country code = " + countryCode);
                        computeAndNotifyAdapterStateChange(
                                getReasonFromDeviceState(UwbUciConstants.DEVICE_STATE_READY),
                                countryCode,
                                setCountryCodeStatus);
                    }
                } finally {
                    synchronized (mUwbWakeLock) {
                        if (mUwbWakeLock.isHeld()) {
                            mUwbWakeLock.release();
                        }
                    }
                    watchDog.cancel();
                }
            } catch (Exception e) {
                Log.e(TAG, "Error initializing UWB HW", e);
                try {
                    for (String chipId : mUwbInjector.getMultichipData().getChipIds()) {
                        updateDeviceState(UwbUciConstants.DEVICE_STATE_ERROR, chipId);
                    }
                } catch (Exception ex) {
                    Log.e(TAG, "Error updating device state on initialization failure", ex);
                }
                for (InitializationFailureListener listener : mListeners) {
                    listener.onFailure();
                }
            } finally {
                mIsInitializingHw = false;
            }
        }

        private void deInitializeHw() {
            WatchDogThread watchDog = new WatchDogThread("handleDisable", WATCHDOG_MS);
            watchDog.start();

            try {
                Log.i(TAG, "Deinitialization start ...");
                synchronized (mUwbWakeLock) {
                    mUwbWakeLock.acquire();
                }
                mSessionManager.deInitAllSession();
                mChannelSessionCounter.replaceAll((k, v) -> 0);
                updateChannelStateIfNeeded();
                if (!mNativeUwbManager.doDeinitialize()) {
                    Log.w(TAG, "Error disabling UWB");
                    mUwbMetrics.logUwbStateChangeEvent(false, false, false);
                } else {
                    Log.i(TAG, "Deinitialization success");
                    mUwbMetrics.logUwbStateChangeEvent(false, true, false);
                }
                /* UWBS_STATUS_OFF is not the valid state. so handle device state directly */
                for (String chipId : mUwbInjector.getMultichipData().getChipIds()) {
                    updateDeviceState(UwbUciConstants.DEVICE_STATE_OFF, chipId);
                }
                int adapterState = getAdapterStateFromDeviceState(UwbUciConstants.DEVICE_STATE_OFF);
                int adapterReason = getReasonFromDeviceState(UwbUciConstants.DEVICE_STATE_OFF);
                if (!mUwbClientHwState.shouldHwBeEnabled()) {
                    // If the UWB chip was disabled due to lack of vote for uwb hardware, then
                    // send corresponding state.
                    adapterState = AdapterStateCallback.STATE_ENABLED_HW_IDLE;
                    adapterReason = StateChangeReason.SYSTEM_POLICY;
                }
                notifyAdapterState(adapterState, adapterReason);
            } finally {
                synchronized (mUwbWakeLock) {
                    if (mUwbWakeLock.isHeld()) {
                        mUwbWakeLock.release();
                    }
                }
                watchDog.cancel();
            }
        }


        private void handleEnable() {
            mSetEnabled = true;
            if (isUwbEnabledInternal()) {
                Log.i(TAG, "UWB chip is already enabled, notify adapter state = "
                        + getAdapterState());
                return;
            }
            if (mUwbClientHwState.shouldHwBeEnabled()) {
                initializeHw();
            } else {
                Log.i(TAG, "UWB Hw not requested, not enabling");
                // If no clients have voted to enable hardware, just send notification to external
                // clients with corresponding reason.
                notifyAdapterState(
                        AdapterStateCallback.STATE_ENABLED_HW_IDLE,
                        StateChangeReason.SYSTEM_POLICY);
            }
        }

        private void handleDisable(boolean forceDisable) {
            mSetEnabled = false;
            if (!forceDisable && !isUwbEnabledInternal()) {
                Log.i(TAG, "UWB chip is already disabled, adapter state = "
                        + getAdapterState());
                if (mLastAdapterStateNotification != getAdapterState()) {
                    notifyAdapterState(
                            getAdapterState(),
                            StateChangeReason.SYSTEM_POLICY);
                }
                return;
            }
            deInitializeHw();
        }

        private void handleHwEnable(AttributionSourceHolder attributionSourceHolder) {
            if (mUwbClientHwState.isEnabled(attributionSourceHolder)) {
                Log.i(TAG, "UWB hardware is already enabled by " + attributionSourceHolder);
                return;
            }
            boolean prevShouldHwBeEnabled = mUwbClientHwState.shouldHwBeEnabled();
            updateHwState(attributionSourceHolder, true);
            if (mSetEnabled && !prevShouldHwBeEnabled && mUwbClientHwState.shouldHwBeEnabled()) {
                Log.i(TAG, "UWB Hw requested, enabling");
                initializeHw();
            }
        }

        private void handleHwDisable(AttributionSourceHolder attributionSourceHolder) {
            if (!mUwbClientHwState.isEnabled(attributionSourceHolder)) {
                Log.i(TAG, "UWB hardware is already disabled by " + attributionSourceHolder);
                return;
            }
            boolean prevShouldHwBeEnabled = mUwbClientHwState.shouldHwBeEnabled();
            updateHwState(attributionSourceHolder, false);
            if (prevShouldHwBeEnabled && !mUwbClientHwState.shouldHwBeEnabled()) {
                Log.i(TAG, "UWB Hw not requested, disabling");
                deInitializeHw();
            }
        }

        private void computeAndNotifyAdapterStateChange(int reason,
                String countryCode, Optional<Integer> setCountryCodeStatus) {
            // When either the country code is not valid or setting it in UWBS failed with the error
            // STATUS_CODE_ANDROID_REGULATION_UWB_OFF, notify with the reason SYSTEM_REGULATION.
            if (!UwbCountryCode.isValid(countryCode)
                    || (setCountryCodeStatus.isPresent()
                    && setCountryCodeStatus.get()
                    == UwbUciConstants.STATUS_CODE_ANDROID_REGULATION_UWB_OFF)) {
                reason = StateChangeReason.SYSTEM_REGULATION;
            }

            notifyAdapterState(computeAdapterState(countryCode, setCountryCodeStatus), reason);
        }

        public class WatchDogThread extends Thread {
            final Object mCancelWaiter = new Object();
            final int mTimeout;
            boolean mCanceled = false;

            WatchDogThread(String threadName, int timeout) {
                super(threadName);

                mTimeout = timeout;
            }

            @Override
            public void run() {
                try {
                    synchronized (mCancelWaiter) {
                        mCancelWaiter.wait(mTimeout);
                        if (mCanceled) {
                            return;
                        }
                    }
                } catch (InterruptedException e) {
                    e.printStackTrace();
                    interrupt();
                }

                synchronized (mUwbWakeLock) {
                    if (mUwbWakeLock.isHeld()) {
                        mUwbWakeLock.release();
                    }
                }
            }

            public synchronized void cancel() {
                synchronized (mCancelWaiter) {
                    mCanceled = true;
                    mCancelWaiter.notify();
                }
            }
        }
    }

    private void takeBugReportAfterDeviceError(String bugTitle) {
        if (mUwbInjector.getDeviceConfigFacade().isDeviceErrorBugreportEnabled()) {
            mUwbInjector.getUwbDiagnostics().takeBugReport(bugTitle);
        }
    }

    /**
     * Dump the UWB session manager debug info
     */
    public synchronized void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        pw.println("---- Dump of UwbServiceCore ----");
        for (String chipId : mUwbInjector.getMultichipData().getChipIds()) {
            pw.println("Device state = " + getDeviceStateString(mChipIdToStateMap.get(chipId))
                    + " for chip id = " + chipId);
        }
        pw.println("mSetEnabled = " + mSetEnabled);
        pw.println("mUwbClientHwState = " + mUwbClientHwState);
        pw.println("mLastAdapterStateChangedReason = " + mLastAdapterStateChangedReason);
        pw.println("mLastAdapterStateNotification = " + mLastAdapterStateNotification);
        pw.println("---- Dump of UwbServiceCore ----");
    }

    /**
     * Report the UWB power stats to the listener
     */
    public synchronized void reportUwbActivityEnergyInfo(
            IOnUwbActivityEnergyInfoListener listener) {
        mUwbTask.execute(TASK_GET_POWER_STATS, listener);
    }

    private void invokeUwbActivityEnergyInfoListener(IOnUwbActivityEnergyInfoListener listener) {
        try {
            listener.onUwbActivityEnergyInfo(getUwbActivityEnergyInfo());
        } catch (RemoteException e) {
            Log.e(TAG, "onUwbActivityEnergyInfo: RemoteException -- ", e);
        }
    }

    private UwbActivityEnergyInfo getUwbActivityEnergyInfo() {
        try {
            String chipId = mUwbInjector.getMultichipData().getDefaultChipId();
            PersistableBundle bundle = getSpecificationInfo(chipId);
            GenericSpecificationParams params = GenericSpecificationParams.fromBundle(bundle);
            if (!isUwbEnabled() || params == null || !params.hasPowerStatsSupport()) {
                return null;
            }
            UwbPowerStats stats = mNativeUwbManager.getPowerStats(chipId);
            if (stats == null) {
                return null;
            }

            Log.d(TAG, " getUwbActivityEnergyInfo: "
                    + " tx_time_millis=" + stats.getTxTimeMs()
                    + " rx_time_millis=" + stats.getRxTimeMs()
                    + " rxIdleTimeMillis=" + stats.getIdleTimeMs()
                    + " wake_count=" + stats.getTotalWakeCount());

            return new UwbActivityEnergyInfo.Builder()
                    .setTimeSinceBootMillis(SystemClock.elapsedRealtime())
                    .setStackState(getInternalAdapterState())
                    .setControllerTxDurationMillis(stats.getTxTimeMs())
                    .setControllerRxDurationMillis(stats.getRxTimeMs())
                    .setControllerIdleDurationMillis(stats.getIdleTimeMs())
                    .setControllerWakeCount(stats.getTotalWakeCount())
                    .build();
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }
    }

    /**
     * Set UCI passthrough mode.
     */
    public boolean setUciPassthroughMode(boolean enable, String chipId) {
        if (!Flags.uciPassthroughMode()) {
            Log.w(TAG, "setUciPassthroughMode: flag uci_passthrough_mode is disabled");
            return false;
        }
        byte status = mNativeUwbManager.setUciPassthroughMode(enable, chipId);
        if (status == STATUS_CODE_OK) {
            mIsUciPassthroughModeEnabled = enable;
            Log.i(TAG, "setUciPassthroughMode: successfully " + (enable ? "enabled" : "disabled")
                    + " for chip " + chipId);
            return true;
        } else {
            Log.e(TAG, "setUciPassthroughMode: failed to " + (enable ? "enable" : "disable")
                    + " for chip " + chipId + " with status: " + status);
            return false;
        }
    }
}
