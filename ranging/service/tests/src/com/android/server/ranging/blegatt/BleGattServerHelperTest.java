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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.AdvertisingSet;
import android.bluetooth.le.AdvertisingSetCallback;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.Context;

import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.UUID;

@RunWith(JUnit4.class)
@SmallTest
public class BleGattServerHelperTest {

    @Rule public final MockitoRule mMockito = MockitoJUnit.rule();

    @Mock private Context mMockContext;
    @Mock private BluetoothManager mMockBluetoothManager;
    @Mock private BluetoothAdapter mMockBluetoothAdapter;
    @Mock private BluetoothLeAdvertiser mMockAdvertiser;
    @Mock private BluetoothGattServer mMockGattServer;
    @Mock private BleGattServerHelper.BleGattServerListener mMockListener;

    private BleGattServerHelper mBleGattServerHelper;
    private final UUID mServiceUuid = UUID.randomUUID();

    @Before
    public void setUp() {
        when(mMockContext.getSystemService(BluetoothManager.class))
                .thenReturn(mMockBluetoothManager);
        when(mMockBluetoothManager.getAdapter()).thenReturn(mMockBluetoothAdapter);
        when(mMockBluetoothAdapter.isEnabled()).thenReturn(true);
        when(mMockBluetoothManager.openGattServer(eq(mMockContext), any()))
                .thenReturn(mMockGattServer);
        when(mMockBluetoothAdapter.getBluetoothLeAdvertiser()).thenReturn(mMockAdvertiser);

        mBleGattServerHelper = new BleGattServerHelper(mMockContext);
    }

    @Test
    public void startServer_bluetoothDisabled_returnsFalse() {
        when(mMockBluetoothAdapter.isEnabled()).thenReturn(false);
        assertFalse(mBleGattServerHelper.startServer(mServiceUuid, mMockListener));
    }

    @Test
    public void startServer_gattServerOpenFails_returnsFalse() {
        when(mMockBluetoothManager.openGattServer(eq(mMockContext), any())).thenReturn(null);
        assertFalse(mBleGattServerHelper.startServer(mServiceUuid, mMockListener));
    }

    @Test
    public void startServer_advertiserNull_returnsFalse() {
        when(mMockBluetoothAdapter.getBluetoothLeAdvertiser()).thenReturn(null);
        assertFalse(mBleGattServerHelper.startServer(mServiceUuid, mMockListener));
        // Verify stopServer cleans up
        verify(mMockGattServer).clearServices();
        verify(mMockGattServer).close();
    }

    @Test
    public void startServer_success() {
        assertTrue(mBleGattServerHelper.startServer(mServiceUuid, mMockListener));
        verify(mMockGattServer).addService(any());
        verify(mMockAdvertiser)
                .startAdvertisingSet(any(), any(), any(), any(), any(), anyInt(), anyInt(), any());
    }

    @Test
    public void startServer_alreadyRunning_returnsTrueAndNoOp() {
        assertTrue(mBleGattServerHelper.startServer(mServiceUuid, mMockListener));
        assertTrue(mBleGattServerHelper.startServer(mServiceUuid, mMockListener));
        verify(mMockGattServer, times(1)).addService(any());
    }

    @Test
    public void stopServer_whenRunning() {
        assertTrue(mBleGattServerHelper.startServer(mServiceUuid, mMockListener));

        // Simulate successful advertising start so we have an AdvertisingSet
        ArgumentCaptor<AdvertisingSetCallback> callbackCaptor =
                ArgumentCaptor.forClass(AdvertisingSetCallback.class);
        verify(mMockAdvertiser)
                .startAdvertisingSet(
                        any(),
                        any(),
                        any(),
                        any(),
                        any(),
                        anyInt(),
                        anyInt(),
                        callbackCaptor.capture());
        AdvertisingSet mockAdvertisingSet = mock(AdvertisingSet.class);
        callbackCaptor
                .getValue()
                .onAdvertisingSetStarted(
                        mockAdvertisingSet, 0, AdvertisingSetCallback.ADVERTISE_SUCCESS);

        mBleGattServerHelper.stopServer();

        verify(mMockAdvertiser).stopAdvertisingSet(callbackCaptor.getValue());
        verify(mMockGattServer).clearServices();
        verify(mMockGattServer).close();
    }

    @Test
    public void startServer_stopServer_startServer_success() {
        assertTrue(mBleGattServerHelper.startServer(mServiceUuid, mMockListener));

        // Simulate successful advertising start
        ArgumentCaptor<AdvertisingSetCallback> callbackCaptor =
                ArgumentCaptor.forClass(AdvertisingSetCallback.class);
        verify(mMockAdvertiser)
                .startAdvertisingSet(
                        any(),
                        any(),
                        any(),
                        any(),
                        any(),
                        anyInt(),
                        anyInt(),
                        callbackCaptor.capture());
        AdvertisingSet mockAdvertisingSet = mock(AdvertisingSet.class);
        callbackCaptor
                .getValue()
                .onAdvertisingSetStarted(
                        mockAdvertisingSet, 0, AdvertisingSetCallback.ADVERTISE_SUCCESS);

        mBleGattServerHelper.stopServer();

        // Second start should succeed
        assertTrue(mBleGattServerHelper.startServer(mServiceUuid, mMockListener));
        // We verify that addService was called twice (once for each start)
        verify(mMockGattServer, times(2)).addService(any());
    }

    @Test
    public void stopServer_notRunning_noOp() {
        mBleGattServerHelper.stopServer();
        verify(mMockGattServer, never()).close();
    }

    @Test
    public void advertisingSetStarted_failure_stopsServer() {
        assertTrue(mBleGattServerHelper.startServer(mServiceUuid, mMockListener));

        ArgumentCaptor<AdvertisingSetCallback> callbackCaptor =
                ArgumentCaptor.forClass(AdvertisingSetCallback.class);
        verify(mMockAdvertiser)
                .startAdvertisingSet(
                        any(),
                        any(),
                        any(),
                        any(),
                        any(),
                        anyInt(),
                        anyInt(),
                        callbackCaptor.capture());

        callbackCaptor
                .getValue()
                .onAdvertisingSetStarted(
                        null, 0, AdvertisingSetCallback.ADVERTISE_FAILED_INTERNAL_ERROR);

        verify(mMockGattServer).clearServices();
        verify(mMockGattServer).close();
    }

    @Test
    public void startServer_differentUuid_stopsAndRestarts() {
        assertTrue(mBleGattServerHelper.startServer(mServiceUuid, mMockListener));

        // Clear invocations to clearly check the restart behavior
        clearInvocations(mMockGattServer, mMockAdvertiser);

        UUID newUuid = UUID.randomUUID();
        assertTrue(mBleGattServerHelper.startServer(newUuid, mMockListener));

        // Verify old server was closed
        verify(mMockGattServer).clearServices();
        verify(mMockGattServer).close();

        // Verify new server added service and started advertising
        verify(mMockGattServer).addService(any());
        verify(mMockAdvertiser)
                .startAdvertisingSet(any(), any(), any(), any(), any(), anyInt(), anyInt(), any());
    }

    @Test
    public void onAdvertisingSetStarted_whenStopped_stopsAdvertisingSet() {
        assertTrue(mBleGattServerHelper.startServer(mServiceUuid, mMockListener));

        ArgumentCaptor<AdvertisingSetCallback> callbackCaptor =
                ArgumentCaptor.forClass(AdvertisingSetCallback.class);
        verify(mMockAdvertiser)
                .startAdvertisingSet(
                        any(),
                        any(),
                        any(),
                        any(),
                        any(),
                        anyInt(),
                        anyInt(),
                        callbackCaptor.capture());

        // Stop the server before the advertising callback fires
        mBleGattServerHelper.stopServer();

        AdvertisingSet mockAdvertisingSet = mock(AdvertisingSet.class);
        callbackCaptor
                .getValue()
                .onAdvertisingSetStarted(
                        mockAdvertisingSet, 0, AdvertisingSetCallback.ADVERTISE_SUCCESS);

        // Verify that the callback immediately stopped the advertising set
        // because the server was no longer running
        verify(mMockAdvertiser).stopAdvertisingSet(callbackCaptor.getValue());
    }

    @Test
    public void onConnectionStateChange_notifiesListener() {
        assertTrue(mBleGattServerHelper.startServer(mServiceUuid, mMockListener));

        ArgumentCaptor<BluetoothGattServerCallback> callbackCaptor =
                ArgumentCaptor.forClass(BluetoothGattServerCallback.class);
        verify(mMockBluetoothManager).openGattServer(eq(mMockContext), callbackCaptor.capture());

        BluetoothDevice mockDevice = mock(BluetoothDevice.class);
        callbackCaptor.getValue().onConnectionStateChange(mockDevice, 0, 2);

        verify(mMockListener).onConnectionStateChange(mockDevice, 0, 2);
    }
}
