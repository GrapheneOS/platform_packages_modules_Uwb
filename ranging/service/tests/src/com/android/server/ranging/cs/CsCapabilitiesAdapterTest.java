/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.ranging.cs;

import static android.ranging.RangingCapabilities.DISABLED_USER;
import static android.ranging.RangingCapabilities.ENABLED;
import static android.ranging.RangingCapabilities.NOT_SUPPORTED;

import static junit.framework.Assert.assertEquals;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.TakStatus;
import android.bluetooth.le.DistanceMeasurementManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.ranging.RangingDevice;
import android.ranging.ble.cs.BleCsRangingCapabilities;

import androidx.test.filters.SmallTest;

import com.android.ranging.flags.Flags;
import com.android.server.ranging.CapabilitiesProvider;
import com.android.server.ranging.RangingInjector;
import com.android.server.ranging.oob.packets.BleCsCapabilitiesV4;
import com.android.server.ranging.oob.packets.BleRssiCapabilities;
import com.android.server.ranging.oob.packets.Capabilities;
import com.android.server.ranging.oob.packets.Technology;
import com.android.server.ranging.tak.TakUtils;

import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

@RunWith(JUnit4.class)
@SmallTest
public class CsCapabilitiesAdapterTest {

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    private static final String MOCK_MAC_ADDRESS = "00:11:22:33:44:55";
    private static final byte MOCK_SECURITY_LEVEL = (byte) 0;
    private static final byte[] MOCK_MAC_ADDRESS_BYTES =
            new byte[] {0, 0x11, 0x22, 0x33, 0x44, 0x55};
    private static final byte[] MOCK_GATT_SERVICE_UUID = new byte[16];
    private static final short MOCK_L2CAP_PSM = 255;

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
    @Mock private TakStatus mMockTakStatus;
    @Mock private RangingDevice mMockRangingDevice;
    @Mock private DistanceMeasurementManager mMockDistanceMeasurementManager;
    private BleCsCapabilitiesV4 mCsCaps;
    private CsCapabilitiesAdapter mAdapter;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mMockContext.getPackageManager()).thenReturn(mMockPackageManager);
        when(mMockPackageManager.hasSystemFeature(
                PackageManager.FEATURE_BLUETOOTH_LE_CHANNEL_SOUNDING)).thenReturn(true);
        when(mMockBluetoothManager.getAdapter()).thenReturn(mMockBluetoothAdapter);
        when(mMockContext.getSystemService(BluetoothManager.class)).thenReturn(
                mMockBluetoothManager);
        when(mMockRangingInjector.isRangingTechnologyEnabled(any())).thenReturn(true);
        when(mMockRangingInjector.getContext()).thenReturn(mMockContext);
        when(mMockBluetoothAdapter.isDistanceMeasurementSupported()).thenReturn(
                BluetoothStatusCodes.FEATURE_SUPPORTED);
        when(mMockBluetoothDevice.getAddress()).thenReturn(MOCK_MAC_ADDRESS);
        when(mMockBluetoothDevice.getIdentityAddress()).thenReturn(MOCK_MAC_ADDRESS);
        mCsCaps =
                new BleCsCapabilitiesV4.Builder()
                        .setSecurityLevels(MOCK_SECURITY_LEVEL)
                        .setAddress(MOCK_MAC_ADDRESS_BYTES)
                        .setGattServiceUuid(MOCK_GATT_SERVICE_UUID)
                        .setL2capPsm(MOCK_L2CAP_PSM)
                        .setTakInitiatorAuthToken(new byte[16])
                        .setTakKey(new byte[16])
                        .setTakSupported(true)
                        .build();
        mAdapter = new CsCapabilitiesAdapter(mMockContext, mMockListener, mMockRangingInjector);
    }

    @Test
    public void testBleCsEnabled() {
        when(mMockBluetoothAdapter.getState()).thenReturn(BluetoothAdapter.STATE_ON);

        int availability = mAdapter.getAvailability();
        assertEquals(availability, ENABLED);
    }

    @Test
    public void testBleCsDisabled() {
        when(mMockBluetoothAdapter.getState()).thenReturn(BluetoothAdapter.STATE_OFF);

        int availability = mAdapter.getAvailability();
        assertEquals(availability, DISABLED_USER);
    }

    @Test
    public void testBleCsNotSupported() {
        when(mMockPackageManager.hasSystemFeature(
                PackageManager.FEATURE_BLUETOOTH_LE_CHANNEL_SOUNDING)).thenReturn(false);
        CsCapabilitiesAdapter adapter = new CsCapabilitiesAdapter(mMockContext,
                mMockListener, mMockRangingInjector);

        int availability = adapter.getAvailability();
        assertEquals(availability, NOT_SUPPORTED);
    }

    @Test
    public void testFilterPeerCsCapabilities_bondedAndConnected() {
        Map<Technology, Capabilities> peerCapabilities = new HashMap<>();
        peerCapabilities.put(Technology.BleCs, (Capabilities) mCsCaps);
        peerCapabilities.put(Technology.BleRssi, (Capabilities) mCsCaps);

        when(mMockBluetoothAdapter.getBondedDevices()).thenReturn(Set.of(mMockBluetoothDevice));
        when(mMockBluetoothManager.getConnectionState(mMockBluetoothDevice, BluetoothProfile.GATT))
                .thenReturn(BluetoothProfile.STATE_CONNECTED);

        Map<Technology, Capabilities> result =
                CsCapabilitiesAdapter.filterPeerCsCapabilities(
                        peerCapabilities,
                        mMockRangingDevice,
                        mMockBluetoothDevice,
                        null,
                        mMockBluetoothManager,
                        mMockRangingInjector);

        assertTrue(result.containsKey(Technology.BleCs));
        assertFalse(result.containsKey(Technology.BleRssi));
    }

    @Test
    public void testFilterPeerCsCapabilities_notBonded() {
        Map<Technology, Capabilities> peerCapabilities = new HashMap<>();
        peerCapabilities.put(Technology.BleCs, (Capabilities) mCsCaps);
        peerCapabilities.put(Technology.BleRssi, (Capabilities) mCsCaps);

        when(mMockBluetoothAdapter.getBondedDevices()).thenReturn(Set.of());

        Map<Technology, Capabilities> result =
                CsCapabilitiesAdapter.filterPeerCsCapabilities(
                        peerCapabilities,
                        mMockRangingDevice,
                        mMockBluetoothDevice,
                        null,
                        mMockBluetoothManager,
                        mMockRangingInjector);

        assertFalse(result.containsKey(Technology.BleCs));
        assertTrue(result.containsKey(Technology.BleRssi));
    }

    @Test
    public void testFilterPeerCsCapabilities_bondedNotConnected() {
        Map<Technology, Capabilities> peerCapabilities = new HashMap<>();
        peerCapabilities.put(Technology.BleCs, (Capabilities) mCsCaps);
        peerCapabilities.put(Technology.BleRssi, (Capabilities) mCsCaps);

        when(mMockBluetoothAdapter.getBondedDevices()).thenReturn(Set.of(mMockBluetoothDevice));
        when(mMockBluetoothManager.getConnectionState(mMockBluetoothDevice, BluetoothProfile.GATT))
                .thenReturn(BluetoothProfile.STATE_DISCONNECTED);

        Map<Technology, Capabilities> result =
                CsCapabilitiesAdapter.filterPeerCsCapabilities(
                        peerCapabilities,
                        mMockRangingDevice,
                        mMockBluetoothDevice,
                        null,
                        mMockBluetoothManager,
                        mMockRangingInjector);

        assertFalse(result.containsKey(Technology.BleCs));
        assertTrue(result.containsKey(Technology.BleRssi));
    }

    @Test
    public void testFilterPeerCsCapabilities_invalidCapabilities() {
        Capabilities invalidCaps =
                new BleRssiCapabilities.Builder().setAddress(new byte[6]).build();
        Map<Technology, Capabilities> peerCapabilities = new HashMap<>();
        peerCapabilities.put(Technology.BleCs, invalidCaps);

        Map<Technology, Capabilities> result =
                CsCapabilitiesAdapter.filterPeerCsCapabilities(
                        peerCapabilities,
                        mMockRangingDevice,
                        mMockBluetoothDevice,
                        null,
                        mMockBluetoothManager,
                        mMockRangingInjector);

        assertFalse(result.containsKey(Technology.BleCs));
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_RANGING_BLE_CS_TAK_BUG_FIX_UPDATES_26_Q_4)
    public void testFilterPeerCsCapabilities_notBondedAndTakEncrypted() {
        Assume.assumeTrue(TakUtils.isTakSupported());
        when(mMockBluetoothDevice.getBondState()).thenReturn(BluetoothDevice.BOND_NONE);
        when(mMockBluetoothDevice.getTakStatus()).thenReturn(mMockTakStatus);
        when(mMockTakStatus.getState()).thenReturn(BluetoothDevice.TAK_STATE_ENCRYPTED);

        Map<Technology, Capabilities> peerCapabilities = new HashMap<>();
        peerCapabilities.put(Technology.BleCs, (Capabilities) mCsCaps);

        when(mMockBluetoothAdapter.getBondedDevices()).thenReturn(Set.of());
        when(mMockBluetoothManager.getConnectionState(mMockBluetoothDevice, BluetoothProfile.GATT))
                .thenReturn(BluetoothProfile.STATE_CONNECTED);

        Map<Technology, Capabilities> result =
                CsCapabilitiesAdapter.filterPeerCsCapabilities(
                        peerCapabilities,
                        mMockRangingDevice,
                        null,
                        mMockBluetoothDevice,
                        mMockBluetoothManager,
                        mMockRangingInjector);

        assertTrue(result.containsKey(Technology.BleCs));
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_RANGING_BLE_CS_TAK_BUG_FIX_UPDATES_26_Q_4)
    public void testFilterPeerCsCapabilities_notBondedAndNotTakEncrypted() {
        Assume.assumeTrue(TakUtils.isTakSupported());
        when(mMockBluetoothDevice.getBondState()).thenReturn(BluetoothDevice.BOND_NONE);
        when(mMockBluetoothDevice.getTakStatus()).thenReturn(mMockTakStatus);
        when(mMockTakStatus.getState()).thenReturn(BluetoothDevice.TAK_STATE_NONE);

        Map<Technology, Capabilities> peerCapabilities = new HashMap<>();
        peerCapabilities.put(Technology.BleCs, (Capabilities) mCsCaps);

        when(mMockBluetoothAdapter.getBondedDevices()).thenReturn(Set.of());
        when(mMockBluetoothManager.getConnectionState(mMockBluetoothDevice, BluetoothProfile.GATT))
                .thenReturn(BluetoothProfile.STATE_CONNECTED);

        Map<Technology, Capabilities> result =
                CsCapabilitiesAdapter.filterPeerCsCapabilities(
                        peerCapabilities,
                        mMockRangingDevice,
                        mMockBluetoothDevice,
                        mMockBluetoothDevice,
                        mMockBluetoothManager,
                        mMockRangingInjector);

        assertFalse(result.containsKey(Technology.BleCs));
    }

    @Test
    public void testBleCsGetCapabilities_cached() {
        when(mMockBluetoothAdapter.getState()).thenReturn(BluetoothAdapter.STATE_ON);
        when(mMockBluetoothAdapter.getDistanceMeasurementManager())
                .thenReturn(mMockDistanceMeasurementManager);
        when(mMockDistanceMeasurementManager.getChannelSoundingSupportedSecurityLevels())
                .thenReturn(Set.of(1));

        BleCsRangingCapabilities caps1 = mAdapter.getCapabilities();
        assertNotNull(caps1);
        assertEquals(Set.of(1), caps1.getSupportedSecurityLevels());

        BleCsRangingCapabilities caps2 = mAdapter.getCapabilities();
        assertSame(caps1, caps2);

        verify(mMockDistanceMeasurementManager, times(1))
                .getChannelSoundingSupportedSecurityLevels();
    }

    @Test
    public void testBleCsGetCapabilities_invalidatedWhenDisabled() {
        when(mMockBluetoothAdapter.getState()).thenReturn(BluetoothAdapter.STATE_ON);
        when(mMockBluetoothAdapter.getDistanceMeasurementManager())
                .thenReturn(mMockDistanceMeasurementManager);
        when(mMockDistanceMeasurementManager.getChannelSoundingSupportedSecurityLevels())
                .thenReturn(Set.of(1));

        BleCsRangingCapabilities caps1 = mAdapter.getCapabilities();
        assertNotNull(caps1);

        when(mMockBluetoothAdapter.getState()).thenReturn(BluetoothAdapter.STATE_OFF);
        BleCsRangingCapabilities capsOff = mAdapter.getCapabilities();
        assertNull(capsOff);

        when(mMockBluetoothAdapter.getState()).thenReturn(BluetoothAdapter.STATE_ON);
        BleCsRangingCapabilities caps3 = mAdapter.getCapabilities();
        assertNotNull(caps3);

        verify(mMockDistanceMeasurementManager, times(2))
                .getChannelSoundingSupportedSecurityLevels();
    }

    @Test
    public void testShutdown_unregistersReceiverAndClearsCapabilities() {
        when(mMockBluetoothAdapter.getState()).thenReturn(BluetoothAdapter.STATE_ON);
        when(mMockBluetoothAdapter.getDistanceMeasurementManager())
                .thenReturn(mMockDistanceMeasurementManager);
        when(mMockDistanceMeasurementManager.getChannelSoundingSupportedSecurityLevels())
                .thenReturn(Set.of(1));

        BleCsRangingCapabilities caps = mAdapter.getCapabilities();
        assertNotNull(caps);

        mAdapter.shutdown();
        verify(mMockContext).unregisterReceiver(any());

        when(mMockBluetoothAdapter.getState()).thenReturn(BluetoothAdapter.STATE_ON);
        BleCsRangingCapabilities capsAfterShutdown = mAdapter.getCapabilities();
        assertNotNull(capsAfterShutdown);

        verify(mMockDistanceMeasurementManager, times(2))
                .getChannelSoundingSupportedSecurityLevels();
    }
}
