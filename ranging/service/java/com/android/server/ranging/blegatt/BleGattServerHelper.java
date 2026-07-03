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
import android.bluetooth.BluetoothDevice.TakCallback;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.TakStatus;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertisingSet;
import android.bluetooth.le.AdvertisingSetCallback;
import android.bluetooth.le.AdvertisingSetParameters;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.Context;
import android.os.ParcelUuid;
import android.util.Log;

import androidx.annotation.GuardedBy;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;

public class BleGattServerHelper {
    private static final String TAG = BleGattServerHelper.class.getSimpleName();

    private final Object mLock = new Object();

    private final Context mContext;
    private final ScheduledExecutorService mExecutor;
    private final BluetoothManager mBluetoothManager;
    private final BluetoothAdapter mBluetoothAdapter;
    private final BleGattServerConfig mConfig;

    @GuardedBy("mLock")
    private BluetoothLeAdvertiser mAdvertiser;

    @GuardedBy("mLock")
    private BluetoothGattServer mGattServer;

    @GuardedBy("mLock")
    private AdvertisingSet mAdvertisingSet;

    @GuardedBy("mLock")
    private boolean mIsRunning = false;

    public BleGattServerHelper(
            Context context, ScheduledExecutorService executor, BleGattServerConfig config) {
        mContext = context;
        mExecutor = executor;
        mConfig = config;
        mBluetoothManager = context.getSystemService(BluetoothManager.class);
        mBluetoothAdapter = mBluetoothManager != null ? mBluetoothManager.getAdapter() : null;
    }

    public boolean startServer() {
        synchronized (mLock) {
            if (mIsRunning) {
                Log.w(TAG, "Server is already running");
                return true;
            }

            if (mBluetoothAdapter == null || !mBluetoothAdapter.isEnabled()) {
                Log.e(TAG, "Bluetooth adapter is unavailable or disabled.");
                return false;
            }

            Log.i(TAG, "Starting BLE GATT Server...");

            // 1. Open GATT Server
            mGattServer = mBluetoothManager.openGattServer(mContext, mGattServerCallback);
            if (mGattServer == null) {
                Log.e(TAG, "Failed to open GATT server.");
                return false;
            }

            // 2. Add GATT Service and Characteristic
            BluetoothGattService service =
                    new BluetoothGattService(
                            mConfig.getServiceUuid(), BluetoothGattService.SERVICE_TYPE_PRIMARY);

            BluetoothGattCharacteristic authCharacteristic =
                    new BluetoothGattCharacteristic(
                            mConfig.getCharacteristicUuid(),
                            BluetoothGattCharacteristic.PROPERTY_WRITE,
                            BluetoothGattCharacteristic.PERMISSION_WRITE);
            service.addCharacteristic(authCharacteristic);
            mGattServer.addService(service);

            // 3. Start BLE Extended Advertising
            mAdvertiser = mBluetoothAdapter.getBluetoothLeAdvertiser();
            if (mAdvertiser == null) {
                Log.e(TAG, "Failed to get BLE advertiser.");
                if (mGattServer != null) {
                    mGattServer.clearServices();
                    mGattServer.close();
                    mGattServer = null;
                }
                return false;
            }

            AdvertisingSetParameters parameters =
                    new AdvertisingSetParameters.Builder()
                            .setLegacyMode(false)
                            .setConnectable(true)
                            .setInterval(AdvertisingSetParameters.INTERVAL_LOW)
                            .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
                            .build();

            AdvertiseData data =
                    new AdvertiseData.Builder()
                            .setIncludeDeviceName(false)
                            .addServiceUuid(new ParcelUuid(mConfig.getServiceUuid()))
                            .build();

            mAdvertiser.startAdvertisingSet(
                    parameters, data, null, null, null, 0, 0, mAdvertisingSetCallback);
            Log.i(TAG, "GATT Server & Advertising started.");
            mIsRunning = true;
            return true;
        }
    }

    public void stopAdvertising() {
        synchronized (mLock) {
            if (mAdvertiser != null && mAdvertisingSet != null && mBluetoothAdapter.isEnabled()) {
                try {
                    mAdvertiser.stopAdvertisingSet(mAdvertisingSetCallback);
                    Log.i(TAG, "Advertising stopped.");
                } catch (Exception e) {
                    Log.w(TAG, "Error stopping advertiser", e);
                }
            }
            mAdvertisingSet = null;
            mAdvertiser = null;
        }
    }

    public void stopServer() {
        synchronized (mLock) {
            if (!mIsRunning) {
                return;
            }

            Log.i(TAG, "Stopping GATT Server & LE Advertiser...");
            stopAdvertising();

            if (mGattServer != null) {
                mGattServer.clearServices();
                mGattServer.close();
                mGattServer = null;
            }

            mIsRunning = false;
            Log.i(TAG, "Server stopped and resources cleaned up.");
        }
    }

    private final AdvertisingSetCallback mAdvertisingSetCallback =
            new AdvertisingSetCallback() {
                @Override
                public void onAdvertisingSetStarted(
                        AdvertisingSet advertisingSet, int txPower, int status) {
                    Log.i(TAG, "onAdvertisingSetStarted: status=" + status);
                    synchronized (mLock) {
                        if (status == AdvertisingSetCallback.ADVERTISE_SUCCESS) {
                            if (!mIsRunning || mAdvertiser == null) {
                                Log.i(
                                        TAG,
                                        "Advertising started but server was stopped. Stopping..");
                                BluetoothLeAdvertiser advertiser =
                                        mBluetoothAdapter.getBluetoothLeAdvertiser();
                                if (advertiser != null) {
                                    try {
                                        advertiser.stopAdvertisingSet(this);
                                    } catch (Exception e) {
                                        Log.w(TAG, "Error stopping extended advertiser", e);
                                    }
                                }
                            } else {
                                mAdvertisingSet = advertisingSet;
                            }
                        } else {
                            Log.e(TAG, "Failed to start advertising set, status=" + status);
                            stopServer();
                        }
                    }
                }

                @Override
                public void onAdvertisingSetStopped(AdvertisingSet advertisingSet) {
                    Log.i(TAG, "onAdvertisingSetStopped");
                }
            };

    private final BluetoothGattServerCallback mGattServerCallback =
            new BluetoothGattServerCallback() {
                @Override
                public void onConnectionStateChange(
                        BluetoothDevice device, int status, int newState) {
                    synchronized (mLock) {
                        if (!mIsRunning || mGattServer == null) return;
                        Log.i(
                                TAG,
                                "onConnectionStateChange: device="
                                        + device
                                        + ", status="
                                        + status
                                        + ", newState="
                                        + newState);
                    }
                }

                @Override
                public void onCharacteristicWriteRequest(
                        BluetoothDevice device,
                        int requestId,
                        BluetoothGattCharacteristic characteristic,
                        boolean preparedWrite,
                        boolean responseNeeded,
                        int offset,
                        byte[] value) {

                    synchronized (mLock) {
                        if (!mIsRunning || mGattServer == null) {
                            Log.w(
                                    TAG,
                                    "Ignoring characteristic write request because server is not"
                                            + " running.");
                            return;
                        }

                        int status;
                        byte[] responseValue = null;

                        if (mConfig != null
                                && mConfig.getCharacteristicUuid()
                                        .equals(characteristic.getUuid())) {
                            if (Arrays.equals(value, mConfig.getGattInitiatorAuthToken())) {
                                Log.i(TAG, "Pre-TAK initiator authentication succeeds.");

                                Log.i(TAG, "Starting TAK session...");
                                try {
                                    device.startTakSession(
                                            mConfig.getTakKey(),
                                            new ParcelUuid(mConfig.getServiceUuid()),
                                            mExecutor,
                                            mTakCallback);
                                } catch (SecurityException e) {
                                    Log.e(TAG, "Failed to start TAK session", e);
                                }

                                status = BluetoothGatt.GATT_SUCCESS;
                                responseValue = value;
                            } else {
                                Log.e(TAG, "Pre-TAK initiator authentication failed.");
                                status = BluetoothGatt.GATT_FAILURE;
                            }
                        } else {
                            status = BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED;
                        }

                        if (responseNeeded) {
                            mGattServer.sendResponse(
                                    device, requestId, status, offset, responseValue);
                        }
                    }
                }
            };

    private final TakCallback mTakCallback =
            new TakCallback() {
                @Override
                public void onTakSessionStatusChanged(BluetoothDevice device, TakStatus takStatus) {
                    synchronized (mLock) {
                        if (!mIsRunning || mGattServer == null) return;

                        if (takStatus.getStatusCode() == BluetoothStatusCodes.SUCCESS) {
                            if (takStatus.getState() == BluetoothDevice.TAK_STATE_ENCRYPTED) {
                                Log.i(TAG, "TAK session encrypted successfully.");
                            }
                        } else {
                            Log.e(TAG, "TAK session failed: " + takStatus.getStatusCode());
                        }
                    }
                }
            };

    public static class BleGattServerConfig {
        private final UUID mServiceUuid;
        private final UUID mCharacteristicUuid;
        private final byte[] mGattInitiatorAuthToken;
        private final byte[] mTakKey;
        private final boolean mTakSupported;

        public BleGattServerConfig() {
            mServiceUuid = UUID.randomUUID();
            mCharacteristicUuid = UUID.randomUUID();
            mGattInitiatorAuthToken = new byte[16];
            mTakKey = new byte[16];
            new SecureRandom().nextBytes(mGattInitiatorAuthToken);
            new SecureRandom().nextBytes(mTakKey);
            mTakSupported = BleGattUtils.isTakSupported();
        }

        public UUID getServiceUuid() {
            return mServiceUuid;
        }

        public UUID getCharacteristicUuid() {
            return mCharacteristicUuid;
        }

        public byte[] getGattInitiatorAuthToken() {
            return mGattInitiatorAuthToken;
        }

        public byte[] getTakKey() {
            return mTakKey;
        }

        public boolean isTakSupported() {
            return mTakSupported;
        }
    }
}
