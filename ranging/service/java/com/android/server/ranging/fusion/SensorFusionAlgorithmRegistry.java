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
import android.annotation.Nullable;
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
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.google.common.util.concurrent.FluentFuture;
import com.google.common.util.concurrent.SettableFuture;

/**
 * Registry for discovering and managing connections to partner-provided Sensor Fusion algorithms.
 */
public class SensorFusionAlgorithmRegistry {
    private static final String TAG = "SensorFusionAlgorithmRegistry";

    private final Context mContext;
    private static class AlgorithmMetadata {
        final ComponentName componentName;
        final SensorFusionCapabilities capabilities;
        final ISensorFusionService service;
        final boolean isDefault;

        AlgorithmMetadata(
                ComponentName componentName,
                SensorFusionCapabilities capabilities,
                ISensorFusionService service,
                boolean isDefault) {
            this.componentName = componentName;
            this.capabilities = capabilities;
            this.service = service;
            this.isDefault = isDefault;
        }
    }

    private final List<AlgorithmMetadata> mAvailableAlgorithms = new ArrayList<>();

    // Removed Callback interface

    public SensorFusionAlgorithmRegistry(@NonNull Context context) {
        mContext = context;
        startDiscovery();
    }

    /**
     * Kicks off asynchronous discovery of all available sensor fusion algorithms to cache
     * their capabilities for later arbitration.
     */
    private void startDiscovery() {
        Intent intent = new Intent(ACTION_SENSOR_FUSION_SERVICE);
        List<ResolveInfo> infos = mContext.getPackageManager().queryIntentServices(
                intent, PackageManager.GET_META_DATA);
        if (infos != null) {
            for (ResolveInfo info : infos) {
                boolean isDefault = false;
                if (info.serviceInfo.metaData != null) {
                    isDefault = info.serviceInfo.metaData.getBoolean(
                            DEFAULT_SENSOR_FUSION_SERVICE_META_DATA, false);
                }
                bindForDiscovery(new ComponentName(
                        info.serviceInfo.packageName, info.serviceInfo.name), isDefault);
            }
        }
    }

    private void bindForDiscovery(ComponentName componentName, boolean isDefault) {
        // Prevent adding duplicates
        synchronized (mAvailableAlgorithms) {
            for (AlgorithmMetadata meta : mAvailableAlgorithms) {
                if (meta.componentName.equals(componentName)) return;
            }
        }

        ServiceConnection connection = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                ISensorFusionService fusionService = ISensorFusionService.Stub.asInterface(service);
                try {
                    SensorFusionCapabilities capabilities = fusionService.getCapabilities();
                    synchronized (mAvailableAlgorithms) {
                        mAvailableAlgorithms.add(new AlgorithmMetadata(
                                componentName, capabilities, fusionService, isDefault));
                    }
                    Log.i(TAG, "Discovered algorithm: " + componentName + " (default="
                            + isDefault + ")");
                } catch (RemoteException e) {
                    Log.e(TAG, "Failed to get capabilities during discovery for: " + name, e);
                    mContext.unbindService(this);
                }
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                synchronized (mAvailableAlgorithms) {
                    mAvailableAlgorithms.removeIf(meta -> meta.componentName.equals(name));
                }
            }
        };
        mContext.bindService(new Intent().setComponent(componentName),
                connection, Context.BIND_AUTO_CREATE);
    }

    /**
     * Finds and provides the best matching Sensor Fusion Service based on the requested params.
     */
    public FluentFuture<ISensorFusionService> getService(
            @NonNull SensorFusionParams params, @NonNull Set<Integer> activeTechnologies) {
        SettableFuture<ISensorFusionService> future = SettableFuture.create();
        String serviceName = params.getSensorFusionEnabledByServiceName();

        if (serviceName != null && !serviceName.isEmpty()) {
            Intent intent = new Intent(ACTION_SENSOR_FUSION_SERVICE);
            intent.setPackage(serviceName);
            List<ResolveInfo> resolveInfos = mContext.getPackageManager().queryIntentServices(
                    intent, PackageManager.GET_META_DATA);
            if (resolveInfos != null && !resolveInfos.isEmpty()) {
                ResolveInfo info = resolveInfos.get(0);
                ComponentName componentName = new ComponentName(
                        info.serviceInfo.packageName, info.serviceInfo.name);
                bindAndNotify(componentName, future);
                return FluentFuture.from(future);
            } else if (params.getSensorFusionEnabledWithCapabilities() == null) {
                Log.e(TAG, "SensorFusionService " + serviceName
                        + " not found, and no capabilities provided");
                future.setException(new RuntimeException(
                        "SensorFusionService " + serviceName + " not found"));
                return FluentFuture.from(future);
            }
        }

        // Arbitrate based on cached capabilities
        AlgorithmMetadata bestMetadata = null;
        SensorFusionParams.Capabilities required = params.getSensorFusionEnabledWithCapabilities();

        if (required != null) {
            synchronized (mAvailableAlgorithms) {
                for (AlgorithmMetadata meta : mAvailableAlgorithms) {
                    if (meetsCapabilities(meta.capabilities, required, activeTechnologies)) {
                        if (bestMetadata == null || meta.isDefault) {
                            bestMetadata = meta;
                            if (meta.isDefault) break; // Default wins ties immediately
                        }
                    }
                }
            }

            if (bestMetadata != null) {
                Log.i(TAG, "Instantly resolved algorithm from cache: "
                        + bestMetadata.componentName);
                future.set(bestMetadata.service);
                return FluentFuture.from(future);
            } else {
                Log.e(TAG, "No compatible SensorFusionService found");
                future.setException(new RuntimeException(
                        "No compatible SensorFusionService found"));
                return FluentFuture.from(future);
            }
        }

        // We only get here if required == null and serviceName == null, but in that case we
        // shouldn't be using OEM fusion.
        future.setException(new RuntimeException(
                "OEM SensorFusion was requested but neither serviceName nor "
                        + "capabilities were provided"));
        return FluentFuture.from(future);
    }

    private boolean meetsCapabilities(
            SensorFusionCapabilities actual,
            SensorFusionParams.Capabilities required,
            Set<Integer> activeTechnologies) {
        if (required != null) {
            if (required.isPeerMotionSupported() && !actual.isPeerMotionSupported()) {
                return false;
            }

            if (required.getAoaEstimationSupportedTechnologies() != null) {
                for (Integer tech : required.getAoaEstimationSupportedTechnologies()) {
                    if (!actual.getAoaEstimationSupportedTechnologies().contains(tech)) {
                        return false;
                    }
                }
            }
        }

        Set<Integer> supported = actual.getSupportedTechnologies();
        if (!supported.isEmpty()) {
            for (Integer tech : activeTechnologies) {
                if (!supported.contains(tech)) {
                    return false;
                }
            }
        }

        return true;
    }

    private void bindAndNotify(
            ComponentName componentName, SettableFuture<ISensorFusionService> future) {
        ServiceConnection connection = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                ISensorFusionService fusionService = ISensorFusionService.Stub.asInterface(service);
                future.set(fusionService);
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                // Connection lost. If the future is already completed, this won't change its state.
            }
        };
        boolean bound = mContext.bindService(
                new Intent().setComponent(componentName), connection, Context.BIND_AUTO_CREATE);
        if (!bound) {
            Log.e(TAG, "Failed to bind to SensorFusionService fallback: " + componentName);
            future.setException(new RuntimeException("Failed to bind to " + componentName));
        }
    }
}
