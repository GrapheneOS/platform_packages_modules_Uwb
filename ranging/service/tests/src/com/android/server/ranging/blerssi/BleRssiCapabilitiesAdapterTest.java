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

package com.android.server.ranging.blerssi;

import static android.ranging.RangingCapabilities.DISABLED_USER;
import static android.ranging.RangingCapabilities.ENABLED;
import static android.ranging.RangingCapabilities.NOT_SUPPORTED;

import static junit.framework.Assert.assertEquals;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.ranging.RangingDevice;

import androidx.test.filters.SmallTest;

import com.android.server.ranging.CapabilitiesProvider;
import com.android.server.ranging.RangingInjector;
import com.android.server.ranging.RangingTechnology;
import com.android.server.ranging.oob.packets.BleRssiCapabilities;
import com.android.server.ranging.oob.packets.Capabilities;
import com.android.server.ranging.oob.packets.Technology;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.HashMap;
import java.util.Map;

@RunWith(JUnit4.class)
@SmallTest
public class BleRssiCapabilitiesAdapterTest {

    private static final String MOCK_MAC_ADDRESS = "00:11:22:33:44:55";
    private static final byte[] MOCK_MAC_ADDRESS_BYTES =
            new byte[] {0, 0x11, 0x22, 0x33, 0x44, 0x55};

    @Mock
    private Context mMockContext;
    @Mock
    private CapabilitiesProvider.TechnologyAvailabilityListener mMockListener;
    @Mock
    private PackageManager mMockPackageManager;
    @Mock
    private RangingInjector mMockRangingInjector;
    @Mock
    private BluetoothManager mMockBluetoothManager;
    @Mock
    private BluetoothAdapter mMockBluetoothAdapter;
    @Mock
    private BluetoothDevice mMockBluetoothDevice;
    @Mock
    private RangingDevice mMockRangingDevice;
    private BleRssiCapabilities mBleRssiCaps;
    private BleRssiCapabilitiesAdapter mAdapter;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);

        when(mMockRangingInjector.isRangingTechnologyEnabled(eq(RangingTechnology.RSSI)))
                .thenReturn(true);

        when(mMockContext.getPackageManager()).thenReturn(mMockPackageManager);
        when(mMockPackageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)).thenReturn(
                true);
        when(mMockContext.getSystemService(BluetoothManager.class)).thenReturn(
                mMockBluetoothManager);
        when(mMockBluetoothManager.getAdapter()).thenReturn(mMockBluetoothAdapter);
        when(mMockBluetoothAdapter.getState()).thenReturn(BluetoothAdapter.STATE_ON);
        when(mMockBluetoothDevice.getAddress()).thenReturn(MOCK_MAC_ADDRESS);
        mBleRssiCaps = new BleRssiCapabilities.Builder().setAddress(MOCK_MAC_ADDRESS_BYTES).build();
        mAdapter = new BleRssiCapabilitiesAdapter(mMockContext, mMockListener,
                mMockRangingInjector);
    }

    @Test
    public void testBleRssiEnabled() {
        BluetoothAdapter bluetoothAdapter = mock(BluetoothAdapter.class);
        when(mMockBluetoothManager.getAdapter()).thenReturn(bluetoothAdapter);
        when(bluetoothAdapter.getState()).thenReturn(BluetoothAdapter.STATE_ON);

        int availability = mAdapter.getAvailability();
        assertEquals(availability, ENABLED);
    }

    @Test
    public void testBleRssiDisabled() {
        BluetoothAdapter bluetoothAdapter = mock(BluetoothAdapter.class);
        when(mMockBluetoothManager.getAdapter()).thenReturn(bluetoothAdapter);
        when(bluetoothAdapter.getState()).thenReturn(BluetoothAdapter.STATE_OFF);

        int availability = mAdapter.getAvailability();
        assertEquals(availability, DISABLED_USER);
    }

    @Test
    public void testBleRssiNotSupported() {
        when(mMockContext.getSystemService(BluetoothManager.class)).thenReturn(null);
        BleRssiCapabilitiesAdapter adapter = new BleRssiCapabilitiesAdapter(mMockContext,
                mMockListener, mMockRangingInjector);

        int availability = adapter.getAvailability();
        assertEquals(availability, NOT_SUPPORTED);
    }

    @Test
    public void testBluetoothStateChangeTriggersAvailabilityCallback() {
        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);

        verify(mMockContext)
                .registerReceiver(
                        receiverCaptor.capture(),
                        any(IntentFilter.class),
                        eq(Context.RECEIVER_NOT_EXPORTED));

        BroadcastReceiver receiver = receiverCaptor.getValue();
        Intent intent = new Intent(BluetoothAdapter.ACTION_STATE_CHANGED);
        receiver.onReceive(mMockContext, intent);

        verify(mMockListener)
                .onAvailabilityChange(
                        eq(ENABLED),
                        eq(CapabilitiesProvider.AvailabilityChangedReason.SYSTEM_POLICY));
    }

    @Test
    public void testFilterPeerBleRssiCapabilities_connected() {
        Map<Technology, Capabilities> peerCapabilities = new HashMap<>();
        peerCapabilities.put(Technology.BleRssi, (Capabilities) mBleRssiCaps);

        when(mMockBluetoothManager.getConnectionState(mMockBluetoothDevice, BluetoothProfile.GATT))
                .thenReturn(BluetoothProfile.STATE_CONNECTED);

        Map<Technology, Capabilities> result =
                BleRssiCapabilitiesAdapter.filterPeerBleRssiCapabilities(
                        peerCapabilities,
                        mMockRangingDevice,
                        mMockBluetoothDevice,
                        mMockBluetoothManager,
                        mMockRangingInjector);

        assertTrue(result.containsKey(Technology.BleRssi));
    }

    @Test
    public void testFilterPeerBleRssiCapabilities_notConnected() {
        Map<Technology, Capabilities> peerCapabilities = new HashMap<>();
        peerCapabilities.put(Technology.BleRssi, (Capabilities) mBleRssiCaps);

        when(mMockBluetoothManager.getConnectionState(mMockBluetoothDevice, BluetoothProfile.GATT))
                .thenReturn(BluetoothProfile.STATE_DISCONNECTED);

        Map<Technology, Capabilities> result =
                BleRssiCapabilitiesAdapter.filterPeerBleRssiCapabilities(
                        peerCapabilities,
                        mMockRangingDevice,
                        mMockBluetoothDevice,
                        mMockBluetoothManager,
                        mMockRangingInjector);

        assertFalse(result.containsKey(Technology.BleRssi));
    }

    @Test
    public void testFilterPeerBleRssiCapabilities_nullDevice() {
        Map<Technology, Capabilities> peerCapabilities = new HashMap<>();
        peerCapabilities.put(Technology.BleRssi, (Capabilities) mBleRssiCaps);

        Map<Technology, Capabilities> result =
                BleRssiCapabilitiesAdapter.filterPeerBleRssiCapabilities(
                        peerCapabilities,
                        mMockRangingDevice,
                        null,
                        mMockBluetoothManager,
                        mMockRangingInjector);

        assertFalse(result.containsKey(Technology.BleRssi));
    }

    @Test
    public void testIsSupported_true() {
        when(mMockPackageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE))
                .thenReturn(true);
        when(mMockRangingInjector.isRangingTechnologyEnabled(RangingTechnology.RSSI))
                .thenReturn(true);
        assertTrue(BleRssiCapabilitiesAdapter.isSupported(mMockContext, mMockRangingInjector));
    }

    @Test
    public void testIsSupported_false_noBleFeature() {
        when(mMockPackageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE))
                .thenReturn(false);
        when(mMockRangingInjector.isRangingTechnologyEnabled(RangingTechnology.RSSI))
                .thenReturn(true);
        assertFalse(BleRssiCapabilitiesAdapter.isSupported(mMockContext, mMockRangingInjector));
    }

    @Test
    public void testIsSupported_false_rssiDisabled() {
        when(mMockPackageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE))
                .thenReturn(true);
        when(mMockRangingInjector.isRangingTechnologyEnabled(RangingTechnology.RSSI))
                .thenReturn(false);
        assertFalse(BleRssiCapabilitiesAdapter.isSupported(mMockContext, mMockRangingInjector));
    }

    @Test
    public void testIsAvailable_nullManager() {
        when(mMockContext.getSystemService(BluetoothManager.class)).thenReturn(null);
        BleRssiCapabilitiesAdapter adapter =
                new BleRssiCapabilitiesAdapter(mMockContext, mMockListener, mMockRangingInjector);
        assertFalse(adapter.isAvailable());
    }

    @Test
    public void testIsAvailable_nullAdapter() {
        when(mMockBluetoothManager.getAdapter()).thenReturn(null);
        assertFalse(mAdapter.isAvailable());
    }

    @Test
    public void testShutdown_unregistersReceiver() {
        mAdapter.shutdown();
        verify(mMockContext).unregisterReceiver(any());
    }
}
