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

package com.android.server.ranging.uwb;

import static android.ranging.RangingCapabilities.DISABLED_USER;
import static android.ranging.RangingCapabilities.ENABLED;
import static android.ranging.RangingCapabilities.NOT_SUPPORTED;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.pm.PackageManager;

import androidx.test.filters.SmallTest;

import com.android.ranging.uwb.backend.internal.RangingCapabilities;
import com.android.ranging.uwb.backend.internal.UwbServiceImpl;
import com.android.server.ranging.CapabilitiesProvider;
import com.android.server.ranging.RangingInjector;
import com.android.server.ranging.RangingTechnology;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;

@RunWith(JUnit4.class)
@SmallTest
public class UwbCapabilitiesAdapterTest {
    @Mock private Context mMockContext;
    @Mock private PackageManager mMockPackageManager;
    @Mock private RangingInjector mMockRangingInjector;
    @Mock private CapabilitiesProvider.TechnologyAvailabilityListener mMockListener;
    @Mock private RangingCapabilities mMockBackendCapabilities;
    @Mock private UwbServiceImpl mMockUwbService;

    @Before
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        when(mMockContext.getSystemService(PackageManager.class)).thenReturn(mMockPackageManager);
        when(mMockContext.getPackageManager()).thenReturn(mMockPackageManager);

        // Default to supported for static checks
        when(mMockPackageManager.hasSystemFeature(PackageManager.FEATURE_UWB)).thenReturn(true);
        when(mMockRangingInjector.isRangingTechnologyEnabled(any())).thenReturn(true);

        when(mMockUwbService.getRangingCapabilities()).thenReturn(mMockBackendCapabilities);
    }

    @Test
    public void testIsSupported_true() {
        assertThat(UwbCapabilitiesAdapter.isSupported(mMockContext, mMockRangingInjector)).isTrue();
    }

    @Test
    public void testIsSupported_false_noSystemFeature() {
        when(mMockPackageManager.hasSystemFeature(PackageManager.FEATURE_UWB)).thenReturn(false);
        assertThat(UwbCapabilitiesAdapter.isSupported(mMockContext, mMockRangingInjector))
                .isFalse();
    }

    @Test
    public void testIsSupported_false_disabledByInjector() {
        when(mMockRangingInjector.isRangingTechnologyEnabled(RangingTechnology.UWB))
                .thenReturn(false);
        assertThat(UwbCapabilitiesAdapter.isSupported(mMockContext, mMockRangingInjector))
                .isFalse();
    }

    @Test
    public void testUwbAvailability_nullService() {
        UwbCapabilitiesAdapter adapter =
                new UwbCapabilitiesAdapter(
                        mMockContext, RangingTechnology.UWB, mMockListener, (UwbServiceImpl) null);
        assertThat(adapter.getAvailability()).isEqualTo(NOT_SUPPORTED);
    }

    @Test
    public void testUwbAvailability_enabled() {
        UwbCapabilitiesAdapter adapter =
                new UwbCapabilitiesAdapter(
                        mMockContext, RangingTechnology.UWB, mMockListener, mMockUwbService);
        when(mMockUwbService.isAvailable()).thenReturn(true);
        assertThat(adapter.getAvailability()).isEqualTo(ENABLED);
    }

    @Test
    public void testUwbAvailability_disabledUser() {
        UwbCapabilitiesAdapter adapter =
                new UwbCapabilitiesAdapter(
                        mMockContext, RangingTechnology.UWB, mMockListener, mMockUwbService);
        when(mMockUwbService.isAvailable()).thenReturn(false);
        assertThat(adapter.getAvailability()).isEqualTo(DISABLED_USER);
    }

    @Test
    public void testUwb4abNbMmsAvailability_supportedByBackend() {
        UwbCapabilitiesAdapter adapter =
                new UwbCapabilitiesAdapter(
                        mMockContext,
                        RangingTechnology.UWB_4AB_NB_MMS,
                        mMockListener,
                        mMockUwbService);
        com.android.ranging.uwb.backend.internal.Uwb4abCapabilities mock4abCapabilities =
                mock(com.android.ranging.uwb.backend.internal.Uwb4abCapabilities.class);
        when(mMockBackendCapabilities.getUwb4abCapabilities()).thenReturn(mock4abCapabilities);
        when(mock4abCapabilities.getSupportedRangingModes()).thenReturn(List.of(1));
        when(mock4abCapabilities.getSupportedPhyParameterSets()).thenReturn(List.of(1));
        when(mMockUwbService.isAvailable()).thenReturn(true);
        assertThat(adapter.getAvailability()).isEqualTo(ENABLED);
    }

    @Test
    public void testUwb4abNbMmsAvailability_notSupportedByBackend() {
        UwbCapabilitiesAdapter adapter =
                new UwbCapabilitiesAdapter(
                        mMockContext,
                        RangingTechnology.UWB_4AB_NB_MMS,
                        mMockListener,
                        mMockUwbService);
        when(mMockBackendCapabilities.getUwb4abCapabilities()).thenReturn(null);
        when(mMockUwbService.isAvailable()).thenReturn(true);
        assertThat(adapter.getAvailability()).isEqualTo(NOT_SUPPORTED);
    }
}
