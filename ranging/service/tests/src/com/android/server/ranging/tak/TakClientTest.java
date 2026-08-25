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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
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
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothSocket;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.TakStatus;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.AttributionSource;
import android.content.Context;
import android.os.ParcelUuid;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;

import androidx.test.filters.SmallTest;

import com.android.ranging.flags.Flags;
import com.android.server.ranging.RangingInjector;

import com.google.common.util.concurrent.ListenableFuture;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

@RunWith(JUnit4.class)
@SmallTest
public class TakClientTest {
    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    private static final UUID SERVICE_UUID = UUID.randomUUID();
    private static final int L2CAP_PSM = 123;
    private static final byte[] INITIATOR_AUTH_TOKEN = new byte[] {0x01, 0x02};
    private static final byte[] TAK_KEY = new byte[] {0x03, 0x04};

    @Mock private Context mMockContext;
    @Mock private AttributionSource mMockAttributionSource;
    @Mock private RangingInjector mMockRangingInjector;
    @Mock private BluetoothManager mMockBluetoothManager;
    @Mock private BluetoothAdapter mMockBluetoothAdapter;
    @Mock private BluetoothLeScanner mMockBluetoothLeScanner;
    @Mock private BluetoothDevice mMockBluetoothDevice;
    @Mock private BluetoothSocket mMockBluetoothSocket;
    @Mock private BluetoothGatt mMockBluetoothGatt;

    private ScheduledExecutorService mExecutor;
    private TakClient mTakClient;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mExecutor = Executors.newSingleThreadScheduledExecutor();

        when(mMockContext.getSystemService(BluetoothManager.class))
                .thenReturn(mMockBluetoothManager);
        when(mMockBluetoothManager.getAdapter()).thenReturn(mMockBluetoothAdapter);
        when(mMockBluetoothAdapter.isEnabled()).thenReturn(true);
        when(mMockBluetoothAdapter.getBluetoothLeScanner()).thenReturn(mMockBluetoothLeScanner);

        when(mMockRangingInjector.checkBtConnectPermissionForStartDataDelivery(any(), anyString()))
                .thenReturn(true);
        when(mMockRangingInjector.checkBtScanPermissionForStartDataDelivery(any(), anyString()))
                .thenReturn(true);

        when(mMockBluetoothDevice.createInsecureL2capChannel(anyInt()))
                .thenReturn(mMockBluetoothSocket);

        mTakClient = createTakClient(true /* peerTakSupported */);
    }

    @After
    public void tearDown() {
        if (mTakClient != null) {
            mTakClient.close();
        }
        if (mExecutor != null) {
            mExecutor.shutdownNow();
        }
    }

    private TakClient createTakClient(boolean peerTakSupported) {
        return new TakClient(
                mMockContext,
                mMockAttributionSource,
                mMockRangingInjector,
                mExecutor,
                SERVICE_UUID,
                L2CAP_PSM,
                peerTakSupported,
                INITIATOR_AUTH_TOKEN,
                TAK_KEY);
    }

    @Test
    public void connect_adapterDisabled_returnsFailedFuture() throws Exception {
        when(mMockBluetoothAdapter.isEnabled()).thenReturn(false);

        ListenableFuture<BluetoothDevice> future = mTakClient.connect(null);

        ExecutionException exception =
                assertThrows(ExecutionException.class, () -> future.get(2, TimeUnit.SECONDS));
        assertTrue(exception.getCause() instanceof IllegalStateException);
    }

    @Test
    public void connect_permissionsDenied_returnsFailedFuture() throws Exception {
        when(mMockRangingInjector.checkBtConnectPermissionForStartDataDelivery(any(), anyString()))
                .thenReturn(false);

        ListenableFuture<BluetoothDevice> future = mTakClient.connect(null);

        ExecutionException exception =
                assertThrows(ExecutionException.class, () -> future.get(2, TimeUnit.SECONDS));
        assertTrue(exception.getCause() instanceof SecurityException);
    }

    @Test
    public void connect_withProvidedDeviceAlreadyGattConnected_startsL2capAndReturnsSuccess()
            throws Exception {
        when(mMockBluetoothManager.getConnectionState(mMockBluetoothDevice, BluetoothProfile.GATT))
                .thenReturn(BluetoothProfile.STATE_CONNECTED);

        ListenableFuture<BluetoothDevice> future = mTakClient.connect(mMockBluetoothDevice);

        BluetoothDevice result = future.get(2, TimeUnit.SECONDS);
        assertEquals(mMockBluetoothDevice, result);
        verify(mMockBluetoothDevice).createInsecureL2capChannel(L2CAP_PSM);
        verify(mMockBluetoothSocket).connect();
    }

    @Test
    public void connect_withoutProvidedDevice_startsScan() throws Exception {
        ListenableFuture<BluetoothDevice> future = mTakClient.connect(null);

        ArgumentCaptor<ScanCallback> callbackCaptor = ArgumentCaptor.forClass(ScanCallback.class);
        verify(mMockBluetoothLeScanner)
                .startScan(any(), any(ScanSettings.class), callbackCaptor.capture());

        // Simulate scan result
        ScanResult mockScanResult = mock(ScanResult.class);
        when(mockScanResult.getDevice()).thenReturn(mMockBluetoothDevice);
        when(mMockBluetoothDevice.getBondState()).thenReturn(BluetoothDevice.BOND_NONE);
        when(mMockBluetoothDevice.getAddress()).thenReturn("00:11:22:33:44:55");

        callbackCaptor
                .getValue()
                .onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, mockScanResult);

        BluetoothDevice result = future.get(2, TimeUnit.SECONDS);
        assertEquals(mMockBluetoothDevice, result);
        verify(mMockBluetoothLeScanner).stopScan(callbackCaptor.getValue());
        verify(mMockBluetoothDevice).createInsecureL2capChannel(L2CAP_PSM);
    }

    @Test
    public void connect_withBondedDevice_connectsGatt() throws Exception {
        ListenableFuture<BluetoothDevice> future = mTakClient.connect(null);

        ArgumentCaptor<ScanCallback> callbackCaptor = ArgumentCaptor.forClass(ScanCallback.class);
        verify(mMockBluetoothLeScanner)
                .startScan(any(), any(ScanSettings.class), callbackCaptor.capture());

        ScanResult mockScanResult = mock(ScanResult.class);
        when(mockScanResult.getDevice()).thenReturn(mMockBluetoothDevice);
        when(mMockBluetoothDevice.getBondState()).thenReturn(BluetoothDevice.BOND_BONDED);
        when(mMockBluetoothDevice.getAddress()).thenReturn("00:11:22:33:44:55");

        callbackCaptor
                .getValue()
                .onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, mockScanResult);

        // Verify connectGatt is called
        ArgumentCaptor<BluetoothGattCallback> gattCallbackCaptor =
                ArgumentCaptor.forClass(BluetoothGattCallback.class);
        verify(mMockBluetoothDevice)
                .connectGatt(eq(mMockContext), eq(false), gattCallbackCaptor.capture());

        // Simulate gatt connected
        when(mMockBluetoothGatt.getDevice()).thenReturn(mMockBluetoothDevice);
        gattCallbackCaptor
                .getValue()
                .onConnectionStateChange(
                        mMockBluetoothGatt,
                        BluetoothGatt.GATT_SUCCESS,
                        BluetoothProfile.STATE_CONNECTED);

        BluetoothDevice result = future.get(2, TimeUnit.SECONDS);
        assertEquals(mMockBluetoothDevice, result);
    }

    @Test
    public void startTak_notConnected_returnsFailedFuture() throws Exception {
        ListenableFuture<Void> future = mTakClient.startTak();

        ExecutionException exception =
                assertThrows(ExecutionException.class, () -> future.get(2, TimeUnit.SECONDS));
        assertTrue(exception.getCause() instanceof IllegalStateException);
    }

    @Test
    public void startTak_peerNotSupportingTak_returnsSuccess() throws Exception {
        TakClient client = createTakClient(false /* peerTakSupported */);

        when(mMockBluetoothManager.getConnectionState(mMockBluetoothDevice, BluetoothProfile.GATT))
                .thenReturn(BluetoothProfile.STATE_CONNECTED);

        ListenableFuture<BluetoothDevice> connectFuture = client.connect(mMockBluetoothDevice);
        connectFuture.get(2, TimeUnit.SECONDS);

        ListenableFuture<Void> takFuture = client.startTak();
        takFuture.get(2, TimeUnit.SECONDS); // Should complete successfully immediately

        verify(mMockBluetoothSocket, never()).getOutputStream();
    }

    @Test
    public void startTak_peerBonded_returnsSuccess() throws Exception {
        when(mMockBluetoothManager.getConnectionState(mMockBluetoothDevice, BluetoothProfile.GATT))
                .thenReturn(BluetoothProfile.STATE_CONNECTED);
        when(mMockBluetoothDevice.getBondState()).thenReturn(BluetoothDevice.BOND_BONDED);

        ListenableFuture<BluetoothDevice> connectFuture = mTakClient.connect(mMockBluetoothDevice);
        connectFuture.get(2, TimeUnit.SECONDS);

        ListenableFuture<Void> takFuture = mTakClient.startTak();
        takFuture.get(2, TimeUnit.SECONDS);

        verify(mMockBluetoothSocket, never()).getOutputStream();
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_RANGING_BLE_CS_TAK_BUG_FIX_UPDATES_26_Q_4)
    public void startTak_peerSupportsTak_performsHandshakeAndStartsTakSession() throws Exception {
        Assume.assumeTrue(TakUtils.isTakSupported());

        when(mMockBluetoothManager.getConnectionState(mMockBluetoothDevice, BluetoothProfile.GATT))
                .thenReturn(BluetoothProfile.STATE_CONNECTED);

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        ByteArrayInputStream inputStream = new ByteArrayInputStream(new byte[] {0x01});
        when(mMockBluetoothSocket.getOutputStream()).thenReturn(outputStream);
        when(mMockBluetoothSocket.getInputStream()).thenReturn(inputStream);

        ListenableFuture<BluetoothDevice> connectFuture = mTakClient.connect(mMockBluetoothDevice);
        connectFuture.get(2, TimeUnit.SECONDS);

        ListenableFuture<Void> takFuture = mTakClient.startTak();

        // Wait for startTakSession to be called since it happens on mL2capExecutor
        ArgumentCaptor<BluetoothDevice.TakCallback> takCallbackCaptor =
                ArgumentCaptor.forClass(BluetoothDevice.TakCallback.class);
        verify(mMockBluetoothDevice, org.mockito.Mockito.timeout(2000))
                .startTakSession(
                        eq(TAK_KEY),
                        any(ParcelUuid.class),
                        eq(mExecutor),
                        takCallbackCaptor.capture());

        // Simulate TAK success
        TakStatus mockTakStatus = mock(TakStatus.class);
        when(mockTakStatus.getStatusCode()).thenReturn(BluetoothStatusCodes.SUCCESS);
        when(mockTakStatus.getState()).thenReturn(BluetoothDevice.TAK_STATE_ENCRYPTED);
        takCallbackCaptor.getValue().onTakSessionStatusChanged(mMockBluetoothDevice, mockTakStatus);

        takFuture.get(2, TimeUnit.SECONDS);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_RANGING_BLE_CS_TAK_BUG_FIX_UPDATES_26_Q_4)
    public void startTak_takNotSupportedOnDevice_returnsSuccess() throws Exception {
        Assume.assumeFalse(TakUtils.isTakSupported());

        when(mMockBluetoothManager.getConnectionState(mMockBluetoothDevice, BluetoothProfile.GATT))
                .thenReturn(BluetoothProfile.STATE_CONNECTED);

        ListenableFuture<BluetoothDevice> connectFuture = mTakClient.connect(mMockBluetoothDevice);
        connectFuture.get(2, TimeUnit.SECONDS);

        ListenableFuture<Void> takFuture = mTakClient.startTak();
        takFuture.get(2, TimeUnit.SECONDS);

        verify(mMockBluetoothSocket, never()).getOutputStream();
    }

    @Test
    public void close_cleansUpResources() throws Exception {
        when(mMockBluetoothManager.getConnectionState(mMockBluetoothDevice, BluetoothProfile.GATT))
                .thenReturn(BluetoothProfile.STATE_CONNECTED);

        ListenableFuture<BluetoothDevice> connectFuture = mTakClient.connect(mMockBluetoothDevice);
        connectFuture.get(2, TimeUnit.SECONDS);

        mTakClient.close();

        verify(mMockBluetoothSocket).close();
        verify(mMockRangingInjector)
                .finishBtConnectPermissionForDataDelivery(mMockAttributionSource);
        verify(mMockRangingInjector).finishBtScanPermissionForDataDelivery(mMockAttributionSource);
    }
}
