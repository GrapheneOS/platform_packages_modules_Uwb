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

package com.android.server.ranging;

import static android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE;

import android.app.ActivityManager;
import android.content.AttributionSource;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.RemoteException;
import android.ranging.DlTdoaMeasurement;
import android.ranging.IRangingCallbacks;
import android.ranging.IRangingCapabilitiesCallback;
import android.ranging.MotionState;
import android.ranging.RangingConfig;
import android.ranging.RangingData;
import android.ranging.RangingDevice;
import android.ranging.RangingManager;
import android.ranging.RangingPreference;
import android.ranging.RangingSession.Callback;
import android.ranging.SessionConfig;
import android.ranging.SessionHandle;
import android.ranging.oob.IOobSendDataListener;
import android.ranging.oob.OobHandle;
import android.ranging.oob.OobInitiatorRangingConfig;
import android.ranging.oob.OobResponderRangingConfig;
import android.ranging.raw.RawDtTagRangingConfig;
import android.ranging.raw.RawInitiatorRangingConfig;
import android.ranging.raw.RawResponderRangingConfig;
import android.ranging.sensorfusion.Odometry;
import android.util.Log;

import androidx.annotation.NonNull;

import com.android.server.ranging.common.RangingUtils.InternalReason;
import com.android.server.ranging.common.StateMachine;
import com.android.server.ranging.session.ConfigurationManager.TechnologyConfig;
import com.android.server.ranging.session.OobInitiatorRangingSession;
import com.android.server.ranging.session.OobResponderRangingSession;
import com.android.server.ranging.session.RangingSession;
import com.android.server.ranging.session.RawDtTagRangingSession;
import com.android.server.ranging.session.RawInitiatorRangingSession;
import com.android.server.ranging.session.RawResponderRangingSession;
import com.android.server.ranging.telemetry.SessionTelemetryLogger;
import com.android.server.uwb.util.LruList;

import com.google.common.collect.ImmutableSet;
import com.google.common.util.concurrent.ListeningExecutorService;
import com.google.common.util.concurrent.MoreExecutors;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

public final class RangingServiceManager implements ActivityManager.OnUidImportanceListener{
    private static final String TAG = RangingServiceManager.class.getSimpleName();

    public enum RangingTask {
        TASK_START_RANGING(1),
        TASK_STOP_RANGING(2),
        TASK_ADD_DEVICE(3),
        TASK_REMOVE_DEVICE(4),
        TASK_RECONFIGURE_INTERVAL(5),
        TASK_UPDATE_RANGING_ROUNDS(6),
        TASK_INJECT_DATA(7),
        TASK_ADD_ODOMETRY(8);

        private final int mVal;

        RangingTask(int val) {
            this.mVal = val;
        }

        public int getValue() {
            return mVal;
        }

        public static RangingTask fromValue(int code) {
            for (RangingTask task : RangingTask.values()) {
                if (task.getValue() == code) {
                    return task;
                }
            }
            throw new IllegalArgumentException("Unknown task code: " + code);
        }
    }

    private final RangingInjector mRangingInjector;
    private final ListeningExecutorService mAdapterExecutor;
    private final ScheduledExecutorService mOobExecutor;
    private final RangingTaskManager mRangingTaskManager;
    private final Map<SessionHandle, RangingSession> mSessions = new ConcurrentHashMap<>();
    final ConcurrentHashMap<Integer, List<RangingSession>> mNonPrivilegedUidToSessionsTable =
            new ConcurrentHashMap<>();
    final LruList<RangingSession> mDbgRecentlyClosedSessions = new LruList<>(5);

    private final ActivityManager mActivityManager;

    public RangingServiceManager(RangingInjector rangingInjector, ActivityManager activityManager,
            Looper looper) {
        mRangingInjector = rangingInjector;
        mActivityManager = activityManager;
        mAdapterExecutor = MoreExecutors.listeningDecorator(Executors.newCachedThreadPool());
        mOobExecutor = Executors.newSingleThreadScheduledExecutor();
        mRangingTaskManager = new RangingTaskManager(looper);
        registerUidImportanceTransitions();
    }

    @Override
    public void onUidImportance(int uid, int importance) {
        synchronized (mNonPrivilegedUidToSessionsTable) {
            List<RangingSession> rangingSessions = mNonPrivilegedUidToSessionsTable.get(uid);

            if (rangingSessions == null) {
                return;
            }

            if (RangingInjector.isNonExistentAppOrService(importance)) {
                mNonPrivilegedUidToSessionsTable.remove(uid);
                return;
            }

            boolean isForeground = RangingInjector.isForegroundAppOrServiceImportance(importance);
            for (RangingSession session : rangingSessions) {
                mRangingTaskManager.post(
                        ()->session.appForegroundStateUpdated(isForeground));
            }
        }
    }

    private void registerUidImportanceTransitions() {
        mActivityManager.addOnUidImportanceListener(this, IMPORTANCE_FOREGROUND_SERVICE);
    }


    public void registerCapabilitiesCallback(IRangingCapabilitiesCallback capabilitiesCallback) {
        Log.w(TAG, "Registering ranging capabilities callback");
        mRangingInjector
                .getCapabilitiesProvider()
                .registerCapabilitiesCallback(capabilitiesCallback);
    }

    public void unregisterCapabilitiesCallback(IRangingCapabilitiesCallback capabilitiesCallback) {
        mRangingInjector
                .getCapabilitiesProvider()
                .unregisterCapabilitiesCallback(capabilitiesCallback);
    }

    public void startRanging(
            AttributionSource attributionSource, SessionHandle handle, RangingPreference preference,
            IRangingCallbacks callbacks
    ) {
        RangingTaskManager.StartRangingArgs args = new RangingTaskManager.StartRangingArgs(
                attributionSource, handle, preference, callbacks);
        mRangingTaskManager.enqueueTask(RangingTask.TASK_START_RANGING, args);
    }

    public void addRawPeer(SessionHandle handle, RawResponderRangingConfig params) {
        if (!mSessions.containsKey(handle)) {
            Log.e(TAG, "Failed to add peer. Ranging session not found");
            return;
        }
        DynamicPeer peer = new DynamicPeer(params,
                mSessions.get(handle), null /* Ranging device is in params*/);
        mRangingTaskManager.enqueueTask(RangingTask.TASK_ADD_DEVICE, peer);
    }

    public void removePeer(SessionHandle handle, RangingDevice device) {
        if (!mSessions.containsKey(handle)) {
            Log.e(TAG, "Failed to remove peer. Ranging session not found");
            return;
        }
        DynamicPeer peer = new DynamicPeer(null /* params not needed*/, mSessions.get(handle),
                device);
        mRangingTaskManager.enqueueTask(RangingTask.TASK_REMOVE_DEVICE, peer);
    }

    public void reconfigureInterval(SessionHandle handle, int intervalSkipCount) {
        if (!mSessions.containsKey(handle)) {
            Log.e(TAG, "Failed to reconfigure ranging interval. Ranging session not found");
            return;
        }
        mRangingTaskManager.enqueueTask(RangingTask.TASK_RECONFIGURE_INTERVAL,
                mSessions.get(handle), intervalSkipCount);
    }

    public void updateRangingRoundsDtTag(SessionHandle handle, byte[] rangingRoundIndexes) {
        if (!mSessions.containsKey(handle)) {
            Log.e(TAG, "Failed to update ranging rounds. Ranging session not found");
            return;
        }
        mRangingTaskManager.enqueueTask(RangingTask.TASK_UPDATE_RANGING_ROUNDS,
                new DtRangingRoundIndexesUpdate(mSessions.get(handle), rangingRoundIndexes));
    }

    public void stopRanging(SessionHandle handle) {
        RangingSession session = mSessions.get(handle);
        if (session == null) {
            Log.e(TAG, "stopRanging for nonexistent session");
            return;
        }
        mRangingTaskManager.enqueueTask(RangingTask.TASK_STOP_RANGING, session);
    }

    public void addOdometry(SessionHandle handle, Odometry odometry) {
        if (!mSessions.containsKey(handle)) {
            Log.e(TAG, "Failed to add odometry. Ranging session not found");
            return;
        }
        mRangingTaskManager.enqueueTask(
                RangingTask.TASK_ADD_ODOMETRY,
                new RangingTaskManager.AddOdometryArgs(mSessions.get(handle), odometry));
    }

    /**
     * Injects simulated ranging data into a specific ranging session for a peer device.
     *
     * @param handle unique identifier for the ranging session.
     * @param device the peer device associated with the injected data.
     * @param data   list of simulated ranging data to inject.
     */
    public void injectDataForTesting(SessionHandle handle, RangingDevice device,
            List<RangingData> data) {
        RangingSession session = mSessions.get(handle);
        if (session == null) {
            Log.e(TAG, "injectDataForTesting for nonexistent session");
            return;
        }
        mRangingTaskManager.enqueueTask(RangingTask.TASK_INJECT_DATA,
                new RangingTaskManager.InjectDataArgs(session, device, data));
    }

    /**
     * Updates the application foreground state for a specific ranging session.
     * <p>
     * This method is intended exclusively for testing purposes to simulate application lifecycle
     * transitions between foreground and background states.
     *
     * @param handle          unique identifier for the ranging session.
     * @param appInForeground true if the application is in the foreground, false otherwise.
     */
    public void updateForegroundStateForTesting(SessionHandle handle, boolean appInForeground) {
        if (!mSessions.containsKey(handle)) {
            Log.e(TAG, "Failed to update app foreground state. Ranging session not found");
            return;
        }
        mRangingTaskManager.post(
                () -> mSessions.get(handle).appForegroundStateUpdated(appInForeground));
    }

    public void oobDataReceived(OobHandle oobHandle, byte[] data) {
        mRangingTaskManager.post(
                () -> mRangingInjector.getOobController().handleOobDataReceived(oobHandle, data));
    }

    /**
     * Device disconnected from the OOB channel.
     *
     * @param oobHandle unique session/device pair identifier.
     */
    public void deviceOobDisconnected(OobHandle oobHandle) {
        mRangingTaskManager.post(
                () -> mRangingInjector.getOobController().handleOobDeviceDisconnected(oobHandle));
    }

    /**
     * Device reconnected to the OOB channe:l
     *
     * @param oobHandle unique session/device pair identifier.
     */
    public void deviceOobReconnected(OobHandle oobHandle) {
        mRangingTaskManager.post(
                () -> mRangingInjector.getOobController().handleOobDeviceReconnected(oobHandle));
    }

    /**
     * Device closed the OOB channel.
     *
     * @param oobHandle unique session/device pair identifier.
     */
    public void deviceOobClosed(OobHandle oobHandle) {
        mRangingTaskManager.post(
                () -> mRangingInjector.getOobController().handleOobClosed(oobHandle));
    }

    /**
     * Register send data listener.
     *
     * @param oobDataSender listener for sending the data via OOB.
     */
    public void registerOobSendDataListener(IOobSendDataListener oobDataSender) {
        mRangingInjector.getOobController().registerDataSender(oobDataSender);
    }

    /**
     * Listens for peer-specific events within a session and translates them to
     * {@link IRangingCallbacks} calls.
     */
    public class SessionListener implements IBinder.DeathRecipient {
        private final SessionHandle mSessionHandle;
        private final IRangingCallbacks mRangingCallbacks;
        private final AttributionSource mAttributionSource;
        private final SessionTelemetryLogger mTelemetryLogger;
        private final StateMachine<State> mStateMachine;
        private boolean mRangingPermissionStarted = false;
        private boolean mLocationPermissionStarted = false;

        SessionListener(
                SessionHandle sessionHandle,
                IRangingCallbacks callbacks,
                AttributionSource attributionSource) {
            mSessionHandle = sessionHandle;
            mRangingCallbacks = callbacks;
            mAttributionSource = attributionSource;
            mStateMachine = new StateMachine<>(State.CLOSED);
            try {
                mRangingCallbacks.asBinder().linkToDeath(this, 0);
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to link to death: " + sessionHandle, e);
                stopRanging(mSessionHandle);
            }
            mTelemetryLogger = mRangingInjector
                    .getTelemetryManager().getLogger(mSessionHandle);
        }

        @Override
        public void binderDied() {
            Log.i(TAG, "binderDied : Stopping session: " + mSessionHandle);
            stopRanging(mSessionHandle);
        }

        public synchronized void onConfigurationComplete(
                @NonNull ImmutableSet<TechnologyConfig> configs
        ) {
            if (mStateMachine.transition(State.CLOSED, State.CONFIGURED)) {
                mTelemetryLogger.logSessionConfigured(configs.size());
            }
        }

        public synchronized void onSessionOpened() {
            if (mStateMachine.transition(State.CONFIGURED, State.ACTIVE)) {
                mTelemetryLogger.logSessionStarted();
                try {
                    mRangingCallbacks.onOpened(mSessionHandle);
                } catch (RemoteException e) {
                    Log.e(TAG, "onOpened callback failed: " + e);
                }
            }
        }

        public synchronized void onTechnologyStarted(
                @NonNull RangingTechnology technology, @NonNull Set<RangingDevice> peers
        ) {
            Log.v(TAG, "onTechnologyStarted " + technology + " for " + peers.size() + " peer(s)");
            // Enforce that the session is already opened.
            onSessionOpened();
            mTelemetryLogger.logTechnologyStarted(technology, peers.size());
            peers.forEach((peer) -> {
                try {
                    mRangingCallbacks.onStarted(mSessionHandle, peer, technology.getValue());
                } catch (RemoteException e) {
                    Log.e(TAG, "onStarted callback failed: " + e);
                }
            });
        }

        public synchronized void onTechnologyStopped(
                @NonNull RangingTechnology technology, @NonNull Set<RangingDevice> peers,
                @InternalReason int reason
        ) {
            Log.v(TAG, "onTechnologyStopped " + technology + " for " + peers.size() + " peer(s)");
            mTelemetryLogger.logTechnologyStopped(technology, peers.size(), reason);
            peers.forEach((peer) -> {
                try {
                    mRangingCallbacks.onStopped(mSessionHandle, peer, technology.getValue());
                } catch (RemoteException e) {
                    Log.e(TAG, "onStopped callback failed: " + e);
                }
            });
        }

        public void onResults(
                @NonNull RangingDevice peer, @NonNull RangingData data
        ) {
            boolean permissionGranted = true;
            if (data.getRangingTechnology() == RangingManager.LOCATION) {
                if (!mLocationPermissionStarted) {
                    permissionGranted = mRangingInjector
                            .checkLocationPermissionForStartDataDelivery(
                                    mAttributionSource, "ranging location result");
                    if (permissionGranted) {
                        mLocationPermissionStarted = true;
                    }
                }
            } else {
                if (!mRangingPermissionStarted) {
                    permissionGranted = mRangingInjector
                            .checkRangingPermissionForStartDataDelivery(
                                    mAttributionSource, "ranging result");
                    if (permissionGranted) {
                        mRangingPermissionStarted = true;
                    }
                }
            }
            if (!permissionGranted) {
                Log.e(TAG, "Not delivering results because of permission denial, technology: "
                        + data.getRangingTechnology() + ", session: " + mSessionHandle);
                return;
            }
            try {
                mRangingCallbacks.onResults(mSessionHandle, peer, data);
            } catch (RemoteException e) {
                Log.e(TAG, "onResults callback failed: " + e);
            }
        }

        public void onSensorFusionFailed(int reason) {
            try {
                mRangingCallbacks.onSensorFusionFailed(mSessionHandle, reason);
            } catch (RemoteException e) {
                Log.e(TAG, "onSensorFusionFailed callback failed: " + e);
            }
        }

        public void onDlTdoaResults(@NonNull RangingDevice peer,
                @NonNull DlTdoaMeasurement measurement) {
            boolean permissionGranted = true;
            if (!mLocationPermissionStarted) {
                permissionGranted = mRangingInjector
                        .checkLocationPermissionForStartDataDelivery(
                                mAttributionSource, "ranging DL-TDoA result");
                if (permissionGranted) {
                    mLocationPermissionStarted = true;
                }
            }
            if (!permissionGranted) {
                Log.e(TAG, "Not delivering DL-TDoA results because of location permission"
                        + " denial, session: " + mSessionHandle);
                return;
            }
            try {
                mRangingCallbacks.onDlTdoaResults(mSessionHandle, peer, measurement);
            } catch (RemoteException e) {
                Log.e(TAG, "onDlTdoaResults callback failed: " + e);
            }
        }

        public void onRangingRoundsUpdateDtTagStatus(@NonNull byte[] rangingRoundIndexes) {
            try {
                mRangingCallbacks.onRangingRoundsUpdateDtTagStatus(mSessionHandle,
                        rangingRoundIndexes);
            } catch (RemoteException e) {
                Log.e(TAG, "onRangingRoundsUpdateDtTagStatus callback failed: " + e);
            }
        }

        public synchronized void onSessionClosed(@InternalReason int reason) {
            Log.v(TAG, "onSessionClosed reason " + reason);
            if (mRangingPermissionStarted) {
                mRangingInjector.finishRangingPermissionForDataDelivery(mAttributionSource);
                mRangingPermissionStarted = false;
            }
            if (mLocationPermissionStarted) {
                mRangingInjector.finishLocationPermissionForDataDelivery(mAttributionSource);
                mLocationPermissionStarted = false;
            }
            RangingSession rangingSession = mSessions.remove(mSessionHandle);
            if (rangingSession == null) {
                Log.w(TAG, "onSessionClosed for already closed session: " + mSessionHandle);
                return;
            }
            rangingSession.close();
            mDbgRecentlyClosedSessions.add(rangingSession);
            mTelemetryLogger.logSessionClosed(reason);
            mRangingInjector.getTelemetryManager().unregisterLogger(mSessionHandle);
            if (mStateMachine.getAndSet(State.CLOSED) == State.ACTIVE) {
                try {
                    mRangingCallbacks.onClosed(mSessionHandle, convertReason(reason));
                } catch (RemoteException e) {
                    Log.e(TAG, "onClosed callback failed: " + e);
                }
            } else {
                try {
                    mRangingCallbacks.onOpenFailed(mSessionHandle, convertReason(reason));
                } catch (RemoteException e) {
                    Log.e(TAG, "onOpenFailed callback failed: " + e);
                }
            }
        }

        /**
         * Called when the peer's motion state is received when a motion is detected from the
         * previous reported motion change.
         *
         * @param peer The peer device whose motion state has reported.
         * @param motion The new motion state of the peer.
         */
        public void onMotionReceived(@NonNull RangingDevice peer, @NonNull MotionState motion) {
            try {
                mRangingCallbacks.onMotionReceived(mSessionHandle, peer, motion);
            } catch (RemoteException e) {
                Log.e(TAG, "onMotionReceived callback failed: " + e);
            }
        }

        private @Callback.Reason int convertReason(@InternalReason int reason) {
            return switch (reason) {
                case InternalReason.UNKNOWN, InternalReason.LOCAL_REQUEST,
                     InternalReason.REMOTE_REQUEST, InternalReason.UNSUPPORTED,
                     InternalReason.SYSTEM_POLICY, InternalReason.NO_PEERS_FOUND -> reason;
                case InternalReason.INTERNAL_ERROR -> Callback.REASON_UNKNOWN;
                case InternalReason.BACKGROUND_RANGING_POLICY,
                     InternalReason.ENGINE_REQUEST -> Callback.REASON_SYSTEM_POLICY;
                case InternalReason.PEER_CAPABILITIES_MISMATCH -> Callback.REASON_UNSUPPORTED;
                default -> Callback.REASON_UNKNOWN;
            };
        }

        private enum State {
            CLOSED,
            CONFIGURED,
            ACTIVE
        }
    }

    private class RangingTaskManager extends Handler {
        RangingTaskManager(Looper looper) {
            super(looper);
        }

        public void enqueueTask(RangingTask task, Object obj) {
            Message msg = mRangingTaskManager.obtainMessage();
            msg.what = task.getValue();
            msg.obj = obj;
            this.sendMessage(msg);
        }

        public void enqueueTask(RangingTask task, Object obj, int arg1) {
            Message msg = mRangingTaskManager.obtainMessage();
            msg.what = task.getValue();
            msg.obj = obj;
            msg.arg1 = arg1;
            this.sendMessage(msg);
        }

        @Override
        public void handleMessage(Message msg) {
            RangingTask task = RangingTask.fromValue(msg.what);
            switch (task) {
                case TASK_START_RANGING -> handleStartRanging((StartRangingArgs) msg.obj);
                case TASK_STOP_RANGING -> {
                    RangingSession rangingSession = (RangingSession) msg.obj;
                    rangingSession.stop();
                }
                case TASK_ADD_DEVICE -> {
                    DynamicPeer peer = (DynamicPeer) msg.obj;
                    peer.mSession.addPeer(peer.mParams);
                }
                case TASK_REMOVE_DEVICE -> {
                    DynamicPeer peer = (DynamicPeer) msg.obj;
                    peer.mSession.removePeer(peer.mRangingDevice);
                }
                case TASK_RECONFIGURE_INTERVAL -> {
                    RangingSession session = (RangingSession) msg.obj;
                    session.reconfigureInterval(msg.arg1);
                }
                case TASK_UPDATE_RANGING_ROUNDS -> {
                    DtRangingRoundIndexesUpdate dtRangingRoundIndexesUpdate =
                            (DtRangingRoundIndexesUpdate) msg.obj;
                    dtRangingRoundIndexesUpdate.mSession.updateRangingRoundsDtTag(
                            dtRangingRoundIndexesUpdate.mRangingRoundIndexes);
                }
                case TASK_INJECT_DATA -> {
                    InjectDataArgs args = (InjectDataArgs) msg.obj;
                    args.session.injectDataForTesting(args.device, args.data);
                }
                case TASK_ADD_ODOMETRY -> {
                    AddOdometryArgs args = (AddOdometryArgs) msg.obj;
                    args.session.addOdometry(args.odometry);
                }
            }
        }

        public record InjectDataArgs(
                RangingSession session,
                RangingDevice device,
                List<RangingData> data
        ) {
        }

        public record AddOdometryArgs(RangingSession session, Odometry odometry) {}

        public record StartRangingArgs(
                AttributionSource attributionSource,
                SessionHandle handle,
                RangingPreference preference,
                IRangingCallbacks callbacks) {}

        public void handleStartRanging(StartRangingArgs args) {
            SessionConfig sessionConfig = args.preference().getSessionConfig();
            RangingConfig baseParams = args.preference.getRangingParams();
            mRangingInjector.getTelemetryManager().registerLogger(
                    args.handle, args.preference.getDeviceRole(),
                    baseParams.getRangingSessionType(), args.attributionSource);
            SessionListener listener = new SessionListener(
                    args.handle, args.callbacks, args.attributionSource);

            switch (baseParams) {
                case RawDtTagRangingConfig params -> startSession(params, args,
                        new RawDtTagRangingSession(args.attributionSource, args.handle,
                                mRangingInjector, sessionConfig, baseParams, listener,
                                mAdapterExecutor));
                case RawInitiatorRangingConfig params -> startSession(params, args,
                        new RawInitiatorRangingSession(args.attributionSource, args.handle,
                                mRangingInjector, sessionConfig, baseParams, listener,
                                mAdapterExecutor));
                case RawResponderRangingConfig params -> startSession(params, args,
                        new RawResponderRangingSession(args.attributionSource, args.handle,
                                mRangingInjector, sessionConfig, baseParams, listener,
                                mAdapterExecutor));
                case OobInitiatorRangingConfig params -> startSession(params, args,
                        new OobInitiatorRangingSession(args.attributionSource, args.handle,
                                mRangingInjector, sessionConfig, baseParams, listener,
                                mAdapterExecutor, mOobExecutor));
                case OobResponderRangingConfig params -> startSession(params, args,
                        new OobResponderRangingSession(args.attributionSource, args.handle,
                                mRangingInjector, sessionConfig, baseParams, listener,
                                mAdapterExecutor, mOobExecutor));
                default -> {
                    Log.e(TAG, "Unknown configuration object " + baseParams.getClass());
                    listener.onSessionClosed(InternalReason.INTERNAL_ERROR);
                }
            }
        }
    }

    public void startSession(
            RangingConfig params,
            RangingTaskManager.StartRangingArgs args,
            RangingSession rangingSession
    ) {
        AttributionSource attributionSource = mRangingInjector
                .getAnyNonPrivilegedAppInAttributionSource(args.attributionSource);
        if (attributionSource != null) {
            synchronized (mNonPrivilegedUidToSessionsTable) {
                List<RangingSession> session = mNonPrivilegedUidToSessionsTable.computeIfAbsent(
                        attributionSource.getUid(), v -> new ArrayList<>());
                session.add(rangingSession);
            }
        }
        mSessions.put(args.handle, rangingSession);
        rangingSession.start(params);
    }

    public static final class DynamicPeer {
        public final RangingDevice mRangingDevice;
        public final RawResponderRangingConfig mParams;
        public final RangingSession mSession;

        public DynamicPeer(RawResponderRangingConfig params, RangingSession session,
                RangingDevice device) {
            mParams = params;
            mSession = session;
            mRangingDevice = device;
        }
    }

    public static final class DtRangingRoundIndexesUpdate {
        public final RangingSession mSession;
        public final byte[] mRangingRoundIndexes;

        public DtRangingRoundIndexesUpdate(RangingSession session, byte[] rangingRoundIndexes) {
            mSession = session;
            mRangingRoundIndexes = rangingRoundIndexes;
        }

    }

    public void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        pw.println("---- Dump of RangingServiceManager ----");
        pw.println("Active sessions: ");
        for (RangingSession session : mSessions.values()) {
            session.dump(fd, pw, args);
        }
        pw.println("Recently closed sessions: ");
        for (RangingSession session : mDbgRecentlyClosedSessions.getEntries()) {
            session.dump(fd, pw, args);
        }
        pw.println("---- Dump of RangingServiceManager ----");
        mRangingInjector.getCapabilitiesProvider().dump(fd, pw, args);
    }
}
