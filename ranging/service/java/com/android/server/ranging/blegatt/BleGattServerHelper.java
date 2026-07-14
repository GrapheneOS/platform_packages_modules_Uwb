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
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertisingSet;
import android.bluetooth.le.AdvertisingSetCallback;
import android.bluetooth.le.AdvertisingSetParameters;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.Context;
import android.os.ParcelUuid;
import android.util.Log;

import androidx.annotation.GuardedBy;

import java.util.UUID;

public class BleGattServerHelper {
    private static final String TAG = BleGattServerHelper.class.getSimpleName();
    private final Object mLock = new Object();

    private final Context mContext;
    private final BluetoothManager mBluetoothManager;
    private final BluetoothAdapter mBluetoothAdapter;

    @GuardedBy("mLock")
    private BluetoothLeAdvertiser mAdvertiser;

    @GuardedBy("mLock")
    private BluetoothGattServer mGattServer;

    @GuardedBy("mLock")
    private AdvertisingSet mAdvertisingSet;

    @GuardedBy("mLock")
    private UUID mServiceUuid;

    @GuardedBy("mLock")
    private BleGattServerListener mListener;

    @GuardedBy("mLock")
    private boolean mIsRunning = false;

    public interface BleGattServerListener {
        void onConnectionStateChange(BluetoothDevice device, int status, int newState);
    }

    public BleGattServerHelper(Context context) {
        mContext = context;
        mBluetoothManager = context.getSystemService(BluetoothManager.class);
        mBluetoothAdapter = mBluetoothManager != null ? mBluetoothManager.getAdapter() : null;
    }

    public boolean startServer(UUID serviceUuid, BleGattServerListener listener) {
        synchronized (mLock) {
            if (mIsRunning) {
                if (mServiceUuid != null && mServiceUuid.equals(serviceUuid)) {
                    Log.w(TAG, "Server is already running with the same UUID.");
                    return true;
                } else {
                    Log.i(
                            TAG,
                            "Server running with different UUID. Stopping and restarting to handle"
                                    + " retries...");
                    stopServer();
                }
            }

            if (mBluetoothAdapter == null || !mBluetoothAdapter.isEnabled()) {
                Log.e(TAG, "Bluetooth adapter is unavailable or disabled.");
                return false;
            }

            mServiceUuid = serviceUuid;
            mListener = listener;

            Log.i(TAG, "Starting BLE CS GATT Server...");

            // 1. Open GATT Server
            mGattServer = mBluetoothManager.openGattServer(mContext, mGattServerCallback);
            if (mGattServer == null) {
                Log.e(TAG, "Failed to open GATT server.");
                return false;
            }

            // 2. Add GATT Service (always added)
            BluetoothGattService service =
                    new BluetoothGattService(
                            mServiceUuid, BluetoothGattService.SERVICE_TYPE_PRIMARY);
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
                            .addServiceUuid(new ParcelUuid(mServiceUuid))
                            .build();

            mAdvertiser.startAdvertisingSet(
                    parameters, data, null, null, null, 0, 0, mAdvertisingSetCallback);
            Log.i(TAG, "GATT Server & LE Extended Advertiser started successfully.");
            mIsRunning = true;
            return true;
        }
    }

    public void stopAdvertising() {
        synchronized (mLock) {
            if (mAdvertiser != null && mAdvertisingSet != null && mBluetoothAdapter.isEnabled()) {
                try {
                    mAdvertiser.stopAdvertisingSet(mAdvertisingSetCallback);
                    Log.i(TAG, "BLE Extended Advertising stopped successfully.");
                } catch (Exception e) {
                    Log.w(TAG, "Error stopping extended advertiser", e);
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

            mListener = null;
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
                                        "Advertising started but server was stopped. Stopping it"
                                                + " immediately.");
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
                    Log.i(
                            TAG,
                            "onConnectionStateChange: device="
                                    + device
                                    + ", status="
                                    + status
                                    + ", newState="
                                    + newState);
                    BleGattServerListener listenerToNotify;
                    synchronized (mLock) {
                        listenerToNotify = mListener;
                    }
                    if (listenerToNotify != null) {
                        listenerToNotify.onConnectionStateChange(device, status, newState);
                    }
                }
            };

    public static class BleGattServerConfig {
        private final UUID mServiceUuid;

        public BleGattServerConfig() {
            mServiceUuid = UUID.randomUUID();
        }

        public UUID getServiceUuid() {
            return mServiceUuid;
        }
    }
}
