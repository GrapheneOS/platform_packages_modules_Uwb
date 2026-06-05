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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;

import androidx.test.filters.SmallTest;

import com.android.server.ranging.CapabilitiesProvider;
import com.android.server.ranging.RangingInjector;
import com.android.server.ranging.RangingTechnology;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@RunWith(JUnit4.class)
@SmallTest
public class BleRssiCapabilitiesAdapterTest {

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
}
