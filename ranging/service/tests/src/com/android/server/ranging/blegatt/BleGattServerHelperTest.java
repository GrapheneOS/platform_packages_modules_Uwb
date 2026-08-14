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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.AdvertisingSet;
import android.bluetooth.le.AdvertisingSetCallback;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.AttributionSource;
import android.content.Context;
import android.os.ParcelUuid;

import androidx.test.filters.SmallTest;

import com.android.server.ranging.RangingInjector;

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
import java.util.concurrent.ScheduledExecutorService;

@RunWith(JUnit4.class)
@SmallTest
public class BleGattServerHelperTest {

    @Rule public final MockitoRule mMockito = MockitoJUnit.rule();

    @Mock private Context mMockContext;
    @Mock private BluetoothManager mMockBluetoothManager;
    @Mock private BluetoothAdapter mMockBluetoothAdapter;
    @Mock private BluetoothLeAdvertiser mMockAdvertiser;
    @Mock private BluetoothGattServer mMockGattServer;
    @Mock private ScheduledExecutorService mMockExecutor;
    @Mock private BluetoothDevice mMockDevice;
    @Mock private BluetoothGattCharacteristic mMockCharacteristic;

    private static final byte[] WRONG_TOKEN = new byte[16];
    private static final byte[] TEST_DATA_BYTE = new byte[] {0x01};

    @Mock private AttributionSource mMockAttributionSource;
    @Mock private RangingInjector mMockInjector;

    private BleGattServerHelper mBleGattServerHelper;
    private BleGattServerHelper.BleGattServerConfig mConfig;

    @Before
    public void setUp() {
        when(mMockContext.getSystemService(BluetoothManager.class))
                .thenReturn(mMockBluetoothManager);
        when(mMockBluetoothManager.getAdapter()).thenReturn(mMockBluetoothAdapter);
        when(mMockBluetoothAdapter.isEnabled()).thenReturn(true);
        when(mMockBluetoothManager.openGattServer(eq(mMockContext), any()))
                .thenReturn(mMockGattServer);
        when(mMockBluetoothAdapter.getBluetoothLeAdvertiser()).thenReturn(mMockAdvertiser);

        mConfig = new BleGattServerHelper.BleGattServerConfig();

        when(mMockInjector.checkBtConnectPermissionForStartDataDelivery(
                        any(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(true);
        when(mMockInjector.checkBtAdvertisePermissionForStartDataDelivery(
                        any(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(true);

        mBleGattServerHelper =
                new BleGattServerHelper(
                        mMockContext,
                        mMockAttributionSource,
                        mMockInjector,
                        mMockExecutor,
                        mConfig);
        when(mMockCharacteristic.getUuid()).thenReturn(mConfig.getCharacteristicUuid());
    }

    @Test
    public void startServer_bluetoothDisabled_returnsFalse() {
        when(mMockBluetoothAdapter.isEnabled()).thenReturn(false);

        boolean result = mBleGattServerHelper.startServer();

        assertFalse(result);
    }

    @Test
    public void startServer_gattServerOpenFails_returnsFalse() {
        when(mMockBluetoothManager.openGattServer(eq(mMockContext), any())).thenReturn(null);

        boolean result = mBleGattServerHelper.startServer();

        assertFalse(result);
    }

    @Test
    public void startServer_advertiserNull_returnsFalseAndCleansUp() {
        when(mMockBluetoothAdapter.getBluetoothLeAdvertiser()).thenReturn(null);

        boolean result = mBleGattServerHelper.startServer();

        assertFalse(result);
        verify(mMockGattServer).clearServices();
        verify(mMockGattServer).close();
    }

    @Test
    public void startServer_happyPath_startsSuccessfully() {

        boolean result = mBleGattServerHelper.startServer();

        assertTrue(result);
        verify(mMockGattServer).addService(any());
        verify(mMockAdvertiser)
                .startAdvertisingSet(any(), any(), any(), any(), any(), anyInt(), anyInt(), any());
    }

    @Test
    public void startServer_noConnectPermission_failsAndRollsBack() {
        when(mMockInjector.checkBtConnectPermissionForStartDataDelivery(
                        any(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(false);

        boolean result = mBleGattServerHelper.startServer();

        assertFalse(result);
        verify(mMockInjector).finishBtAdvertisePermissionForDataDelivery(any());
    }

    @Test
    public void startServer_whenStoppedDuringPermissionCheck_abortsAndRollsBack() {
        when(mMockInjector.checkBtConnectPermissionForStartDataDelivery(
                        any(), org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(
                        invocation -> {
                            mBleGattServerHelper.stopServer(); // Simulate race condition
                            return true;
                        });

        when(mMockInjector.checkBtAdvertisePermissionForStartDataDelivery(
                        any(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(true);

        boolean result = mBleGattServerHelper.startServer();

        assertFalse(result);
        verify(mMockInjector).finishBtConnectPermissionForDataDelivery(any());
        verify(mMockInjector).finishBtAdvertisePermissionForDataDelivery(any());
    }

    @Test
    public void startServer_noAdvertisePermission_failsAndRollsBack() {
        when(mMockInjector.checkBtAdvertisePermissionForStartDataDelivery(
                        any(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(false);

        boolean result = mBleGattServerHelper.startServer();

        assertFalse(result);
        verify(mMockInjector).finishBtConnectPermissionForDataDelivery(any());
    }

    @Test
    public void stopServer_whenRunning_finishesPermissions() {
        mBleGattServerHelper.startServer();

        mBleGattServerHelper.stopServer();

        verify(mMockInjector).finishBtConnectPermissionForDataDelivery(any());
        verify(mMockInjector).finishBtAdvertisePermissionForDataDelivery(any());
    }

    @Test
    public void startServer_alreadyRunning_doesNothing() {
        mBleGattServerHelper.startServer();

        boolean result = mBleGattServerHelper.startServer();

        assertTrue(result);
        verify(mMockGattServer, times(1)).addService(any());
    }

    @Test
    public void stopServer_whenRunning_stopsAdvertisingAndCleansUp() {
        mBleGattServerHelper.startServer();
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
    public void stopServer_notRunning_doesNothing() {

        mBleGattServerHelper.stopServer();

        verify(mMockGattServer, never()).close();
    }

    @Test
    public void advertisingSetStarted_failedToStart_stopsServer() {
        mBleGattServerHelper.startServer();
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
    public void onCharacteristicWriteRequest_wrongUuid_returnsNotSupported() {
        mBleGattServerHelper.startServer();
        ArgumentCaptor<BluetoothGattServerCallback> gattServerCallbackCaptor =
                ArgumentCaptor.forClass(BluetoothGattServerCallback.class);
        verify(mMockBluetoothManager)
                .openGattServer(eq(mMockContext), gattServerCallbackCaptor.capture());
        BluetoothGattServerCallback callback = gattServerCallbackCaptor.getValue();

        when(mMockCharacteristic.getUuid()).thenReturn(UUID.randomUUID());

        callback.onCharacteristicWriteRequest(
                mMockDevice, 123, mMockCharacteristic, false, true, 0, TEST_DATA_BYTE);

        verify(mMockGattServer)
                .sendResponse(
                        eq(mMockDevice),
                        eq(123),
                        eq(BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED),
                        eq(0),
                        any());
    }

    @Test
    public void onCharacteristicWriteRequest_wrongAuthToken_returnsFailure() {
        mBleGattServerHelper.startServer();
        ArgumentCaptor<BluetoothGattServerCallback> gattServerCallbackCaptor =
                ArgumentCaptor.forClass(BluetoothGattServerCallback.class);
        verify(mMockBluetoothManager)
                .openGattServer(eq(mMockContext), gattServerCallbackCaptor.capture());
        BluetoothGattServerCallback callback = gattServerCallbackCaptor.getValue();

        callback.onCharacteristicWriteRequest(
                mMockDevice, 123, mMockCharacteristic, false, true, 0, WRONG_TOKEN);

        verify(mMockGattServer)
                .sendResponse(
                        eq(mMockDevice), eq(123), eq(BluetoothGatt.GATT_FAILURE), eq(0), any());
    }

    @Test
    public void onCharacteristicWriteRequest_correctAuthToken_startsTakAndReturnsSuccess() {
        mBleGattServerHelper.startServer();
        ArgumentCaptor<BluetoothGattServerCallback> gattServerCallbackCaptor =
                ArgumentCaptor.forClass(BluetoothGattServerCallback.class);
        verify(mMockBluetoothManager)
                .openGattServer(eq(mMockContext), gattServerCallbackCaptor.capture());
        BluetoothGattServerCallback callback = gattServerCallbackCaptor.getValue();

        callback.onCharacteristicWriteRequest(
                mMockDevice,
                123,
                mMockCharacteristic,
                false,
                true,
                0,
                mConfig.getGattInitiatorAuthToken());

        verify(mMockDevice)
                .startTakSession(
                        eq(mConfig.getTakKey()),
                        eq(new ParcelUuid(mConfig.getServiceUuid())),
                        eq(mMockExecutor),
                        any());
        verify(mMockGattServer)
                .sendResponse(
                        eq(mMockDevice),
                        eq(123),
                        eq(BluetoothGatt.GATT_SUCCESS),
                        eq(0),
                        eq(mConfig.getGattInitiatorAuthToken()));
    }
}
