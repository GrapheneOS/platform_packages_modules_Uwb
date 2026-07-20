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

import static android.ranging.sensorfusion.SensorFusionService.ACTION_SENSOR_FUSION_SERVICE;
import static android.ranging.sensorfusion.SensorFusionService.DEFAULT_SENSOR_FUSION_SERVICE_META_DATA;

import android.annotation.NonNull;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.IBinder;
import android.os.RemoteException;
import android.ranging.SensorFusionParams;
import android.ranging.sensorfusion.ISensorFusionService;
import android.ranging.sensorfusion.SensorFusionCapabilities;
import android.ranging.sensorfusion.SensorFusionService;
import android.util.Log;

import com.google.common.util.concurrent.FluentFuture;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.SettableFuture;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * Registry for discovering and managing connections to partner-provided Sensor Fusion algorithms.
 */
public class SensorFusionAlgorithmRegistry {
    private static final String TAG = "SensorFusionAlgorithmRegistry";

    public static final class AlgorithmNotFoundException extends RuntimeException {
        AlgorithmNotFoundException(String msg) {
            super(msg);
        }
    }

    private record AlgorithmMetadata(
            ComponentName componentName,
            SensorFusionCapabilities capabilities,
            ISensorFusionService service,
            boolean isDefault,
            boolean isTest) {}

    private final Context mContext;
    private final Executor mExecutor;

    private final ConcurrentHashMap<ComponentName, FluentFuture<AlgorithmMetadata>> mAlgorithms =
            new ConcurrentHashMap<>();

    public SensorFusionAlgorithmRegistry(@NonNull Context context, @NonNull Executor executor) {
        mContext = context;
        mExecutor = executor;
    }

    /**
     * Kicks off asynchronous discovery of all available sensor fusion algorithms to cache their
     * capabilities for later arbitration.
     */
    public void discoverSensorFusionServices() {
        Intent intent = new Intent(ACTION_SENSOR_FUSION_SERVICE);
        List<ResolveInfo> infos =
                mContext.getPackageManager()
                        .queryIntentServices(intent, PackageManager.GET_META_DATA);

        synchronized (mAlgorithms) {
            infos.forEach(this::bindService);
        }
    }

    public Executor getExecutor() {
        return mExecutor;
    }

    /** Finds and provides the best matching Sensor Fusion Service based on the requested params. */
    public FluentFuture<ISensorFusionService> getService(
            @NonNull SensorFusionParams params, @NonNull Set<Integer> supportsTechnologies) {
        ComponentName serviceName = params.getSensorFusionEnabledByServiceName();
        SensorFusionParams.Capabilities capabilities =
                params.getSensorFusionEnabledWithCapabilities();

        if (serviceName != null) {
            return getServiceByName(serviceName)
                    .catchingAsync(
                            AlgorithmNotFoundException.class,
                            (e) -> {
                                if (capabilities != null) {
                                    return getServiceByCapabilities(
                                            capabilities, supportsTechnologies);
                                } else {
                                    return Futures.immediateFailedFuture(e);
                                }
                            },
                            mExecutor);
        } else if (capabilities != null) {
            return getServiceByCapabilities(capabilities, supportsTechnologies);
        }

        return FluentFuture.from(
                Futures.immediateFailedFuture(
                        new IllegalStateException(
                                "OEM sensor fusion was requested but neither serviceName nor"
                                        + " capabilities were provided")));
    }

    private FluentFuture<ISensorFusionService> getServiceByName(ComponentName name) {
        FluentFuture<AlgorithmMetadata> bound = mAlgorithms.get(name);
        if (bound != null) {
            return bound.transform(algo -> algo.service, mExecutor);
        }

        Intent intent = new Intent(ACTION_SENSOR_FUSION_SERVICE);
        intent.setComponent(name);
        List<ResolveInfo> resolveInfos =
                mContext.getPackageManager()
                        .queryIntentServices(intent, PackageManager.GET_META_DATA);
        if (resolveInfos.isEmpty()) {
            Log.w(TAG, "SensorFusionService " + name + " not found");
            return FluentFuture.from(
                    Futures.immediateFailedFuture(
                            new AlgorithmNotFoundException(
                                    "SensorFusionService " + name + " not found")));
        }

        bindService(resolveInfos.get(0));
        return getServiceByName(name);
    }

    private FluentFuture<ISensorFusionService> getServiceByCapabilities(
            SensorFusionParams.Capabilities capabilities, Set<Integer> supportsTechnologies) {
        return FluentFuture.from(
                Futures.transform(
                        Futures.successfulAsList(mAlgorithms.values()),
                        (algorithms) -> {
                            if (algorithms == null) {
                                throw new AlgorithmNotFoundException(
                                        "No sensor fusion algorithms are available");
                            }

                            AlgorithmMetadata selected = null;

                            for (AlgorithmMetadata algo : algorithms) {
                                if (algo != null
                                        && !algo.isTest
                                        && meetsCapabilities(
                                                algo.capabilities,
                                                capabilities,
                                                supportsTechnologies)) {
                                    selected = algo;
                                    if (algo.isDefault) break;
                                }
                            }

                            if (selected == null) {
                                throw new AlgorithmNotFoundException(
                                        "Could not find sensor fusion algorithm with capabilities"
                                                + capabilities);
                            }
                            return selected.service;
                        },
                        mExecutor));
    }

    private boolean meetsCapabilities(
            SensorFusionCapabilities actual,
            SensorFusionParams.Capabilities required,
            Set<Integer> supportsTechnologies) {
        if (required.isPeerMotionSupported() && !actual.isPeerMotionSupported()) {
            return false;
        }

        for (Integer tech : required.getAoaEstimationSupportedTechnologies()) {
            if (!actual.getAoaEstimationSupportedTechnologies().contains(tech)) {
                return false;
            }
        }

        Set<Integer> supported = actual.getSupportedTechnologies();
        for (Integer tech : supportsTechnologies) {
            if (!supported.contains(tech)) {
                return false;
            }
        }

        return true;
    }

    private void bindService(ResolveInfo info) {
        ComponentName componentName =
                new ComponentName(info.serviceInfo.packageName, info.serviceInfo.name);

        if (!info.serviceInfo.permission.equals(
                SensorFusionService.PERMISSION_BIND_SENSOR_FUSION_SERVICE)) {
            Log.w(
                    TAG,
                    "Ignoring service "
                            + componentName
                            + " because it is not protected by "
                            + SensorFusionService.PERMISSION_BIND_SENSOR_FUSION_SERVICE);
            return;
        }
        if (mAlgorithms.containsKey(componentName)) {
            return;
        }

        boolean isDefault = info.serviceInfo.metaData != null &&
                info.serviceInfo.metaData.getBoolean(
                        DEFAULT_SENSOR_FUSION_SERVICE_META_DATA, false);

        boolean isTestApp = (info.serviceInfo.applicationInfo != null) &&
                ((info.serviceInfo.applicationInfo.flags
                        & android.content.pm.ApplicationInfo.FLAG_TEST_ONLY) != 0);
        if (!isTestApp) {
            isTestApp = info.serviceInfo.packageName.contains("test");
        }

        final boolean isTest = isTestApp;

        SettableFuture<AlgorithmMetadata> future = SettableFuture.create();
        mAlgorithms.put(componentName, FluentFuture.from(future));

        ServiceConnection connection =
                new ServiceConnection() {
                    @Override
                    public void onServiceConnected(ComponentName name, IBinder service) {
                        ISensorFusionService fusionService =
                                ISensorFusionService.Stub.asInterface(service);
                        Log.i(
                                TAG,
                                "Discovered algo: "
                                        + componentName
                                        + " (default="
                                        + isDefault
                                        + ")");
                        try {
                            SensorFusionCapabilities capabilities = fusionService.getCapabilities();
                            future.set(
                                    new AlgorithmMetadata(
                                            componentName,
                                            capabilities,
                                            fusionService,
                                            isDefault,
                                            isTest));
                        } catch (RemoteException e) {
                            Log.e(
                                    TAG,
                                    "Failed to get capabilities during discovery for: " + name,
                                    e);
                            mContext.unbindService(this);
                            future.setException(
                                    new AlgorithmNotFoundException("Failed to get capabilities"));
                            mAlgorithms.remove(componentName);
                        }
                    }

                    @Override
                    public void onServiceDisconnected(ComponentName name) {
                        mAlgorithms.remove(name);
                    }
                };

        mContext.bindService(
                new Intent().setComponent(componentName), connection, Context.BIND_AUTO_CREATE);
    }
}
