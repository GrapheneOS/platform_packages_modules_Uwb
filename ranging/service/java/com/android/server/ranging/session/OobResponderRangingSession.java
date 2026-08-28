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

package com.android.server.ranging.session;

import static com.android.server.ranging.common.RangingUtils.technologyBitset;

import android.content.AttributionSource;
import android.ranging.RangingConfig;
import android.ranging.RangingDevice;
import android.ranging.SessionConfig;
import android.ranging.SessionHandle;
import android.ranging.oob.OobHandle;
import android.ranging.oob.OobResponderRangingConfig;
import android.util.Log;

import androidx.annotation.NonNull;

import com.android.server.ranging.RangingAdapter;
import com.android.server.ranging.RangingInjector;
import com.android.server.ranging.RangingServiceManager.SessionListener;
import com.android.server.ranging.common.RangingUtils.InternalReason;
import com.android.server.ranging.location.LocationAdapter;
import com.android.server.ranging.oob.OobController;
import com.android.server.ranging.oob.OobController.ConnectionClosedException;
import com.android.server.ranging.oob.OobResponderProtocol;
import com.android.server.ranging.oob.packets.CapabilitiesRequest;
import com.android.server.ranging.oob.packets.ConfigurationRequestV1;
import com.android.server.ranging.oob.packets.ConfigurationRequestV3;
import com.android.server.ranging.oob.packets.LocationUpdate;
import com.android.server.ranging.oob.packets.OobMessage;
import com.android.server.ranging.oob.packets.StopRequest;
import com.android.server.ranging.tak.TakServer;
import com.android.server.ranging.tak.TakUtils;

import com.google.common.util.concurrent.FluentFuture;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.ListeningExecutorService;

import java.util.concurrent.ScheduledExecutorService;

/**
 * OOB responder session. For this session, the callbacks have different semantics:
 * <ul>
 *     <li>{@link SessionListener#onSessionOpened()} indicates that the session has
 *     started listening for OOB messages. This will be called before ranging actually starts.</li>
 *     <li>{@link SessionListener#onSessionClosed(int)} indicates that the session
 *     is no longer listening for OOB messages. This will only be called if the session is stopped
 *     explicitly via {@code stop()} or if the underlying OOB transport closes.</li>
 * </ul>
 *
 */
public class OobResponderRangingSession extends BaseRangingSession implements RangingSession {
    private static final String TAG = OobResponderRangingSession.class.getSimpleName();

    private final ScheduledExecutorService mOobExecutor;
    private final OobConnectionListener mOobConnectionListener;

    private OobHandle mPeer;
    private OobController.OobConnection mOobConnection;
    private OobResponderProtocol mProtocol;
    private TakServer mTakServer;

    public OobResponderRangingSession(
            @NonNull AttributionSource attributionSource,
            @NonNull SessionHandle sessionHandle,
            @NonNull RangingInjector injector,
            @NonNull SessionConfig sessionConfig,
            @NonNull RangingConfig rangingConfig,
            @NonNull SessionListener listener,
            @NonNull ListeningExecutorService adapterExecutor,
            @NonNull ScheduledExecutorService oobExecutor
    ) {
        super(attributionSource, sessionHandle, injector, sessionConfig, rangingConfig,
                listener, adapterExecutor);
        mOobExecutor = oobExecutor;
        mOobConnectionListener = new OobConnectionListener();
    }

    @Override
    public void start(@NonNull RangingConfig rangingConfig) {
        if (!(rangingConfig instanceof OobResponderRangingConfig config)) {
            Log.e(TAG, "Unexpected configuration object for oob responder session "
                    + rangingConfig.getClass());
            mSessionListener.onSessionClosed(InternalReason.INTERNAL_ERROR);
            return;
        }

        mPeer = new OobHandle(mSessionHandle, config.getDeviceHandle().getRangingDevice());
        mOobConnection = mInjector.getOobController().createConnection(mPeer);
        mProtocol = new OobResponderProtocol(mInjector);

        mOobConnection.receiveData().addCallback(mOobConnectionListener, mOobExecutor);
    }

    private class OobConnectionListener implements FutureCallback<byte[]> {
        @Override
        public void onSuccess(byte[] data) {
            OobMessage message = OobMessage.fromBytes(data);
            Log.v(TAG, "Received " + message);
            FluentFuture<byte[]> nextFuture;
            switch (message) {
                case CapabilitiesRequest request:
                    nextFuture =
                            sendCapabilityResponse(request)
                                    .transform(
                                            unused -> {
                                                if (TakUtils.isBleCsTakEnabled(mInjector)) {
                                                    startTakServer();
                                                }
                                                return null;
                                            },
                                            mOobExecutor)
                                    .transformAsync(
                                            unused -> mOobConnection.receiveData(), mOobExecutor);
                    break;
                case ConfigurationRequestV1 request:
                    if (TakUtils.isBleCsTakEnabled(mInjector)) {
                        stopTakAdvertising();
                    }
                    OobResponderRangingSession.super.startAndKeepAliveUntilClosedExplicitly(
                            mProtocol.getConfigurations(mPeer, request));
                    nextFuture = mOobConnection.receiveData();
                    break;
                case ConfigurationRequestV3 request:
                    if (TakUtils.isBleCsTakEnabled(mInjector)) {
                        stopTakAdvertising();
                    }
                    OobResponderRangingSession.super.startAndKeepAliveUntilClosedExplicitly(
                            mProtocol.getConfigurations(mPeer, request));
                    nextFuture = mOobConnection.receiveData();
                    break;
                case StopRequest request:
                    if (TakUtils.isBleCsTakEnabled(mInjector)) {
                        stopTakServer();
                    }
                    OobResponderRangingSession.super.stopTechnologies(
                            technologyBitset(request.getTechnologiesToStop()),
                            InternalReason.REMOTE_REQUEST);
                    nextFuture = mOobConnection.receiveData();
                    break;
                case LocationUpdate update:
                    forwardPeerLocationToAdapter(update);
                    nextFuture = mOobConnection.receiveData();
                    break;
                default:
                    Log.e(TAG, "Received unexpected OOB message with id " + message.getId());
                    nextFuture = mOobConnection.receiveData();
                    break;
            }
            nextFuture.addCallback(mOobConnectionListener, mOobExecutor);
        }

        @Override
        public void onFailure(Throwable t) {
            switch (t) {
                case ConnectionClosedException e
                        when e.getReason() == ConnectionClosedException.Reason.REQUESTED -> {
                        Log.i(TAG, "No longer listening for OOB messages- OOB connection closed by"
                                + " local request");
                    if (TakUtils.isBleCsTakEnabled(mInjector)) {
                        stopTakServer();
                    }
                }
                case ConnectionClosedException e -> {
                    Log.w(TAG, "Stopping session due to unexpected OOB connection closure with "
                            + "reason " + e.getReason());
                    if (TakUtils.isBleCsTakEnabled(mInjector)) {
                        stopTakServer();
                    }
                    stop(InternalReason.NO_PEERS_FOUND);
                }
                default -> {
                    Log.e(TAG, "Stopping session due to OOB connection failure " + t);
                    if (TakUtils.isBleCsTakEnabled(mInjector)) {
                        stopTakServer();
                    }
                    stop(InternalReason.INTERNAL_ERROR);
                }
            }
        }
    }

    private FluentFuture<Void> sendCapabilityResponse(CapabilitiesRequest request) {
        return mOobConnection.sendData(mProtocol.getCapabilitiesResponse(request).toBytes());
    }

    @Override
    protected void reportLocalLocationChanged(
            @NonNull RangingDevice peerDevice, @NonNull LocationUpdate update) {
        if (mPeer != null
                && mPeer.getRangingDevice().equals(peerDevice)
                && mOobConnection != null) {
            Log.v(TAG, "Responder sending LocationUpdate over OOB to peer " + peerDevice);
            mOobConnection.sendData(update.toBytes());
        }
    }

    private void forwardPeerLocationToAdapter(LocationUpdate update) {
        synchronized (this) {
            for (RangingAdapter adapter : mAdapters.values()) {
                if (adapter instanceof LocationAdapter locationAdapter) {
                    if (mPeer != null
                            && locationAdapter.getPeerDevices()
                                    .contains(mPeer.getRangingDevice())) {
                        locationAdapter.handlePeerLocationUpdate(
                                mPeer.getRangingDevice(), update);
                    }
                }
            }
        }
    }

    @Override
    public void close() {
        if (TakUtils.isBleCsTakEnabled(mInjector)) {
            stopTakServer();
        }
        mOobConnection.close();
    }

    private void startTakServer() {
        synchronized (this) {
            TakServer.TakServerConfig config = mProtocol.getTakServerConfig();
            if (config != null) {
                Log.i(TAG, "Starting dynamic L2CAP TAK Server...");
                if (mTakServer == null) {
                    mTakServer =
                            new TakServer(
                                    mInjector.getContext(),
                                    mAttributionSource,
                                    mInjector,
                                    mOobExecutor,
                                    config);
                }
                mTakServer.startServer();

            } else {
                Log.i(TAG, "No L2CAP Server config. Skipping server start.");
            }
        }
    }

    private void stopTakAdvertising() {
        synchronized (this) {
            if (mTakServer != null) {
                mTakServer.stopAdvertising();
            }
        }
    }

    private void stopTakServer() {
        synchronized (this) {
            if (mTakServer != null) {
                mTakServer.stopServer();
                mTakServer = null;
            }
        }
    }
}
