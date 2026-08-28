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

package com.android.server.ranging.tak;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.bluetooth.le.AdvertisingSet;
import android.bluetooth.le.AdvertisingSetCallback;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.AttributionSource;
import android.content.Context;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;

import androidx.test.filters.SmallTest;

import com.android.ranging.flags.Flags;
import com.android.server.ranging.RangingInjector;

import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

@RunWith(JUnit4.class)
@SmallTest
public class TakServerTest {
    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Mock private Context mMockContext;
    @Mock private AttributionSource mMockAttributionSource;
    @Mock private RangingInjector mMockRangingInjector;
    @Mock private ScheduledExecutorService mMockExecutor;
    @Mock private TakServer.TakServerConfig mMockConfig;
    @Mock private BluetoothManager mMockBluetoothManager;
    @Mock private BluetoothAdapter mMockBluetoothAdapter;
    @Mock private BluetoothLeAdvertiser mMockAdvertiser;
    @Mock private BluetoothServerSocket mMockServerSocket;
    @Mock private BluetoothSocket mMockSocket;
    @Mock private BluetoothDevice mMockDevice;
    @Mock private InputStream mMockInputStream;
    @Mock private OutputStream mMockOutputStream;
    @Mock private ScheduledFuture<?> mMockFuture;

    private TakServer mTakServer;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);

        when(mMockContext.getSystemService(BluetoothManager.class))
                .thenReturn(mMockBluetoothManager);
        when(mMockBluetoothManager.getAdapter()).thenReturn(mMockBluetoothAdapter);
        when(mMockBluetoothAdapter.isEnabled()).thenReturn(true);
        when(mMockBluetoothAdapter.getBluetoothLeAdvertiser()).thenReturn(mMockAdvertiser);

        when(mMockConfig.getServerSocket()).thenReturn(mMockServerSocket);
        when(mMockConfig.getServiceUuid()).thenReturn(UUID.randomUUID());

        when(mMockRangingInjector.checkBtConnectPermissionForStartDataDelivery(any(), anyString()))
                .thenReturn(true);
        when(mMockRangingInjector.checkBtAdvertisePermissionForStartDataDelivery(
                        any(), anyString()))
                .thenReturn(true);

        when(mMockExecutor.schedule(any(Runnable.class), anyLong(), any(TimeUnit.class)))
                .thenAnswer(invocation -> mMockFuture);
        when(mMockFuture.cancel(anyBoolean())).thenReturn(true);

        mTakServer =
                new TakServer(
                        mMockContext,
                        mMockAttributionSource,
                        mMockRangingInjector,
                        mMockExecutor,
                        mMockConfig);
    }

    @Test
    public void startServer_bluetoothDisabled_returnsFalse() {
        when(mMockBluetoothAdapter.isEnabled()).thenReturn(false);
        assertFalse(mTakServer.startServer());
    }

    @Test
    public void startServer_configSocketNull_returnsFalse() {
        when(mMockConfig.getServerSocket()).thenReturn(null);
        assertFalse(mTakServer.startServer());
    }

    @Test
    public void startServer_connectPermissionDenied_returnsFalse() {
        when(mMockRangingInjector.checkBtConnectPermissionForStartDataDelivery(any(), anyString()))
                .thenReturn(false);
        assertFalse(mTakServer.startServer());
        verify(mMockRangingInjector).finishBtAdvertisePermissionForDataDelivery(any());
    }

    @Test
    public void startServer_advertisePermissionDenied_returnsFalse() {
        when(mMockRangingInjector.checkBtAdvertisePermissionForStartDataDelivery(
                        any(), anyString()))
                .thenReturn(false);
        assertFalse(mTakServer.startServer());
        verify(mMockRangingInjector).finishBtConnectPermissionForDataDelivery(any());
    }

    @Test
    public void startServer_advertiserNull_returnsFalse() {
        when(mMockBluetoothAdapter.getBluetoothLeAdvertiser()).thenReturn(null);
        assertFalse(mTakServer.startServer());
    }

    @Test
    public void startServer_success() throws Exception {
        when(mMockServerSocket.accept()).thenThrow(new IOException()); // Prevent loop
        assertTrue(mTakServer.startServer());
        verify(mMockAdvertiser)
                .startAdvertisingSet(any(), any(), any(), any(), any(), eq(0), eq(0), any());
    }

    @Test
    public void startServer_alreadyRunning_returnsTrue() throws Exception {
        when(mMockServerSocket.accept()).thenThrow(new IOException());
        assertTrue(mTakServer.startServer());
        assertTrue(mTakServer.startServer()); // Second call
        verify(mMockAdvertiser, times(1))
                .startAdvertisingSet(any(), any(), any(), any(), any(), eq(0), eq(0), any());
    }

    @Test
    public void stopServer_cleansUpResources() throws Exception {
        when(mMockServerSocket.accept()).thenThrow(new IOException());
        assertTrue(mTakServer.startServer());

        ArgumentCaptor<AdvertisingSetCallback> captor =
                ArgumentCaptor.forClass(AdvertisingSetCallback.class);
        verify(mMockAdvertiser)
                .startAdvertisingSet(
                        any(), any(), any(), any(), any(), eq(0), eq(0), captor.capture());

        AdvertisingSet mockSet = mock(AdvertisingSet.class);
        captor.getValue()
                .onAdvertisingSetStarted(mockSet, 0, AdvertisingSetCallback.ADVERTISE_SUCCESS);

        mTakServer.stopServer();

        verify(mMockAdvertiser).stopAdvertisingSet(any(AdvertisingSetCallback.class));
        verify(mMockServerSocket).close();
        verify(mMockRangingInjector).finishBtConnectPermissionForDataDelivery(any());
        verify(mMockRangingInjector).finishBtAdvertisePermissionForDataDelivery(any());
    }

    @Test
    public void acceptL2capConnection_takNotSupported_exitsLoop() throws Exception {
        when(mMockConfig.isTakSupported()).thenReturn(false);

        assertTrue(mTakServer.startServer());

        // If TAK is not supported, the server should return immediately without listening.
        // Thus it should never call accept(). We wait a short duration to ensure the background
        // thread has executed and returned without calling accept.
        verify(mMockServerSocket, org.mockito.Mockito.after(500).never()).accept();
        verify(mMockSocket, never()).getInputStream();
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_RANGING_BLE_CS_TAK_BUG_FIX_UPDATES_26_Q_4)
    public void acceptL2capConnection_takSupported_authSucceeds() throws Exception {
        Assume.assumeTrue(TakUtils.isTakSupported());
        when(mMockConfig.isTakSupported()).thenReturn(true);
        byte[] token = new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
        when(mMockConfig.getTakInitiatorAuthToken()).thenReturn(token);
        when(mMockConfig.getTakKey()).thenReturn(token);

        when(mMockServerSocket.accept()).thenReturn(mMockSocket);
        when(mMockSocket.getInputStream()).thenReturn(mMockInputStream);
        when(mMockSocket.getOutputStream()).thenReturn(mMockOutputStream);
        when(mMockSocket.getRemoteDevice()).thenReturn(mMockDevice);

        when(mMockInputStream.read(any(byte[].class), anyInt(), anyInt()))
                .thenAnswer(
                        invocation -> {
                            byte[] buf = invocation.getArgument(0);
                            System.arraycopy(token, 0, buf, 0, 16);
                            return 16; // Return 16 bytes read
                        });

        assertTrue(mTakServer.startServer());

        // It should call startTakSession
        verify(mMockDevice, timeout(1000))
                .startTakSession(eq(token), any(), eq(mMockExecutor), any());
        verify(mMockOutputStream, timeout(1000)).write(0x01);
        verify(mMockFuture, timeout(1000)).cancel(false);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_RANGING_BLE_CS_TAK_BUG_FIX_UPDATES_26_Q_4)
    public void acceptL2capConnection_takSupported_authFails() throws Exception {
        when(mMockConfig.isTakSupported()).thenReturn(true);
        byte[] correctToken = new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
        byte[] wrongToken = new byte[] {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        when(mMockConfig.getTakInitiatorAuthToken()).thenReturn(correctToken);

        when(mMockServerSocket.accept())
                .thenReturn(mMockSocket)
                .thenThrow(new IOException("stop loop"));
        when(mMockSocket.getInputStream()).thenReturn(mMockInputStream);
        when(mMockSocket.getOutputStream()).thenReturn(mMockOutputStream);

        when(mMockInputStream.read(any(byte[].class), anyInt(), anyInt()))
                .thenAnswer(
                        invocation -> {
                            byte[] buf = invocation.getArgument(0);
                            System.arraycopy(wrongToken, 0, buf, 0, 16);
                            return 16;
                        });

        assertTrue(mTakServer.startServer());

        verify(mMockOutputStream, timeout(1000)).write(0x00);
        verify(mMockSocket, timeout(1000)).close();
    }

    @Test
    public void startServer_advertisingTimeout_stopsServer() throws Exception {
        ArgumentCaptor<Runnable> timeoutCaptor = ArgumentCaptor.forClass(Runnable.class);
        ArgumentCaptor<AdvertisingSetCallback> advCaptor =
                ArgumentCaptor.forClass(AdvertisingSetCallback.class);
        when(mMockServerSocket.accept()).thenThrow(new IOException());

        assertTrue(mTakServer.startServer());

        verify(mMockAdvertiser)
                .startAdvertisingSet(
                        any(), any(), any(), any(), any(), eq(0), eq(0), advCaptor.capture());
        AdvertisingSet mockSet = mock(AdvertisingSet.class);
        advCaptor
                .getValue()
                .onAdvertisingSetStarted(mockSet, 0, AdvertisingSetCallback.ADVERTISE_SUCCESS);

        verify(mMockExecutor)
                .schedule(timeoutCaptor.capture(), eq(15000L), eq(TimeUnit.MILLISECONDS));

        timeoutCaptor.getValue().run();

        verify(mMockAdvertiser).stopAdvertisingSet(any(AdvertisingSetCallback.class));
        verify(mMockServerSocket).close();
        verify(mMockRangingInjector).finishBtConnectPermissionForDataDelivery(any());
        verify(mMockRangingInjector).finishBtAdvertisePermissionForDataDelivery(any());
    }
}
