/*
 * Copyright 2026 The Android Open Source Project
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

import static com.google.common.truth.Truth.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.os.RemoteException;
import android.ranging.SensorFusionParams;
import android.ranging.sensorfusion.ISensorFusionService;
import android.ranging.sensorfusion.SensorFusionCapabilities;
import android.ranging.sensorfusion.SensorFusionService;

import androidx.test.filters.SmallTest;

import com.google.common.util.concurrent.FluentFuture;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@RunWith(JUnit4.class)
@SmallTest
public class SensorFusionAlgorithmRegistryTest {
    @Rule
    public final MockitoRule mMockito = MockitoJUnit.rule();

    @Mock
    private Context mContext;
    @Mock
    private PackageManager mPackageManager;
    @Mock
    private ISensorFusionService mMockService;
    @Mock
    private IBinder mMockBinder;

    private SensorFusionAlgorithmRegistry mRegistry;

    @Before
    public void setup() throws Exception {
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        when(mMockBinder.queryLocalInterface(any())).thenReturn(mMockService);

        SensorFusionCapabilities capabilities = new SensorFusionCapabilities.Builder()
                .setPeerMotionSupported(true)
                .setSupportedTechnologies(Set.of(1))
                .build();
        when(mMockService.getCapabilities()).thenReturn(capabilities);

        mRegistry = new SensorFusionAlgorithmRegistry(
                mContext, Executors.newSingleThreadExecutor());
    }

    private ResolveInfo createResolveInfo(String packageName, String name, boolean isTest) {
        ResolveInfo info = new ResolveInfo();
        info.serviceInfo = new ServiceInfo();
        info.serviceInfo.packageName = packageName;
        info.serviceInfo.name = name;
        info.serviceInfo.permission = SensorFusionService.PERMISSION_BIND_SENSOR_FUSION_SERVICE;
        info.serviceInfo.applicationInfo = new ApplicationInfo();
        if (isTest) {
            info.serviceInfo.applicationInfo.flags |= ApplicationInfo.FLAG_TEST_ONLY;
        }
        return info;
    }

    @Test
    public void testProdServiceDiscoveredAndReturnedByCapabilities() throws Exception {
        ResolveInfo prodInfo = createResolveInfo(
                "com.android.server.ranging.fusion.prod", "ProdService", false);
        List<ResolveInfo> infos = List.of(prodInfo);
        when(mPackageManager.queryIntentServices(any(Intent.class), anyInt())).thenReturn(infos);

        doAnswer(invocation -> {
            ServiceConnection conn = invocation.getArgument(1);
            ComponentName name = new ComponentName(
                    prodInfo.serviceInfo.packageName, prodInfo.serviceInfo.name);
            conn.onServiceConnected(name, mMockBinder);
            return true;
        }).when(mContext).bindService(any(Intent.class), any(ServiceConnection.class), anyInt());

        mRegistry.discoverSensorFusionServices();

        SensorFusionParams params = new SensorFusionParams.Builder()
                .setSensorFusionEnabledWithCapabilities(
                        new SensorFusionParams.Capabilities.Builder()
                                .setPeerMotionSupported(true)
                                .build())
                .build();

        FluentFuture<ISensorFusionService> future = mRegistry.getService(params, Set.of(1));
        ISensorFusionService service = future.get(5, TimeUnit.SECONDS);

        assertThat(service).isNotNull();
        assertThat(service).isEqualTo(mMockService);
    }

    @Test
    public void testTestServiceIsolated() throws Exception {
        ResolveInfo testInfo = createResolveInfo(
                "com.android.server.ranging.fusion.test", "TestService", true);
        List<ResolveInfo> infos = List.of(testInfo);
        when(mPackageManager.queryIntentServices(any(Intent.class), anyInt())).thenReturn(infos);

        doAnswer(invocation -> {
            ServiceConnection conn = invocation.getArgument(1);
            ComponentName name = new ComponentName(
                    testInfo.serviceInfo.packageName, testInfo.serviceInfo.name);
            conn.onServiceConnected(name, mMockBinder);
            return true;
        }).when(mContext).bindService(any(Intent.class), any(ServiceConnection.class), anyInt());

        mRegistry.discoverSensorFusionServices();

        // 1. Verify it's isolated (not returned by capabilities)
        SensorFusionParams paramsByCaps = new SensorFusionParams.Builder()
                .setSensorFusionEnabledWithCapabilities(
                        new SensorFusionParams.Capabilities.Builder()
                                .setPeerMotionSupported(true)
                                .build())
                .build();

        FluentFuture<ISensorFusionService> futureByCaps =
                mRegistry.getService(paramsByCaps, Set.of(1));

        Exception expectedException = null;
        try {
            futureByCaps.get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            expectedException = e;
        }
        assertThat(expectedException).isNotNull();
        assertThat(expectedException.getCause()).isInstanceOf(
                SensorFusionAlgorithmRegistry.AlgorithmNotFoundException.class);

        // 2. Verify it's still accessible by name
        SensorFusionParams paramsByName = new SensorFusionParams.Builder()
                .setSensorFusionEnabledByServiceName(
                        new ComponentName(testInfo.serviceInfo.packageName,
                                testInfo.serviceInfo.name))
                .build();

        FluentFuture<ISensorFusionService> futureByName =
                mRegistry.getService(paramsByName, Set.of(1));
        ISensorFusionService service = futureByName.get(5, TimeUnit.SECONDS);

        assertThat(service).isNotNull();
        assertThat(service).isEqualTo(mMockService);
    }
}
