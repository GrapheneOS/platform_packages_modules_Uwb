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

package com.google.snippet.ranging;

import android.app.UiAutomation;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.ranging.DlTdoaMeasurement;
import android.ranging.DlTdoaMeasurement.AnchorLocation;
import android.ranging.DlTdoaMeasurement.FloorElevation;
import android.ranging.DlTdoaMeasurement.RelativeLocation;
import android.ranging.DlTdoaMeasurement.Wgs84Location;
import android.ranging.DlTdoaMeasurement.ZElementExtension;
import android.ranging.MotionState;
import android.ranging.RangingCapabilities;
import android.ranging.RangingData;
import android.ranging.RangingDevice;
import android.ranging.RangingManager;
import android.ranging.RangingMeasurement;
import android.ranging.RangingPreference;
import android.ranging.RangingSession;
import android.ranging.oob.TransportHandle;
import android.ranging.raw.RawResponderRangingConfig;
import android.ranging.uwb.UwbRangingCapabilities;
import android.ranging.wifi.pd.WifiPdRangingCapabilities;
import android.util.Log;
import android.util.Range;

import androidx.annotation.NonNull;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.mobly.snippet.Snippet;
import com.google.android.mobly.snippet.event.EventCache;
import com.google.android.mobly.snippet.event.SnippetEvent;
import com.google.android.mobly.snippet.rpc.AsyncRpc;
import com.google.android.mobly.snippet.rpc.Rpc;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

public class RangingSnippet implements Snippet {
    private static final String TAG = "GenericRangingSnippet";

    // workaround: stub value for NaN and Infinite in Bundle and JSON
    private static final String NOT_A_FINITE_VALUE = "not_a_finite_value";

    private static final String LISTENER_CALLBACK_ID = "availabilityListenerCallbackId";
    private static final String LISTENER_CALLBACK_KEY = "availabilityListenerIsRegistered";
    private boolean isAvailabilityListenerRegistered = false;

    private final Context mContext;
    private final RangingManager mRangingManager;
    private final Executor mExecutor = Executors.newSingleThreadExecutor();
    private final EventCache mEventCache = EventCache.getInstance();
    private final ConnectivityManager mConnectivityManager;
    private final WifiManager mWifiManager;
    private final ConcurrentMap<String, RangingSessionInfo> mSessions;
    private final ConcurrentMap<Integer, Integer> mTechnologyAvailability;
    private final AtomicReference<RangingCapabilities> mRangingCapabilities =
            new AtomicReference<>();

    public RangingSnippet() {
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mConnectivityManager = mContext.getSystemService(ConnectivityManager.class);
        mWifiManager = mContext.getSystemService(WifiManager.class);
        mRangingManager = mContext.getSystemService(RangingManager.class);

        mSessions = new ConcurrentHashMap<>();
        mTechnologyAvailability = new ConcurrentHashMap<>();
        mRangingManager.registerCapabilitiesCallback(mExecutor, new AvailabilityListener());
    }

    private void adoptShellPermission() {
        try {
            UiAutomation uia = InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation(UiAutomation.FLAG_DONT_USE_ACCESSIBILITY);
            if (uia != null) {
                uia.adoptShellPermissionIdentity();
                if (android.os.Build.VERSION.SDK_INT < 37) {
                    // On SDK < 37, destroying the UiAutomation instance releases the global
                    // accessibility connection while retaining the adopted Shell identity.
                    try {
                        Class<?> cls = Class.forName("android.app.UiAutomation");
                        Method destroyMethod = cls.getDeclaredMethod("destroy");
                        destroyMethod.invoke(uia);
                    } catch (Throwable t) {
                        Log.e(TAG, "Failed to destroy ui automation in adoptShellPermission", t);
                    }
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "Failed to adopt shell permission in adoptShellPermission", t);
            throw new RuntimeException(t);
        }
    }

    private void dropShellPermission() {
        try {
            UiAutomation uia = InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation(UiAutomation.FLAG_DONT_USE_ACCESSIBILITY);
            if (uia != null) {
                try {
                    uia.dropShellPermissionIdentity();
                } catch (Throwable t) {
                    Log.e(TAG, "Failed to drop shell permission identity", t);
                }
                if (android.os.Build.VERSION.SDK_INT >= 37) {
                    // On SDK 37+, destroying the UiAutomation instance releases both the
                    // global connection AND the adopted Shell identity, allowing the next
                    // instrumentation to safely adopt it.
                    try {
                        Class<?> cls = Class.forName("android.app.UiAutomation");
                        Method destroyMethod = cls.getDeclaredMethod("destroy");
                        destroyMethod.invoke(uia);
                    } catch (Throwable t) {
                        Log.e(TAG, "Failed to destroy ui automation in dropShellPermission", t);
                    }
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "Failed to get UiAutomation in dropShellPermission", t);
        }
    }

    private enum Event {
        OPENED,
        OPEN_FAILED,
        STARTED,
        DATA,
        DL_TDOA_MEASUREMENT,
        MOTION_RECEIVED,
        STOPPED,
        CLOSED,
        OOB_SEND_CAPABILITIES_REQUEST,
        OOB_SEND_CAPABILITIES_RESPONSE,
        OOB_SEND_SET_CONFIGURATION,
        OOB_SEND_STOP_RANGING,
        OOB_SEND_UNKNOWN,
        OOB_CLOSED
    }

    private class RangingSessionCallback implements RangingSession.Callback {

        private final String mCallbackId;

        RangingSessionCallback(String callbackId) {
            mCallbackId = callbackId;
        }

        @Override
        public void onOpened() {
            Log.d(TAG, "onOpened");
            mEventCache.postEvent(new SnippetEvent(mCallbackId, Event.OPENED.toString()));
        }

        @Override
        public void onOpenFailed(int reason) {
            Log.d(TAG, "onOpenFailed");
            mEventCache.postEvent(new SnippetEvent(mCallbackId, Event.OPEN_FAILED.toString()));
        }

        @Override
        public void onStarted(@NonNull RangingDevice peer, int technology) {
            Log.d(TAG, "onStarted");
            SnippetEvent event = new SnippetEvent(mCallbackId, Event.STARTED.toString());
            event.getData().putString("peer_id", peer.getUuid().toString());
            event.getData().putInt("technology", technology);
            mEventCache.postEvent(event);
        }

        @Override
        public void onMotionReceived(@NonNull RangingDevice rangingDevice,
                @NonNull MotionState motionState) {
            Log.d(TAG, "onMotionReceived");
            SnippetEvent event =
                    new SnippetEvent(mCallbackId, Event.MOTION_RECEIVED.toString());
            event.getData().putString("rangingDevice", rangingDevice.getUuid().toString());
            event.getData().putInt("motionState", motionState.getMotionState());
            mEventCache.postEvent(event);
        }

        @Override
        public void onResults(@NonNull RangingDevice peer, @NonNull RangingData data) {
            Log.d(TAG, "onData { peer: " + peer.getUuid()
                    + " Distance: " + data.getDistance()
                    + " Azimuth: " + data.getAzimuth()
                    + " Elevation: " + data.getElevation()
                    + " RangingTechnology: " + data.getRangingTechnology()
                    + " Timestamp: " + data.getTimestampMillis()
                    + " hasRssi: " + data.hasRssi()
                    + " getRssi: " + (data.hasRssi() ? data.getRssi() : "null")
                    + " RangingDataExtras: " + data.getRangingDataExtras()
                    + " }");
            RangingMeasurement distance = data.getDistance();
            SnippetEvent event = new SnippetEvent(mCallbackId, Event.DATA.toString());
            if (distance != null) {
                Log.d(TAG, " Distance: " + distance.getMeasurement()
                        + "  Confidence: " + distance.getConfidence());
                event.getData().putDouble("distance", distance.getMeasurement());
                event.getData().putInt("confidence", distance.getConfidence());
            }
            event.getData().putString("peer_id", peer.getUuid().toString());
            event.getData().putInt("technology", data.getRangingTechnology());
            mEventCache.postEvent(event);
        }

        @Override
        public void onStopped(@NonNull RangingDevice peer, int technology) {
            Log.d(TAG, "onStopped");
            SnippetEvent event = new SnippetEvent(mCallbackId, Event.STOPPED.toString());
            event.getData().putString("peer_id", peer.getUuid().toString());
            event.getData().putInt("technology", technology);
            mEventCache.postEvent(event);
        }

        @Override
        public void onDlTdoaResults(@NonNull RangingDevice anchor,
                @NonNull DlTdoaMeasurement measurement) {
            Log.d(TAG, "onDlTdoaResults");

            SnippetEvent event = new SnippetEvent(mCallbackId,
                    Event.DL_TDOA_MEASUREMENT.toString());

            event.getData().putString("anchor_id", anchor.getUuid().toString());
            event.getData().putByteArray(
                    "anchor_address", anchor.getDlTdoaUwbAddress().getAddressBytes());
            event.getData().putInt("measurement_version", measurement.getMeasurementVersion());
            event.getData().putInt("message_type", measurement.getMessageType());
            event.getData().putInt("message_control", measurement.getMessageControl());
            event.getData().putBoolean("is_tx_timestamp_in_common_time_base",
                    measurement.isTxTimestampInCommonTimeBase());
            event.getData().putInt("block_index", measurement.getBlockIndex());
            event.getData().putInt("round_index", measurement.getRoundIndex());
            event.getData().putInt("nlos", measurement.getNlos());

            Float aoaAzimuth = measurement.getAoaAzimuth();
            if (Float.isFinite(aoaAzimuth)) {
                event.getData().putFloat("aoa_azimuth", aoaAzimuth);
            } else {
                event.getData().putString("aoa_azimuth", NOT_A_FINITE_VALUE);
            }

            event.getData().putInt("aoa_azimuth_fom", measurement.getAoaAzimuthFom());

            Float aoaElevation = measurement.getAoaElevation();
            if (Float.isFinite(aoaElevation)) {
                event.getData().putFloat("aoa_elevation", aoaElevation);
            } else {
                event.getData().putString("aoa_elevation", NOT_A_FINITE_VALUE);
            }

            event.getData().putInt("aoa_elevation_fom", measurement.getAoaElevationFom());
            event.getData().putInt("rssi", measurement.getRssi());
            event.getData().putByteArray("tx_timestamp", measurement.getTxTimestamp());
            event.getData().putByteArray("rx_timestamp", measurement.getRxTimestamp());

            Float anchorCfo = measurement.getAnchorCfo();
            if (Float.isFinite(anchorCfo)) {
                event.getData().putFloat("anchor_cfo", anchorCfo);
            } else {
                event.getData().putString("anchor_cfo", NOT_A_FINITE_VALUE);
            }

            Float cfo = measurement.getCfo();
            if (Float.isFinite(cfo)) {
                event.getData().putFloat("cfo", cfo);
            } else {
                event.getData().putString("cfo", NOT_A_FINITE_VALUE);
            }

            event.getData().putLong("initiator_reply_time", measurement.getInitiatorReplyTime());
            event.getData().putLong("responder_reply_time", measurement.getResponderReplyTime());
            event.getData().putInt("initiator_responder_tof",
                    measurement.getInitiatorResponderTof());

            AnchorLocation anchorLocation = measurement.getAnchorLocation();
            event.getData().putBoolean("has_anchor_location", anchorLocation != null);
            if (anchorLocation != null) {
                Bundle anchorLocationBundle = new Bundle();
                event.getData().putBundle("anchor_location", anchorLocationBundle);

                anchorLocationBundle.putInt("coordinate_type", anchorLocation.getCoordinateType());
                anchorLocationBundle.putByteArray("raw_bytes", anchorLocation.getRawBytes());

                Wgs84Location wgs84Location = anchorLocation.getWgs84Location();
                anchorLocationBundle.putBoolean("has_wgs84_location", wgs84Location != null);
                if (wgs84Location != null) {
                    Bundle wgs84LocationBundle = new Bundle();
                    anchorLocationBundle.putBundle("wgs84_location", wgs84LocationBundle);

                    wgs84LocationBundle.putDouble("latitude", wgs84Location.getLatitude());
                    wgs84LocationBundle.putDouble("longitude", wgs84Location.getLongitude());

                    wgs84LocationBundle.putBoolean("has_altitude", wgs84Location.hasAltitude());
                    if (wgs84Location.hasAltitude()) {
                        wgs84LocationBundle.putDouble("altitude", wgs84Location.getAltitude());
                    }
                }

                RelativeLocation relativeLocation = anchorLocation.getRelativeLocation();
                anchorLocationBundle.putBoolean("has_relative_location", relativeLocation != null);
                if (relativeLocation != null) {
                    Bundle relativeLocationBundle = new Bundle();
                    anchorLocationBundle.putBundle("relative_location", relativeLocationBundle);

                    relativeLocationBundle.putInt("x", relativeLocation.getX());
                    relativeLocationBundle.putInt("y", relativeLocation.getY());

                    relativeLocationBundle.putBoolean("has_z", relativeLocation.hasZ());
                    if (relativeLocation.hasZ()) {
                        relativeLocationBundle.putInt("z", relativeLocation.getZ());
                    }
                }

                ZElementExtension zElementExtension = anchorLocation.getZElementExtension();
                anchorLocationBundle.putBoolean(
                        "has_z_element_extension", zElementExtension != null);
                if (zElementExtension != null) {
                    Bundle zElementExtensionBundle = new Bundle();
                    anchorLocationBundle.putBundle("z_element_extension", zElementExtensionBundle);

                    double anchorFloorNumber = zElementExtension.getAnchorFloorNumber();
                    if (Double.isFinite(anchorFloorNumber)) {
                        zElementExtensionBundle.putDouble(
                                "anchor_floor_number", anchorFloorNumber);
                    } else {
                        zElementExtensionBundle.putString(
                                "anchor_floor_number", NOT_A_FINITE_VALUE);
                    }

                    zElementExtensionBundle.putBoolean(
                            "is_anchor_floor_number_out_of_range",
                            zElementExtension.isAnchorFloorNumberOutOfRange());
                    zElementExtensionBundle.putInt("expected_to_move",
                            zElementExtension.getExpectedToMove());

                    double anchorHeightAboveFloor = zElementExtension.getAnchorHeightAboveFloor();
                    if (Double.isFinite(anchorHeightAboveFloor)) {
                        zElementExtensionBundle.putDouble(
                                "anchor_height_above_floor", anchorHeightAboveFloor);
                    } else {
                        zElementExtensionBundle.putString(
                                "anchor_height_above_floor", NOT_A_FINITE_VALUE);
                    }

                    zElementExtensionBundle.putBoolean(
                            "is_anchor_height_above_floor_out_of_range",
                            zElementExtension.isAnchorHeightAboveFloorOutOfRange());
                    zElementExtensionBundle.putInt(
                            "anchor_height_above_floor_uncertainty",
                            zElementExtension.getAnchorHeightAboveFloorUncertainty());

                    Range<Double> anchorHeightAboveFloorRange =
                            zElementExtension.getAnchorHeightAboveFloorRange();
                    zElementExtensionBundle.putBoolean(
                            "has_anchor_height_above_floor_range",
                            anchorHeightAboveFloorRange != null);
                    if (anchorHeightAboveFloorRange != null) {
                        Bundle anchorHeightAboveFloorRangeBundle = new Bundle();
                        zElementExtensionBundle.putBundle(
                                "anchor_height_above_floor_range",
                                anchorHeightAboveFloorRangeBundle);

                        anchorHeightAboveFloorRangeBundle.putDouble(
                                "lower", anchorHeightAboveFloorRange.getLower());
                        anchorHeightAboveFloorRangeBundle.putDouble(
                                "upper", anchorHeightAboveFloorRange.getUpper());
                    }
                }

                FloorElevation floorElevation = anchorLocation.getFloorElevation();
                anchorLocationBundle.putBoolean("has_floor_elevation", floorElevation != null);
                if (floorElevation != null) {
                    Bundle floorElevationBundle = new Bundle();
                    anchorLocationBundle.putBundle("floor_elevation", floorElevationBundle);

                    floorElevationBundle.putInt("floor_number", floorElevation.getFloorNumber());
                    floorElevationBundle.putInt("height_above_floor_cm",
                            floorElevation.getHeightAboveFloorCm());
                }
            }

            event.getData().putIntArray("active_ranging_rounds",
                    measurement.getActiveRangingRoundIndexes()
                            .stream().mapToInt(Integer::intValue).toArray());
            event.getData().putBoolean("has_supercluster_id", measurement.hasSuperclusterId());
            event.getData().putInt("supercluster_id", measurement.getSuperclusterId());

            mEventCache.postEvent(event);
        }

        @Override
        public void onClosed(int reason) {
            Log.d(TAG, "onClosed");
            mEventCache.postEvent(new SnippetEvent(mCallbackId, Event.CLOSED.toString()));
        }
    }

    static class RangingSessionInfo {
        private final RangingSession mSession;
        private final RangingSessionCallback mCallback;
        private final ConcurrentMap<RangingDevice, OobTransportImpl> mOobTransports;

        RangingSessionInfo(RangingSession session, RangingSessionCallback callback) {
            mSession = session;
            mCallback = callback;
            mOobTransports = new ConcurrentHashMap<>();
        }

        public RangingSession getSession() {
            return mSession;
        }

        public RangingSessionCallback getCallback() {
            return mCallback;
        }

    }

    private class AvailabilityListener implements RangingManager.RangingCapabilitiesCallback {
        @Override
        public void onRangingCapabilities(@NonNull RangingCapabilities capabilities) {
            Log.d(TAG, " Ranging capabilities " + capabilities);
            Map<Integer, Integer> availabilities = capabilities.getTechnologyAvailability();
            mTechnologyAvailability.putAll(availabilities);
            mRangingCapabilities.set(capabilities);
            mEventCache.postEvent(new SnippetEvent(LISTENER_CALLBACK_ID, LISTENER_CALLBACK_KEY));
        }
    }


    class OobTransportFactory {
        private final String mCallbackId;
        private final RangingSessionInfo mSessionInfo;

        OobTransportFactory(String callbackId, RangingSessionInfo sessionInfo) {
            mCallbackId = callbackId;
            mSessionInfo = sessionInfo;
        }

        public OobTransportImpl createOobTransport(RangingDevice peer) {
            OobTransportImpl transport = new OobTransportImpl(mCallbackId, peer);
            mSessionInfo.mOobTransports.put(peer, transport);
            return transport;
        }
    }

    class OobTransportImpl implements TransportHandle {
        private final String mCallbackId;
        private final RangingDevice mPeer;
        private ReceiveCallback mReceiveCallback;

        OobTransportImpl(String callbackId, RangingDevice peer) {
            mCallbackId = callbackId;
            mPeer = peer;
        }

        private SnippetEvent getOobEvent(@NonNull byte[] data) {
            int messageType = data[1];
            switch (messageType) {
                case 0:
                    return new SnippetEvent(
                            mCallbackId,
                            Event.OOB_SEND_CAPABILITIES_REQUEST.toString());
                case 1:
                    return new SnippetEvent(
                            mCallbackId,
                            Event.OOB_SEND_CAPABILITIES_RESPONSE.toString());
                case 2:
                    return new SnippetEvent(
                            mCallbackId,
                            Event.OOB_SEND_SET_CONFIGURATION.toString());
                case 6:
                    return new SnippetEvent(
                            mCallbackId,
                            Event.OOB_SEND_STOP_RANGING.toString());
                case 8:
                    return new SnippetEvent(
                            mCallbackId, Event.MOTION_RECEIVED.toString());
                default:
                    return new SnippetEvent(
                            mCallbackId,
                            Event.OOB_SEND_UNKNOWN.toString());
            }
        }

        @Override
        public void sendData(@NonNull byte[] data) {
            SnippetEvent event = getOobEvent(data);
            event.getData().putString("peer_id", mPeer.getUuid().toString());
            event.getData().putByteArray("data", data);
            mEventCache.postEvent(event);
        }

        @Override
        public void registerReceiveCallback(
                @NonNull Executor executor, @NonNull ReceiveCallback callback
        ) {
            mReceiveCallback = callback;
        }

        @Override
        public void close() throws Exception {
            Log.d(TAG, "TransportHandle close");
            SnippetEvent event = new SnippetEvent(mCallbackId, Event.OOB_CLOSED.toString());
            event.getData().putString("peer_id", mPeer.getUuid().toString());
            mEventCache.postEvent(event);
        }
    }

    @AsyncRpc(description = "Start a ranging session")
    public void startRanging(
            String callbackId, String sessionHandle, JSONObject j
    ) throws JSONException {

        RangingSessionCallback callback = new RangingSessionCallback(callbackId);
        RangingSession session = mRangingManager.createRangingSession(mExecutor, callback);
        RangingSessionInfo sessionInfo = new RangingSessionInfo(session, callback);
        mSessions.put(sessionHandle, sessionInfo);

        RangingPreference preference =
                new RangingPreferenceConverter(new OobTransportFactory(callbackId, sessionInfo))
                        .deserialize(j, RangingPreference.class);

        runWithShellPermission(() -> {
            session.start(preference);
        });
    }

    @AsyncRpc(description = "Stop a ranging session")
    public void stopRanging(String unused, String sessionHandle) {
        RangingSessionInfo sessionInfo = mSessions.get(sessionHandle);
        if (sessionInfo != null) {
            runWithShellPermission(() -> sessionInfo.getSession().stop());
            mSessions.remove(sessionHandle);
        }
    }

    @Rpc(description = "Stop all active ranging sessions.")
    public void stopAllActiveRanging() {
        for (RangingSessionInfo sessionInfo : mSessions.values()) {
            runWithShellPermission(() -> sessionInfo.getSession().stop());
        }
        mSessions.clear();
    }

    @AsyncRpc(description = " Add a responder device to ranging session")
    public void addDeviceToRangingSession(
            String callbackId, String sessionHandle, JSONObject j
    ) throws JSONException {

        RangingSessionInfo sessionInfo = mSessions.get(sessionHandle);
        OobTransportFactory transportFactory = new OobTransportFactory(callbackId, sessionInfo);
        RangingPreferenceConverter converter = new RangingPreferenceConverter(transportFactory);
        RawResponderRangingConfig config = converter.getRawResponderRangingConfig(j);
        Log.d(TAG, "adding new device");
        if (sessionInfo != null) {
            runWithShellPermission(
                    () -> sessionInfo.getSession().addDeviceToRangingSession(config));
        }
    }

    @AsyncRpc(description = " Remove a responder device to ranging session")
    public void removeDeviceFromRangingSession(
            String callbackId, String sessionHandle, JSONObject j
    ) throws JSONException {
        RangingSessionInfo sessionInfo = mSessions.get(sessionHandle);
        OobTransportFactory transportFactory = new OobTransportFactory(callbackId, sessionInfo);
        RangingPreferenceConverter converter = new RangingPreferenceConverter(transportFactory);
        RangingDevice device = converter.getRangingDevice(j);
        Log.d(TAG, "remove device from session");
        if (sessionInfo != null) {
            runWithShellPermission(
                    () -> sessionInfo.getSession().removeDeviceFromRangingSession(device));
        }

    }

    @Rpc(description = "clears all cached events")
    public void clearEventCache() {
        if (mEventCache != null) {
            mEventCache.clearAll();
        } else {
            throw new IllegalStateException("Event cache is not initialized");
        }
    }

    /**
     * Updates the application foreground state for a specific ranging session.
     *
     * @param sessionHandle   The handle for the ranging session.
     * @param appInForeground True if the application is in the foreground, false otherwise.
     */
    @Rpc(description = "Update app foreground state for ranging session")
    public void updateForegroundStateForTesting(String sessionHandle, boolean appInForeground) {
        Log.d(TAG, "updateForegroundStateForTesting: appInForeground - " + appInForeground);
        RangingSessionInfo sessionInfo = mSessions.get(sessionHandle);
        if (sessionInfo != null) {
            runWithShellPermission(
                    () -> sessionInfo.getSession()
                            .updateForegroundStateForTesting(appInForeground));
        }
    }

    /**
     * Injects simulated ranging data into a specific ranging session for a peer device.
     *
     * @param sessionHandle The handle for the ranging session.
     * @param peerUuid      The UUID of the peer device associated with the injected data.
     * @param dataList      A JSON array containing the simulated ranging data objects.
     * @throws JSONException If parsing the ranging data JSON array fails.
     */
    @Rpc(description = "Inject simulated ranging data")
    public void injectDataForTesting(String sessionHandle, String peerUuid, JSONArray dataList)
            throws JSONException {
        RangingSessionInfo sessionInfo = mSessions.get(sessionHandle);
        if (sessionInfo == null) {
            throw new IllegalArgumentException("Session not found");
        }
        RangingDevice peer = new RangingDevice.Builder()
                .setUuid(UUID.fromString(peerUuid))
                .build();

        RangingPreferenceConverter converter = new RangingPreferenceConverter(null);
        java.util.List<RangingData> rangingDataList = new java.util.ArrayList<>();
        for (int i = 0; i < dataList.length(); i++) {
            rangingDataList.add(converter.getRangingData(dataList.getJSONObject(i)));
        }

        sessionInfo.getSession().injectDataForTesting(peer, rangingDataList);
    }

    /**
     * Handles motion state received from a peer via OOB.
     *
     * @param sessionHandle The handle for the ranging session.
     * @param peerId        The UUID of the peer device.
     * @param motionState   The motion state received from the peer.
     */
    @Rpc(description = "Handle motion state received from a peer via OOB")
    public void handleMotionReceived(String sessionHandle, String peerId, int motionState) {
        Log.d(TAG, "handleMotionReceived: motionState:" + motionState);
        mSessions.get(sessionHandle)
                .getCallback().onMotionReceived(
                        new RangingDevice.Builder()
                                .setUuid(UUID.fromString(peerId))
                                .build(), new MotionState(motionState));
    }

    @Rpc(description = "Handle data received from a peer via OOB")
    public void handleOobDataReceived(String sessionHandle, String peerId, byte[] data) {
        mSessions.get(sessionHandle)
                .mOobTransports.get(new RangingDevice.Builder()
                        .setUuid(UUID.fromString(peerId))
                        .build())
                .mReceiveCallback.onReceiveData(data);
    }

    @Rpc(description = "Handle an OOB peer disconnecting")
    public void handleOobPeerDisconnected(String sessionHandle, String peerId) {
        mSessions.get(sessionHandle)
                .mOobTransports.get(new RangingDevice.Builder()
                        .setUuid(UUID.fromString(peerId))
                        .build())
                .mReceiveCallback.onDisconnect();
    }

    @Rpc(description = "Handle an OOB peer reconnecting")
    public void handleOobPeerReconnect(String sessionHandle, String peerId) {
        mSessions.get(sessionHandle)
                .mOobTransports.get(new RangingDevice.Builder()
                        .setUuid(UUID.fromString(peerId))
                        .build())
                .mReceiveCallback.onReconnect();
    }

    @Rpc(description = "Handle an OOB transport closing")
    public void handleOobClosed(String sessionHandle, String peerId) {
        mSessions.get(sessionHandle)
                .mOobTransports.get(new RangingDevice.Builder()
                        .setUuid(UUID.fromString(peerId))
                        .build())
                .mReceiveCallback.onClose();
    }

    @Rpc(description = "Check whether the provided ranging technology is enabled")
    public boolean isTechnologyEnabled(int technology) throws Throwable {
        if (!isAvailabilityListenerRegistered) {
            Utils.waitForSnippetEvent(LISTENER_CALLBACK_ID, LISTENER_CALLBACK_KEY, 5_000);
            isAvailabilityListenerRegistered = true;
        }
        Integer availability = mTechnologyAvailability.get(technology);
        return availability != null
                && availability == RangingCapabilities.ENABLED;
    }

    @Rpc(description = "Check whether the provided ranging technology is supported")
    public boolean isTechnologySupported(int technology) throws Throwable {
        if (!isAvailabilityListenerRegistered) {
            Utils.waitForSnippetEvent(LISTENER_CALLBACK_ID, LISTENER_CALLBACK_KEY, 5_000);
            isAvailabilityListenerRegistered = true;
        }
        Integer availability = mTechnologyAvailability.get(technology);
        return availability != null
                && availability != RangingCapabilities.NOT_SUPPORTED;
    }

    @Rpc(description = "Check whether periodic RTT ranging technology is supported")
    public boolean hasPeriodicRangingHwFeature() {
        RangingCapabilities capabilities = mRangingCapabilities.get();
        if (capabilities == null) {
            return false;
        }
        return capabilities.getRttRangingCapabilities().hasPeriodicRangingHardwareFeature();
    }

    @Rpc(description = "Get Wifi PD capabilities")
    public JSONObject getWifiPdCapabilities() throws JSONException {
        RangingCapabilities capabilities = mRangingCapabilities.get();
        if (capabilities == null) {
            return null;
        }
        WifiPdRangingCapabilities wifiPdCaps = capabilities.getWifiPdRangingCapabilities();
        if (wifiPdCaps == null) {
            return null;
        }
        JSONObject j = new JSONObject();
        j.put("supported_pasn_modes", new JSONArray(wifiPdCaps.getSupportedPasnModes()));
        j.put("is_80211mc_supported", wifiPdCaps.is80211mcSupported());
        j.put("is_80211az_ntb_supported", wifiPdCaps.is80211azNtbSupported());
        j.put("max_channel_width", wifiPdCaps.getMaxChannelWidth());
        j.put("max_preamble", wifiPdCaps.getMaxPreamble());
        j.put("supported_discovery_channel_frequencies_mhz",
                new JSONArray(wifiPdCaps.getSupportedDiscoveryChannelFrequenciesMhz()));
        j.put("mac_address", wifiPdCaps.getProximityDetectionMacAddress().toString());
        return j;
    }

    @Rpc(description = "Get UWB capabilities")
    public JSONObject getUwbCapabilities() throws JSONException {
        RangingCapabilities capabilities = mRangingCapabilities.get();
        if (capabilities == null) {
            return null;
        }
        UwbRangingCapabilities uwbCaps = capabilities.getUwbCapabilities();
        if (uwbCaps == null) {
            return null;
        }
        JSONObject j = new JSONObject();
        j.put("is_distance_measurement_supported", uwbCaps.isDistanceMeasurementSupported());
        j.put("is_azimuthal_angle_supported", uwbCaps.isAzimuthalAngleSupported());
        j.put("is_elevation_angle_supported", uwbCaps.isElevationAngleSupported());
        j.put("is_ranging_interval_reconfiguration_supported",
                uwbCaps.isRangingIntervalReconfigurationSupported());
        j.put("minimum_ranging_interval_millis", uwbCaps.getMinimumRangingInterval().toMillis());
        j.put("supported_channels", new JSONArray(uwbCaps.getSupportedChannels()));
        j.put("supported_preamble_indexes", new JSONArray(uwbCaps.getSupportedPreambleIndexes()));
        j.put("supported_notification_configurations",
                new JSONArray(uwbCaps.getSupportedNotificationConfigurations()));
        j.put("supported_config_ids", new JSONArray(uwbCaps.getSupportedConfigIds()));
        j.put("supported_slot_durations", new JSONArray(uwbCaps.getSupportedSlotDurations()));
        j.put("supported_ranging_update_rates",
                new JSONArray(uwbCaps.getSupportedRangingUpdateRates()));
        j.put("is_background_ranging_supported", uwbCaps.isBackgroundRangingSupported());
        j.put("is_dl_tdoa_supported", uwbCaps.isDlTdoaSupported());
        j.put("supported_antenna_modes", new JSONArray(uwbCaps.getSupportedAntennaModes()));
        return j;
    }

    @Rpc(description = "Set airplane mode")
    public void setAirplaneMode(boolean enabled) throws Throwable {
        runWithShellPermission(() -> mConnectivityManager.setAirplaneMode(enabled));
    }

    @Rpc(description = "Set wifi mode")
    public void setWifiEnabled(boolean enabled) throws Throwable {
        runWithShellPermission(() -> mWifiManager.setWifiEnabled(enabled));
    }

    @Rpc(description = "Return wifi mode")
    public boolean isWifiEnabled() throws Throwable {
        return runWithShellPermission(() -> mWifiManager.isWifiEnabled());
    }

    @Rpc(description = "Log info level message to device logcat")
    public void logInfo(String message) {
        Log.i(TAG, message);
    }

    public void runWithShellPermission(Runnable action) {
        try {
            adoptShellPermission();
            action.run();
        } finally {
            dropShellPermission();
        }
    }

    public <T> T runWithShellPermission(ThrowingSupplier<T> action) throws Throwable {
        try {
            adoptShellPermission();
            return action.get();
        } finally {
            dropShellPermission();
        }
    }

    /**
     * Similar to {@link Supplier} but has {@code throws Exception}.
     *
     * @param <T> type of the value produced
     */
    public interface ThrowingSupplier<T> {
        /**
         * Similar to {@link Supplier#get} but has {@code throws Exception}.
         */
        T get() throws Exception;
    }

    @Override
    public void shutdown() {
        stopAllActiveRanging();
    }
}
