/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.server.ranging.blegatt;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.ranging.RangingDevice;
import android.ranging.oob.OobInitiatorRangingConfig;
import android.util.Log;

import androidx.annotation.GuardedBy;

import com.android.server.ranging.RangingInjector;
import com.android.server.ranging.common.RangingUtils;
import com.android.server.ranging.oob.OobInitiatorProtocol.PeerCapabilities;
import com.android.server.ranging.oob.packets.BleCsCapabilitiesV1;
import com.android.server.ranging.oob.packets.BleCsCapabilitiesV4;
import com.android.server.ranging.oob.packets.Capabilities;
import com.android.server.ranging.oob.packets.Technology;

import com.google.common.util.concurrent.FluentFuture;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.SettableFuture;

import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public class BleGattClientHelper {
    private static final String TAG = BleGattClientHelper.class.getSimpleName();
    private static final long SCAN_TIMEOUT_MS = 5000;
    private final Object mLock = new Object();

    private final Context mContext;
    private final BluetoothManager mBluetoothManager;
    private final BluetoothAdapter mBluetoothAdapter;
    private final Handler mHandler;

    @GuardedBy("mLock")
    private BluetoothLeScanner mScanner;

    @GuardedBy("mLock")
    private BluetoothGatt mGatt;

    @GuardedBy("mLock")
    private UUID mServiceUuid;

    @GuardedBy("mLock")
    private SettableFuture<BluetoothDevice> mAuthFuture;

    @GuardedBy("mLock")
    private boolean mIsScanning = false;

    @GuardedBy("mLock")
    private boolean mIsConnected = false;

    public BleGattClientHelper(Context context) {
        mContext = context;
        mBluetoothManager = context.getSystemService(BluetoothManager.class);
        mBluetoothAdapter = mBluetoothManager != null ? mBluetoothManager.getAdapter() : null;
        mHandler = new Handler(Looper.getMainLooper());
    }

    /**
     * Scans for and connects to a remote BLE GATT server advertising the specified service UUID.
     *
     * @param serviceUuid The UUID of the GATT service to scan for and connect to.
     * @param executor The executor to schedule timeout tasks.
     * @return A future that completes with the connected {@link BluetoothDevice} upon success.
     */
    public ListenableFuture<BluetoothDevice> connect(
            UUID serviceUuid, ScheduledExecutorService executor) {
        synchronized (mLock) {
            if (mIsConnected && mGatt != null) {
                if (mServiceUuid != null && mServiceUuid.equals(serviceUuid)) {
                    Log.i(TAG, "Already connected to GATT Server.");
                    return Futures.immediateFuture(mGatt.getDevice());
                } else {
                    Log.i(TAG, "Different service UUID requested. Disconnecting old connection...");
                    disconnect();
                }
            } else if (mAuthFuture != null && !mAuthFuture.isDone()) {
                Log.w(TAG, "GATT Connection task already in progress.");
                return mAuthFuture;
            }

            mAuthFuture = SettableFuture.create();

            if (mBluetoothAdapter == null || !mBluetoothAdapter.isEnabled()) {
                mAuthFuture.setException(
                        new IllegalStateException("Bluetooth adapter disabled or unavailable."));
                return mAuthFuture;
            }

            mScanner = mBluetoothAdapter.getBluetoothLeScanner();
            if (mScanner == null) {
                mAuthFuture.setException(
                        new IllegalStateException("Failed to get Bluetooth LE scanner."));
                return mAuthFuture;
            }

            mServiceUuid = serviceUuid;

            Log.i(TAG, "Starting BLE Scan for Service UUID: " + mServiceUuid);
            ScanFilter filter =
                    new ScanFilter.Builder().setServiceUuid(new ParcelUuid(mServiceUuid)).build();

            ScanSettings settings =
                    new ScanSettings.Builder()
                            .setLegacy(false)
                            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                            .setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
                            .build();

            mIsScanning = true;
            mScanner.startScan(Collections.singletonList(filter), settings, mScanCallback);

            // Schedule timeout
            var unused =
                    executor.schedule(
                            () -> {
                                synchronized (mLock) {
                                    if (mIsScanning) {
                                        Log.e(
                                                TAG,
                                                "BLE Scan timed out. Service not found: "
                                                        + mServiceUuid);
                                        stopScanInternal();
                                        mAuthFuture.setException(
                                                new java.util.concurrent.TimeoutException(
                                                        "BLE Scan timed out"));
                                    }
                                }
                            },
                            SCAN_TIMEOUT_MS,
                            TimeUnit.MILLISECONDS);

            return mAuthFuture;
        }
    }

    public BluetoothDevice getConnectedDevice() {
        synchronized (mLock) {
            return mGatt != null ? mGatt.getDevice() : null;
        }
    }

    public void disconnect() {
        synchronized (mLock) {
            stopScanInternal();
            if (mGatt != null) {
                Log.i(TAG, "Disconnecting and closing GATT client...");
                mGatt.disconnect();
                mGatt.close();
                mGatt = null;
            }
            mIsConnected = false;
            mAuthFuture = null;
        }
    }

    private void stopScanInternal() {
        synchronized (mLock) {
            if (mIsScanning && mScanner != null && mBluetoothAdapter.isEnabled()) {
                try {
                    mScanner.stopScan(mScanCallback);
                } catch (Exception e) {
                    Log.w(TAG, "Error stopping scan", e);
                }
            }
            mIsScanning = false;
        }
    }

    private final ScanCallback mScanCallback =
            new ScanCallback() {
                @Override
                public void onScanResult(int callbackType, ScanResult result) {
                    BluetoothDevice device = result.getDevice();
                    synchronized (mLock) {
                        if (!mIsScanning) return;
                        stopScanInternal();
                    }
                    Log.i(
                            TAG,
                            "Found target device: "
                                    + RangingUtils.toAnonymizedMacAddress(device.getAddress())
                                    + ". Connecting GATT...");

                    mHandler.post(
                            () -> {
                                synchronized (mLock) {
                                    if (mAuthFuture == null || mAuthFuture.isDone()) return;
                                    mGatt =
                                            device.connectGatt(
                                                    mContext,
                                                    false,
                                                    mGattCallback,
                                                    BluetoothDevice.TRANSPORT_LE);
                                    if (mGatt == null) {
                                        Log.e(TAG, "connectGatt returned null");
                                        mAuthFuture.setException(
                                                new RuntimeException(
                                                        "connectGatt failed to start"));
                                        disconnect();
                                    }
                                }
                            });
                }

                @Override
                public void onScanFailed(int errorCode) {
                    Log.e(TAG, "BLE Scan failed with error code: " + errorCode);
                    synchronized (mLock) {
                        stopScanInternal();
                        if (mAuthFuture != null) {
                            mAuthFuture.setException(
                                    new RuntimeException("Scan failed: " + errorCode));
                        }
                    }
                }
            };

    private final BluetoothGattCallback mGattCallback =
            new BluetoothGattCallback() {
                @Override
                public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
                    Log.i(
                            TAG,
                            "onConnectionStateChange: status=" + status + ", newState=" + newState);
                    synchronized (mLock) {
                        if (status != BluetoothGatt.GATT_SUCCESS) {
                            Log.e(TAG, "GATT connection failed with status: " + status);
                            if (mAuthFuture != null && !mAuthFuture.isDone()) {
                                mAuthFuture.setException(
                                        new RuntimeException(
                                                "GATT connection failed: status=" + status));
                            }
                            disconnect();
                            return;
                        }

                        if (newState == BluetoothProfile.STATE_CONNECTED) {
                            mIsConnected = true;
                            Log.i(TAG, "GATT Connection established successfully!");
                            if (mAuthFuture != null && !mAuthFuture.isDone()) {
                                mAuthFuture.set(gatt.getDevice());
                            }
                        } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                            Log.i(TAG, "Disconnected from GATT Server.");
                            mIsConnected = false;
                            if (mAuthFuture != null && !mAuthFuture.isDone()) {
                                mAuthFuture.setException(
                                        new RuntimeException("Disconnected from GATT Server."));
                            }
                            disconnect();
                        }
                    }
                }
            };

    public static FluentFuture<byte[]> connectBleGattIfNeeded(
            RangingDevice device,
            byte[] responseData,
            PeerCapabilities capabilities,
            OobInitiatorRangingConfig config,
            RangingInjector rangingInjector,
            BleGattClientHelper gattClientHelper,
            ScheduledExecutorService oobExecutor,
            Consumer<Boolean> setGattConnectedByRangingService,
            Consumer<BluetoothDevice> setConnectedBluetoothDevice) {

        Capabilities csCapabilities = capabilities.byTechnology().get(Technology.BleCs);
        Capabilities rssiCapabilities = capabilities.byTechnology().get(Technology.BleRssi);

        // Skip if peer is not capable of CS or RSSI
        if (csCapabilities == null && rssiCapabilities == null) {
            Log.i(TAG, "Peer " + device + " isn't capable of CS or RSSI. Skipping GATT.");
            return FluentFuture.from(Futures.immediateFuture(responseData));
        }
        // Skip if peer version is not supporting GATT service
        // GATT service in GRAPI starts from OOB V4/BleCsCapabilitiesV4.
        if (csCapabilities instanceof BleCsCapabilitiesV1) {
            Log.i(TAG, "Peer " + device + " OOB version doesn't support GATT. Skipping.");
            return FluentFuture.from(Futures.immediateFuture(responseData));
        }

        String peripheralAddress = null;
        UUID serviceUuid = null;
        if (csCapabilities instanceof BleCsCapabilitiesV4 csCapabilitiesV4) {
            peripheralAddress = RangingUtils.macAddressToString(csCapabilitiesV4.getAddress());
            serviceUuid = BleGattUtils.bytesToUuid(csCapabilitiesV4.getGattServiceUuid());
        } else {
            Log.e(TAG, "Unknown BleCsCapabilities version. Skipping GATT.");
            return FluentFuture.from(Futures.immediateFuture(responseData));
        }

        BluetoothManager bluetoothManager =
                (BluetoothManager)
                        rangingInjector.getContext().getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter bluetoothAdapter =
                bluetoothManager != null ? bluetoothManager.getAdapter() : null;

        BluetoothDevice userBluetoothDevice =
                config.getDeviceHandles().stream()
                        .filter(dh -> dh.getRangingDevice().equals(device))
                        .findFirst()
                        .map(android.ranging.oob.DeviceHandle::getBluetoothDevice)
                        .orElse(null);

        BluetoothDevice peripheralBluetoothDevice = null;
        if (peripheralAddress != null && bluetoothAdapter != null) {
            try {
                peripheralBluetoothDevice = bluetoothAdapter.getRemoteDevice(peripheralAddress);
            } catch (IllegalArgumentException e) {
                Log.w(TAG, "Malformed peripheral MAC address: " + peripheralAddress, e);
            }
        }

        BluetoothDevice targetBluetoothDevice =
                (userBluetoothDevice != null) ? userBluetoothDevice : peripheralBluetoothDevice;

        boolean isAlreadyConnected = false;
        if (targetBluetoothDevice != null && bluetoothManager != null) {
            isAlreadyConnected =
                    bluetoothManager.getConnectionState(
                                    targetBluetoothDevice, BluetoothProfile.GATT)
                            == BluetoothProfile.STATE_CONNECTED;
        }

        if (isAlreadyConnected) {
            Log.i(
                    TAG,
                    "GATT already connected to target device: "
                            + RangingUtils.toAnonymizedMacAddress(
                                    targetBluetoothDevice.getAddress()));
            setGattConnectedByRangingService.accept(false);
            setConnectedBluetoothDevice.accept(targetBluetoothDevice);

            return FluentFuture.from(Futures.immediateFuture(responseData));
        } else {
            if (serviceUuid == null) {
                Log.i(TAG, "No service UUID provided. Skipping GATT connection.");
                return FluentFuture.from(Futures.immediateFuture(responseData));
            } else {
                Log.i(TAG, "Initiating GATT connection for peer " + device);
                setGattConnectedByRangingService.accept(true);

                ListenableFuture<BluetoothDevice> connectFuture =
                        gattClientHelper.connect(serviceUuid, oobExecutor);

                return FluentFuture.from(connectFuture)
                        .transform(
                                connectedDevice -> {
                                    Log.i(TAG, "BLE GATT connected for peer: " + device);
                                    if (connectedDevice != null) {
                                        setConnectedBluetoothDevice.accept(connectedDevice);
                                    }
                                    return responseData;
                                },
                                oobExecutor)
                        .catching(
                                Throwable.class,
                                ex -> {
                                    Log.e(
                                            TAG,
                                            "Failed to establish BLE GATT for peer: " + device,
                                            ex);
                                    setGattConnectedByRangingService.accept(false);
                                    return responseData;
                                },
                                oobExecutor);
            }
        }
    }
}
