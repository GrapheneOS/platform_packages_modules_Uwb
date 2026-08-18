/*
 * Copyright 2024 The Android Open Source Project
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

package com.android.ranging.rangingtestapp;

import static android.os.Looper.getMainLooper;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.DialogInterface;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.Handler;
import android.ranging.RangingCapabilities;
import android.ranging.RangingData;
import android.ranging.RangingDevice;
import android.ranging.RangingManager;
import android.ranging.RangingPreference;
import android.ranging.RangingSession;
import android.ranging.oob.TransportHandle;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.android.ranging.rangingtestapp.RangingParameters.Technology;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

class DistanceMeasurementManager {
    private static final long START_TIMEOUT_MILLIS = 5_000;
    private final RangingManager mRangingManager;
    private final LoggingListener mLoggingListener;

    private final Activity mActivity;
    private final BleConnection mBleConnection;
    private final Executor mExecutor;
    private final Callback mCallback;
    private final Handler mHandler;
    private final boolean mIsResponder;
    @Nullable private RangingSession mSession = null;
    private AtomicReference<CancellationSignal> mCancellationSignal =
            new AtomicReference<>(null);
    private CountDownLatch mCapabilitiesCountDownLatch = new CountDownLatch(1);
    @Nullable private AtomicReference<RangingCapabilities> mRangingCapabilities =
            new AtomicReference<>();
    @Nullable private BluetoothDevice mTargetDevice = null;
    private Constants.TransportType mTransportType = Constants.TransportType.BLE;
    private String mWifiMdnsPeerIp = "127.0.0.1";
    private int mWifiMdnsPort = 8888;
    private AlertDialog mAlertDialog = null;
    private boolean mIsStarted = false;
    @Nullable private TransportHandle mWifiMdnsTransportHandle = null;

    DistanceMeasurementManager(
            Activity activity,
            BleConnection bleConnection,
            Callback distanceMeasurementCallback,
            com.android.ranging.rangingtestapp.LoggingListener loggingListener,
            boolean isResponder) {
        mActivity = activity;
        mBleConnection = bleConnection;
        mCallback = distanceMeasurementCallback;
        mLoggingListener = loggingListener;
        mIsResponder = isResponder;
        mRangingManager = mActivity.getApplication().getSystemService(RangingManager.class);
        mHandler = new Handler(getMainLooper());
        mExecutor = Executors.newSingleThreadExecutor();
        mRangingManager.registerCapabilitiesCallback(
                mExecutor,
                (capabilities -> {
                    mRangingCapabilities.set(capabilities);
                    mCapabilitiesCountDownLatch.countDown();
                    List<String> techs = getSupportedTechnologies();
                    mHandler.post(() -> mCallback.onCapabilitiesChanged(techs));
                }));
    }

    void setTransportType(Constants.TransportType transportType) {
        mTransportType = transportType;
    }

    void setWifiMdnsPeer(String ip, int port) {
        mWifiMdnsPeerIp = ip;
        mWifiMdnsPort = port;
    }

    void setWifiMdnsTransportHandle(@Nullable TransportHandle handle) {
        mWifiMdnsTransportHandle = handle;
    }

    void setTargetDevice(@Nullable BluetoothDevice targetDevice) {
        mTargetDevice = targetDevice;
        if (mTargetDevice == null && mTransportType != Constants.TransportType.WIFI_MDNS) {
            stop();
        }
    }

    private void printLog(String log) {
        mLoggingListener.log(log);
    }

    private String getRangingTechnologyName(int technology) {
        for (Technology tech: Technology.values()) {
            if (tech.getTechnology() == technology) {
                return tech.toString();
            }
        }
        return "Unknown";
    }

    @SuppressLint("MissingPermission") // permissions are checked upfront
    List<String> getSupportedTechnologies() {
        if (mTransportType == Constants.TransportType.WIFI_MDNS) {
            printLog("getRangingTechnologies: isolated to OOB for Wi-Fi MDNS link");
            return List.of(Technology.OOB.toString());
        }
        List<String> techs = new ArrayList<>();
        try {
            mCapabilitiesCountDownLatch.await(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) { }
        if (mRangingCapabilities.get() == null) return techs;
        Map<Integer, Integer> technologyAvailability =
                mRangingCapabilities.get().getTechnologyAvailability();

        StringBuilder dbgMessage = new StringBuilder("getRangingTechnologies: ");
        for (Map.Entry<Integer, Integer> techAvailability : technologyAvailability.entrySet()) {
            if (techAvailability.getValue().equals(RangingCapabilities.ENABLED)) {
                String techName = getRangingTechnologyName(techAvailability.getKey());
                dbgMessage.append(techName).append(", ");
                techs.add(techName);
            }
        }
        // Always add OOB
        String techName = Technology.OOB.toString();
        dbgMessage.append(techName).append(", ");
        techs.add(techName);
        printLog(dbgMessage.toString());
        return techs;
    }

    List<String> getMeasurementFreqs() {
        return List.of(RangingParameters.Freq.MEDIUM.toString(),
                RangingParameters.Freq.HIGH.toString(),
                RangingParameters.Freq.LOW.toString());
    }

    List<String> getMeasureDurationsInIntervalRounds() {
        return List.of("10000", "1000", "100", "10", "5");
    }

    private void showBondAlertDialog() {
        DialogInterface.OnDismissListener onDismissListener = (d) -> {
            mAlertDialog.dismiss();
        };
        DialogInterface.OnClickListener onClickListener = (d, b) -> {
            switch (b) {
                case DialogInterface.BUTTON_POSITIVE:
                    printLog("Initiating bond with " + mTargetDevice.getName());
                    if (!mTargetDevice.createBond()) {
                        printLog("Failed to initiate bond with " + mTargetDevice.getName());
                    }
                    break;
                default:
                    break;
            }
            mAlertDialog.dismiss();
        };
        mAlertDialog = new MaterialAlertDialogBuilder(mActivity, R.style.MaterialAlertDialog_rounded)
                .setTitle(R.string.bond_title)
                .setMessage(R.string.bond_message)
                .setCancelable(false)
                .setOnDismissListener(onDismissListener)
                .setNegativeButton(R.string.bond_ignore, onClickListener)
                .setPositiveButton(R.string.bond_create, onClickListener)
                .create();
        mAlertDialog.show();
    }

    private final Runnable mStartTimeoutRunnable = () -> {
        if (!mIsStarted) {
            printLog("DistanceMeasurementManager onStarted timed out!");
            stop();
        }
    };

    @SuppressLint("MissingPermission") // permissions are checked upfront
    boolean start(
            String rangingTechnologyName, String freqName, int duration) {
        if (mTransportType != Constants.TransportType.WIFI_MDNS) {
            if (mTargetDevice == null) {
                printLog("Please connect the device over Gatt first");
                return false;
            }
            boolean needBonding = false;
            if (!mIsResponder) {
                if (Technology.fromName(rangingTechnologyName).equals(Technology.BLE_CS)) {
                    needBonding = true;
                } else if (Technology.fromName(rangingTechnologyName).equals(Technology.OOB)) {
                    ConfigurationParameters configParams =
                            ConfigurationParameters.restoreInstance(
                                    mActivity.getApplication(), mIsResponder);
                    boolean deviceSupportsBleCs =
                            getSupportedTechnologies().contains(Technology.BLE_CS.toString());
                    boolean filterAllowsBleCs =
                            configParams.oob.techFilter.isEmpty()
                                    || configParams.oob.techFilter.contains(
                                            Technology.BLE_CS.technology);
                    if (deviceSupportsBleCs && filterAllowsBleCs
                            && Build.VERSION.SDK_INT_FULL < Build.VERSION_CODES_FULL.CINNAMON_BUN_2) {
                        needBonding = true;
                    }
                }
            }

            if (needBonding) {
                if (mTargetDevice.getBondState() != BluetoothDevice.BOND_BONDED) {
                    printLog("Please bond the devices for channel sounding");
                    printLog("Bonded Devices: " + mActivity.getApplication()
                            .getSystemService(BluetoothManager.class)
                            .getAdapter()
                            .getBondedDevices());
                    showBondAlertDialog();
                    return false;
                }
            }
            printLog("Start ranging with device: " + mTargetDevice.getName());
        } else {
            printLog("Start ranging over Wi-Fi MDNS Link with peer IP: " + mWifiMdnsPeerIp);
        }
        mSession = mRangingManager.createRangingSession(
                Executors.newSingleThreadExecutor(), mRangingSessionCallback);
        // Don't block here to avoid making the UX unresponsive (especially for OOB handshaking)
        mExecutor.execute(
                () -> {
                    RangingPreference rangingPreference = null;
                    if (mIsResponder) {
                        rangingPreference =
                                RangingParameters.createResponderRangingPreference(
                                        mActivity.getApplication(),
                                        mBleConnection,
                                        mLoggingListener,
                                        rangingTechnologyName,
                                        freqName,
                                        ConfigurationParameters.restoreInstance(
                                                mActivity.getApplication(), mIsResponder),
                                        duration,
                                        mTargetDevice,
                                        mTransportType,
                                        mWifiMdnsPort,
                                        mWifiMdnsTransportHandle);
                    } else {
                        rangingPreference =
                                RangingParameters.createInitiatorRangingPreference(
                                        mActivity.getApplication(),
                                        mBleConnection,
                                        mLoggingListener,
                                        rangingTechnologyName,
                                        freqName,
                                        ConfigurationParameters.restoreInstance(
                                                mActivity.getApplication(), mIsResponder),
                                        duration,
                                        mTargetDevice,
                                        mTransportType,
                                        mWifiMdnsPeerIp,
                                        mWifiMdnsPort,
                                        mWifiMdnsTransportHandle);
                    }
                    if (rangingPreference == null) {
                        printLog("Failed to start ranging session");
                        mCallback.onStartFail();
                        return;
                    }
                    mCancellationSignal.set(mSession.start(rangingPreference));
                    mHandler.postDelayed(mStartTimeoutRunnable, START_TIMEOUT_MILLIS);
                });
        return true;
    }

    void stop() {
        if (mCancellationSignal.get() != null) {
            printLog("Stop ranging with device: "
                    + ((mTargetDevice != null) ? mTargetDevice.getName() : "null"));
            mCancellationSignal.get().cancel();
            mCancellationSignal.set(null);
        }
        if (mAlertDialog != null) {
            mAlertDialog.dismiss();
        }
        mSession = null;
    }

    private RangingSession.Callback mRangingSessionCallback =
            new RangingSession.Callback() {

                public void onOpened() {
                    printLog("DistanceMeasurementManager onOpened! ");
                }

                public void onOpenFailed(int reason) {
                    printLog("DistanceMeasurementManager onOpenFailed! " + reason);
                    mCallback.onStartFail();
                }

                public void onStarted(RangingDevice peer, int technology) {
                    printLog("DistanceMeasurementManager onStarted!");
                    mIsStarted = true;
                    mHandler.removeCallbacks(mStartTimeoutRunnable);
                    mCallback.onStartSuccess();
                }

                public void onStopped(RangingDevice peer, int technology) {
                    printLog("DistanceMeasurementManager onStopped! " + technology);
                }

                public void onClosed(int reason) {
                    printLog("DistanceMeasurementManager onClosed! " + reason);
                    mCallback.onStop();
                }

                public void onResults(RangingDevice peer, RangingData data) {
                    printLog(
                            "DistanceMeasurementManager onResults ! " + peer + ": " + data);
                    mCallback.onDistanceResult(data.getRangingTechnology(),
                            data.getDistance().getMeasurement());
                }
            };

    interface Callback {

        void onStartSuccess();

        void onStartFail();

        void onStop();

        void onDistanceResult(int technology, double distanceMeters);

        default void onCapabilitiesChanged(List<String> technologies) {}
    }
}
