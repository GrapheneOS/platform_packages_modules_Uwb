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
package com.android.server.ranging.wifipd;

import static org.junit.Assert.assertFalse;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.pm.PackageManager;
import android.net.wifi.rtt.WifiRttManager;

import androidx.test.filters.SmallTest;

import com.android.server.ranging.RangingInjector;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@SmallTest
@RunWith(JUnit4.class)
public class WifiPdCapabilitiesAdapterTest {

    @Mock private Context mContext;
    @Mock private PackageManager mPackageManager;
    @Mock private RangingInjector mRangingInjector;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
    }

    @Test
    public void testIsSupported_featureMissing_returnsFalseAndDoesNotCallGetSystemService() {
        // The device does NOT support WiFi RTT
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT)).thenReturn(false);

        // Check if it is supported
        boolean supported = WifiPdCapabilitiesAdapter.isSupported(mContext, mRangingInjector);

        // It should return false
        assertFalse(supported);

        // And: context.getSystemService(WifiRttManager.class) must NEVER be called
        // to avoid triggering the fatal WTF in SystemServiceRegistry
        verify(mContext, never()).getSystemService(WifiRttManager.class);
        verify(mContext, never()).getSystemService(WifiRttManager.class.getName());
    }

    @Test
    public void testIsSupported_featurePresentButManagerNull_returnsFalseNoCrash() {
        // Given: The device claims to support WiFi RTT, but the manager is not available (null)
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT)).thenReturn(true);
        when(mContext.getSystemService(WifiRttManager.class)).thenReturn(null);

        // Check if it is supported
        boolean supported = WifiPdCapabilitiesAdapter.isSupported(mContext, mRangingInjector);

        // Then: It should return false (and not crash)
        assertFalse(supported);
    }
}
