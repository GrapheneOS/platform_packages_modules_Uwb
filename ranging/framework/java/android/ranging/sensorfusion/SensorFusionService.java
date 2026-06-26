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

package android.ranging.sensorfusion;

import static java.util.Objects.requireNonNull;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.PermissionManuallyEnforced;
import android.annotation.SystemApi;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.ParcelUuid;
import android.os.RemoteException;
import android.ranging.RangingData;
import android.ranging.SensorFusionParams;
import android.util.Log;

import com.android.ranging.flags.Flags;

import java.lang.ref.WeakReference;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * An OEM-provided persistent {@link Service} process which the ranging stack may discover, bind to,
 * and use to create {@link SensorFusionSession}s.
 *
 * <h1>Algorithm Registration</h1>
 *
 * <p>To register a sensor fusion algorithm implementation with the ranging stack, OEMs must:
 *
 * <ol>
 *   <li>Subclass {@link SensorFusionService} with their implementation. See <a
 *       href="https://developer.android.com/develop/background-work/services/bound-services">bound
 *       services overview</a> for more context.
 *   <li>Declare their <a
 *       href="https://developer.android.com/guide/topics/manifest/service-element">service</a>
 *       implementation in an {@code AndroidManifest.xml} file and protect it with {@link
 *       #PERMISSION_BIND_SENSOR_FUSION_SERVICE}.
 *   <li>Within this service, declare an <a
 *       href="https://developer.android.com/guide/topics/manifest/intent-filter-element">intent
 *       filter</a> with an <a
 *       href="https://developer.android.com/guide/topics/manifest/action-element">action</a> named
 *       after {@link #ACTION_SENSOR_FUSION_SERVICE}.
 *   <li><b>Optionally</b> opt-in to be the default service by setting a {@code Boolean} <a
 *       href="https://developer.android.com/guide/topics/manifest/meta-data-element">meta-data</a>
 *       element named after {@link #DEFAULT_SENSOR_FUSION_SERVICE_META_DATA} to {@code true}. Only
 *       one service is allowed to opt-in per device. On devices that pass GTS, this will be
 *       provided by GMS.
 * </ol>
 *
 * <h1>Algorithm Arbitration</h1>
 *
 * <p>At startup, the ranging stack will discover all services which implement this action and
 * register them for usage by apps. Privileged apps may specify an algorithm implementation directly
 * by package name using {@link
 * android.ranging.SensorFusionParams.Builder#setSensorFusionEnabledByServiceName(String)}. For
 * non-privileged apps, the ranging stack selects from available algorithms via the following
 * mechanism:
 *
 * <ol>
 *   <li>By filtering the {@link SensorFusionCapabilities} of all registered services against the
 *       {@link SensorFusionParams.Capabilities} provided by the app.
 *   <li>By prioritizing the default algorithm implemented by the default service.
 * </ol>
 */
@SystemApi
@FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
public abstract class SensorFusionService extends Service {
    private static final String TAG = "SensorFusionService";

    private final Executor mExecutor;

    protected SensorFusionService() {
        mExecutor = Executors.newSingleThreadExecutor();
    }

    protected SensorFusionService(@NonNull Executor executor) {
        mExecutor = executor;
    }

    /** Intent action for sensor fusion services. */
    @SystemApi
    public static final String ACTION_SENSOR_FUSION_SERVICE =
            "android.ranging.sensorfusion.action.SENSOR_FUSION_SERVICE";

    /**
     * Metadata name for opting-in to be the default sensor fusion service. Only one service is
     * allowed to opt-in on a given device.
     *
     * <p>On GMS devices, this is enforced by GTS to be a GMS-provided service. On non-GMS devices,
     * OEMs are responsible for deciding which service declares this.
     */
    @SystemApi
    public static final String DEFAULT_SENSOR_FUSION_SERVICE_META_DATA =
            "android.ranging.sensorfusion.default_service";

    /**
     * Permission required to bind to sensor fusion services. Only the ranging stack should have
     * this.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public static final String PERMISSION_BIND_SENSOR_FUSION_SERVICE =
            "android.permission.BIND_SENSOR_FUSION_SERVICE";

    /** Callback interface for receiving events from a {@link SensorFusionSession}. */
    @SystemApi
    public interface Callback {
        /**
         * Called when ranging data is produced by the algorithm. This data <b>must</b> have a
         * {@link android.ranging.precisionfinding.PrecisionFindingSpecificData}.
         *
         * @param data fused ranging data produced by the session.
         */
        void onFusedData(@NonNull RangingData data);
    }

    /**
     * Called by the ranging stack to get the algorithm's capabilities.
     *
     * @return the {@link SensorFusionCapabilities}.
     */
    @NonNull
    public abstract SensorFusionCapabilities onGetCapabilities();

    /**
     * Called by the ranging stack to get a configuration for odometry polling to use with this
     * algorithm.
     *
     * @return the {@link OdometryConfig} required by this service.
     */
    @NonNull
    public abstract OdometryConfig onGetOdometryConfig();

    /**
     * Called by the ranging stack to create a new {@link SensorFusionSession}.
     *
     * @param callback the {@link Callback} to receive events.
     * @return the new {@link SensorFusionSession} instance.
     */
    @NonNull
    public abstract SensorFusionSession onCreateSession(
            @NonNull String clientPackageName, @NonNull Callback callback);

    @Nullable
    @Override
    public IBinder onBind(@Nullable Intent intent) {
        return new SensorFusionServiceAdapter(this);
    }

    private static final class SensorFusionServiceAdapter extends ISensorFusionService.Stub {

        private final WeakReference<SensorFusionService> mServiceRef;
        private final ConcurrentHashMap<ParcelUuid, SensorFusionSession> mSessions;

        private SensorFusionServiceAdapter(SensorFusionService service) {
            mServiceRef = new WeakReference<>(service);
            mSessions = new ConcurrentHashMap<>();
        }

        private SensorFusionService getService() throws RemoteException {
            SensorFusionService service = mServiceRef.get();
            if (service == null) {
                throw new RemoteException("SensorFusionService has been destroyed");
            }
            service.enforceCallingOrSelfPermission(
                    PERMISSION_BIND_SENSOR_FUSION_SERVICE, "SensorFusionService");
            return service;
        }

        @PermissionManuallyEnforced
        @Override
        public OdometryConfig getOdometryConfig() throws RemoteException {
            return getService().onGetOdometryConfig();
        }

        @PermissionManuallyEnforced
        @Override
        public SensorFusionCapabilities getCapabilities() throws RemoteException {
            return getService().onGetCapabilities();
        }

        @PermissionManuallyEnforced
        @Override
        public ParcelUuid createSession(ISensorFusionCallbacks callbacks, String clientPackageName)
                throws RemoteException {
            SensorFusionSession session =
                    getService()
                            .onCreateSession(
                                    clientPackageName, new SensorFusionCallbackAdapter(callbacks));
            ParcelUuid id = new ParcelUuid(UUID.randomUUID());
            mSessions.put(id, session);
            return id;
        }

        @PermissionManuallyEnforced
        @Override
        public void start(ParcelUuid id) throws RemoteException {
            SensorFusionService service = getService();
            service.mExecutor.execute(
                    () -> {
                        SensorFusionSession session = mSessions.get(id);
                        if (session != null) {
                            session.start();
                        }
                    });
        }

        @PermissionManuallyEnforced
        @Override
        public void onOdometry(ParcelUuid id, Odometry odometry) throws RemoteException {
            SensorFusionService service = getService();
            service.mExecutor.execute(
                    () -> {
                        SensorFusionSession session = mSessions.get(id);
                        if (session != null) {
                            session.onOdometryData(odometry);
                        }
                    });
        }

        @PermissionManuallyEnforced
        @Override
        public void onRangingData(ParcelUuid id, RangingData data) throws RemoteException {
            SensorFusionService service = getService();
            service.mExecutor.execute(
                    () -> {
                        SensorFusionSession session = mSessions.get(id);
                        if (session != null) {
                            session.onRangingData(data);
                        }
                    });
        }

        @PermissionManuallyEnforced
        @Override
        public void onPeerMotionStateChanged(ParcelUuid id, int motion) throws RemoteException {
            SensorFusionService service = getService();
            service.mExecutor.execute(
                    () -> {
                        SensorFusionSession session = mSessions.get(id);
                        if (session != null) {
                            session.onPeerMotionStateChanged(motion);
                        }
                    });
        }

        @PermissionManuallyEnforced
        @Override
        public void stop(ParcelUuid id) throws RemoteException {
            SensorFusionService service = getService();
            service.mExecutor.execute(
                    () -> {
                        SensorFusionSession session = mSessions.remove(id);
                        if (session != null) {
                            session.stop();
                        }
                    });
        }
    }

    static final class SensorFusionCallbackAdapter implements Callback {
        private final ISensorFusionCallbacks mDelegate;

        private SensorFusionCallbackAdapter(ISensorFusionCallbacks callbacks) {
            mDelegate = callbacks;
        }

        @Override
        public void onFusedData(@NonNull RangingData data) {
            try {
                requireNonNull(
                        requireNonNull(data.getRangingDataExtras()).getSensorFusionSpecificData());
            } catch (NullPointerException e) {
                throw new IllegalArgumentException(
                        "Sensor fusion specific data must be provided "
                                + "when reporting ranging data from a SensorFusionSession",
                        e);
            }

            try {
                mDelegate.onFusedData(data);
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to call onPreciseEstimate", e);
            }
        }
    }
}
