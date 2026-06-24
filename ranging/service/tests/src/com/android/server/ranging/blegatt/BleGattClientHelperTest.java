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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.os.Looper;

import androidx.test.filters.SmallTest;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.SettableFuture;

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
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@RunWith(JUnit4.class)
@SmallTest
public class BleGattClientHelperTest {

    @Rule public final MockitoRule mMockito = MockitoJUnit.rule();

    @Mock private Context mMockContext;
    @Mock private BluetoothManager mMockBluetoothManager;
    @Mock private BluetoothAdapter mMockBluetoothAdapter;
    @Mock private BluetoothLeScanner mMockScanner;
    @Mock private ScheduledExecutorService mMockExecutor;
    @Mock private BluetoothGatt mMockGatt;
    @Mock private BluetoothDevice mMockDevice;

    private BleGattClientHelper mBleGattClientHelper;
    private final UUID mServiceUuid = UUID.randomUUID();

    @Before
    public void setUp() {
        if (Looper.getMainLooper() == null) {
            Looper.prepareMainLooper();
        }

        when(mMockContext.getSystemService(BluetoothManager.class))
                .thenReturn(mMockBluetoothManager);
        when(mMockBluetoothManager.getAdapter()).thenReturn(mMockBluetoothAdapter);
        when(mMockBluetoothAdapter.isEnabled()).thenReturn(true);
        when(mMockBluetoothAdapter.getBluetoothLeScanner()).thenReturn(mMockScanner);
        when(mMockDevice.connectGatt(
                        eq(mMockContext), eq(false), any(), eq(BluetoothDevice.TRANSPORT_LE)))
                .thenReturn(mMockGatt);
        when(mMockGatt.getDevice()).thenReturn(mMockDevice);

        mBleGattClientHelper = new BleGattClientHelper(mMockContext);
    }

    @Test
    public void connect_bluetoothDisabled_fails() {
        when(mMockBluetoothAdapter.isEnabled()).thenReturn(false);
        ListenableFuture<BluetoothDevice> future =
                mBleGattClientHelper.connect(mServiceUuid, mMockExecutor);
        assertTrue(future.isDone());
        ExecutionException exception = assertThrows(ExecutionException.class, () -> future.get());
        assertTrue(exception.getCause() instanceof IllegalStateException);
    }

    @Test
    public void connect_noScanner_fails() {
        when(mMockBluetoothAdapter.getBluetoothLeScanner()).thenReturn(null);
        ListenableFuture<BluetoothDevice> future =
                mBleGattClientHelper.connect(mServiceUuid, mMockExecutor);
        assertTrue(future.isDone());
        ExecutionException exception = assertThrows(ExecutionException.class, () -> future.get());
        assertTrue(exception.getCause() instanceof IllegalStateException);
    }

    @Test
    public void connect_startsScanAndSchedulesTimeout() {
        when(mMockExecutor.schedule(any(Runnable.class), anyLong(), any()))
                .thenReturn(mock(ScheduledFuture.class));
        ListenableFuture<BluetoothDevice> future =
                mBleGattClientHelper.connect(mServiceUuid, mMockExecutor);

        assertFalse(future.isDone());
        verify(mMockScanner).startScan(any(), any(), any(ScanCallback.class));
        verify(mMockExecutor).schedule(any(Runnable.class), eq(5000L), eq(TimeUnit.MILLISECONDS));
    }

    @Test
    public void connect_timeout_failsFuture() {
        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        when(mMockExecutor.schedule(runnableCaptor.capture(), anyLong(), any()))
                .thenReturn(mock(ScheduledFuture.class));

        ListenableFuture<BluetoothDevice> future =
                mBleGattClientHelper.connect(mServiceUuid, mMockExecutor);

        runnableCaptor.getValue().run(); // Simulate timeout

        assertTrue(future.isDone());
        verify(mMockScanner).stopScan(any(ScanCallback.class));

        ExecutionException exception = assertThrows(ExecutionException.class, () -> future.get());
        assertTrue(exception.getCause() instanceof TimeoutException);
    }

    @Test
    public void onScanResult_stopsScan() throws Exception {
        when(mMockExecutor.schedule(any(Runnable.class), anyLong(), any()))
                .thenReturn(mock(ScheduledFuture.class));
        var unused = mBleGattClientHelper.connect(mServiceUuid, mMockExecutor);

        ArgumentCaptor<ScanCallback> scanCallbackCaptor =
                ArgumentCaptor.forClass(ScanCallback.class);
        verify(mMockScanner).startScan(any(), any(), scanCallbackCaptor.capture());

        ScanResult mockResult = mock(ScanResult.class);
        when(mockResult.getDevice()).thenReturn(mMockDevice);

        scanCallbackCaptor.getValue().onScanResult(0, mockResult);

        // Verification that scan stopped once device found.
        verify(mMockScanner).stopScan(scanCallbackCaptor.getValue());
    }

    @Test
    public void onScanFailed_failsFuture() {
        when(mMockExecutor.schedule(any(Runnable.class), anyLong(), any()))
                .thenReturn(mock(ScheduledFuture.class));
        ListenableFuture<BluetoothDevice> future =
                mBleGattClientHelper.connect(mServiceUuid, mMockExecutor);

        ArgumentCaptor<ScanCallback> scanCallbackCaptor =
                ArgumentCaptor.forClass(ScanCallback.class);
        verify(mMockScanner).startScan(any(), any(), scanCallbackCaptor.capture());

        scanCallbackCaptor.getValue().onScanFailed(1);

        assertTrue(future.isDone());
        verify(mMockScanner).stopScan(scanCallbackCaptor.getValue());

        ExecutionException exception = assertThrows(ExecutionException.class, () -> future.get());
        assertTrue(exception.getCause() instanceof RuntimeException);
    }

    @Test
    public void disconnect_cleansUp() {
        mBleGattClientHelper.disconnect();
        assertNull(mBleGattClientHelper.getConnectedDevice());
    }

    private void setInternalState(Object target, String fieldName, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }

    @Test
    public void connect_sameUuid_whenAlreadyConnected_returnsImmediateFuture() throws Exception {
        setInternalState(mBleGattClientHelper, "mIsConnected", true);
        setInternalState(mBleGattClientHelper, "mGatt", mMockGatt);
        setInternalState(mBleGattClientHelper, "mServiceUuid", mServiceUuid);

        ListenableFuture<BluetoothDevice> future =
                mBleGattClientHelper.connect(mServiceUuid, mMockExecutor);

        assertTrue(future.isDone());
        assertEquals(mMockDevice, future.get());
        verify(mMockScanner, never()).startScan(any(), any(), any(ScanCallback.class));
    }

    @Test
    public void connect_differentUuid_whenAlreadyConnected_disconnectsAndReconnects()
            throws Exception {
        setInternalState(mBleGattClientHelper, "mIsConnected", true);
        setInternalState(mBleGattClientHelper, "mGatt", mMockGatt);
        setInternalState(mBleGattClientHelper, "mServiceUuid", mServiceUuid);

        UUID newUuid = UUID.randomUUID();
        when(mMockExecutor.schedule(any(Runnable.class), anyLong(), any()))
                .thenReturn(mock(ScheduledFuture.class));

        ListenableFuture<BluetoothDevice> future =
                mBleGattClientHelper.connect(newUuid, mMockExecutor);

        assertFalse(future.isDone());
        verify(mMockGatt).disconnect();
        verify(mMockGatt).close();
        verify(mMockScanner).startScan(any(), any(), any(ScanCallback.class));
    }

    @Test
    public void onConnectionStateChange_disconnect_cleansUp() throws Exception {
        Field callbackField = BleGattClientHelper.class.getDeclaredField("mGattCallback");
        callbackField.setAccessible(true);
        BluetoothGattCallback gattCallback =
                (BluetoothGattCallback) callbackField.get(mBleGattClientHelper);

        setInternalState(mBleGattClientHelper, "mIsConnected", true);
        setInternalState(mBleGattClientHelper, "mGatt", mMockGatt);

        SettableFuture<BluetoothDevice> mockFuture = SettableFuture.create();
        setInternalState(mBleGattClientHelper, "mAuthFuture", mockFuture);

        gattCallback.onConnectionStateChange(
                mMockGatt,
                BluetoothGatt.GATT_SUCCESS,
                android.bluetooth.BluetoothProfile.STATE_DISCONNECTED);

        assertTrue(mockFuture.isDone());
        ExecutionException exception =
                assertThrows(ExecutionException.class, () -> mockFuture.get());
        assertTrue(exception.getCause() instanceof RuntimeException);

        verify(mMockGatt).disconnect();
        verify(mMockGatt).close();

        Field isConnectedField = BleGattClientHelper.class.getDeclaredField("mIsConnected");
        isConnectedField.setAccessible(true);
        assertFalse((Boolean) isConnectedField.get(mBleGattClientHelper));
    }

    @Test
    public void onScanResult_connectGattReturnsNull_failsFutureAndDisconnects() throws Exception {
        when(mMockExecutor.schedule(any(Runnable.class), anyLong(), any()))
                .thenReturn(mock(ScheduledFuture.class));

        // Replace mHandler with a mock that executes runnables synchronously
        android.os.Handler mockHandler = mock(android.os.Handler.class);
        when(mockHandler.post(any(Runnable.class)))
                .thenAnswer(
                        invocation -> {
                            Runnable r = invocation.getArgument(0);
                            r.run();
                            return true;
                        });
        setInternalState(mBleGattClientHelper, "mHandler", mockHandler);

        when(mMockDevice.connectGatt(
                        eq(mMockContext), eq(false), any(), eq(BluetoothDevice.TRANSPORT_LE)))
                .thenReturn(null);

        ListenableFuture<BluetoothDevice> future =
                mBleGattClientHelper.connect(mServiceUuid, mMockExecutor);

        ArgumentCaptor<ScanCallback> scanCallbackCaptor =
                ArgumentCaptor.forClass(ScanCallback.class);
        verify(mMockScanner).startScan(any(), any(), scanCallbackCaptor.capture());

        ScanResult mockResult = mock(ScanResult.class);
        when(mockResult.getDevice()).thenReturn(mMockDevice);

        scanCallbackCaptor.getValue().onScanResult(0, mockResult);

        assertTrue(future.isDone());
        ExecutionException exception = assertThrows(ExecutionException.class, () -> future.get());
        assertTrue(exception.getCause() instanceof RuntimeException);
        assertTrue(exception.getCause().getMessage().contains("connectGatt failed to start"));

        // Verify disconnect() called and resources cleaned-up
        Field gattField = BleGattClientHelper.class.getDeclaredField("mGatt");
        gattField.setAccessible(true);
        assertNull(gattField.get(mBleGattClientHelper));

        Field isConnectedField = BleGattClientHelper.class.getDeclaredField("mIsConnected");
        isConnectedField.setAccessible(true);
        assertFalse((Boolean) isConnectedField.get(mBleGattClientHelper));

        Field authFutureField = BleGattClientHelper.class.getDeclaredField("mAuthFuture");
        authFutureField.setAccessible(true);
        assertNull(authFutureField.get(mBleGattClientHelper));
    }

    @Test
    public void onConnectionStateChange_statusNotSuccess_failsFutureAndDisconnects()
            throws Exception {
        Field callbackField = BleGattClientHelper.class.getDeclaredField("mGattCallback");
        callbackField.setAccessible(true);
        BluetoothGattCallback gattCallback =
                (BluetoothGattCallback) callbackField.get(mBleGattClientHelper);

        setInternalState(mBleGattClientHelper, "mIsConnected", false);
        setInternalState(mBleGattClientHelper, "mGatt", mMockGatt);

        SettableFuture<BluetoothDevice> mockFuture = SettableFuture.create();
        setInternalState(mBleGattClientHelper, "mAuthFuture", mockFuture);

        gattCallback.onConnectionStateChange(
                mMockGatt,
                BluetoothGatt.GATT_FAILURE,
                android.bluetooth.BluetoothProfile.STATE_CONNECTED);

        assertTrue(mockFuture.isDone());
        ExecutionException exception =
                assertThrows(ExecutionException.class, () -> mockFuture.get());
        assertTrue(exception.getCause() instanceof RuntimeException);
        assertTrue(exception.getCause().getMessage().contains("GATT connection failed: status="));

        verify(mMockGatt).disconnect();
        verify(mMockGatt).close();

        Field isConnectedField = BleGattClientHelper.class.getDeclaredField("mIsConnected");
        isConnectedField.setAccessible(true);
        assertFalse((Boolean) isConnectedField.get(mBleGattClientHelper));
    }

    @Test
    public void onConnectionStateChange_stateConnected_setsFutureAndUpdatesState()
            throws Exception {
        Field callbackField = BleGattClientHelper.class.getDeclaredField("mGattCallback");
        callbackField.setAccessible(true);
        BluetoothGattCallback gattCallback =
                (BluetoothGattCallback) callbackField.get(mBleGattClientHelper);

        setInternalState(mBleGattClientHelper, "mIsConnected", false);
        setInternalState(mBleGattClientHelper, "mGatt", mMockGatt);

        SettableFuture<BluetoothDevice> mockFuture = SettableFuture.create();
        setInternalState(mBleGattClientHelper, "mAuthFuture", mockFuture);

        when(mMockGatt.getDevice()).thenReturn(mMockDevice);

        gattCallback.onConnectionStateChange(
                mMockGatt,
                BluetoothGatt.GATT_SUCCESS,
                android.bluetooth.BluetoothProfile.STATE_CONNECTED);

        assertTrue(mockFuture.isDone());
        assertEquals(mMockDevice, mockFuture.get());

        Field isConnectedField = BleGattClientHelper.class.getDeclaredField("mIsConnected");
        isConnectedField.setAccessible(true);
        assertTrue((Boolean) isConnectedField.get(mBleGattClientHelper));
    }
}
