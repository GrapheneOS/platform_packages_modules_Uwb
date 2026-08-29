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
import android.bluetooth.BluetoothDevice.TakCallback;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.TakStatus;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertisingSet;
import android.bluetooth.le.AdvertisingSetCallback;
import android.bluetooth.le.AdvertisingSetParameters;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.AttributionSource;
import android.content.Context;
import android.os.ParcelUuid;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.GuardedBy;

import com.android.server.ranging.RangingInjector;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class TakServer {
    private static final String TAG = TakServer.class.getSimpleName();
    private static final long ADVERTISING_TIMEOUT_MS = 15000;

    private final Object mLock = new Object();

    private final AttributionSource mAttributionSource;
    private final RangingInjector mRangingInjector;
    private final ScheduledExecutorService mExecutor; // Used for timeouts/callbacks
    private ExecutorService mL2capExecutor;
    private final BluetoothManager mBluetoothManager;
    private final BluetoothAdapter mBluetoothAdapter;
    private final TakServerConfig mConfig;

    @GuardedBy("mLock")
    private BluetoothLeAdvertiser mAdvertiser;

    @GuardedBy("mLock")
    private AdvertisingSet mAdvertisingSet;

    @GuardedBy("mLock")
    private BluetoothSocket mSocket;

    @GuardedBy("mLock")
    private ScheduledFuture<?> mTimeoutTask;

    public enum State {
        STOPPED,
        PERMISSION_CHECK,
        ADVERTISING,
        SESSION_ACTIVE
    }

    private volatile State mState = State.STOPPED;

    private boolean mBtConnectPermissionStarted = false;
    private boolean mBtAdvertisePermissionStarted = false;

    public TakServer(
            Context context,
            AttributionSource attributionSource,
            RangingInjector rangingInjector,
            ScheduledExecutorService executor,
            TakServerConfig config) {
        mAttributionSource = attributionSource;
        mRangingInjector = rangingInjector;
        mExecutor = executor;
        mConfig = config;
        mBluetoothManager = context.getSystemService(BluetoothManager.class);
        mBluetoothAdapter = mBluetoothManager != null ? mBluetoothManager.getAdapter() : null;
        mL2capExecutor = Executors.newSingleThreadExecutor();
    }

    /** Start BLE L2CAP Server and BLE advertising */
    public boolean startServer() {
        synchronized (mLock) {
            if (mState != State.STOPPED) {
                Log.w(TAG, "Server is already in progress. State: " + mState);
                return true;
            }

            if (mBluetoothAdapter == null || !mBluetoothAdapter.isEnabled()) {
                Log.e(TAG, "Bluetooth adapter is unavailable or disabled.");
                return false;
            }

            if (mConfig.getServerSocket() == null) {
                Log.e(TAG, "L2CAP server socket was not initialized in config.");
                return false;
            }

            mState = State.PERMISSION_CHECK;
        }

        boolean btConnectGranted = false;
        boolean btAdvertiseGranted = false;
        try {
            btConnectGranted =
                    mRangingInjector.checkBtConnectPermissionForStartDataDelivery(
                            mAttributionSource, "ranging dynamic ble l2cap server connect");
            btAdvertiseGranted =
                    mRangingInjector.checkBtAdvertisePermissionForStartDataDelivery(
                            mAttributionSource, "ranging dynamic ble l2cap server advertise");
        } catch (Exception e) {
            Log.e(TAG, "Exception during permission check", e);
        }

        BluetoothLeAdvertiser advertiserToStart = null;
        synchronized (mLock) {
            mBtConnectPermissionStarted = btConnectGranted;
            mBtAdvertisePermissionStarted = btAdvertiseGranted;
            // Check if stopServer() was called while we were doing permission check
            if (mState != State.PERMISSION_CHECK) {
                Log.w(TAG, "Helper was stopped during permission check. Aborting.");
                if (mBtConnectPermissionStarted) {
                    mRangingInjector.finishBtConnectPermissionForDataDelivery(mAttributionSource);
                }
                if (mBtAdvertisePermissionStarted) {
                    mRangingInjector.finishBtAdvertisePermissionForDataDelivery(mAttributionSource);
                }
                return false;
            }



            if (!mBtConnectPermissionStarted || !mBtAdvertisePermissionStarted) {
                Log.e(TAG, "Failed to start TakServer, check caller permission.");
                stopServer(); // Will clean up the permissions we just obtained
                return false;
            }

            Log.i(TAG, "Starting BLE L2CAP Server & Advertiser...");
            mState = State.ADVERTISING;
            scheduleTimeoutLocked();

            if (mL2capExecutor == null || mL2capExecutor.isShutdown()) {
                mL2capExecutor = Executors.newSingleThreadExecutor();
            }

            // 1. Start accepting L2CAP connection in background using dedicated thread
            mL2capExecutor.execute(this::acceptL2capConnection);

            // 2. Start BLE Extended Advertising
            mAdvertiser = mBluetoothAdapter.getBluetoothLeAdvertiser();
            if (mAdvertiser == null) {
                Log.e(TAG, "Failed to get BLE advertiser.");

                stopServer();
                return false;
            }

            advertiserToStart = mAdvertiser;
        }

        AdvertisingSetParameters parameters =
                new AdvertisingSetParameters.Builder()
                        .setLegacyMode(false)
                        .setConnectable(true) // Still connectable so standard LE can resolve it
                        .setInterval(AdvertisingSetParameters.INTERVAL_LOW)
                        .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
                        .build();

        AdvertiseData data =
                new AdvertiseData.Builder()
                        .setIncludeDeviceName(false)
                        .addServiceUuid(new ParcelUuid(mConfig.getServiceUuid()))
                        .build();

        if (advertiserToStart != null) {
            advertiserToStart.startAdvertisingSet(
                    parameters, data, null, null, null, 0, 0, mAdvertisingSetCallback);
        }
        Log.i(TAG, "L2CAP Server accepting & Advertising started.");
        return true;
    }

    private void acceptL2capConnection() {
        if (!mConfig.isTakSupported()) {
            Log.i(TAG, "TAK not supported. Skipping TAK session and handshake on server.");
            return;
        }

        while (mState == State.ADVERTISING) {
            BluetoothSocket socket = null;
            try {
                Log.i(TAG, "Waiting for L2CAP connection on PSM " + mConfig.getL2capPsm());
                socket = mConfig.getServerSocket().accept();

                // Advertising phase completed. Any valid connection should already be done.
                synchronized (mLock) {
                    if (mState != State.ADVERTISING) {
                        socket.close();
                        return;
                    }
                    mSocket = socket;
                }

                Log.i(TAG, "L2CAP client connected. Start Pre-TAK authentication.");
                // Start a timeout task for the read
                final BluetoothSocket currentSocket = socket;

                // We should fail fast if the socket isn't reading the token
                ScheduledFuture<?> timeoutTask =
                        mExecutor.schedule(
                                () -> {
                                    Log.e(TAG, "TAK auth read timed out");
                                    try {
                                        currentSocket.close();
                                    } catch (IOException e) {
                                        Log.e(TAG, "In read timed out: Fail to close socket", e);
                                    }
                                },
                                1000,
                                TimeUnit.MILLISECONDS);

                InputStream is = socket.getInputStream();
                byte[] receivedToken = new byte[16];
                int bytesRead = 0;
                while (bytesRead < 16) {
                    int read = is.read(receivedToken, bytesRead, 16 - bytesRead);
                    if (read == -1) break;
                    bytesRead += read;
                }

                boolean cancelled = timeoutTask.cancel(false);

                if (cancelled
                        && bytesRead == 16
                        && Arrays.equals(receivedToken, mConfig.getTakInitiatorAuthToken())) {
                    Log.i(TAG, "Pre-TAK initiator authentication succeeds.");
                    Log.i(TAG, "Starting TAK session on server...");
                    ParcelUuid takSessionUuid =
                            new ParcelUuid(
                                    UUID.nameUUIDFromBytes(mConfig.getTakInitiatorAuthToken()));
                    socket.getRemoteDevice()
                            .startTakSession(
                                    mConfig.getTakKey(), takSessionUuid, mExecutor, mTakCallback);

                    OutputStream os = socket.getOutputStream();
                    os.write(0x01);
                    os.flush();
                    return; // Done accepting, successful TAK setup
                }
                // If the connection was not from our intended peer, close the connection and loop
                // again to wait for intended TakClient
                if (cancelled) {
                    Log.e(TAG, "Pre-TAK initiator authentication failed or short read.");
                    try {
                        OutputStream os = socket.getOutputStream();
                        os.write(0x00);
                        os.flush();
                    } catch (Exception e) {
                        Log.e(TAG, "Fail to write auth fail to socket", e);
                    }
                }
                socket.close();
                synchronized (mLock) {
                    if (mSocket == socket) mSocket = null;
                }
                // Loop back to accept again
                SystemClock.sleep(100);

            } catch (Exception e) {
                Log.e(TAG, "L2CAP accept/read failed", e);
                if (socket != null) {
                    try {
                        socket.close();
                    } catch (IOException e2) {
                        Log.e(TAG, "In L2CAP accept/read failed: Fail to close socket", e2);
                    }
                }
                if (mBluetoothAdapter == null || !mBluetoothAdapter.isEnabled()) {
                    Log.i(TAG, "Bluetooth disabled while advertising. Stopping accept loop");
                    return;
                }
                if (mState != State.ADVERTISING) {
                    Log.i(TAG, "L2CAP server socket closed, stopping accept loop.");
                    return;
                }
                synchronized (mLock) {
                    if (mSocket == socket) mSocket = null;
                }
                // If it wasn't a shutdown, wait a bit before retrying to prevent hot loops
                SystemClock.sleep(100);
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
        mTimeoutTask =
                mExecutor.schedule(
                        () -> {
                            synchronized (mLock) {
                                if (mState == State.ADVERTISING) {
                                    Log.w(
                                            TAG,
                                            "TakServer advertising / accept timed out in state: "
                                                    + mState);
                                    stopServer();
                                }
                            }
                        },
                        ADVERTISING_TIMEOUT_MS,
                        TimeUnit.MILLISECONDS);
    }

    /** Stop BLE advertising and L2CAP server socket listening */
    public void stopAdvertising() {
        BluetoothLeAdvertiser advertiserToStop = null;
        AdvertisingSetCallback callback = mAdvertisingSetCallback;
        synchronized (mLock) {
            if (mTimeoutTask != null && !mTimeoutTask.isDone()) {
                mTimeoutTask.cancel(false);
                mTimeoutTask = null;
            }
            if (mState == State.ADVERTISING) {
                mState = State.SESSION_ACTIVE;
            }

            if (mAdvertiser != null && mAdvertisingSet != null && mBluetoothAdapter.isEnabled()) {
                advertiserToStop = mAdvertiser;
            }
            mAdvertisingSet = null;
            mAdvertiser = null;
        }
        // Upon calling this function, either the connection is done or no l2cap needed
        // Always close l2cap BluetoothServerSocket
        if (mConfig.getServerSocket() != null) {
            try {
                mConfig.getServerSocket().close();
            } catch (IOException e) {
                Log.e(TAG, "In stopAdvertising: Fail to close server socket", e);
            }
        }
        if (advertiserToStop != null) {
            try {
                advertiserToStop.stopAdvertisingSet(callback);
                Log.i(TAG, "Advertising stopped.");
            } catch (Exception e) {
                Log.w(TAG, "Error stopping advertiser", e);
            }
        }
    }

    /** Stop L2CAP server */
    public void stopServer() {
        synchronized (mLock) {
            if (mTimeoutTask != null && !mTimeoutTask.isDone()) {
                mTimeoutTask.cancel(false);
                mTimeoutTask = null;
            }
            if (mState == State.STOPPED) return;
            mState = State.STOPPED;

            Log.i(TAG, "Stopping L2CAP Server & LE Advertiser...");
            stopAdvertising();

            if (mSocket != null) {
                try {
                    mSocket.close();
                } catch (IOException e) {
                    Log.e(TAG, "In stopServer: Fail to close socket", e);
                }
                mSocket = null;
            }

            if (mL2capExecutor != null) {
                mL2capExecutor.shutdownNow();
            }

            Log.i(TAG, "Server stopped and resources cleaned up.");

            if (mBtConnectPermissionStarted) {
                mRangingInjector.finishBtConnectPermissionForDataDelivery(mAttributionSource);
                mBtConnectPermissionStarted = false;
            }
            if (mBtAdvertisePermissionStarted) {
                mRangingInjector.finishBtAdvertisePermissionForDataDelivery(mAttributionSource);
                mBtAdvertisePermissionStarted = false;
            }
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
                            if (mState == State.STOPPED
                                    || mState == State.SESSION_ACTIVE
                                    || mAdvertiser == null) {
                                Log.i(TAG, "Advertising already completed. Cleaning up...");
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

    private final TakCallback mTakCallback =
            new TakCallback() {
                @Override
                public void onTakSessionStatusChanged(BluetoothDevice device, TakStatus takStatus) {
                    synchronized (mLock) {
                        if (mState == State.STOPPED) return;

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

    public static class TakServerConfig {
        private final UUID mServiceUuid;
        private final byte[] mTakInitiatorAuthToken;
        private final byte[] mTakKey;
        private final boolean mTakSupported;
        private final BluetoothServerSocket mServerSocket;
        private final int mL2capPsm;

        public TakServerConfig(BluetoothAdapter adapter) {
            mServiceUuid = UUID.randomUUID();
            mTakInitiatorAuthToken = new byte[16];
            mTakKey = new byte[16];
            new SecureRandom().nextBytes(mTakInitiatorAuthToken);
            new SecureRandom().nextBytes(mTakKey);
            mTakSupported = TakUtils.isTakSupported();

            BluetoothServerSocket socket = null;
            int psm = 0;
            if (adapter != null && adapter.isEnabled()) {
                try {
                    socket = adapter.listenUsingInsecureL2capChannel();
                    psm = socket.getPsm();
                } catch (Exception e) {
                    Log.e(TAG, "Failed to create L2CAP server socket", e);
                }
            }
            mServerSocket = socket;
            mL2capPsm = psm;
        }

        public BluetoothServerSocket getServerSocket() {
            return mServerSocket;
        }

        public int getL2capPsm() {
            return mL2capPsm;
        }

        public UUID getServiceUuid() {
            return mServiceUuid;
        }

        public byte[] getTakInitiatorAuthToken() {
            return mTakInitiatorAuthToken;
        }

        public byte[] getTakKey() {
            return mTakKey;
        }

        public boolean isTakSupported() {
            return mTakSupported;
        }
    }
}
