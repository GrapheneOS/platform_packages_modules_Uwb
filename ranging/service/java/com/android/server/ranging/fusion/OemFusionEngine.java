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

package com.android.server.ranging.fusion;

import android.annotation.NonNull;
import android.annotation.RequiresNoPermission;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.ParcelUuid;
import android.os.RemoteException;
import android.ranging.MotionState;
import android.ranging.RangingData;
import android.ranging.RangingMeasurement;
import android.ranging.SensorFusionParams;
import android.ranging.sensorfusion.ISensorFusionCallbacks;
import android.ranging.sensorfusion.ISensorFusionService;
import android.ranging.sensorfusion.Odometry;
import android.ranging.sensorfusion.SensorFusionCapabilities;
import android.util.Log;
import android.view.Display;
import android.view.Surface;

import com.android.server.ranging.RangingTechnology;

import com.google.common.util.concurrent.FluentFuture;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * A proxy fusion engine that delegates ranging data to an external OEM Sensor Fusion Service via
 * IPC.
 */
public class OemFusionEngine extends FusionEngine {
    private static final String TAG = OemFusionEngine.class.getSimpleName();

    private final Context mContext;
    private final SensorFusionAlgorithmRegistry mRegistry;
    private final String mClientPackageName;
    private final SensorFusionParams mParams;
    private final FluentFuture<ISensorFusionService> mServiceFuture;
    private final Executor mExecutor;

    private ISensorFusionService mService;
    private SensorFusionCapabilities mCapabilities;
    private ParcelUuid mSessionId;

    private final ISensorFusionCallbacks mCallbacks =
            new ISensorFusionCallbacks.Stub() {
                @RequiresNoPermission
                @Override
                public void onFusedData(RangingData data) {
                    if (mCallback != null) {
                        if (mCapabilities != null
                                && !mCapabilities.isOrientationAdjustmentSupported()) {
                            data = adjustOrientation(data);
                        }
                        mCallback.onData(data);
                    }
                }
            };

    public OemFusionEngine(
            @NonNull Context context,
            @NonNull SensorFusionAlgorithmRegistry registry,
            @NonNull String clientPackageName,
            @NonNull SensorFusionParams params,
            @NonNull Set<RangingTechnology> activeTechnologies) {
        super(new DataFusers.PassthroughDataFuser());
        mContext = context;
        mRegistry = registry;
        mClientPackageName = clientPackageName;
        mParams = params;

        Set<Integer> activeTechInts = new java.util.HashSet<>();
        for (RangingTechnology tech : activeTechnologies) {
            activeTechInts.add(tech.getValue());
        }
        mServiceFuture = mRegistry.getService(mParams, activeTechInts);
        mExecutor = mRegistry.getExecutor();
    }

    @Override
    public FluentFuture<Void> start(@NonNull Callback callback) {
        var unused = super.start(callback);

        return mServiceFuture.transform(
                service -> {
                    mService = service;
                    try {
                        mCapabilities = mService.getCapabilities();
                        mSessionId = mService.createSession(mCallbacks, mClientPackageName);
                        mService.start(mSessionId);
                    } catch (RemoteException e) {
                        Log.e(TAG, "Failed to start remote sensor fusion session", e);
                        throw new RuntimeException("Failed to start session", e);
                    }
                    return null;
                },
                mExecutor);
    }

    private RangingData adjustOrientation(RangingData data) {
        if (data.getAzimuth() == null || mContext == null) {
            return data;
        }
        DisplayManager displayManager = mContext.getSystemService(DisplayManager.class);
        if (displayManager == null) {
            return data;
        }
        Display display = displayManager.getDisplay(Display.DEFAULT_DISPLAY);
        if (display == null) {
            return data;
        }
        int rotation = display.getRotation();
        if (rotation == Surface.ROTATION_0) {
            return data;
        }

        double azimuth = data.getAzimuth().getMeasurement();
        azimuth += switch (rotation) {
            case Surface.ROTATION_90 -> 90;
            case Surface.ROTATION_180 -> 180;
            case Surface.ROTATION_270 -> 270;
            default -> 0;
        };
        // Normalize to [-180, 180]
        while (azimuth > 180) {
            azimuth -= 360;
        }
        while (azimuth <= -180) {
            azimuth += 360;
        }

        RangingMeasurement newAzimuth =
                new RangingMeasurement.Builder()
                        .setMeasurement(azimuth)
                        .setConfidence(data.getAzimuth().getConfidence())
                        .build();

        RangingData.Builder builder = new RangingData.Builder(data);
        builder.setAzimuth(newAzimuth);
        return builder.build();
    }

    @Override
    public void stop() {
        super.stop();
        if (mService != null && mSessionId != null) {
            try {
                mService.stop(mSessionId);
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to stop remote sensor fusion session", e);
            }
        }
    }

    @Override
    public void feed(@NonNull RangingData data) {
        if (mService != null && mSessionId != null) {
            try {
                mService.onRangingData(mSessionId, data);
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to feed ranging data to remote sensor fusion session", e);
            }
        } else {
            Log.w(TAG, "Dropping ranging data; remote sensor fusion session is not ready.");
        }
    }

    @Override
    public void updatePeerMotionState(@NonNull MotionState motion) {
        if (mService != null && mSessionId != null) {
            try {
                mService.onPeerMotionStateChanged(mSessionId, motion.getMotionState());
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to feed motion state to remote sensor fusion session", e);
            }
        } else {
            Log.w(TAG, "Dropping motion state; remote sensor fusion session is not ready.");
        }
    }

    @Override
    public void addOdometry(@NonNull Odometry odometry) {
        if (mService != null && mSessionId != null) {
            try {
                mService.onOdometry(mSessionId, odometry);
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to feed odometry to remote sensor fusion session", e);
            }
        } else {
            Log.w(TAG, "Dropping odometry; remote sensor fusion session is not ready.");
        }
    }

    @Override
    protected @NonNull Set<RangingTechnology> getDataSources() {
        return Collections.emptySet();
    }

    @Override
    public void addDataSource(@NonNull RangingTechnology technology) {}

    @Override
    public void removeDataSource(@NonNull RangingTechnology technology) {}
}
