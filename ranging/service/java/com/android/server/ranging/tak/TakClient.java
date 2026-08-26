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

package com.android.server.ranging.tak;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothSocket;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.TakStatus;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.AttributionSource;
import android.content.Context;
import android.os.ParcelUuid;
import android.util.Log;

import androidx.annotation.GuardedBy;

import com.android.server.ranging.RangingInjector;
import com.android.server.ranging.common.RangingUtils;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.SettableFuture;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class TakClient {
    private static final String TAG = TakClient.class.getSimpleName();
    private static final long CONNECTION_TIMEOUT_MS = 10000;

    private enum State {
        DISCONNECTED,
        PERMISSION_CHECK,
        SCANNING,
        CONNECTING,
        CONNECTED,
        TAK_AUTHENTICATING,
        TAK_AUTHENTICATED
    }

    private final Object mLock = new Object();

    private final Context mContext;
    private final AttributionSource mAttributionSource;
    private final RangingInjector mRangingInjector;
    private final BluetoothManager mBluetoothManager;
    private final BluetoothAdapter mBluetoothAdapter;
    private final ScheduledExecutorService mExecutor; // Used for timeouts and callbacks
    private ExecutorService mL2capExecutor;

    private final UUID mServiceUuid;
    private final int mL2capPsm;
    private final boolean mPeerTakSupported;
    private final byte[] mInitiatorAuthToken;
    private final byte[] mTakKey;

    @GuardedBy("mLock")
    private BluetoothSocket mSocket;

    @GuardedBy("mLock")
    private BluetoothDevice mDevice;

    @GuardedBy("mLock")
    private BluetoothGatt mGatt;

    @GuardedBy("mLock")
    private BluetoothLeScanner mScanner;

    @GuardedBy("mLock")
    private SettableFuture<BluetoothDevice> mConnectFuture;

    @GuardedBy("mLock")
    private SettableFuture<Void> mTakAuthFuture;

    @GuardedBy("mLock")
    private State mState = State.DISCONNECTED;

    @GuardedBy("mLock")
    private boolean mBtConnectPermissionStarted = false;

    @GuardedBy("mLock")
    private boolean mBtScanPermissionStarted = false;

    @GuardedBy("mLock")
    private ScheduledFuture<?> mTimeoutTask;

    public TakClient(
            Context context,
            AttributionSource attributionSource,
            RangingInjector rangingInjector,
            ScheduledExecutorService executor,
            UUID serviceUuid,
            int l2capPsm,
            boolean peerTakSupported,
            byte[] initiatorAuthToken,
            byte[] takKey) {
        mContext = context;
        mAttributionSource = attributionSource;
        mRangingInjector = rangingInjector;
        mBluetoothManager = context.getSystemService(BluetoothManager.class);
        mBluetoothAdapter = mBluetoothManager != null ? mBluetoothManager.getAdapter() : null;
        mExecutor = executor;
        mServiceUuid = serviceUuid;
        mL2capPsm = l2capPsm;
        mPeerTakSupported = peerTakSupported;
        mInitiatorAuthToken = initiatorAuthToken;
        mTakKey = takKey;
    }

    /**
     * Connects to the remote device either directly or by scanning.
     *
     * @param providedBluetoothDevice the remote BluetoothDevice if already known, or null
     * @return future resolving to the connected BluetoothDevice
     */
    public ListenableFuture<BluetoothDevice> connect(BluetoothDevice providedBluetoothDevice) {
        SettableFuture<BluetoothDevice> future;

        synchronized (mLock) {
            if ((mState == State.CONNECTED || mState == State.TAK_AUTHENTICATED)
                    && mDevice != null) {
                Log.i(TAG, "L2cap already connected, state: " + mState);
                return Futures.immediateFuture(mDevice);
            } else if (mState != State.DISCONNECTED) {
                Log.w(TAG, "L2cap already in progress, state: " + mState);
                return mConnectFuture;
            }

            if (mBluetoothAdapter == null || !mBluetoothAdapter.isEnabled()) {
                return Futures.immediateFailedFuture(
                        new IllegalStateException("Bluetooth adapter disabled or unavailable."));
            }

            mState = State.PERMISSION_CHECK;
            future = SettableFuture.create();
            mConnectFuture = future;
        }

        boolean btConnectGranted = false;
        boolean btScanGranted = false;
        try {
            btConnectGranted =
                    mRangingInjector.checkBtConnectPermissionForStartDataDelivery(
                            mAttributionSource, "ranging dynamic ble l2cap connect");
            btScanGranted =
                    mRangingInjector.checkBtScanPermissionForStartDataDelivery(
                            mAttributionSource, "ranging dynamic ble l2cap scan");
        } catch (Exception e) {
            Log.e(TAG, "Exception during permission check", e);
        }

        BluetoothLeScanner scannerToStart = null;
        synchronized (mLock) {
            mBtConnectPermissionStarted = btConnectGranted;
            mBtScanPermissionStarted = btScanGranted;
            if (mState != State.PERMISSION_CHECK || mConnectFuture != future) {
                Log.w(TAG, "Client was closed during permission check. Aborting.");
                if (mBtConnectPermissionStarted) {
                    mRangingInjector.finishBtConnectPermissionForDataDelivery(mAttributionSource);
                }
                if (mBtScanPermissionStarted) {
                    mRangingInjector.finishBtScanPermissionForDataDelivery(mAttributionSource);
                }
                return future;
            }

            if (!mBtConnectPermissionStarted || !mBtScanPermissionStarted) {
                Log.e(TAG, "Failed to start TakClient, check caller permission.");
                future.setException(
                        new SecurityException(
                                "Ranging dynamic ble l2cap is not allowed due to missing bluetooth"
                                        + " permission"));
                close();
                return future;
            }

            if (providedBluetoothDevice != null
                    && mBluetoothManager.getConnectionState(
                                    providedBluetoothDevice, BluetoothProfile.GATT)
                            == BluetoothProfile.STATE_CONNECTED) {
                Log.i(
                        TAG,
                        "Using existing GATT connected device: "
                                + providedBluetoothDevice
                                + ". Connecting L2CAP channel on PSM "
                                + mL2capPsm
                                + "...");
                mState = State.CONNECTING;
                mDevice = providedBluetoothDevice;

                mL2capExecutor = Executors.newSingleThreadExecutor();
                mL2capExecutor.execute(() -> connectL2cap(providedBluetoothDevice));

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

            mState = State.SCANNING;
            scheduleTimeoutLocked();
            scannerToStart = mScanner;
        }

        try {
            ScanFilter filter =
                    new ScanFilter.Builder().setServiceUuid(new ParcelUuid(mServiceUuid)).build();

            ScanSettings settings =
                    new ScanSettings.Builder()
                            .setLegacy(false)
                            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                            .setNumOfMatches(ScanSettings.MATCH_NUM_ONE_ADVERTISEMENT)
                            .setReportDelay(0)
                            .setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
                            .build();

            scannerToStart.startScan(Collections.singletonList(filter), settings, mScanCallback);
        } catch (Exception e) {
            Log.e(TAG, "Failed to start BLE scan", e);
            synchronized (mLock) {
                future.setException(e);
                close();
            }
            return future;
        }

        return future;
    }

    /**
     * Initiates the TAK authentication handshake with the connected peer.
     *
     * @return future that completes when TAK authentication succeeds
     */
    public ListenableFuture<Void> startTak() {
        synchronized (mLock) {
            if (mState != State.CONNECTED || mDevice == null) {
                Log.e(TAG, "Not connected. Skipping TAK. State: " + mState);
                return Futures.immediateFailedFuture(
                        new IllegalStateException("L2CAP not connected"));
            }
            if (mTakAuthFuture != null && !mTakAuthFuture.isDone()) {
                Log.w(TAG, "TAK already in progress.");
                return mTakAuthFuture;
            }
            SettableFuture<Void> future = SettableFuture.create();
            mTakAuthFuture = future;

            if (mDevice.getBondState() == BluetoothDevice.BOND_BONDED
                    || (TakUtils.isTakSupported()
                            && mDevice.getTakStatus() != null
                            && mDevice.getTakStatus().getState()
                                    == BluetoothDevice.TAK_STATE_ENCRYPTED)) {
                Log.i(TAG, "Peer already bonded or TAK encrypted, skipping TAK.");
                future.set(null);
            } else if (mPeerTakSupported && TakUtils.isTakSupported()) {
                mState = State.TAK_AUTHENTICATING;
                Log.i(TAG, "Starting TAK session...");
                scheduleTimeoutLocked();

                final BluetoothSocket socket = mSocket;
                final BluetoothDevice device = mDevice;
                try {
                    mL2capExecutor.execute(
                            () -> {
                                try {
                                    if (socket == null) {
                                        throw new IOException("L2CAP socket is null or closed.");
                                    }
                                    Log.i(TAG, "Writing TAK auth token to server...");
                                    OutputStream os = socket.getOutputStream();
                                    os.write(mInitiatorAuthToken);
                                    os.flush();

                                    Log.i(TAG, "Reading TAK auth ACK from server...");
                                    InputStream is = socket.getInputStream();
                                    int ack = is.read();
                                    if (ack != 0x01) {
                                        throw new IOException(
                                                "Server authentication ACK failed: " + ack);
                                    }

                                    Log.i(TAG, "Pre-TAK authentication succeeds.");
                                    ParcelUuid sessionUuid =
                                            new ParcelUuid(
                                                    UUID.nameUUIDFromBytes(mInitiatorAuthToken));
                                    device.startTakSession(
                                            mTakKey, sessionUuid, mExecutor, mTakCallback);
                                } catch (Exception e) {
                                    Log.e(TAG, "TAK handshake or startTakSession failed", e);
                                    completeTakWithFailure();
                                }
                            });
                } catch (Exception e) {
                    Log.e(TAG, "Failed to submit TAK session task", e);
                    completeTakWithFailure();
                }
            } else {
                Log.i(
                        TAG,
                        "Peer does not support TAK or local device does not support TAK,"
                                + " skipping TAK.");
                future.set(null);
            }
            return future;
        }
    }

    private void connectL2cap(BluetoothDevice device) {
        BluetoothSocket socket = null;
        try {
            Log.i(TAG, "Creating insecure L2CAP channel on PSM " + mL2capPsm);
            socket = device.createInsecureL2capChannel(mL2capPsm);

            synchronized (mLock) {
                if (mState != State.CONNECTING) {
                    socket.close();
                    return;
                }
                mSocket = socket;
            }
            socket.connect();

            synchronized (mLock) {
                if (mState != State.CONNECTING) {
                    socket.close();
                    return;
                }
                mState = State.CONNECTED;

                if (mTimeoutTask != null && !mTimeoutTask.isDone()) {
                    mTimeoutTask.cancel(false);
                }
                if (mConnectFuture != null && !mConnectFuture.isDone()) {
                    mConnectFuture.set(device);
                }
            }
            Log.i(TAG, "L2CAP connected.");

        } catch (Exception e) {
            Log.e(TAG, "L2CAP connection failed", e);
            if (socket != null) {
                try {
                    socket.close();
                } catch (IOException e2) {
                    Log.e(TAG, "In L2CAP connect failed: Fail to close socket", e2);
                }
            }
            synchronized (mLock) {
                if (mState != State.CONNECTING) {
                    return;
                }
                if (mConnectFuture != null && !mConnectFuture.isDone()) {
                    mConnectFuture.setException(e);
                }
                close();
            }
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
                                if (mState != State.CONNECTED
                                        && mState != State.TAK_AUTHENTICATED
                                        && mState != State.DISCONNECTED) {
                                    Log.e(TAG, "Operation timed out in state: " + mState);
                                    if (mConnectFuture != null && !mConnectFuture.isDone()) {
                                        mConnectFuture.setException(
                                                new TimeoutException("Connection timed out"));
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

    /**
     * Returns the connected BluetoothDevice, or null if not connected.
     *
     * @return the connected BluetoothDevice
     */
    public BluetoothDevice getConnectedDevice() {
        synchronized (mLock) {
            return mDevice;
        }
    }

    /** Closes the active L2CAP/GATT connection and stops ongoing scans or timers. */
    public void close() {
        BluetoothGatt gattToClose = null;
        synchronized (mLock) {
            if (mTimeoutTask != null && !mTimeoutTask.isDone()) {
                mTimeoutTask.cancel(false);
                mTimeoutTask = null;
            }
            stopScanInternal();
            if (mSocket != null) {
                Log.i(TAG, "Disconnecting and closing L2CAP client...");
                try {
                    mSocket.close();
                } catch (IOException e) {
                    Log.w(TAG, "Error closing socket", e);
                }
                mSocket = null;
            }
            gattToClose = mGatt;
            mGatt = null;
        }

        if (gattToClose != null) {
            Log.i(TAG, "Disconnecting and closing GATT client...");
            try {
                gattToClose.disconnect();
                gattToClose.close();
            } catch (Exception e) {
                Log.w(TAG, "Error closing GATT client", e);
            }
        }

        synchronized (mLock) {
            mState = State.DISCONNECTED;
            if (mConnectFuture != null && !mConnectFuture.isDone()) {
                mConnectFuture.setException(new CancellationException("Client disconnected"));
            }
            mConnectFuture = null;
            if (mTakAuthFuture != null && !mTakAuthFuture.isDone()) {
                mTakAuthFuture.setException(new CancellationException("Client disconnected"));
            }
            mTakAuthFuture = null;
            if (mL2capExecutor != null) {
                mL2capExecutor.shutdownNow();
                mL2capExecutor = null;
            }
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
        BluetoothLeScanner scannerToStop = null;
        synchronized (mLock) {
            if (mScanner != null && mBluetoothAdapter != null && mBluetoothAdapter.isEnabled()) {
                scannerToStop = mScanner;
            }
        }
        if (scannerToStop != null) {
            try {
                scannerToStop.stopScan(mScanCallback);
            } catch (Exception e) {
                Log.w(TAG, "Error stopping scan", e);
            }
        }
    }

    private final ScanCallback mScanCallback =
            new ScanCallback() {
                @Override
                public void onScanResult(int callbackType, ScanResult result) {
                    BluetoothDevice device = result.getDevice();
                    boolean shouldStopScan = false;
                    boolean connectGatt = false;

                    synchronized (mLock) {
                        if (mState != State.SCANNING) return;
                        shouldStopScan = true;
                        mState = State.CONNECTING;
                        mDevice = device;

                        Log.i(
                                TAG,
                                "Found target device: "
                                        + RangingUtils.toAnonymizedMacAddress(device.getAddress()));

                        if (mL2capExecutor == null || mL2capExecutor.isShutdown()) {
                            mL2capExecutor = Executors.newSingleThreadExecutor();
                        }

                        if (device.getBondState() == BluetoothDevice.BOND_BONDED) {
                            Log.i(TAG, "Device is bonded. Connecting GATT instead of L2CAP...");
                            connectGatt = true;
                        } else {
                            Log.i(TAG, "Connecting L2CAP channel on PSM " + mL2capPsm + "...");
                            mL2capExecutor.execute(() -> connectL2cap(device));
                        }
                    }

                    if (shouldStopScan) {
                        stopScanInternal();
                    }

                    if (connectGatt) {
                        BluetoothGatt gatt = device.connectGatt(mContext, false, mGattCallback);
                        synchronized (mLock) {
                            if (mState == State.CONNECTING && mDevice == device) {
                                mGatt = gatt;
                            } else {
                                try {
                                    if (gatt != null) {
                                        gatt.disconnect();
                                        gatt.close();
                                    }
                                } catch (Exception e) {
                                }
                            }
                        }
                    }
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
                        if (mState != State.CONNECTING) {
                            return;
                        }
                        if (status == BluetoothGatt.GATT_SUCCESS
                                && newState == BluetoothProfile.STATE_CONNECTED) {
                            Log.i(TAG, "GATT connected successfully.");
                            mState = State.CONNECTED;
                            if (mTimeoutTask != null && !mTimeoutTask.isDone()) {
                                mTimeoutTask.cancel(false);
                            }
                            if (mConnectFuture != null && !mConnectFuture.isDone()) {
                                mConnectFuture.set(gatt.getDevice());
                            }
                        } else {
                            Log.e(
                                    TAG,
                                    "GATT connection failed, status: "
                                            + status
                                            + ", newState: "
                                            + newState);
                            if (mConnectFuture != null && !mConnectFuture.isDone()) {
                                mConnectFuture.setException(
                                        new RuntimeException("GATT connection failed"));
                            }
                            close();
                        }
                    }
                }
            };

    private final BluetoothDevice.TakCallback mTakCallback =
            new BluetoothDevice.TakCallback() {
                @Override
                public void onTakSessionStatusChanged(BluetoothDevice device, TakStatus takStatus) {
                    synchronized (mLock) {
                        if (mState == State.DISCONNECTED || (mSocket == null && mGatt == null)) {
                            return;
                        }

                        if (takStatus.getStatusCode() == BluetoothStatusCodes.SUCCESS) {
                            if (takStatus.getState() == BluetoothDevice.TAK_STATE_ENCRYPTED) {
                                Log.i(TAG, "TAK session encrypted successfully.");
                                mState = State.TAK_AUTHENTICATED;
                                if (mTimeoutTask != null && !mTimeoutTask.isDone()) {
                                    mTimeoutTask.cancel(false);
                                }
                                if (mTakAuthFuture != null && !mTakAuthFuture.isDone()) {
                                    mTakAuthFuture.set(null);
                                }
                            }
                        } else {
                            Log.e(TAG, "TAK session failed: " + takStatus.getStatusCode());
                            completeTakWithFailure();
                        }
                    }
                }
            };

    private void completeTakWithFailure() {
        synchronized (mLock) {
            if (mState == State.DISCONNECTED) return;
            if (mTakAuthFuture != null && !mTakAuthFuture.isDone()) {
                mTakAuthFuture.setException(new RuntimeException("TAK Auth Future Failed"));
            }
            if (mTimeoutTask != null && !mTimeoutTask.isDone()) {
                mTimeoutTask.cancel(false);
            }
            mState = State.CONNECTED;
        }
    }
}
