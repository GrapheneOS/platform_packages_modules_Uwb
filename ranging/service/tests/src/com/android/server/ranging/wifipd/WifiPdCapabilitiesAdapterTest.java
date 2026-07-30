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

import static android.ranging.RangingCapabilities.DISABLED_USER;
import static android.ranging.RangingCapabilities.DISABLED_USER_RESTRICTIONS;
import static android.ranging.RangingCapabilities.ENABLED;
import static android.ranging.RangingCapabilities.NOT_SUPPORTED;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.MacAddress;
import android.net.wifi.WifiManager;
import android.net.wifi.WifiScanner;
import android.net.wifi.rtt.ProximityDetectionCharacteristics;
import android.net.wifi.rtt.WifiRttManager;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.filters.SmallTest;

import com.android.modules.utils.build.SdkLevel;
import com.android.ranging.flags.Flags;
import com.android.server.ranging.CapabilitiesProvider;
import com.android.server.ranging.RangingInjector;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@SmallTest
@RunWith(JUnit4.class)
public class WifiPdCapabilitiesAdapterTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private Context mContext;
    @Mock private PackageManager mPackageManager;
    @Mock private RangingInjector mRangingInjector;
    @Mock private WifiRttManager mWifiRttManager;
    @Mock private WifiManager mWifiManager;
    @Mock private WifiScanner mWifiScanner;
    @Mock private ProximityDetectionCharacteristics mCharacteristics;
    @Mock private CapabilitiesProvider.TechnologyAvailabilityListener mListener;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        assumeTrue(SdkLevel.isAtLeastC());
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

    @Test
    public void testConstructor_unsupported_doesNotRegisterReceiver() {
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT)).thenReturn(false);
        WifiPdCapabilitiesAdapter adapter =
                new WifiPdCapabilitiesAdapter(mContext, mListener, mRangingInjector);
        verify(mContext, never()).registerReceiver(any(), any(), anyInt());
        adapter.shutdown();
    }

    @Test
    public void testGetAvailability_unsupported_returnsNotSupported() {
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT)).thenReturn(false);
        WifiPdCapabilitiesAdapter adapter =
                new WifiPdCapabilitiesAdapter(mContext, mListener, mRangingInjector);
        assertEquals(NOT_SUPPORTED, adapter.getAvailability());
    }

    @Test
    public void testConstructor_supported_registersReceiverAndCallback() {
        setupSupportedMocks();
        WifiPdCapabilitiesAdapter adapter =
                new WifiPdCapabilitiesAdapter(mContext, mListener, mRangingInjector);

        verify(mContext).registerReceiver(
                any(BroadcastReceiver.class), any(), eq(Context.RECEIVER_NOT_EXPORTED));
        verify(mWifiRttManager).registerProximityDetectionMacAddressCallback(any(), any());

        adapter.shutdown();
        verify(mContext).unregisterReceiver(any(BroadcastReceiver.class));
    }

    @Test
    public void testGetAvailability_supported_wifiRttAvailableAndMacPresent_returnsEnabled() {
        setupSupportedMocks();
        when(mWifiRttManager.isAvailable()).thenReturn(true);
        MacAddress mac = MacAddress.fromString("02:00:00:00:00:01");
        when(mWifiRttManager.getProximityDetectionRandomizedMacAddress()).thenReturn(mac);

        WifiPdCapabilitiesAdapter adapter =
                new WifiPdCapabilitiesAdapter(mContext, mListener, mRangingInjector);

        assertEquals(ENABLED, adapter.getAvailability());
    }

    @Test
    public void testGetAvailability_supported_wifiRttAvailableMacNull_returnsDisabledRestr() {
        setupSupportedMocks();
        when(mWifiRttManager.isAvailable()).thenReturn(true);
        when(mWifiRttManager.getProximityDetectionRandomizedMacAddress()).thenReturn(null);

        WifiPdCapabilitiesAdapter adapter =
                new WifiPdCapabilitiesAdapter(mContext, mListener, mRangingInjector);

        assertEquals(DISABLED_USER_RESTRICTIONS, adapter.getAvailability());
    }

    @Test
    public void testGetAvailability_supported_wifiRttNotAvailable_returnsDisabledUser() {
        setupSupportedMocks();
        when(mWifiRttManager.isAvailable()).thenReturn(false);

        WifiPdCapabilitiesAdapter adapter =
                new WifiPdCapabilitiesAdapter(mContext, mListener, mRangingInjector);

        assertEquals(DISABLED_USER, adapter.getAvailability());
    }

    @Test
    public void testWifiStateReceiver_onReceive_notifiesListener() {
        setupSupportedMocks();
        when(mWifiRttManager.isAvailable()).thenReturn(true);
        MacAddress mac = MacAddress.fromString("02:00:00:00:00:01");
        when(mWifiRttManager.getProximityDetectionRandomizedMacAddress()).thenReturn(mac);

        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        WifiPdCapabilitiesAdapter adapter =
                new WifiPdCapabilitiesAdapter(mContext, mListener, mRangingInjector);

        verify(mContext).registerReceiver(
                receiverCaptor.capture(), any(), eq(Context.RECEIVER_NOT_EXPORTED));

        BroadcastReceiver receiver = receiverCaptor.getValue();
        Intent intent = new Intent(WifiManager.WIFI_STATE_CHANGED_ACTION);
        receiver.onReceive(mContext, intent);

        verify(mListener).onAvailabilityChange(
                ENABLED, CapabilitiesProvider.AvailabilityChangedReason.SYSTEM_POLICY);
    }

    private void setupSupportedMocks() {
        mSetFlagsRule.enableFlags(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_2);
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT)).thenReturn(true);
        when(mContext.getSystemService(WifiRttManager.class)).thenReturn(mWifiRttManager);
        when(mContext.getSystemService(WifiManager.class)).thenReturn(mWifiManager);
        when(mContext.getSystemService(WifiScanner.class)).thenReturn(mWifiScanner);
        when(mWifiRttManager.getProximityDetectionCharacteristics()).thenReturn(mCharacteristics);
    }
}
