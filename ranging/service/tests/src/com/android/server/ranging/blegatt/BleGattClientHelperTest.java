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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.TakStatus;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.AttributionSource;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;

import androidx.test.filters.SmallTest;

import com.android.server.ranging.RangingInjector;

import com.google.common.util.concurrent.ListenableFuture;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.lang.reflect.Field;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

@RunWith(JUnit4.class)
@SmallTest
public class BleGattClientHelperTest {

    @Rule public final MockitoRule mMockito = MockitoJUnit.rule();

    @Mock private Context mMockContext;
    @Mock private BluetoothManager mMockBluetoothManager;
    @Mock private BluetoothAdapter mMockBluetoothAdapter;
    @Mock private BluetoothLeScanner mMockScanner;
    private ScheduledExecutorService mExecutor = Executors.newSingleThreadScheduledExecutor();
    @Mock private BluetoothGatt mMockGatt;
    @Mock private BluetoothDevice mMockDevice;
    @Mock private Handler mMockHandler;
    @Mock private ScanResult mMockScanResult;
    @Mock private BluetoothGattService mMockGattService;
    @Mock private BluetoothGattCharacteristic mMockGattCharacteristic;
    @Mock private TakStatus mMockTakStatus;

    private static final UUID SERVICE_UUID = UUID.randomUUID();
    private static final UUID CHAR_UUID = UUID.randomUUID();
    private static final byte[] TAK_KEY = new byte[16];
    private static final byte[] AUTH_TOKEN = new byte[16];

    @Mock private AttributionSource mMockAttributionSource;
    @Mock private RangingInjector mMockInjector;

    private BleGattClientHelper mHelper;

    @Before
    public void setUp() throws Exception {
        if (Looper.getMainLooper() == null) {
            Looper.prepareMainLooper();
        }

        when(mMockContext.getSystemService(BluetoothManager.class))
                .thenReturn(mMockBluetoothManager);
        when(mMockContext.getSystemService(Context.BLUETOOTH_SERVICE))
                .thenReturn(mMockBluetoothManager);
        when(mMockBluetoothManager.getAdapter()).thenReturn(mMockBluetoothAdapter);
        when(mMockBluetoothAdapter.isEnabled()).thenReturn(true);
        when(mMockBluetoothAdapter.getBluetoothLeScanner()).thenReturn(mMockScanner);
        when(mMockDevice.connectGatt(
                        eq(mMockContext), eq(false), any(), eq(BluetoothDevice.TRANSPORT_LE)))
                .thenReturn(mMockGatt);
        when(mMockGatt.getDevice()).thenReturn(mMockDevice);

        when(mMockScanResult.getDevice()).thenReturn(mMockDevice);
        when(mMockGattService.getCharacteristic(CHAR_UUID)).thenReturn(mMockGattCharacteristic);
        when(mMockGattCharacteristic.getUuid()).thenReturn(CHAR_UUID);

        when(mMockHandler.post(any(Runnable.class)))
                .thenAnswer(
                        invocation -> {
                            Runnable r = invocation.getArgument(0);
                            r.run();
                            return true;
                        });

        when(mMockInjector.checkBtConnectPermissionForStartDataDelivery(any(), anyString()))
                .thenReturn(true);
        when(mMockInjector.checkBtScanPermissionForStartDataDelivery(any(), anyString()))
                .thenReturn(true);

        mHelper =
                new BleGattClientHelper(
                        mMockContext, mMockAttributionSource, mMockInjector, mExecutor);
        mHelper.setTakParameters(
                SERVICE_UUID,
                CHAR_UUID,
                true, // isTakSupported
                AUTH_TOKEN,
                TAK_KEY);

        // Inject the mocked Handler if necessary for timeouts/tasks
        Field handlerField = BleGattClientHelper.class.getDeclaredField("mHandler");
        handlerField.setAccessible(true);
        handlerField.set(mHelper, mMockHandler);
    }

    @Test
    public void connect_whenBluetoothAdapterDisabled_futureFails() {
        when(mMockBluetoothAdapter.isEnabled()).thenReturn(false);
        ListenableFuture<BluetoothDevice> future = mHelper.connect(null);
        assertTrue(future.isDone());
        assertThrows(ExecutionException.class, future::get);
    }

    @Test
    public void connect_whenBluetoothLeScannerNull_futureFails() {
        when(mMockBluetoothAdapter.getBluetoothLeScanner()).thenReturn(null);
        ListenableFuture<BluetoothDevice> future = mHelper.connect(null);
        assertTrue(future.isDone());
        assertThrows(ExecutionException.class, future::get);
    }

    @Test
    public void connect_noConnectPermission_failsAndRollsBack() {
        when(mMockInjector.checkBtConnectPermissionForStartDataDelivery(any(), anyString()))
                .thenReturn(false);

        ListenableFuture<BluetoothDevice> future = mHelper.connect(null);

        assertTrue(future.isDone());
        Exception exception = assertThrows(Exception.class, future::get);
        assertTrue(exception.getCause() instanceof SecurityException);
        verify(mMockInjector).finishBtScanPermissionForDataDelivery(any());
    }

    @Test
    public void connect_noScanPermission_failsAndRollsBack() {
        when(mMockInjector.checkBtScanPermissionForStartDataDelivery(any(), anyString()))
                .thenReturn(false);

        ListenableFuture<BluetoothDevice> future = mHelper.connect(null);

        assertTrue(future.isDone());
        Exception exception = assertThrows(Exception.class, future::get);
        assertTrue(exception.getCause() instanceof SecurityException);
        verify(mMockInjector).finishBtConnectPermissionForDataDelivery(any());
    }

    @Test
    public void close_whenConnected_finishesPermissions() throws Exception {
        var unused = mHelper.connect(null);
        mHelper.close();

        verify(mMockInjector).finishBtConnectPermissionForDataDelivery(any());
        verify(mMockInjector).finishBtScanPermissionForDataDelivery(any());
    }

    @Test
    public void connect_whenClosedDuringPermissionCheck_abortsAndRollsBack() {
        when(mMockInjector.checkBtConnectPermissionForStartDataDelivery(any(), anyString()))
                .thenAnswer(
                        invocation -> {
                            mHelper.close(); // Simulating the race condition
                            return true;
                        });
        when(mMockInjector.checkBtScanPermissionForStartDataDelivery(any(), anyString()))
                .thenReturn(true);

        ListenableFuture<BluetoothDevice> future = mHelper.connect(null);

        assertTrue(future.isDone());
        ExecutionException exception = assertThrows(ExecutionException.class, future::get);
        assertTrue(exception.getCause() instanceof java.util.concurrent.CancellationException);

        verify(mMockInjector).finishBtConnectPermissionForDataDelivery(any());
        verify(mMockInjector).finishBtScanPermissionForDataDelivery(any());
    }

    @Test
    public void connect_startsScan() {
        ListenableFuture<BluetoothDevice> future = mHelper.connect(null);

        verify(mMockScanner).startScan(any(), any(), any(ScanCallback.class));
        verify(mMockDevice, never())
                .connectGatt(any(), any(Boolean.class), any(), any(Integer.class));
        assertFalse(future.isDone());
    }

    @Test
    public void connect_withProvidedDevice_alreadyConnected_connectsGattImmediately() {
        when(mMockBluetoothManager.getConnectionState(mMockDevice, BluetoothProfile.GATT))
                .thenReturn(BluetoothProfile.STATE_CONNECTED);

        ListenableFuture<BluetoothDevice> future = mHelper.connect(mMockDevice);

        ArgumentCaptor<BluetoothGattCallback> gattCallbackCaptor =
                ArgumentCaptor.forClass(BluetoothGattCallback.class);
        verify(mMockDevice)
                .connectGatt(
                        eq(mMockContext),
                        eq(false),
                        gattCallbackCaptor.capture(),
                        eq(BluetoothDevice.TRANSPORT_LE));
        verify(mMockScanner, never()).startScan(any(), any(), any(ScanCallback.class));
        assertFalse(future.isDone());
    }

    @Test
    public void connect_withProvidedDevice_notConnected_fallsBackToScan() {
        when(mMockBluetoothManager.getConnectionState(mMockDevice, BluetoothProfile.GATT))
                .thenReturn(BluetoothProfile.STATE_DISCONNECTED);

        ListenableFuture<BluetoothDevice> future = mHelper.connect(mMockDevice);

        verify(mMockScanner).startScan(any(), any(), any(ScanCallback.class));
        verify(mMockDevice, never())
                .connectGatt(any(), any(Boolean.class), any(), any(Integer.class));
        assertFalse(future.isDone());
    }

    @Test
    public void onScanFailed_failsFuture() throws Exception {
        ListenableFuture<BluetoothDevice> future = mHelper.connect(null);

        ArgumentCaptor<ScanCallback> scanCallbackCaptor =
                ArgumentCaptor.forClass(ScanCallback.class);
        verify(mMockScanner).startScan(any(), any(), scanCallbackCaptor.capture());

        scanCallbackCaptor.getValue().onScanFailed(1);

        assertTrue(future.isDone());
        ExecutionException exception = assertThrows(ExecutionException.class, future::get);
        assertTrue(exception.getCause() instanceof RuntimeException);
        assertTrue(exception.getCause().getMessage().contains("Scan failed"));
    }

    @Test
    public void close_whenScanning_stopsScan() {
        ListenableFuture<BluetoothDevice> unused = mHelper.connect(null);
        ArgumentCaptor<ScanCallback> scanCallbackCaptor =
                ArgumentCaptor.forClass(ScanCallback.class);
        verify(mMockScanner).startScan(any(), any(), scanCallbackCaptor.capture());

        mHelper.close();

        verify(mMockScanner).stopScan(scanCallbackCaptor.getValue());
    }

    @Test
    public void connect_whenScanResultFound_connectsGatt() {
        ListenableFuture<BluetoothDevice> unused = mHelper.connect(null);

        ArgumentCaptor<ScanCallback> scanCallbackCaptor =
                ArgumentCaptor.forClass(ScanCallback.class);
        verify(mMockScanner).startScan(any(), any(), scanCallbackCaptor.capture());
        ScanCallback scanCallback = scanCallbackCaptor.getValue();

        scanCallback.onScanResult(0, mMockScanResult);

        verify(mMockDevice)
                .connectGatt(eq(mMockContext), eq(false), any(), eq(BluetoothDevice.TRANSPORT_LE));
        verify(mMockScanner).stopScan(scanCallback);
    }

    @Test
    public void onScanResult_connectGattReturnsNull_failsFutureAndDisconnects() throws Exception {
        when(mMockDevice.connectGatt(
                        eq(mMockContext), eq(false), any(), eq(BluetoothDevice.TRANSPORT_LE)))
                .thenReturn(null);

        ListenableFuture<BluetoothDevice> future = mHelper.connect(null);

        ArgumentCaptor<ScanCallback> scanCallbackCaptor =
                ArgumentCaptor.forClass(ScanCallback.class);
        verify(mMockScanner).startScan(any(), any(), scanCallbackCaptor.capture());

        scanCallbackCaptor.getValue().onScanResult(0, mMockScanResult);

        assertTrue(future.isDone());
        ExecutionException exception = assertThrows(ExecutionException.class, future::get);
        assertTrue(exception.getCause() instanceof RuntimeException);
        assertTrue(exception.getCause().getMessage().contains("connectGatt failed"));
    }

    @Test
    public void connect_whenGattFails_futureFails() {
        ListenableFuture<BluetoothDevice> future = mHelper.connect(null);

        ArgumentCaptor<ScanCallback> scanCallbackCaptor =
                ArgumentCaptor.forClass(ScanCallback.class);
        verify(mMockScanner).startScan(any(), any(), scanCallbackCaptor.capture());
        ScanCallback scanCallback = scanCallbackCaptor.getValue();
        scanCallback.onScanResult(0, mMockScanResult);

        ArgumentCaptor<BluetoothGattCallback> gattCallbackCaptor =
                ArgumentCaptor.forClass(BluetoothGattCallback.class);
        verify(mMockDevice)
                .connectGatt(
                        eq(mMockContext),
                        eq(false),
                        gattCallbackCaptor.capture(),
                        eq(BluetoothDevice.TRANSPORT_LE));

        gattCallbackCaptor
                .getValue()
                .onConnectionStateChange(
                        mMockGatt, BluetoothGatt.GATT_FAILURE, BluetoothProfile.STATE_DISCONNECTED);

        assertTrue(future.isDone());
        assertThrows(ExecutionException.class, future::get);
        verify(mMockGatt).close();
        assertNull(mHelper.getConnectedDevice());
    }

    @Test
    public void connect_whenGattConnected_completesFuture() throws Exception {
        ListenableFuture<BluetoothDevice> future = mHelper.connect(null);

        ArgumentCaptor<ScanCallback> scanCallbackCaptor =
                ArgumentCaptor.forClass(ScanCallback.class);
        verify(mMockScanner).startScan(any(), any(), scanCallbackCaptor.capture());
        ScanCallback scanCallback = scanCallbackCaptor.getValue();
        scanCallback.onScanResult(0, mMockScanResult);

        ArgumentCaptor<BluetoothGattCallback> gattCallbackCaptor =
                ArgumentCaptor.forClass(BluetoothGattCallback.class);
        verify(mMockDevice)
                .connectGatt(
                        eq(mMockContext),
                        eq(false),
                        gattCallbackCaptor.capture(),
                        eq(BluetoothDevice.TRANSPORT_LE));

        gattCallbackCaptor
                .getValue()
                .onConnectionStateChange(
                        mMockGatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED);

        assertEquals(mMockDevice, future.get(5, TimeUnit.SECONDS));
        assertEquals(mMockDevice, mHelper.getConnectedDevice());
    }

    @Test
    public void connect_whenAlreadyConnected_returnsImmediateFuture() throws Exception {
        // 1. Do a standard connection to get into the GATT_CONNECTED state
        ListenableFuture<BluetoothDevice> future1 = mHelper.connect(null);

        ArgumentCaptor<ScanCallback> scanCallbackCaptor =
                ArgumentCaptor.forClass(ScanCallback.class);
        verify(mMockScanner).startScan(any(), any(), scanCallbackCaptor.capture());
        scanCallbackCaptor.getValue().onScanResult(0, mMockScanResult);

        ArgumentCaptor<BluetoothGattCallback> gattCallbackCaptor =
                ArgumentCaptor.forClass(BluetoothGattCallback.class);
        verify(mMockDevice)
                .connectGatt(
                        eq(mMockContext),
                        eq(false),
                        gattCallbackCaptor.capture(),
                        eq(BluetoothDevice.TRANSPORT_LE));

        gattCallbackCaptor
                .getValue()
                .onConnectionStateChange(
                        mMockGatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED);

        assertTrue(future1.isDone());

        // 2. Call connect() again when already connected
        ListenableFuture<BluetoothDevice> future2 = mHelper.connect(null);

        // 3. Verify it returns immediately
        assertTrue(future2.isDone());
        assertEquals(mMockDevice, future2.get());

        // Verify startScan was only called once
        verify(mMockScanner, times(1)).startScan(any(), any(), any(ScanCallback.class));
    }

    @Test
    public void onConnectionStateChange_disconnect_cleansUp() throws Exception {
        ListenableFuture<BluetoothDevice> future = mHelper.connect(null);

        ArgumentCaptor<ScanCallback> scanCallbackCaptor =
                ArgumentCaptor.forClass(ScanCallback.class);
        verify(mMockScanner).startScan(any(), any(), scanCallbackCaptor.capture());
        scanCallbackCaptor.getValue().onScanResult(0, mMockScanResult);

        ArgumentCaptor<BluetoothGattCallback> gattCallbackCaptor =
                ArgumentCaptor.forClass(BluetoothGattCallback.class);
        verify(mMockDevice)
                .connectGatt(
                        eq(mMockContext),
                        eq(false),
                        gattCallbackCaptor.capture(),
                        eq(BluetoothDevice.TRANSPORT_LE));

        gattCallbackCaptor
                .getValue()
                .onConnectionStateChange(
                        mMockGatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED);

        assertTrue(future.isDone());

        // Trigger disconnect from server
        gattCallbackCaptor
                .getValue()
                .onConnectionStateChange(
                        mMockGatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_DISCONNECTED);

        verify(mMockGatt).disconnect();
        verify(mMockGatt).close();
        assertNull(mHelper.getConnectedDevice());
    }

    private BluetoothGattCallback establishGattConnection() {
        ListenableFuture<BluetoothDevice> unused = mHelper.connect(null);

        ArgumentCaptor<ScanCallback> scanCallbackCaptor =
                ArgumentCaptor.forClass(ScanCallback.class);
        verify(mMockScanner).startScan(any(), any(), scanCallbackCaptor.capture());
        scanCallbackCaptor.getValue().onScanResult(0, mMockScanResult);

        ArgumentCaptor<BluetoothGattCallback> gattCallbackCaptor =
                ArgumentCaptor.forClass(BluetoothGattCallback.class);
        verify(mMockDevice)
                .connectGatt(
                        eq(mMockContext),
                        eq(false),
                        gattCallbackCaptor.capture(),
                        eq(BluetoothDevice.TRANSPORT_LE));
        BluetoothGattCallback callback = gattCallbackCaptor.getValue();
        callback.onConnectionStateChange(
                mMockGatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED);
        return callback;
    }

    @Test
    public void startTak_whenNotConnected_fails() {
        ListenableFuture<Void> future = mHelper.startTak();

        assertTrue(future.isDone());
        assertThrows(ExecutionException.class, future::get);
    }

    @Test
    public void startTak_whenPeerIsBonded_skipsTakSequence() throws Exception {
        establishGattConnection();
        when(mMockDevice.getBondState()).thenReturn(BluetoothDevice.BOND_BONDED);

        ListenableFuture<Void> takFuture = mHelper.startTak();

        takFuture.get(5, TimeUnit.SECONDS); // Should complete immediately
        verify(mMockGatt, never()).discoverServices();
    }

    @Test
    public void startTak_whenPeerNotBonded_discoversServices() throws Exception {
        establishGattConnection();
        when(mMockDevice.getBondState()).thenReturn(BluetoothDevice.BOND_NONE);

        ListenableFuture<Void> takFuture = mHelper.startTak();

        assertFalse(takFuture.isDone());
        verify(mMockGatt).discoverServices();
    }

    @Test
    public void startTak_whenServicesDiscovered_writesAuthCharacteristic() {
        BluetoothGattCallback gattCallback = establishGattConnection();
        when(mMockDevice.getBondState()).thenReturn(BluetoothDevice.BOND_NONE);
        ListenableFuture<Void> unused = mHelper.startTak();

        when(mMockGatt.getService(SERVICE_UUID)).thenReturn(mMockGattService);

        gattCallback.onServicesDiscovered(mMockGatt, BluetoothGatt.GATT_SUCCESS);

        verify(mMockGatt)
                .writeCharacteristic(
                        mMockGattCharacteristic,
                        AUTH_TOKEN,
                        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
    }

    @Test
    public void startTak_whenCharacteristicWriteSuccess_startsTakSession() {
        BluetoothGattCallback gattCallback = establishGattConnection();
        when(mMockDevice.getBondState()).thenReturn(BluetoothDevice.BOND_NONE);
        ListenableFuture<Void> unused = mHelper.startTak();

        when(mMockGatt.getService(SERVICE_UUID)).thenReturn(mMockGattService);
        gattCallback.onServicesDiscovered(mMockGatt, BluetoothGatt.GATT_SUCCESS);

        gattCallback.onCharacteristicWrite(
                mMockGatt, mMockGattCharacteristic, BluetoothGatt.GATT_SUCCESS);

        verify(mMockDevice)
                .startTakSession(
                        eq(TAK_KEY), eq(new ParcelUuid(SERVICE_UUID)), eq(mExecutor), any());
    }

    @Test
    public void startTak_whenTakSessionEncrypted_completesTakFuture() throws Exception {
        BluetoothGattCallback gattCallback = establishGattConnection();
        when(mMockDevice.getBondState()).thenReturn(BluetoothDevice.BOND_NONE);
        ListenableFuture<Void> takFuture = mHelper.startTak();

        when(mMockGatt.getService(SERVICE_UUID)).thenReturn(mMockGattService);
        gattCallback.onServicesDiscovered(mMockGatt, BluetoothGatt.GATT_SUCCESS);

        gattCallback.onCharacteristicWrite(
                mMockGatt, mMockGattCharacteristic, BluetoothGatt.GATT_SUCCESS);

        ArgumentCaptor<BluetoothDevice.TakCallback> takCallbackCaptor =
                ArgumentCaptor.forClass(BluetoothDevice.TakCallback.class);
        verify(mMockDevice).startTakSession(any(), any(), any(), takCallbackCaptor.capture());

        when(mMockTakStatus.getStatusCode()).thenReturn(BluetoothStatusCodes.SUCCESS);
        when(mMockTakStatus.getState()).thenReturn(BluetoothDevice.TAK_STATE_ENCRYPTED);

        takCallbackCaptor.getValue().onTakSessionStatusChanged(mMockDevice, mMockTakStatus);

        takFuture.get(5, TimeUnit.SECONDS); // Should not throw
    }

    private BluetoothGattCallback establishGattConnectionWithProvidedDevice() {
        when(mMockBluetoothManager.getConnectionState(mMockDevice, BluetoothProfile.GATT))
                .thenReturn(BluetoothProfile.STATE_CONNECTED);
        ListenableFuture<BluetoothDevice> unused = mHelper.connect(mMockDevice);

        ArgumentCaptor<BluetoothGattCallback> gattCallbackCaptor =
                ArgumentCaptor.forClass(BluetoothGattCallback.class);
        verify(mMockDevice)
                .connectGatt(
                        eq(mMockContext),
                        eq(false),
                        gattCallbackCaptor.capture(),
                        eq(BluetoothDevice.TRANSPORT_LE));
        BluetoothGattCallback callback = gattCallbackCaptor.getValue();
        callback.onConnectionStateChange(
                mMockGatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED);
        return callback;
    }

    @Test
    public void startTak_whenPeerTakNotSupported_skipsTakSequence() throws Exception {
        mHelper.setTakParameters(SERVICE_UUID, CHAR_UUID, false, AUTH_TOKEN, TAK_KEY);
        establishGattConnection();

        ListenableFuture<Void> takFuture = mHelper.startTak();

        assertTrue(takFuture.isDone());
        takFuture.get(5, TimeUnit.SECONDS);
        verify(mMockGatt, never()).discoverServices();
    }

    @Test
    public void startTak_whenAlreadyConnected_defersDiscoverServicesUntilServiceChanged()
            throws Exception {
        BluetoothGattCallback gattCallback = establishGattConnectionWithProvidedDevice();
        when(mMockDevice.getBondState()).thenReturn(BluetoothDevice.BOND_NONE);

        ListenableFuture<Void> takFuture = mHelper.startTak();

        assertFalse(takFuture.isDone());
        verify(mMockGatt, never()).discoverServices();

        gattCallback.onServiceChanged(mMockGatt);

        verify(mMockGatt).discoverServices();
    }

    @Test
    public void
            startTak_whenAlreadyConnected_serviceChangedReceivedFirst_discoversServicesImmediately()
                    throws Exception {
        BluetoothGattCallback gattCallback = establishGattConnectionWithProvidedDevice();
        when(mMockDevice.getBondState()).thenReturn(BluetoothDevice.BOND_NONE);

        gattCallback.onServiceChanged(mMockGatt);
        verify(mMockGatt, never()).discoverServices();

        ListenableFuture<Void> takFuture = mHelper.startTak();

        verify(mMockGatt).discoverServices();
        assertFalse(takFuture.isDone());
    }

    @Test
    public void startTak_whenServiceNotFound_completesTakFutureWithFailure() {
        BluetoothGattCallback gattCallback = establishGattConnection();
        when(mMockDevice.getBondState()).thenReturn(BluetoothDevice.BOND_NONE);
        ListenableFuture<Void> takFuture = mHelper.startTak();

        when(mMockGatt.getService(SERVICE_UUID)).thenReturn(null);

        gattCallback.onServicesDiscovered(mMockGatt, BluetoothGatt.GATT_SUCCESS);

        verify(mMockGatt, never()).writeCharacteristic(any(), any(), any(Integer.class));
        assertTrue(takFuture.isDone());
        assertThrows(ExecutionException.class, takFuture::get);
    }

    @Test
    public void startTak_whenAuthCharacteristicNotFound_completesTakFutureWithFailure() {
        BluetoothGattCallback gattCallback = establishGattConnection();
        when(mMockDevice.getBondState()).thenReturn(BluetoothDevice.BOND_NONE);
        ListenableFuture<Void> takFuture = mHelper.startTak();

        when(mMockGatt.getService(SERVICE_UUID)).thenReturn(mMockGattService);
        when(mMockGattService.getCharacteristic(CHAR_UUID)).thenReturn(null);

        gattCallback.onServicesDiscovered(mMockGatt, BluetoothGatt.GATT_SUCCESS);

        verify(mMockGatt, never()).writeCharacteristic(any(), any(), any(Integer.class));
        assertTrue(takFuture.isDone());
        assertThrows(ExecutionException.class, takFuture::get);
    }

    @Test
    public void startTak_whenCharacteristicWriteFails_completesTakFutureWithFailure() {
        BluetoothGattCallback gattCallback = establishGattConnection();
        when(mMockDevice.getBondState()).thenReturn(BluetoothDevice.BOND_NONE);
        ListenableFuture<Void> takFuture = mHelper.startTak();

        when(mMockGatt.getService(SERVICE_UUID)).thenReturn(mMockGattService);
        gattCallback.onServicesDiscovered(mMockGatt, BluetoothGatt.GATT_SUCCESS);

        gattCallback.onCharacteristicWrite(
                mMockGatt, mMockGattCharacteristic, BluetoothGatt.GATT_FAILURE);

        assertTrue(takFuture.isDone());
        assertThrows(ExecutionException.class, takFuture::get);
    }

    @Test
    public void startTak_whenTakSessionFails_completesTakFutureWithFailure() {
        BluetoothGattCallback gattCallback = establishGattConnection();
        when(mMockDevice.getBondState()).thenReturn(BluetoothDevice.BOND_NONE);
        ListenableFuture<Void> takFuture = mHelper.startTak();

        when(mMockGatt.getService(SERVICE_UUID)).thenReturn(mMockGattService);
        gattCallback.onServicesDiscovered(mMockGatt, BluetoothGatt.GATT_SUCCESS);

        gattCallback.onCharacteristicWrite(
                mMockGatt, mMockGattCharacteristic, BluetoothGatt.GATT_SUCCESS);

        ArgumentCaptor<BluetoothDevice.TakCallback> takCallbackCaptor =
                ArgumentCaptor.forClass(BluetoothDevice.TakCallback.class);
        verify(mMockDevice).startTakSession(any(), any(), any(), takCallbackCaptor.capture());

        when(mMockTakStatus.getStatusCode()).thenReturn(BluetoothStatusCodes.ERROR_UNKNOWN);

        takCallbackCaptor.getValue().onTakSessionStatusChanged(mMockDevice, mMockTakStatus);

        assertTrue(takFuture.isDone());
        assertThrows(ExecutionException.class, takFuture::get);
    }
}
