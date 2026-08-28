/*
 * Copyright 2023 The Android Open Source Project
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

package com.google.snippet.bluetooth;

import static android.bluetooth.BluetoothDevice.BOND_BONDED;
import static android.bluetooth.BluetoothDevice.TRANSPORT_LE;

import static java.util.concurrent.TimeUnit.SECONDS;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.OobData;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.os.ParcelUuid;
import android.util.Log;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

public final class BluetoothGattMultiDevicesClient {
    private static final String TAG = "BluetoothGattMultiDevicesClient";

    private Context mContext;
    private BluetoothAdapter mBluetoothAdapter;
    private BluetoothGatt mBluetoothGatt;

    private CountDownLatch mConnectionBlocker = null;
    private CountDownLatch mServicesDiscovered = null;
    private Integer mWaitForConnectionState = null;

    private static final int CALLBACK_TIMEOUT_SEC = 10;

    private BluetoothDevice mServer;

    private final BluetoothGattCallback mGattCallback =
            new BluetoothGattCallback() {
                @Override
                public void onConnectionStateChange(
                        BluetoothGatt device, int status, int newState) {
                    Log.i(TAG, "onConnectionStateChange: newState=" + newState);
                    if (newState == mWaitForConnectionState && mConnectionBlocker != null) {
                        Log.v(TAG, "Connected");
                        mConnectionBlocker.countDown();
                    }
                }

                @Override
                public void onServicesDiscovered(BluetoothGatt gatt, int status) {
                    mServicesDiscovered.countDown();
                }
            };

    public BluetoothGattMultiDevicesClient(Context context, BluetoothManager manager) {
        mContext = context;
        mBluetoothAdapter = manager.getAdapter();
    }

    public BluetoothDevice connect(String uuid) {
        mServer = scan(uuid);
        if (mServer == null) {
            return null;
        }
        return connectToAddress(mServer.getAddress());
    }

    public BluetoothDevice scan(String uuid) {
        // Scan for the peer
        var serverFoundBlocker = new CountDownLatch(1);
        var scanner = mBluetoothAdapter.getBluetoothLeScanner();
        final BluetoothDevice[] foundDevice = new BluetoothDevice[1];
        var callback =
                new ScanCallback() {
                    @Override
                    public void onScanResult(int callbackType, ScanResult result) {
                        var uuids = result.getScanRecord().getServiceUuids();
                        Log.v(TAG, "Found uuids " + uuids);
                        if (uuids != null
                                && uuids.contains(new ParcelUuid(UUID.fromString(uuid)))) {
                            foundDevice[0] = result.getDevice();
                            serverFoundBlocker.countDown();
                        }
                    }
                };
        scanner.startScan(
                List.of(new ScanFilter.Builder().setServiceUuid(
                        new ParcelUuid(UUID.fromString(uuid))).build()),
                new ScanSettings.Builder()
                        .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                        .setLegacy(false)
                        .build(),
                callback);
        boolean timeout = false;
        try {
            timeout = !serverFoundBlocker.await(CALLBACK_TIMEOUT_SEC, SECONDS);
        } catch (InterruptedException e) {
            Log.e(TAG, "", e);
            timeout = true;
        }
        scanner.stopScan(callback);
        if (timeout) {
            Log.e(TAG, "Did not discover server");
            return null;
        }
        return foundDevice[0];
    }

    public BluetoothDevice connectToAddress(String address) {
        return connectToDevice(mBluetoothAdapter.getRemoteDevice(address));
    }

    public BluetoothDevice connectToDevice(BluetoothDevice device) {
        mServer = device;
        // Connect to the peer
        mConnectionBlocker = new CountDownLatch(1);
        mWaitForConnectionState = BluetoothProfile.STATE_CONNECTED;
        mBluetoothGatt = mServer.connectGatt(mContext, false, mGattCallback, TRANSPORT_LE);
        boolean timeout = false;
        try {
            timeout = !mConnectionBlocker.await(CALLBACK_TIMEOUT_SEC, SECONDS);
        } catch (InterruptedException e) {
            Log.e(TAG, "", e);
            timeout = true;
        }
        if (timeout) {
            Log.e(TAG, "Did not connect to server");
            return null;
        }
        Log.i(TAG, "mServer: " + mServer + " connected");
        return mServer;
    }

    public boolean isRemoteDeviceBonded() {
        if (mServer == null) {
            Log.w(TAG, "mServer is null ");
            return false;
        }
        Log.i(TAG, "getBondState " + mServer.getBondState());
        return mServer.getBondState() == BluetoothDevice.BOND_BONDED;
    }

    public boolean containsService(String uuid) {
        mServicesDiscovered = new CountDownLatch(1);
        mBluetoothGatt.discoverServices();
        try {
            mServicesDiscovered.await(CALLBACK_TIMEOUT_SEC, SECONDS);
        } catch (InterruptedException e) {
            Log.e(TAG, "", e);
            return false;
        }

        return mBluetoothGatt.getService(UUID.fromString(uuid)) != null;
    }

    public void setPreferredPhy(int txPhy, int rxPhy, int phyOptions) {
        if (mBluetoothGatt == null) {
            throw new IllegalStateException("BluetoothGatt is null");
        }
        Log.i(TAG, "setPreferredPhy: txPhy=" + txPhy + ", rxPhy=" + rxPhy + ", phyOptions="
                + phyOptions);
        mBluetoothGatt.setPreferredPhy(txPhy, rxPhy, phyOptions);
    }

    public boolean disconnect(String uuid) {
        if (mBluetoothGatt == null) {
            return true;
        }
        try {
            mConnectionBlocker = new CountDownLatch(1);
            mWaitForConnectionState = BluetoothProfile.STATE_DISCONNECTED;
            mBluetoothGatt.disconnect();
            try {
                mConnectionBlocker.await(CALLBACK_TIMEOUT_SEC, SECONDS);
            } catch (InterruptedException e) {
                Log.e(TAG, "Interrupted waiting for disconnect", e);
            }
        } finally {
            mBluetoothGatt.close();
            mBluetoothGatt = null;
            mServer = null;
        }
        return true;
    }

    public BluetoothDevice createBondOob(String uuid, OobData oobData) {
        if (connect(uuid) == null) {
            Log.e(TAG, "Failed to connect with server");
            return null;
        }
        if (!containsService(uuid)) {
            Log.e(TAG, "Connected server does not contain the service with UUID: " + uuid);
            return null;
        }
        if (oobData == null) {
            Log.e(TAG, "createBondOob: No oob data received");
            return null;
        }
        if (mServer == null) {
            Log.e(TAG, "createBondOob: Device not already connected");
            return null;
        }
        if (mServer.getBondState() == BluetoothDevice.BOND_BONDED) {
            Log.i(TAG, "Device is already bonded!");
            return mServer;
        }

        CountDownLatch bondingBlocker = new CountDownLatch(1);
        IntentFilter bondIntentFilter = new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        BroadcastReceiver bondBroadcastReceiver =
                new Utils.BondStateBroadcastReceiverImpl(BOND_BONDED, mServer, bondingBlocker);
        mContext.registerReceiver(bondBroadcastReceiver, bondIntentFilter);
        if (!mServer.createBondOutOfBand(TRANSPORT_LE, oobData, null)) {
            Log.e(
                    TAG,
                    "createBondOob: Failed to trigger bonding (createBondOutOfBand returned"
                            + " false)");
            mContext.unregisterReceiver(bondBroadcastReceiver);
            return null;
        }
        boolean timeout = false;
        try {
            timeout = !bondingBlocker.await(CALLBACK_TIMEOUT_SEC, SECONDS);
        } catch (InterruptedException e) {
            Log.e(TAG, "Failed to wait for bonding", e);
            timeout = true;
        }
        mContext.unregisterReceiver(bondBroadcastReceiver);
        if (timeout) {
            Log.e(TAG, "Did not bond with server");
            return null;
        }
        return mServer;
    }

    public boolean isConnected() {
        if (mServer == null || mBluetoothGatt == null) {
            return false;
        }
        BluetoothManager manager = mContext.getSystemService(BluetoothManager.class);
        if (manager == null) {
            return false;
        }
        int state = manager.getConnectionState(mServer, BluetoothProfile.GATT);
        return state == BluetoothProfile.STATE_CONNECTED;
    }
}
