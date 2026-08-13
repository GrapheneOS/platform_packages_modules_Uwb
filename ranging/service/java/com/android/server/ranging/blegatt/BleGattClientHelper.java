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
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.TakStatus;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.AttributionSource;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.util.Log;

import androidx.annotation.GuardedBy;

import com.android.server.ranging.RangingInjector;
import com.android.server.ranging.common.RangingUtils;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.SettableFuture;

import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class BleGattClientHelper {
    private static final String TAG = BleGattClientHelper.class.getSimpleName();
    private static final long CONNECTION_TIMEOUT_MS = 5000;

    private enum State {
        GATT_DISCONNECTED,
        GATT_PERMISSION_CHECK,
        GATT_SCANNING,
        GATT_CONNECTING,
        GATT_CONNECTED,
        TAK_AUTHENTICATING,
        TAK_AUTHENTICATED
    }

    private final Object mLock = new Object();

    private final Context mContext;
    private final AttributionSource mAttributionSource;
    private final RangingInjector mRangingInjector;
    private final BluetoothManager mBluetoothManager;
    private final BluetoothAdapter mBluetoothAdapter;
    private final Handler mHandler;
    private final ScheduledExecutorService mExecutor;

    private UUID mServiceUuid;
    private UUID mCharacteristicUuid;
    private boolean mPeerTakSupported;
    private byte[] mInitiatorAuthToken;
    private byte[] mTakKey;

    @GuardedBy("mLock")
    private BluetoothGatt mGatt;

    @GuardedBy("mLock")
    private BluetoothLeScanner mScanner;

    @GuardedBy("mLock")
    private SettableFuture<BluetoothDevice> mConnectFuture;

    @GuardedBy("mLock")
    private SettableFuture<Void> mTakAuthFuture;

    @GuardedBy("mLock")
    private State mState = State.GATT_DISCONNECTED;

    // Whether the GATT connection was already established by user
    @GuardedBy("mLock")
    private boolean mIsAlreadyConnected = false;

    @GuardedBy("mLock")
    private boolean mServiceChangedReceived = false;

    @GuardedBy("mLock")
    private boolean mBtConnectPermissionStarted = false;

    @GuardedBy("mLock")
    private boolean mBtScanPermissionStarted = false;

    @GuardedBy("mLock")
    private ScheduledFuture<?> mTimeoutTask;

    public BleGattClientHelper(
            Context context,
            AttributionSource attributionSource,
            RangingInjector rangingInjector,
            ScheduledExecutorService executor) {
        mContext = context;
        mAttributionSource = attributionSource;
        mRangingInjector = rangingInjector;
        mBluetoothManager = context.getSystemService(BluetoothManager.class);
        mBluetoothAdapter = mBluetoothManager != null ? mBluetoothManager.getAdapter() : null;
        mHandler = new Handler(Looper.getMainLooper());
        mExecutor = executor;
    }

    public void setTakParameters(
            UUID serviceUuid,
            UUID characteristicUuid,
            boolean peerTakSupported,
            byte[] initiatorAuthToken,
            byte[] takKey) {
        mServiceUuid = serviceUuid;
        mCharacteristicUuid = characteristicUuid;
        mPeerTakSupported = peerTakSupported;
        mInitiatorAuthToken = initiatorAuthToken;
        mTakKey = takKey;
    }

    /**
     * Connects GATT with peer on an as-needed basis. If the GATT connection already exists, the
     * function retrieves the {@link BluetoothGatt} instance and skips the connection workflow.
     *
     * @return A future that completes with the connected {@link BluetoothDevice} upon success.
     */
    public ListenableFuture<BluetoothDevice> connect(BluetoothDevice providedBluetoothDevice) {
        SettableFuture<BluetoothDevice> future;

        synchronized (mLock) {
            // Fast pre-check
            if ((mState == State.GATT_CONNECTED || mState == State.TAK_AUTHENTICATED)
                    && mGatt != null) {
                Log.i(TAG, "Dynamic GATT already completed, state: " + mState);
                return Futures.immediateFuture(mGatt.getDevice());
            } else if (mState != State.GATT_DISCONNECTED) {
                Log.w(TAG, "Dynamic GATT already in progress, state: " + mState);
                return mConnectFuture;
            }

            if (mBluetoothAdapter == null || !mBluetoothAdapter.isEnabled()) {
                return Futures.immediateFailedFuture(
                        new IllegalStateException("Bluetooth adapter disabled or unavailable."));
            }

            // Claim the state to block concurrent connect() calls
            mState = State.GATT_PERMISSION_CHECK;
            future = SettableFuture.create();
            mConnectFuture = future;
        }

        // Permission check
        boolean btConnectGranted = false;
        boolean btScanGranted = false;
        try {
            btConnectGranted =
                    mRangingInjector.checkBtConnectPermissionForStartDataDelivery(
                            mAttributionSource, "ranging dynamic ble gatt connect");
            btScanGranted =
                    mRangingInjector.checkBtScanPermissionForStartDataDelivery(
                            mAttributionSource, "ranging dynamic ble gatt scan");
        } catch (Exception e) {
            Log.e(TAG, "Exception during permission check", e);
        }

        synchronized (mLock) {
            mBtConnectPermissionStarted = btConnectGranted;
            mBtScanPermissionStarted = btScanGranted;
            // Check if close() was called while we were doing IPC
            if (mState != State.GATT_PERMISSION_CHECK || mConnectFuture != future) {
                Log.w(TAG, "Helper was closed during permission check. Aborting.");
                if (mBtConnectPermissionStarted)
                    mRangingInjector.finishBtConnectPermissionForDataDelivery(mAttributionSource);
                if (mBtScanPermissionStarted)
                    mRangingInjector.finishBtScanPermissionForDataDelivery(mAttributionSource);
                return future; // close() already cancelled this future
            }

            if (!mBtConnectPermissionStarted || !mBtScanPermissionStarted) {
                Log.e(TAG, "Failed to start BleGattClientHelper, check caller permission.");
                future.setException(
                        new SecurityException(
                                "Ranging dynamic ble gatt is not allowed due to missing bluetooth"
                                        + " permission"));
                close();
                return future;
            }

            // Fast-path: already connected
            if (providedBluetoothDevice != null
                    && mBluetoothManager.getConnectionState(
                                    providedBluetoothDevice, BluetoothProfile.GATT)
                            == BluetoothProfile.STATE_CONNECTED) {
                Log.i(TAG, "GATT already connected by user. Use provided BluetoothDevice.");
                mGatt =
                        providedBluetoothDevice.connectGatt(
                                mContext, false, mGattCallback, BluetoothDevice.TRANSPORT_LE);
                mState = State.GATT_CONNECTING;
                mIsAlreadyConnected = true;
                scheduleTimeoutLocked();
                return future;
            }

            mScanner = mBluetoothAdapter.getBluetoothLeScanner();
            if (mScanner == null) {
                future.setException(
                        new IllegalStateException("Failed to get Bluetooth LE scanner."));
                close();
                return future;
            }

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

            // Transition state and start scan
            mState = State.GATT_SCANNING;
            mScanner.startScan(Collections.singletonList(filter), settings, mScanCallback);

            scheduleTimeoutLocked();
            return future;
        }
    }

    /**
     * Triggers the TAK sequence through GATT characteristic write when devices are GATT connected.
     * The TAK sequence will be skipped if the peer doesn't support TAK or the device is Bluetooth
     * bonded.
     */
    public ListenableFuture<Void> startTak() {
        synchronized (mLock) {
            if (mState != State.GATT_CONNECTED || mGatt == null) {
                Log.e(TAG, "GATT not connected. Skipping TAK. State: " + mState);
                return Futures.immediateFailedFuture(
                        new IllegalStateException("GATT not connected"));
            }
            if (mTakAuthFuture != null && !mTakAuthFuture.isDone()) {
                Log.w(TAG, "TAK already in progress.");
                return mTakAuthFuture;
            }
            SettableFuture<Void> future = SettableFuture.create();
            mTakAuthFuture = future;
            if (mGatt.getDevice().getBondState() == BluetoothDevice.BOND_BONDED) {
                Log.i(TAG, "Peer already bonded, skipping TAK.");
                future.set(null);
            } else if (mPeerTakSupported) {
                mState = State.TAK_AUTHENTICATING;
                // If is already GATT connected, TAK sequence cannot be started until
                // initiator receives a {@link BluetoothGattCallback#onServiceChanged}.
                if (!mIsAlreadyConnected || mServiceChangedReceived) {
                    Log.i(TAG, "Discovering GATT services for TAK...");
                    mGatt.discoverServices(); // Entry point of GRAPI TAK workflow
                }
                scheduleTimeoutLocked();
            } else {
                Log.i(TAG, "Peer does not support TAK, skipping TAK.");
                future.set(null);
            }
            return future;
        }
    }

    @GuardedBy("mLock")
    private void scheduleTimeoutLocked() {
        if (mExecutor == null) {
            Log.e(TAG, "Cannot schedule timeout, executor is null");
            return;
        }
        if (mTimeoutTask != null && !mTimeoutTask.isDone()) {
            mTimeoutTask.cancel(false);
        }
        final SettableFuture<BluetoothDevice> currentConnectFuture = mConnectFuture;
        final SettableFuture<Void> currentTakAuthFuture = mTakAuthFuture;
        mTimeoutTask =
                mExecutor.schedule(
                        () -> {
                            synchronized (mLock) {
                                if (mConnectFuture != currentConnectFuture
                                        || mTakAuthFuture != currentTakAuthFuture) {
                                    return;
                                }
                                if (mState != State.GATT_CONNECTED
                                        && mState != State.TAK_AUTHENTICATED
                                        && mState != State.GATT_DISCONNECTED) {
                                    Log.e(TAG, "GATT timed out in state: " + mState);
                                    if (mConnectFuture != null && !mConnectFuture.isDone()) {
                                        mConnectFuture.setException(
                                                new TimeoutException("GATT timed out"));
                                    }
                                    if (mTakAuthFuture != null && !mTakAuthFuture.isDone()) {
                                        mTakAuthFuture.setException(
                                                new TimeoutException("TAK timed out"));
                                    }
                                    close();
                                }
                            }
                        },
                        CONNECTION_TIMEOUT_MS,
                        TimeUnit.MILLISECONDS);
    }

    public BluetoothDevice getConnectedDevice() {
        synchronized (mLock) {
            return mGatt != null ? mGatt.getDevice() : null;
        }
    }

    public void close() {
        synchronized (mLock) {
            if (mTimeoutTask != null && !mTimeoutTask.isDone()) {
                mTimeoutTask.cancel(false);
                mTimeoutTask = null;
            }
            stopScanInternal();
            if (mGatt != null) {
                Log.i(TAG, "Disconnecting and closing GATT client...");
                mGatt.disconnect();
                mGatt.close();
                mGatt = null;
            }
            mState = State.GATT_DISCONNECTED;
            mIsAlreadyConnected = false;
            mServiceChangedReceived = false;
            if (mConnectFuture != null && !mConnectFuture.isDone()) {
                mConnectFuture.setException(new CancellationException("Client disconnected"));
            }
            mConnectFuture = null;
            if (mTakAuthFuture != null && !mTakAuthFuture.isDone()) {
                mTakAuthFuture.setException(new CancellationException("Client disconnected"));
            }
            mTakAuthFuture = null;

            if (mBtConnectPermissionStarted) {
                mRangingInjector.finishBtConnectPermissionForDataDelivery(mAttributionSource);
                mBtConnectPermissionStarted = false;
            }
            if (mBtScanPermissionStarted) {
                mRangingInjector.finishBtScanPermissionForDataDelivery(mAttributionSource);
                mBtScanPermissionStarted = false;
            }
        }
    }

    private void stopScanInternal() {
        synchronized (mLock) {
            if (mState == State.GATT_SCANNING
                    && mScanner != null
                    && mBluetoothAdapter.isEnabled()) {
                try {
                    mScanner.stopScan(mScanCallback);
                } catch (Exception e) {
                    Log.w(TAG, "Error stopping scan", e);
                }
            }
        }
    }

    private final ScanCallback mScanCallback =
            new ScanCallback() {
                @Override
                public void onScanResult(int callbackType, ScanResult result) {
                    BluetoothDevice device = result.getDevice();
                    synchronized (mLock) {
                        if (mState != State.GATT_SCANNING) return;
                        stopScanInternal();
                        mState = State.GATT_CONNECTING;
                    }
                    Log.i(
                            TAG,
                            "Found target device: "
                                    + RangingUtils.toAnonymizedMacAddress(device.getAddress())
                                    + ". Connecting GATT...");

                    mHandler.post(
                            () -> {
                                synchronized (mLock) {
                                    if (mState != State.GATT_CONNECTING) return;
                                    scheduleTimeoutLocked();
                                    mGatt =
                                            device.connectGatt(
                                                    mContext,
                                                    false,
                                                    mGattCallback,
                                                    BluetoothDevice.TRANSPORT_LE);
                                    if (mGatt == null) {
                                        mConnectFuture.setException(
                                                new RuntimeException("connectGatt failed"));
                                        close();
                                    }
                                }
                            });
                }

                @Override
                public void onScanFailed(int errorCode) {
                    Log.e(TAG, "BLE Scan failed. Error: " + errorCode);
                    synchronized (mLock) {
                        if (mConnectFuture != null && !mConnectFuture.isDone()) {
                            mConnectFuture.setException(
                                    new RuntimeException("Scan failed: " + errorCode));
                        }
                        close();
                    }
                }
            };

    private final BluetoothGattCallback mGattCallback =
            new BluetoothGattCallback() {
                @Override
                public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
                    synchronized (mLock) {
                        if (mState == State.GATT_DISCONNECTED || mGatt == null) return;

                        if (status != BluetoothGatt.GATT_SUCCESS) {
                            Log.e(TAG, "GATT connection failed with status: " + status);
                            if (mConnectFuture != null && !mConnectFuture.isDone()) {
                                mConnectFuture.setException(
                                        new RuntimeException(
                                                "GATT connection failed: status=" + status));
                            }
                            close();
                            return;
                        }

                        if (newState == BluetoothProfile.STATE_CONNECTED) {
                            Log.i(TAG, "GATT Connection established successfully!");
                            mState = State.GATT_CONNECTED;
                            if (mTimeoutTask != null && !mTimeoutTask.isDone()) {
                                mTimeoutTask.cancel(false);
                            }
                            if (mConnectFuture != null && !mConnectFuture.isDone()) {
                                mConnectFuture.set(gatt.getDevice());
                            }
                        } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                            Log.i(TAG, "Disconnected from GATT Server.");
                            close();
                        }
                    }
                }

                @Override
                public void onServiceChanged(BluetoothGatt gatt) {
                    synchronized (mLock) {
                        if (mState == State.GATT_DISCONNECTED || mGatt == null) return;

                        Log.i(TAG, "Remote GATT services changed. OS cache invalidated.");
                        mServiceChangedReceived = true;

                        // Starting TAK sequence here if startTak() is called before receiving
                        // the service changed callback.
                        if (mIsAlreadyConnected && mState == State.TAK_AUTHENTICATING) {
                            Log.i(TAG, "Starting deferred TAK sequence.");
                            mGatt.discoverServices();
                        }
                    }
                }

                @Override
                public void onServicesDiscovered(BluetoothGatt gatt, int status) {
                    synchronized (mLock) {
                        if (mState == State.GATT_DISCONNECTED || mGatt == null) return;

                        if (status == BluetoothGatt.GATT_SUCCESS) {
                            BluetoothGattService service = gatt.getService(mServiceUuid);
                            if (service != null) {
                                BluetoothGattCharacteristic authChar =
                                        service.getCharacteristic(mCharacteristicUuid);
                                // Initiate characteristic write with auth token received in
                                // CS capabilities exchange to verify device identity
                                if (authChar != null && mInitiatorAuthToken != null) {
                                    gatt.writeCharacteristic(
                                            authChar,
                                            mInitiatorAuthToken,
                                            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                                } else {
                                    Log.e(TAG, "TAK failed: Auth characteristic not found");
                                    completeTakWithFailure();
                                }
                            } else {
                                Log.e(TAG, "TAK failed: Service not found");
                                completeTakWithFailure();
                            }
                        } else {
                            Log.e(TAG, "onServicesDiscovered failed: " + status);
                            completeTakWithFailure();
                        }
                    }
                }

                @Override
                public void onCharacteristicWrite(
                        BluetoothGatt gatt,
                        BluetoothGattCharacteristic characteristic,
                        int status) {
                    synchronized (mLock) {
                        if (mState == State.GATT_DISCONNECTED || mGatt == null) return;

                        if (mCharacteristicUuid != null
                                && mCharacteristicUuid.equals(characteristic.getUuid())) {
                            if (status == BluetoothGatt.GATT_SUCCESS) {
                                Log.i(TAG, "Starting Bluetooth TAK session");
                                try {
                                    gatt.getDevice()
                                            .startTakSession(
                                                    mTakKey,
                                                    new ParcelUuid(mServiceUuid),
                                                    mExecutor,
                                                    mTakCallback);
                                } catch (SecurityException e) {
                                    Log.e(TAG, "Failed to start Bluetooth TAK session", e);
                                    completeTakWithFailure();
                                }
                            } else {
                                Log.e(TAG, "TAK characteristic write failed: " + status);
                                completeTakWithFailure();
                            }
                        }
                    }
                }
            };

    private final BluetoothDevice.TakCallback mTakCallback =
            new BluetoothDevice.TakCallback() {
                @Override
                public void onTakSessionStatusChanged(BluetoothDevice device, TakStatus takStatus) {
                    synchronized (mLock) {
                        if (mState == State.GATT_DISCONNECTED || mGatt == null) return;

                        if (takStatus.getStatusCode() == BluetoothStatusCodes.SUCCESS) {
                            if (takStatus.getState() == BluetoothDevice.TAK_STATE_ENCRYPTED) {
                                Log.i(TAG, "Bluetooth TAK session encrypted successfully");
                                mState = State.TAK_AUTHENTICATED;
                                if (mTimeoutTask != null && !mTimeoutTask.isDone()) {
                                    mTimeoutTask.cancel(false);
                                }
                                if (mTakAuthFuture != null && !mTakAuthFuture.isDone()) {
                                    mTakAuthFuture.set(null);
                                }
                            }
                        } else {
                            Log.e(
                                    TAG,
                                    "Bluetooth TAK session failed: " + takStatus.getStatusCode());
                            completeTakWithFailure();
                        }
                    }
                }
            };

    /** When TAK fails, fallback to GATT_CONNECTED as we still holds the GATT connection. */
    private void completeTakWithFailure() {
        synchronized (mLock) {
            if (mTimeoutTask != null && !mTimeoutTask.isDone()) {
                mTimeoutTask.cancel(false);
            }
            if (mTakAuthFuture != null && !mTakAuthFuture.isDone()) {
                mTakAuthFuture.setException(new RuntimeException("TAK Auth Future Failed"));
            }
            mState = State.GATT_CONNECTED;
        }
    }
}
