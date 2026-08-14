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

import static android.ranging.oob.OobInitiatorRangingConfig.RANGING_MODE_AUTO;
import static android.ranging.oob.OobInitiatorRangingConfig.RANGING_MODE_HIGH_ACCURACY;

import static com.android.server.ranging.oob.OobUtils.fromOobMotion;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.AttributionSource;
import android.content.Context;
import android.ranging.MotionState;
import android.ranging.RangingCapabilities;
import android.ranging.RangingConfig;
import android.ranging.RangingData;
import android.ranging.RangingDevice;
import android.ranging.RangingManager;
import android.ranging.SessionConfig;
import android.ranging.SessionHandle;
import android.ranging.oob.DeviceHandle;
import android.ranging.oob.OobHandle;
import android.ranging.oob.OobInitiatorRangingConfig;
import android.util.Log;

import androidx.annotation.NonNull;

import com.android.server.ranging.RangingAdapter;
import com.android.server.ranging.RangingInjector;
import com.android.server.ranging.RangingServiceManager;
import com.android.server.ranging.RangingTechnology;
import com.android.server.ranging.blegatt.BleGattClientHelper;
import com.android.server.ranging.blegatt.BleGattUtils;
import com.android.server.ranging.blerssi.BleRssiCapabilitiesAdapter;
import com.android.server.ranging.blerssi.BleRssiConfigSelector;
import com.android.server.ranging.common.RangingUtils;
import com.android.server.ranging.common.RangingUtils.InternalReason;
import com.android.server.ranging.cs.CsCapabilitiesAdapter;
import com.android.server.ranging.cs.CsConfigSelector;
import com.android.server.ranging.engine.RangingEngine;
import com.android.server.ranging.engine.RangingEngine.EngineListener;
import com.android.server.ranging.engine.StaticRangingEngine;
import com.android.server.ranging.engine.UwbBreakBeforeMakeEngine;
import com.android.server.ranging.engine.UwbMakeBeforeBreakEngine;
import com.android.server.ranging.location.LocationAdapter;
import com.android.server.ranging.oob.OobController.ConnectionClosedException;
import com.android.server.ranging.oob.OobController.OobConnection;
import com.android.server.ranging.oob.OobInitiatorProtocol;
import com.android.server.ranging.oob.OobInitiatorProtocol.PeerCapabilities;
import com.android.server.ranging.oob.packets.BleCsCapabilitiesV4;
import com.android.server.ranging.oob.packets.Capabilities;
import com.android.server.ranging.oob.packets.Configuration;
import com.android.server.ranging.oob.packets.LocationUpdate;
import com.android.server.ranging.oob.packets.MotionIndicator;
import com.android.server.ranging.oob.packets.MotionNotification;
import com.android.server.ranging.oob.packets.OobMessage;
import com.android.server.ranging.oob.packets.Technology;
import com.android.server.ranging.oob.packets.TechnologyTransitioning;
import com.android.server.ranging.rtt.RttConfigSelector;
import com.android.server.ranging.rtt.RttStationConfigSelector;
import com.android.server.ranging.session.ConfigurationManager.ConfigSelectionException;
import com.android.server.ranging.session.ConfigurationManager.TechnologyConfig;
import com.android.server.ranging.session.Peer.PeerInfo;
import com.android.server.ranging.uwb.UwbConfigSelector;
import com.android.server.ranging.wifipd.WifiPdConfigSelector;

import com.google.common.collect.ImmutableSet;
import com.google.common.util.concurrent.FluentFuture;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListeningExecutorService;
import com.google.common.util.concurrent.SettableFuture;

import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.stream.Collectors;

public class OobInitiatorRangingSession extends BaseRangingSession implements RangingSession {
    private static final String TAG = OobInitiatorRangingSession.class.getSimpleName();

    private static final long MESSAGE_TIMEOUT_MS = 10000;

    private final ScheduledExecutorService mOobExecutor;
    private final ConcurrentHashMap<RangingDevice, OobPeer> mPeers;

    private OobInitiatorRangingConfig mConfig;
    private ConfigurationManager mConfigManager;
    private OobInitiatorProtocol mProtocol;

    private class OobPeer implements AutoCloseable, EngineListener {
        final RangingDevice mDevice;
        final OobConnection mConnection;
        final SettableFuture<Void> mOobCompleted;
        private BleGattClientHelper mBleGattClientHelper;
        private BluetoothDevice mConnectedBluetoothDevice;

        /**
         * <b>Invariant</b>: Non-null after
         * {@link OobPeer#createRangingEngine(PeerInfo, Map)}
         */
        RangingEngine mEngine;
        PeerInfo mInfo;
        private boolean mContinuousListenerStarted = false;

        OobPeer(OobConnection connection) {
            mDevice = connection.getHandle().getRangingDevice();
            mConnection = connection;
            mOobCompleted = SettableFuture.create();
            mConnection.registerAsyncMessageListener(this::onOobMessageReceived);
        }

        private boolean onOobMessageReceived(byte[] data) {
            try {
                // Only handle async message here. Pass the rest OOB messages to controller.
                OobMessage message = OobMessage.fromBytes(data);
                if (message instanceof MotionNotification) {
                    MotionNotification motionNotification = (MotionNotification) message;
                    reportPeerMotion(
                            mDevice,
                            new MotionState(fromOobMotion(motionNotification.getMotion())));
                    return true;
                }
            } catch (Exception e) {
                // If parsing fails, pass the raw data to the controller.
                Log.w(TAG, "Failed to parse OOB message", e);
            }
            return false;
        }

        public void createRangingEngine(
                @NonNull PeerInfo info,
                Map<Technology, Capabilities> capabilities
        ) {
            mInfo = info;
            if (mConfig.getRangingMode() == RANGING_MODE_AUTO
                    && info.getSupportedTransitioning() != null
                    && capabilities.size() >= 2 && capabilities.containsKey(Technology.Uwb)
            ) {
                RangingTechnology alternate = mInjector.getTechnologyRanking().stream()
                        .filter(technology -> technology != RangingTechnology.UWB
                                && capabilities.containsKey(
                                Technology.fromByte(technology.toByte())))
                        .findFirst()
                        .get();

                mEngine = switch (info.getSupportedTransitioning()) {
                    case TechnologyTransitioning.MakeBeforeBreak unused -> {
                        Log.i(TAG, "Using make-before-break transitioning UWB <-> " + alternate);
                        yield new UwbMakeBeforeBreakEngine(
                                RangingTechnology.fromByte(alternate.toByte()), this,
                                mOobExecutor, mInjector);
                    }
                    case TechnologyTransitioning.NotSupported unused -> {
                        Log.i(TAG, "Using break-before-make transitioning UWB <-> " + alternate);
                        yield new UwbBreakBeforeMakeEngine(
                                RangingTechnology.fromByte(alternate.toByte()), this,
                                mOobExecutor, mInjector);
                    }
                    case TechnologyTransitioning.Reserved other -> throw new IllegalStateException(
                            "Unexpected technology transitioning " + other);
                };
            } else {
                mEngine = new StaticRangingEngine(capabilities.keySet(), mConfig, mInjector);
            }
        }

        @Override
        public synchronized void startTechnologies(Set<RangingTechnology> technologies) {
            ImmutableSet<TechnologyConfig> local;
            ImmutableSet<Configuration> remote;
            try {
                mConfigManager.configureForNewSession(technologies);
                local =
                        mConfigManager.getLocalConfigs(
                                technologies.stream()
                                        .collect(
                                                Collectors.toMap(
                                                        Function.identity(),
                                                        unused -> Set.of(mDevice))));
                remote = mConfigManager.getRemoteConfigs(mDevice, technologies);
            } catch (ConfigSelectionException e) {
                Log.w(TAG, "RangingEngine wanted " + technologies + " on " + mDevice + " but we "
                        + "failed to agree on a configuration");
                return;
            }
            OobMessage request = mProtocol.getConfigurationRequest(
                    mDevice, remote, MotionIndicator.Supported);
            Log.v(TAG, "Sending " + request);
            var unused = mConnection.sendData(request.toBytes())
                    .transform(unused1 -> {
                        OobInitiatorRangingSession.super.start(local);
                        return null;
                    }, mOobExecutor);
        }

        @Override
        public synchronized void stopTechnologies(
                Set<RangingTechnology> technologies, @InternalReason int reason
        ) {
            var unused = sendStopRangingMessage(this, technologies)
                    .transform(unused1 -> {
                        OobInitiatorRangingSession.super.stopTechnologies(technologies, reason);
                        return null;
                    }, mOobExecutor);
        }

        @Override
        public synchronized void stopSession() {
            stop(Set.of(this), InternalReason.ENGINE_REQUEST);
        }

        @Override
        public void close() {
            if (mBleGattClientHelper != null) {
                mBleGattClientHelper.close();
                mBleGattClientHelper = null;
            }
            mConnection.close();
            mOobCompleted.setException(new ConnectionClosedException(
                    ConnectionClosedException.Reason.REQUESTED));
        }
    }

    public OobInitiatorRangingSession(
            @NonNull AttributionSource attributionSource, @NonNull SessionHandle sessionHandle,
            @NonNull RangingInjector injector, @NonNull SessionConfig sessionConfig,
            @NonNull RangingConfig rangingConfig,
            @NonNull RangingServiceManager.SessionListener listener,
            @NonNull ListeningExecutorService adapterExecutor,
            @NonNull ScheduledExecutorService oobExecutor
    ) {
        super(attributionSource, sessionHandle, injector, sessionConfig, rangingConfig,
                listener, adapterExecutor);
        mOobExecutor = oobExecutor;
        mPeers = new ConcurrentHashMap<>();
    }

    @Override
    public void start(@NonNull RangingConfig rangingConfig) {
        if (!(rangingConfig instanceof OobInitiatorRangingConfig config)) {
            Log.e(TAG, "Unexpected configuration object for oob initiator session "
                    + rangingConfig.getClass());
            mSessionListener.onSessionClosed(InternalReason.INTERNAL_ERROR);
            return;
        }

        for (DeviceHandle deviceHandle : config.getDeviceHandles()) {
            OobHandle handle = new OobHandle(mSessionHandle, deviceHandle.getRangingDevice());
            mPeers.put(
                    deviceHandle.getRangingDevice(),
                    new OobPeer(mInjector.getOobController().createConnection(handle)));
        }

        mConfig = config;
        mConfigManager = new ConfigurationManager(
                mSessionHandle, mSessionConfig, config, mInjector);
        mProtocol = new OobInitiatorProtocol(mInjector);

        earlyConnectBleGattOnDemand()
                .transformAsync(unused -> sendCapabilityRequest(), mOobExecutor)
                .transformAsync(this::connectBleGattOnDemand, mOobExecutor)
                .transformAsync(this::startTakOnDemand, mOobExecutor)
                .transformAsync(this::sendConfigurationRequest, mOobExecutor)
                .addCallback(
                        new FutureCallback<>() {
                            @Override
                            public void onSuccess(ImmutableSet<TechnologyConfig> localConfigs) {
                                // TODO: Send start ranging message to peers who don't have all
                                // active
                                //  technologies in their start ranging list

                                // Start engine before calling session start to ensure the necessary
                                // initialization completed to interact with technology changes.
                                boolean shouldLiveUntilClosedExplicitly = false;
                                for (OobPeer peer : mPeers.values()) {
                                    peer.mEngine.start(localConfigs);
                                    startContinuousOobListener(peer);
                                    if (peer.mEngine instanceof UwbMakeBeforeBreakEngine) {
                                        shouldLiveUntilClosedExplicitly = true;
                                    }
                                }
                                if (shouldLiveUntilClosedExplicitly) {
                                    OobInitiatorRangingSession.super
                                            .startAndKeepAliveUntilClosedExplicitly(localConfigs);
                                } else {
                                    OobInitiatorRangingSession.super.start(localConfigs);
                                }
                            }

                            @Override
                            public void onFailure(@NonNull Throwable t) {
                                Log.w(TAG, "Oob failed: ", t);
                                switch (t) {
                                    case ConfigSelectionException e ->
                                            mSessionListener.onSessionClosed(e.getReason());
                                    case ConnectionClosedException unused ->
                                            mSessionListener.onSessionClosed(
                                                    InternalReason.NO_PEERS_FOUND);
                                    case TimeoutException unused ->
                                            mSessionListener.onSessionClosed(
                                                    InternalReason.NO_PEERS_FOUND);
                                    default ->
                                            mSessionListener.onSessionClosed(
                                                    InternalReason.INTERNAL_ERROR);
                                }
                            }
                        },
                        mOobExecutor);
    }

    @Override
    public void stop() {
        stop(mPeers.values(), InternalReason.LOCAL_REQUEST);
    }

    private void stop(Collection<OobPeer> peers, @InternalReason int reason) {
        Log.v(TAG, "Sending stop requests to " + peers.stream().map(p -> p.mDevice).toList());

        // Only send stop request to peers that responded to our capabilities request.
        List<FluentFuture<Void>> pendingSends = peers.stream()
                .map(peer -> sendStopRangingMessage(peer, getTechnologiesUsedByPeer(peer.mDevice)))
                .collect(Collectors.toList());
        var unused = Futures.whenAllComplete(pendingSends)
                .run(() -> OobInitiatorRangingSession.super.stop(reason), mOobExecutor);
    }

    @Override
    public PeerInfo getPeerInfo(RangingDevice peer) {
        return mPeers.get(peer).mInfo;
    }

    private FluentFuture<Map<RangingDevice, byte[]>> sendCapabilityRequest() {
        EnumSet<RangingTechnology> technologies = getTechnologiesToRequest();
        if (technologies.isEmpty()) {
            return FluentFuture.from(Futures.immediateFailedFuture(new ConfigSelectionException(
                    "No technologies to request", InternalReason.UNSUPPORTED)));
        }
        byte[] request = mProtocol.getCapabilitiesRequest(technologies);

        Map<RangingDevice, FluentFuture<byte[]>> pendingResponses = new HashMap<>();
        mPeers.forEach((handle, peer) -> pendingResponses.put(
                handle,
                peer.mConnection
                        .sendData(request)
                        .transformAsync((unused) -> peer.mConnection.receiveData(), mOobExecutor)
                        .withTimeout(MESSAGE_TIMEOUT_MS, TimeUnit.MILLISECONDS, mOobExecutor)));

        return FluentFuture.from(
                Futures.whenAllComplete(pendingResponses.values())
                        .call(() -> handleFailedFutures(pendingResponses), mOobExecutor));
    }

    /**
     * Initializes BleGattClientHelper and calls connectGatt early if the device is already
     * connected. This guarantees we register GATT onServiceChanged callback before the service
     * registration on responder side, preventing missed service update notification.
     *
     * <p>Guarded by the rangingBleCsTakBugFixUpdates26Q4 flag.
     */
    private FluentFuture<Void> earlyConnectBleGattOnDemand() {
        if (!RangingInjector.isFlagEnabled("rangingBleCsTakBugFixUpdates26Q4")) {
            return FluentFuture.from(Futures.immediateFuture(null));
        }

        if (!getTechnologiesToRequest().contains(RangingTechnology.CS)) {
            return FluentFuture.from(Futures.immediateFuture(null));
        }

        BluetoothManager bluetoothManager =
                mInjector.getContext().getSystemService(BluetoothManager.class);
        if (bluetoothManager == null || bluetoothManager.getAdapter() == null) {
            return FluentFuture.from(Futures.immediateFuture(null));
        }

        List<FluentFuture<Void>> connectionFutures = new java.util.ArrayList<>();

        mPeers.forEach(
                (device, peer) -> {
                    BluetoothDevice providedDevice =
                            BleGattUtils.getUserProvidedBluetoothDevice(mConfig, device);
                    if (providedDevice == null) {
                        return; // Cannot connect early without a known device
                    }

                    // Only connect early if it's already GATT connected and not bonded
                    if ((bluetoothManager.getConnectionState(providedDevice, BluetoothProfile.GATT)
                                    == BluetoothProfile.STATE_CONNECTED)
                            && providedDevice.getBondState() != BluetoothDevice.BOND_BONDED) {
                        Log.i(TAG, "Early initializing GATT client for peer " + device);
                        peer.mBleGattClientHelper =
                                new BleGattClientHelper(
                                        mInjector.getContext(),
                                        mAttributionSource,
                                        mInjector,
                                        mOobExecutor);

                        FluentFuture<Void> connectionFuture =
                                FluentFuture.from(peer.mBleGattClientHelper.connect(providedDevice))
                                        .transform(connectedDevice -> (Void) null, mOobExecutor)
                                        .catching(
                                                Throwable.class,
                                                ex -> {
                                                    Log.e(
                                                            TAG,
                                                            "Failed early GATT for peer: " + device,
                                                            ex);
                                                    return null;
                                                },
                                                mOobExecutor);
                        connectionFutures.add(connectionFuture);
                    }
                });

        return FluentFuture.from(
                Futures.whenAllComplete(connectionFutures).call(() -> null, mOobExecutor));
    }

    // Function is a NoOp if Bugfix 26Q4 flag is off
    private FluentFuture<Map<RangingDevice, byte[]>> connectBleGattOnDemand(
            Map<RangingDevice, byte[]> responses) {
        if (!RangingInjector.isFlagEnabled("rangingBleCsTakBugFixUpdates26Q4")) {
            return FluentFuture.from(Futures.immediateFuture(responses));
        }

        if (!getTechnologiesToRequest().contains(RangingTechnology.CS)) {
            Log.i(TAG, "BLE CS is not requested. Skipping GATT connection.");
            return FluentFuture.from(Futures.immediateFuture(responses));
        }

        Map<RangingDevice, FluentFuture<byte[]>> processedResponses = new HashMap<>();

        responses.forEach(
                (device, responseData) -> {
                    OobPeer peer = mPeers.get(device);
                    if (peer == null) {
                        processedResponses.put(
                                device, FluentFuture.from(Futures.immediateFuture(responseData)));
                        return;
                    }

                    PeerCapabilities capabilities =
                            mProtocol.getCapabilitiesFromResponse(device, responseData);

                    // Safely extract csCapabilities in case capabilities is null
                    Capabilities csCapabilities =
                            capabilities != null
                                    ? capabilities.byTechnology().get(Technology.BleCs)
                                    : null;

                    // Skip if peer is not capable of CS
                    if (csCapabilities == null) {
                        Log.i(TAG, "Peer " + device + " isn't capable of CS. Skipping GATT.");
                        processedResponses.put(
                                device, FluentFuture.from(Futures.immediateFuture(responseData)));
                        return;
                    }

                    // Skip if OOB version doesn't support GATT
                    if (!(csCapabilities instanceof BleCsCapabilitiesV4 csV4)) {
                        Log.i(
                                TAG,
                                "Peer " + device + " OOB version doesn't support GATT. Skipping.");
                        processedResponses.put(
                                device, FluentFuture.from(Futures.immediateFuture(responseData)));
                        return;
                    }

                    String peripheralAddress = RangingUtils.macAddressToString(csV4.getAddress());
                    UUID serviceUuid = BleGattUtils.bytesToUuid(csV4.getGattServiceUuid());

                    if (serviceUuid == null) {
                        Log.i(TAG, "No service UUID provided. Skipping GATT.");
                        processedResponses.put(
                                device, FluentFuture.from(Futures.immediateFuture(responseData)));
                        return;
                    }

                    // Query caller provided BluetoothDevice
                    BluetoothManager bluetoothManager =
                            mInjector.getContext().getSystemService(BluetoothManager.class);
                    BluetoothAdapter bluetoothAdapter =
                            bluetoothManager != null ? bluetoothManager.getAdapter() : null;

                    if (bluetoothAdapter == null) {
                        Log.i(TAG, "Bluetooth not available. Skipping GATT");
                        processedResponses.put(
                                device, FluentFuture.from(Futures.immediateFuture(responseData)));
                        return;
                    }

                    BluetoothDevice userProvidedDevice =
                            BleGattUtils.getUserProvidedBluetoothDevice(mConfig, device);

                    BluetoothDevice peripheralProvidedDevice = null;
                    if (peripheralAddress != null) {
                        try {
                            peripheralProvidedDevice =
                                    bluetoothAdapter.getRemoteDevice(peripheralAddress);
                        } catch (IllegalArgumentException e) {
                            Log.w(TAG, "Malformed peripheral MAC address: " + peripheralAddress, e);
                        }
                    }

                    BluetoothDevice providedBluetoothDevice =
                            (userProvidedDevice != null)
                                    ? userProvidedDevice
                                    : peripheralProvidedDevice;

                    // Skipping TAK workflow for existing use cases
                    if (providedBluetoothDevice != null
                            && bluetoothManager.getConnectionState(
                                            providedBluetoothDevice, BluetoothProfile.GATT)
                                    == BluetoothProfile.STATE_CONNECTED
                            && providedBluetoothDevice.getBondState()
                                    == BluetoothDevice.BOND_BONDED) {
                        Log.i(TAG, "Already bonded and GATT connected. Skipping TAK workflow.");
                        processedResponses.put(
                                device, FluentFuture.from(Futures.immediateFuture(responseData)));
                        return;
                    }

                    Log.i(TAG, "Initiating GATT connection for peer " + device);

                    if (peer.mBleGattClientHelper == null) {
                        peer.mBleGattClientHelper =
                                new BleGattClientHelper(
                                        mInjector.getContext(),
                                        mAttributionSource,
                                        mInjector,
                                        mOobExecutor);
                    }

                    peer.mBleGattClientHelper.setTakParameters(
                            serviceUuid,
                            BleGattUtils.bytesToUuid(csV4.getGattCharacteristicUuid()),
                            csV4.getTakSupported(),
                            csV4.getGattInitiatorAuthToken(),
                            csV4.getTakKey());

                    FluentFuture<byte[]> connectionFuture =
                            FluentFuture.from(
                                            peer.mBleGattClientHelper.connect(
                                                    providedBluetoothDevice))
                                    .transform(
                                            connectedDevice -> {
                                                Log.i(TAG, "GATT connected for peer: " + device);
                                                if (connectedDevice != null) {
                                                    peer.mConnectedBluetoothDevice =
                                                            connectedDevice;
                                                }
                                                return responseData;
                                            },
                                            mOobExecutor)
                                    .catching(
                                            Throwable.class,
                                            ex -> {
                                                Log.e(TAG, "GATT failed for peer: " + device, ex);
                                                return responseData;
                                            },
                                            mOobExecutor);

                    processedResponses.put(device, connectionFuture);
                });

        return FluentFuture.from(
                Futures.whenAllComplete(processedResponses.values())
                        .call(() -> handleFailedFutures(processedResponses), mOobExecutor));
    }

    // Function is a NoOp if Bugfix 26Q4 flag is off
    private FluentFuture<Map<RangingDevice, byte[]>> startTakOnDemand(
            Map<RangingDevice, byte[]> responses) {
        if (!RangingInjector.isFlagEnabled("rangingBleCsTakBugFixUpdates26Q4")) {
            return FluentFuture.from(Futures.immediateFuture(responses));
        }

        if (!getTechnologiesToRequest().contains(RangingTechnology.CS)) {
            Log.i(TAG, "BLE CS is not requested. Skipping TAK.");
            return FluentFuture.from(Futures.immediateFuture(responses));
        }

        Map<RangingDevice, FluentFuture<byte[]>> processedResponses = new HashMap<>();

        responses.forEach(
                (device, responseData) -> {
                    OobPeer peer = mPeers.get(device);
                    if (peer == null) {
                        processedResponses.put(
                                device, FluentFuture.from(Futures.immediateFuture(responseData)));
                        return;
                    }

                    if (peer.mBleGattClientHelper == null) {
                        Log.i(TAG, "startTakOnDemand: Null GATT client, skipping TAK.");
                        processedResponses.put(
                                device, FluentFuture.from(Futures.immediateFuture(responseData)));
                        return;
                    }

                    Log.i(TAG, "Initiating TAK auth for peer " + device);
                    FluentFuture<byte[]> takFuture =
                            FluentFuture.from(peer.mBleGattClientHelper.startTak())
                                    .transform(
                                            unused -> {
                                                Log.i(TAG, "TAK auth completed");
                                                return responseData;
                                            },
                                            mOobExecutor)
                                    .catching(
                                            Throwable.class,
                                            ex -> {
                                                Log.e(TAG, "Failed to establish TAK", ex);
                                                return responseData;
                                            },
                                            mOobExecutor);

                    processedResponses.put(device, takFuture);
                });

        return FluentFuture.from(
                Futures.whenAllComplete(processedResponses.values())
                        .call(() -> handleFailedFutures(processedResponses), mOobExecutor));
    }

    private FluentFuture<ImmutableSet<TechnologyConfig>> sendConfigurationRequest(
            Map<RangingDevice, byte[]> responses
    ) throws ConfigSelectionException {
        for (RangingDevice peer : responses.keySet()) {
            PeerCapabilities capabilities =
                    mProtocol.getCapabilitiesFromResponse(peer, responses.get(peer));
            PeerInfo info = capabilities.info();
            capabilities = filterPeerBtCapabilities(peer, capabilities);
            mConfigManager.addPeerCapabilities(
                    peer, capabilities.byTechnology(), info.getDeviceType());
            mPeers.get(peer).createRangingEngine(info, capabilities.byTechnology());
        }

        Map<RangingTechnology, Set<RangingDevice>> peersByTechnology =
                new EnumMap<>(RangingTechnology.class);
        Map<RangingDevice, FluentFuture<Void>> pendingSends = new HashMap<>(mPeers.size());
        for (RangingDevice peerDevice : mPeers.keySet()) {
            OobPeer peer = mPeers.get(peerDevice);
            Set<RangingTechnology> starting = peer.mEngine.getTechnologiesToStart();

            mConfigManager.configureForNewSession(starting);
            OobMessage request =
                    mProtocol.getConfigurationRequest(
                            peerDevice,
                            mConfigManager.getRemoteConfigs(peerDevice, starting),
                            MotionIndicator.Supported); // TODO: Read the configuration instead of
            // hard-code
            pendingSends.put(
                    peerDevice,
                    peer.mConnection
                            .sendData(request.toBytes())
                            .transformAsync(
                                    unused -> {
                                        peer.mOobCompleted.set(null);
                                        return Futures.immediateFuture(null);
                                    },
                                    mOobExecutor));

            starting.forEach(technology -> peersByTechnology
                    .computeIfAbsent(technology, unused -> new HashSet<>())
                    .add(peerDevice));
        }

        return FluentFuture.from(
                Futures.whenAllComplete(pendingSends.values())
                        .call(() -> {
                            handleFailedFutures(pendingSends);
                            return mConfigManager.getLocalConfigs(peersByTechnology);
                        }, mOobExecutor));
    }

    // Remove BleCsCapabilities for devices that are not bonded or connected.
    private PeerCapabilities filterPeerBtCapabilities(
            RangingDevice peer, PeerCapabilities capabilities) {
        Map<Technology, Capabilities> filteredCapabilities = new HashMap<>(
                capabilities.byTechnology());

        BluetoothManager bluetoothManager =
                (BluetoothManager)
                        mInjector.getContext().getSystemService(Context.BLUETOOTH_SERVICE);

        OobPeer oobPeer = mPeers.get(peer);
        // Nullable user provided BluetoothDevice through DeviceHandle
        BluetoothDevice userBluetoothDevice =
                mConfig.getDeviceHandles().stream()
                        .filter(
                                dh -> {
                                    return dh.getRangingDevice().equals(peer);
                                })
                        .findFirst()
                        .map(DeviceHandle::getBluetoothDevice)
                        .orElse(null);
        // Nullable dynamically connected BluetoothDevice for CS only
        BluetoothDevice connectedBluetoothDevice =
                oobPeer != null ? oobPeer.mConnectedBluetoothDevice : null;

        if (filteredCapabilities.containsKey(Technology.BleCs)) {
            filteredCapabilities =
                    CsCapabilitiesAdapter.filterPeerCsCapabilities(
                            filteredCapabilities,
                            peer,
                            userBluetoothDevice,
                            connectedBluetoothDevice,
                            bluetoothManager,
                            mInjector);
        }

        if (filteredCapabilities.containsKey(Technology.BleRssi)) {
            filteredCapabilities =
                    BleRssiCapabilitiesAdapter.filterPeerBleRssiCapabilities(
                            filteredCapabilities,
                            peer,
                            userBluetoothDevice,
                            bluetoothManager,
                            mInjector);
        }

        return new PeerCapabilities(capabilities.info(), filteredCapabilities);
    }

    private FluentFuture<Void> sendStopRangingMessage(
            OobPeer peer, Set<RangingTechnology> technologies
    ) {
        FluentFuture<Void> pendingSend = FluentFuture.from(peer.mOobCompleted)
                .transformAsync(unused -> {
                    byte[] request = mProtocol.getStopRequest(peer.mDevice, technologies);
                    return peer.mConnection.sendData(request);
                }, mOobExecutor);

        pendingSend.addCallback(new FutureCallback<>() {
            @Override
            public void onSuccess(Void unused) {
                Log.i(TAG, "Sent stop request to " + peer.mDevice);
            }

            @Override
            public void onFailure(Throwable t) {
                Log.w(TAG, "Failed to send stop request to " + peer.mDevice + ": " + t);
            }
        }, mOobExecutor);

        return pendingSend;
    }

    private EnumSet<RangingTechnology> getTechnologiesToRequest() {
        Log.v(TAG, "Capabilities: " + mInjector.getCapabilitiesProvider().getCapabilities());

        List<RangingTechnology> technologyRanking = mInjector.getTechnologyRanking();
        if (mConfig.getRangingMode() == RANGING_MODE_HIGH_ACCURACY
                && shouldRequest(technologyRanking.getFirst())
        ) {
            return EnumSet.of(technologyRanking.getFirst());
        } else {
            return technologyRanking.stream()
                    .filter(this::shouldRequest)
                    .collect(Collectors.toCollection(
                            () -> EnumSet.noneOf(RangingTechnology.class)));
        }
    }

    private boolean shouldRequest(RangingTechnology technology) {
        Set<Integer> technologyFilter = mConfig.getRangingTechnologyFilter();
        if (!technologyFilter.isEmpty() && !technologyFilter.contains(technology.getValue())) {
            return false;
        }

        RangingCapabilities capabilities = mInjector.getCapabilitiesProvider().getCapabilities();

        return switch (technology) {
            case RangingTechnology.UWB, RangingTechnology.UWB_4AB_NB_MMS ->
                    UwbConfigSelector.isCapableOfConfig(
                            mSessionConfig, mConfig, capabilities.getUwbCapabilities());
            case RangingTechnology.CS ->
                    CsConfigSelector.isCapableOfConfig(mConfig, capabilities.getCsCapabilities());
            case RangingTechnology.RTT ->
                    RttConfigSelector.isCapableOfConfig(
                            mConfig, capabilities.getRttRangingCapabilities());
            case RangingTechnology.RSSI ->
                    BleRssiConfigSelector.isCapableOfConfig(
                            mConfig, capabilities.isTechnologyEnabled(RangingManager.BLE_RSSI));
            case RangingTechnology.RTT_STATION ->
                    RttStationConfigSelector.isCapableOfConfig(
                            mConfig, capabilities.getRttStationRangingCapabilities());
            case RangingTechnology.WIFI_PD ->
                    WifiPdConfigSelector.isCapableOfConfig(
                            mConfig, capabilities.getWifiPdRangingCapabilities());
            case RangingTechnology.LOCATION ->
                    capabilities.isTechnologyEnabled(RangingManager.LOCATION);
        };
    }

    private <T> Map<RangingDevice, T> handleFailedFutures(
            Map<RangingDevice, FluentFuture<T>> futures
    ) {
        Map<RangingDevice, T> unwrapped = new HashMap<>(futures.size());
        for (RangingDevice peer : futures.keySet()) {
            try {
                unwrapped.put(peer, futures.get(peer).get());
            } catch (Exception e) {
                Log.w(TAG, "Peer " + peer + " dropped from ongoing OOB", e);
                mPeers.remove(peer).close();
            }
        }
        if (mPeers.isEmpty()) {
            throw new IllegalStateException("All peers dropped from OOB");
        }
        return unwrapped;
    }

    @Override
    protected void onTechnologyStarted(
            @NonNull RangingTechnology technology, @NonNull Set<RangingDevice> peerDevices
    ) {
        peerDevices.forEach(peerDevice -> {
            OobPeer peer = mPeers.get(peerDevice);
            if (peer != null) {
                peer.mEngine.onTechnologyStarted(technology);
            }
        });
        super.onTechnologyStarted(technology, peerDevices);
    }

    @Override
    protected void onTechnologyStopped(
            @NonNull RangingTechnology technology, @NonNull Set<RangingDevice> peerDevices,
            @InternalReason int reason
    ) {
        peerDevices.forEach(peerDevice -> {
            OobPeer peer = mPeers.get(peerDevice);
            if (peer != null) {
                peer.mEngine.onTechnologyStopped(technology, reason);
            }
        });
        super.onTechnologyStopped(technology, peerDevices, reason);
    }

    @Override
    protected void onResults(@NonNull RangingDevice peerDevice, @NonNull RangingData data) {
        synchronized (mPeers) {
            OobPeer peer = mPeers.get(peerDevice);
            if (peer != null) {
                peer.mEngine.onData(data);
            }
        }
        super.onResults(peerDevice, data);
    }

    @Override
    protected void reportPeerMotion(
            @NonNull RangingDevice peer, @NonNull MotionState motion) {
        super.reportPeerMotion(peer, motion);
        mSessionListener.onMotionReceived(peer, motion);
    }

    @Override
    protected void reportLocalLocationChanged(
            @NonNull RangingDevice peerDevice, @NonNull LocationUpdate update) {
        synchronized (mPeers) {
            OobPeer peer = mPeers.get(peerDevice);
            if (peer != null && peer.mConnection != null) {
                Log.v(TAG, "Initiator sending LocationUpdate over OOB to peer " + peerDevice);
                peer.mConnection.sendData(update.toBytes());
            }
        }
    }

    private final void startContinuousOobListener(OobPeer peer) {
        if (peer.mContinuousListenerStarted) {
            Log.v(TAG, "Continuous listener already started for peer " + peer.mDevice);
            return;
        }
        peer.mContinuousListenerStarted = true;
        startContinuousOobListenerInternal(peer);
    }

    private final void startContinuousOobListenerInternal(OobPeer peer) {
        if (peer.mConnection == null) {
            return;
        }
        peer.mConnection.receiveData().addCallback(new FutureCallback<byte[]>() {
            @Override
            public void onSuccess(byte[] data) {
                OobMessage message;
                try {
                    message = OobMessage.fromBytes(data);
                } catch (Exception e) {
                    Log.e(TAG, "Error parsing dynamic OOB message", e);
                    startContinuousOobListenerInternal(peer);
                    return;
                }

                Log.v(TAG, "Initiator received dynamic OOB message: " + message);
                if (message instanceof LocationUpdate update) {
                    forwardPeerLocationToAdapter(peer.mDevice, update);
                }
                // Yield to listen again
                startContinuousOobListenerInternal(peer);
            }

            @Override
            public void onFailure(@NonNull Throwable t) {
                Log.w(TAG, "Continuous OOB listener failed for peer", t);
                synchronized (OobInitiatorRangingSession.this) {
                    if (t instanceof ConnectionClosedException e) {
                        if (e.getReason() == ConnectionClosedException.Reason.REQUESTED) {
                            Log.i(TAG, "No longer listening for OOB messages - "
                                    + "OOB connection closed by local request");
                        } else {
                            Log.w(TAG, "Stopping session due to unexpected OOB connection closure "
                                    + "with reason " + e.getReason());
                            OobInitiatorRangingSession.super.stop(InternalReason.NO_PEERS_FOUND);
                        }
                    } else {
                        Log.e(TAG, "Stopping session due to OOB connection failure " + t);
                        OobInitiatorRangingSession.super.stop(InternalReason.INTERNAL_ERROR);
                    }
                }
            }
        }, mOobExecutor);
    }

    private void forwardPeerLocationToAdapter(RangingDevice peerDevice, LocationUpdate update) {
        synchronized (this) {
            for (RangingAdapter adapter : mAdapters.values()) {
                if (adapter instanceof LocationAdapter locationAdapter) {
                    if (locationAdapter.getPeerDevices().contains(peerDevice)) {
                        locationAdapter.handlePeerLocationUpdate(peerDevice, update);
                    }
                }
            }
        }
    }

    @Override
    public void close() {
        mPeers.values().forEach(OobPeer::close);
        mPeers.clear();
    }
}
