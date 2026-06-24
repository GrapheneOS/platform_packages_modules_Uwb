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

package com.android.server.ranging.blegatt;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.when;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;

import androidx.test.filters.SmallTest;

import com.android.server.ranging.RangingInjector;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@RunWith(JUnit4.class)
@SmallTest
public class BleGattUtilsTest {

    private static final String TEST_MAC_ADDRESS_1 = "11:22:33:44:55:66";
    private static final String TEST_MAC_ADDRESS_2 = "AA:BB:CC:DD:EE:FF";
    private static final String INVALID_MAC_ADDRESS_1 = "not-a-mac-address";
    private static final String INVALID_MAC_ADDRESS_2 = "also-not-a-mac";
    private static final String TEST_UUID_STRING = "00001101-0000-1000-8000-00805f9b34fb";

    @Rule public final MockitoRule mMockito = MockitoJUnit.rule();

    @Mock private Context mMockContext;
    @Mock private BluetoothManager mMockBluetoothManager;
    @Mock private BluetoothAdapter mMockBluetoothAdapter;
    @Mock private RangingInjector mMockInjector;
    @Mock private BluetoothDevice mMockDevice1;
    @Mock private BluetoothDevice mMockDevice2;

    @Before
    public void setUp() {
        when(mMockInjector.getContext()).thenReturn(mMockContext);
        when(mMockContext.getSystemService(BluetoothManager.class))
                .thenReturn(mMockBluetoothManager);
        when(mMockBluetoothManager.getAdapter()).thenReturn(mMockBluetoothAdapter);
    }

    @Test
    public void getBondedBluetoothDevice_nullInjector_returnsNull() {
        assertNull(BleGattUtils.getBondedBluetoothDevice(TEST_MAC_ADDRESS_2, null, null));
    }

    @Test
    public void getBondedBluetoothDevice_noBluetoothAdapter_returnsNull() {
        when(mMockBluetoothManager.getAdapter()).thenReturn(null);
        assertNull(BleGattUtils.getBondedBluetoothDevice(TEST_MAC_ADDRESS_2, null, mMockInjector));
    }

    @Test
    public void getBondedBluetoothDevice_noBondedDevices_returnsNull() {
        when(mMockBluetoothAdapter.getBondedDevices()).thenReturn(new HashSet<>());
        assertNull(BleGattUtils.getBondedBluetoothDevice(TEST_MAC_ADDRESS_2, null, mMockInjector));
    }

    @Test
    public void getBondedBluetoothDevice_matchUserProvidedAddress() {
        Set<BluetoothDevice> bondedDevices = new HashSet<>();
        when(mMockDevice1.getAddress()).thenReturn(TEST_MAC_ADDRESS_1);
        when(mMockDevice2.getAddress()).thenReturn(TEST_MAC_ADDRESS_2);
        bondedDevices.add(mMockDevice1);
        bondedDevices.add(mMockDevice2);
        when(mMockBluetoothAdapter.getBondedDevices()).thenReturn(bondedDevices);

        BluetoothDevice result =
                BleGattUtils.getBondedBluetoothDevice(TEST_MAC_ADDRESS_2, null, mMockInjector);
        assertEquals(mMockDevice2, result);
    }

    @Test
    public void getBondedBluetoothDevice_matchUserProvidedIdentityAddress() {
        Set<BluetoothDevice> bondedDevices = new HashSet<>();
        when(mMockDevice1.getAddress()).thenReturn(TEST_MAC_ADDRESS_1);
        when(mMockDevice1.getIdentityAddress()).thenReturn(TEST_MAC_ADDRESS_2);
        bondedDevices.add(mMockDevice1);
        when(mMockBluetoothAdapter.getBondedDevices()).thenReturn(bondedDevices);

        BluetoothDevice result =
                BleGattUtils.getBondedBluetoothDevice(TEST_MAC_ADDRESS_2, null, mMockInjector);
        assertEquals(mMockDevice1, result);
    }

    @Test
    public void getBondedBluetoothDevice_matchPeripheralProvidedAddress() {
        Set<BluetoothDevice> bondedDevices = new HashSet<>();
        when(mMockDevice1.getAddress()).thenReturn(TEST_MAC_ADDRESS_1);
        when(mMockDevice2.getAddress()).thenReturn(TEST_MAC_ADDRESS_2);
        bondedDevices.add(mMockDevice1);
        bondedDevices.add(mMockDevice2);
        when(mMockBluetoothAdapter.getBondedDevices()).thenReturn(bondedDevices);

        BluetoothDevice result =
                BleGattUtils.getBondedBluetoothDevice(null, TEST_MAC_ADDRESS_1, mMockInjector);
        assertEquals(mMockDevice1, result);
    }

    @Test
    public void getBondedBluetoothDevice_prioritizeUserProvidedAddress() {
        Set<BluetoothDevice> bondedDevices = new HashSet<>();
        when(mMockDevice1.getAddress()).thenReturn(TEST_MAC_ADDRESS_1);
        when(mMockDevice2.getAddress()).thenReturn(TEST_MAC_ADDRESS_2);
        bondedDevices.add(mMockDevice1);
        bondedDevices.add(mMockDevice2);
        when(mMockBluetoothAdapter.getBondedDevices()).thenReturn(bondedDevices);

        BluetoothDevice result =
                BleGattUtils.getBondedBluetoothDevice(
                        TEST_MAC_ADDRESS_2, TEST_MAC_ADDRESS_1, mMockInjector);
        assertEquals(mMockDevice2, result);
    }

    @Test
    public void uuidToBytes_nullUuid_returnsZeros() {
        byte[] expected = new byte[16];
        assertArrayEquals(expected, BleGattUtils.uuidToBytes(null));
    }

    @Test
    public void uuidToBytes_validUuid_returnsBytes() {
        UUID uuid = UUID.fromString(TEST_UUID_STRING);
        byte[] bytes = BleGattUtils.uuidToBytes(uuid);
        assertEquals(16, bytes.length);
        assertEquals(uuid, BleGattUtils.bytesToUuid(bytes));
    }

    @Test
    public void bytesToUuid_nullBytes_returnsZeroUuid() {
        UUID expected = new UUID(0, 0);
        assertEquals(expected, BleGattUtils.bytesToUuid(null));
    }

    @Test
    public void bytesToUuid_invalidLength_returnsZeroUuid() {
        UUID expected = new UUID(0, 0);
        assertEquals(expected, BleGattUtils.bytesToUuid(new byte[15]));
        assertEquals(expected, BleGattUtils.bytesToUuid(new byte[17]));
        assertEquals(expected, BleGattUtils.bytesToUuid(new byte[0]));
    }

    @Test
    public void getBondedBluetoothDevice_malformedAddress_returnsNull() {
        Set<BluetoothDevice> bondedDevices = new HashSet<>();
        when(mMockDevice1.getAddress()).thenReturn(TEST_MAC_ADDRESS_1);
        bondedDevices.add(mMockDevice1);
        when(mMockBluetoothAdapter.getBondedDevices()).thenReturn(bondedDevices);

        assertNull(
                BleGattUtils.getBondedBluetoothDevice(
                        INVALID_MAC_ADDRESS_1, INVALID_MAC_ADDRESS_2, mMockInjector));
    }
}
