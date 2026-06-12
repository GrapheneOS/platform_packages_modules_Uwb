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

package com.android.server.ranging.uwb;

import static android.ranging.raw.RawRangingDevice.UPDATE_RATE_NORMAL;
import static android.ranging.uwb.UwbRangingParams.CONFIG_MULTICAST_DS_TWR;
import static android.ranging.uwb.UwbRangingParams.CONFIG_UNICAST_DS_TWR;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.AlarmManager;
import android.app.AppOpsManager;
import android.content.AttributionSource;
import android.content.Context;
import android.content.pm.PackageManager;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.ranging.RangingDevice;
import android.ranging.SessionConfig;
import android.ranging.uwb.DlTdoaRangingParams;
import android.ranging.uwb.UwbAddress;
import android.ranging.uwb.UwbComplexChannel;
import android.ranging.uwb.UwbRangingParams;

import androidx.test.filters.SmallTest;

import com.android.ranging.flags.Flags;
import com.android.ranging.uwb.backend.internal.DtTagParameters;
import com.android.ranging.uwb.backend.internal.RangingController;
import com.android.ranging.uwb.backend.internal.RangingPosition;
import com.android.ranging.uwb.backend.internal.RangingSessionCallback;
import com.android.ranging.uwb.backend.internal.RangingTag;
import com.android.ranging.uwb.backend.internal.UwbDevice;
import com.android.server.ranging.RangingAdapter;
import com.android.server.ranging.RangingInjector;
import com.android.server.ranging.RangingTechnology;
import com.android.server.ranging.common.RangingUtils.InternalReason;
import com.android.server.ranging.cs.CsConfig;

import com.google.common.collect.ImmutableBiMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.util.concurrent.MoreExecutors;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.List;
import java.util.Map;

@RunWith(JUnit4.class)
@SmallTest
@SuppressWarnings("ConstantConditions")
public class UwbAdapterTest {

    @Rule
    public final MockitoRule mMockito = MockitoJUnit.rule();

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private Context mMockContext;
    @Mock
    private RangingController mMockUwbClient;

    @Mock
    private AttributionSource mMockAttributionSource;

    @Mock
    private RangingInjector mMockRangingInjector;

    @Mock
    private RangingAdapter.Callback mMockCallback;

    @Mock
    private UwbDevice mMockLocalDevice;
    @Mock
    private AlarmManager mMockAlarmManager;
    @Mock private AppOpsManager mMockAppOpsManager;
    @Mock private AttributionSource mMockNonPrivilegedAttributionSource;

    /** Class under test */
    private UwbAdapter mUwbAdapter;

    private UwbConfig generateConfig(Map<RangingDevice, UwbAddress> peers) {
        return new UwbConfig.Builder(
                new UwbRangingParams.Builder(
                        10,
                        peers.size() == 1 ? CONFIG_UNICAST_DS_TWR : CONFIG_MULTICAST_DS_TWR,
                        UwbAddress.fromBytes(new byte[]{1, 2}),
                        mock(UwbAddress.class))
                        .setComplexChannel(
                                new UwbComplexChannel.Builder()
                                        .setChannel(9)
                                        .setPreambleIndex(11)
                                        .build())
                        .setRangingUpdateRate(UPDATE_RATE_NORMAL)
                        .build())
                .setPeerAddresses(ImmutableBiMap.copyOf(peers))
                .build();
    }

    @Before
    public void setup() {
        when(mMockContext.getPackageManager().hasSystemFeature(PackageManager.FEATURE_UWB))
                .thenReturn(true);
        when(mMockRangingInjector.isRangingTechnologyEnabled(any())).thenReturn(true);
        when(mMockContext.getSystemService(AlarmManager.class)).thenReturn(mMockAlarmManager);
        when(mMockContext.getSystemService(AppOpsManager.class)).thenReturn(mMockAppOpsManager);
        when(mMockRangingInjector.isForegroundAppOrService(anyInt(), any())).thenReturn(true);
        when(mMockNonPrivilegedAttributionSource.getUid()).thenReturn(10001);
        when(mMockNonPrivilegedAttributionSource.getPackageName()).thenReturn("com.example.app");
        when(mMockNonPrivilegedAttributionSource.getAttributionTag()).thenReturn("some_tag");
        mUwbAdapter = new UwbAdapter(mMockContext, mMockRangingInjector, mMockAttributionSource,
                MoreExecutors.newDirectExecutorService(), new Object(), mMockUwbClient);
    }

    @Test
    public void getTechnology_returnsUwb() {
        Assert.assertEquals(RangingTechnology.UWB, mUwbAdapter.getTechnology());
    }

    @Test
    public void start_failsWhenParamsInvalid() {
        mUwbAdapter.start(mock(CsConfig.class), null, mMockCallback);
        verify(mMockCallback, never()).onStarted(any());
        verify(mMockCallback).onClosed(eq(InternalReason.INTERNAL_ERROR));
        verify(mMockCallback, never()).onStopped(any(), anyInt());
    }

    @Test
    public void start_startsPeer() {
        RangingDevice peer = mock(RangingDevice.class);
        mUwbAdapter.start(
                generateConfig(Map.of(peer, UwbAddress.fromBytes(new byte[]{1, 2}))),
                null,
                mMockCallback);

        ArgumentCaptor<RangingSessionCallback> callback =
                ArgumentCaptor.forClass(RangingSessionCallback.class);
        verify(mMockUwbClient).startRanging(callback.capture());

        callback.getValue().onRangingInitialized(mMockLocalDevice);
        verify(mMockCallback).onStarted(eq(ImmutableSet.of(peer)));
    }

    @Test
    public void start_startsMultiplePeers() {
        List<RangingDevice> peers = List.of(mock(RangingDevice.class), mock(RangingDevice.class));
        mUwbAdapter.start(
                generateConfig(Map.of(
                        peers.get(0), UwbAddress.fromBytes(new byte[]{1, 2}),
                        peers.get(1), UwbAddress.fromBytes(new byte[]{3, 4}))),
                null,
                mMockCallback);

        ArgumentCaptor<RangingSessionCallback> callback =
                ArgumentCaptor.forClass(RangingSessionCallback.class);
        verify(mMockUwbClient).startRanging(callback.capture());

        callback.getValue().onRangingInitialized(mMockLocalDevice);
        verify(mMockCallback).onStarted(eq(ImmutableSet.copyOf(peers)));
    }

    @Test
    public void stop_stopsMultiplePeersAndClosesAdapter() {
        List<RangingDevice> peers = List.of(mock(RangingDevice.class), mock(RangingDevice.class));
        mUwbAdapter.start(
                generateConfig(Map.of(
                        peers.get(0), UwbAddress.fromBytes(new byte[]{1, 2}),
                        peers.get(1), UwbAddress.fromBytes(new byte[]{3, 4}))),
                null,
                mMockCallback);

        ArgumentCaptor<RangingSessionCallback> callback =
                ArgumentCaptor.forClass(RangingSessionCallback.class);
        verify(mMockUwbClient).startRanging(callback.capture());

        callback.getValue().onRangingInitialized(mMockLocalDevice);

        mUwbAdapter.stop();
        verify(mMockUwbClient).stopRanging();

        callback.getValue().onRangingSuspended(
                mMockLocalDevice,
                RangingSessionCallback.REASON_STOP_RANGING_CALLED);
        verify(mMockCallback).onStopped(
                eq(ImmutableSet.copyOf(peers)),
                eq(InternalReason.LOCAL_REQUEST));
        verify(mMockCallback).onClosed(eq(InternalReason.LOCAL_REQUEST));
    }

    @Test
    public void shouldClose_whenLastPeerDisconnects() {
        RangingDevice peerDevice = mock(RangingDevice.class);
        byte[] peerAddress = new byte[]{1, 2};

        mUwbAdapter.start(
                generateConfig(Map.of(peerDevice, UwbAddress.fromBytes(peerAddress))),
                null,
                mMockCallback);

        ArgumentCaptor<RangingSessionCallback> callback =
                ArgumentCaptor.forClass(RangingSessionCallback.class);
        verify(mMockUwbClient).startRanging(callback.capture());

        callback.getValue().onRangingInitialized(mMockLocalDevice);
        callback.getValue().onPeerDisconnected(
                UwbDevice.createForAddress(peerAddress),
                RangingSessionCallback.PeerDisconnectedReason.SYSTEM_POLICY);
        // UWB stack will suspend the session after an error streak timeout occurs.
        callback.getValue().onRangingSuspended(
                UwbDevice.createForAddress(peerAddress),
                RangingSessionCallback.REASON_MAX_RANGING_ROUND_RETRY_REACHED);

        verify(mMockCallback).onStopped(
                eq(ImmutableSet.of(peerDevice)),
                eq(InternalReason.SYSTEM_POLICY));
        verify(mMockCallback).onClosed(eq(InternalReason.NO_PEERS_FOUND));
    }

    @Test
    public void shouldReportData_onRangingResult() {
        RangingDevice peerDevice = mock(RangingDevice.class);
        byte[] peerAddress = new byte[]{1, 2};

        mUwbAdapter.start(
                generateConfig(Map.of(peerDevice, UwbAddress.fromBytes(peerAddress))),
                null,
                mMockCallback);

        ArgumentCaptor<RangingSessionCallback> callback =
                ArgumentCaptor.forClass(RangingSessionCallback.class);
        verify(mMockUwbClient).startRanging(callback.capture());

        callback.getValue().onRangingInitialized(mMockLocalDevice);

        RangingPosition mockPosition = mock(RangingPosition.class, Answers.RETURNS_DEEP_STUBS);
        when(mockPosition.getDistance().getValue()).thenReturn(12F);
        when(mockPosition.getElapsedRealtimeNanos()).thenReturn(1234L);
        callback.getValue().onRangingResult(UwbDevice.createForAddress(peerAddress), mockPosition);

        verify(mMockCallback).onRangingData(
                eq(peerDevice),
                argThat((arg) -> arg.getRangingTechnology() == RangingTechnology.UWB.getValue()));
    }

    @Test
    public void start_startsDlTdoaSession() {
        RangingTag mockRangingTag = mock(RangingTag.class);
        mUwbAdapter = new UwbAdapter(mMockContext, mMockRangingInjector, mMockAttributionSource,
                MoreExecutors.newDirectExecutorService(), new Object(), mockRangingTag);
        UwbAddress deviceAddress = UwbAddress.fromBytes(new byte[]{1, 2});
        UwbComplexChannel complexChannel = new UwbComplexChannel.Builder()
                .setChannel(9).setPreambleIndex(10).build();
        DlTdoaRangingParams params = new DlTdoaRangingParams.Builder(1)
                .setComplexChannel(complexChannel)
                .setDeviceAddress(deviceAddress)
                .setSessionKeyInfo(new byte[]{1, 2, 3, 4})
                .build();
        SessionConfig sessionConfig = new SessionConfig.Builder().build();
        RangingDevice rangingDevice = new RangingDevice.Builder().build();
        DlTdoaConfig dlTdoaConfig = new DlTdoaConfig(params, sessionConfig, 1,
                rangingDevice, deviceAddress);
        mUwbAdapter.start(dlTdoaConfig, null, mMockCallback);
        ArgumentCaptor<RangingSessionCallback> callback =
                ArgumentCaptor.forClass(RangingSessionCallback.class);
        verify(mockRangingTag).startRanging(callback.capture());
        ArgumentCaptor<com.android.ranging.uwb.backend.internal.RangingParameters> paramsCaptor =
                ArgumentCaptor.forClass(
                        com.android.ranging.uwb.backend.internal.RangingParameters.class);
        verify(mockRangingTag).setRangingParameters(paramsCaptor.capture());
        assertThat(paramsCaptor.getValue()).isInstanceOf(DtTagParameters.class);
        callback.getValue().onRangingInitialized(mMockLocalDevice);
        verify(mMockCallback).onStarted(eq(ImmutableSet.of()));
    }

    @Test
    @EnableFlags(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_2)
    public void start_startsDlTdoaSession_withAppOpsBlamer_success() {
        RangingTag mockRangingTag = mock(RangingTag.class);
        mUwbAdapter =
                new UwbAdapter(
                        mMockContext,
                        mMockRangingInjector,
                        mMockAttributionSource,
                        MoreExecutors.newDirectExecutorService(),
                        new Object(),
                        mockRangingTag);
        UwbAddress deviceAddress = UwbAddress.fromBytes(new byte[] {1, 2});
        UwbComplexChannel complexChannel =
                new UwbComplexChannel.Builder().setChannel(9).setPreambleIndex(10).build();
        DlTdoaRangingParams params =
                new DlTdoaRangingParams.Builder(1)
                        .setComplexChannel(complexChannel)
                        .setDeviceAddress(deviceAddress)
                        .setSessionKeyInfo(new byte[] {1, 2, 3, 4})
                        .build();
        SessionConfig sessionConfig = new SessionConfig.Builder().build();
        RangingDevice rangingDevice = new RangingDevice.Builder().build();
        DlTdoaConfig dlTdoaConfig =
                new DlTdoaConfig(params, sessionConfig, 1, rangingDevice, deviceAddress);

        when(mMockAppOpsManager.startProxyOp(any(), anyInt(), any(), any(), any()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);

        mUwbAdapter.start(dlTdoaConfig, mMockNonPrivilegedAttributionSource, mMockCallback);

        verify(mockRangingTag).startRanging(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_2)
    public void start_startsDlTdoaSession_withAppOpsBlamer_failed() {
        RangingTag mockRangingTag = mock(RangingTag.class);
        mUwbAdapter =
                new UwbAdapter(
                        mMockContext,
                        mMockRangingInjector,
                        mMockAttributionSource,
                        MoreExecutors.newDirectExecutorService(),
                        new Object(),
                        mockRangingTag);
        UwbAddress deviceAddress = UwbAddress.fromBytes(new byte[] {1, 2});
        UwbComplexChannel complexChannel =
                new UwbComplexChannel.Builder().setChannel(9).setPreambleIndex(10).build();
        DlTdoaRangingParams params =
                new DlTdoaRangingParams.Builder(1)
                        .setComplexChannel(complexChannel)
                        .setDeviceAddress(deviceAddress)
                        .setSessionKeyInfo(new byte[] {1, 2, 3, 4})
                        .build();
        SessionConfig sessionConfig = new SessionConfig.Builder().build();
        RangingDevice rangingDevice = new RangingDevice.Builder().build();
        DlTdoaConfig dlTdoaConfig =
                new DlTdoaConfig(params, sessionConfig, 1, rangingDevice, deviceAddress);

        when(mMockAppOpsManager.startProxyOp(any(), anyInt(), any(), any(), any()))
                .thenReturn(AppOpsManager.MODE_IGNORED);

        mUwbAdapter.start(dlTdoaConfig, mMockNonPrivilegedAttributionSource, mMockCallback);

        verify(mockRangingTag, never()).startRanging(any());
        verify(mMockCallback).onClosed(eq(InternalReason.SYSTEM_POLICY));
    }

    @Test
    @EnableFlags(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_2)
    public void onDlTdoaRangingResult_notesBlame_success() {
        RangingTag mockRangingTag = mock(RangingTag.class);
        mUwbAdapter =
                new UwbAdapter(
                        mMockContext,
                        mMockRangingInjector,
                        mMockAttributionSource,
                        MoreExecutors.newDirectExecutorService(),
                        new Object(),
                        mockRangingTag);
        UwbAddress deviceAddress = UwbAddress.fromBytes(new byte[] {1, 2});
        UwbComplexChannel complexChannel =
                new UwbComplexChannel.Builder().setChannel(9).setPreambleIndex(10).build();
        DlTdoaRangingParams params =
                new DlTdoaRangingParams.Builder(1)
                        .setComplexChannel(complexChannel)
                        .setDeviceAddress(deviceAddress)
                        .setSessionKeyInfo(new byte[] {1, 2, 3, 4})
                        .build();
        SessionConfig sessionConfig = new SessionConfig.Builder().build();
        RangingDevice rangingDevice = new RangingDevice.Builder().build();
        DlTdoaConfig dlTdoaConfig =
                new DlTdoaConfig(params, sessionConfig, 1, rangingDevice, deviceAddress);

        when(mMockAppOpsManager.startProxyOp(any(), anyInt(), any(), any(), any()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);
        when(mMockAppOpsManager.noteProxyOpNoThrow(any(), any(), anyInt(), any(), any()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);

        ArgumentCaptor<RangingSessionCallback> callback =
                ArgumentCaptor.forClass(RangingSessionCallback.class);
        mUwbAdapter.start(dlTdoaConfig, mMockNonPrivilegedAttributionSource, mMockCallback);
        verify(mockRangingTag).startRanging(callback.capture());

        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement mockMeasurement =
                mock(com.android.ranging.uwb.backend.internal.DlTdoaMeasurement.class);
        when(mockMeasurement.getMeasurementVersion())
                .thenReturn(
                        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement
                                .MEASUREMENT_VERSION_1);
        when(mockMeasurement.getAnchorLocation()).thenReturn(new byte[] {1, 2, 3});
        when(mockMeasurement.getActiveRangingRounds()).thenReturn(new byte[] {0});

        UwbDevice mockAnchor = UwbDevice.createForAddress(deviceAddress.getAddressBytes());
        callback.getValue().onDlTdoaRangingResult(mockAnchor, mockMeasurement);

        verify(mMockAppOpsManager)
                .noteProxyOpNoThrow(
                        eq(AppOpsManager.OPSTR_FINE_LOCATION),
                        anyString(),
                        anyInt(),
                        any(),
                        anyString());
        verify(mMockCallback).onDlTdoaRangingResult(any(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_2)
    public void onDlTdoaRangingResult_notesBlame_failed() {
        RangingTag mockRangingTag = mock(RangingTag.class);
        mUwbAdapter =
                new UwbAdapter(
                        mMockContext,
                        mMockRangingInjector,
                        mMockAttributionSource,
                        MoreExecutors.newDirectExecutorService(),
                        new Object(),
                        mockRangingTag);
        UwbAddress deviceAddress = UwbAddress.fromBytes(new byte[] {1, 2});
        UwbComplexChannel complexChannel =
                new UwbComplexChannel.Builder().setChannel(9).setPreambleIndex(10).build();
        DlTdoaRangingParams params =
                new DlTdoaRangingParams.Builder(1)
                        .setComplexChannel(complexChannel)
                        .setDeviceAddress(deviceAddress)
                        .setSessionKeyInfo(new byte[] {1, 2, 3, 4})
                        .build();
        SessionConfig sessionConfig = new SessionConfig.Builder().build();
        RangingDevice rangingDevice = new RangingDevice.Builder().build();
        DlTdoaConfig dlTdoaConfig =
                new DlTdoaConfig(params, sessionConfig, 1, rangingDevice, deviceAddress);

        when(mMockAppOpsManager.startProxyOp(any(), anyInt(), any(), any(), any()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);
        when(mMockAppOpsManager.noteProxyOpNoThrow(any(), any(), anyInt(), any(), any()))
                .thenReturn(AppOpsManager.MODE_IGNORED);

        ArgumentCaptor<RangingSessionCallback> callback =
                ArgumentCaptor.forClass(RangingSessionCallback.class);
        mUwbAdapter.start(dlTdoaConfig, mMockNonPrivilegedAttributionSource, mMockCallback);
        verify(mockRangingTag).startRanging(callback.capture());

        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement mockMeasurement =
                mock(com.android.ranging.uwb.backend.internal.DlTdoaMeasurement.class);
        when(mockMeasurement.getMeasurementVersion())
                .thenReturn(
                        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement
                                .MEASUREMENT_VERSION_1);
        when(mockMeasurement.getAnchorLocation()).thenReturn(new byte[] {1, 2, 3});
        when(mockMeasurement.getActiveRangingRounds()).thenReturn(new byte[] {0});

        UwbDevice mockAnchor = UwbDevice.createForAddress(deviceAddress.getAddressBytes());
        callback.getValue().onDlTdoaRangingResult(mockAnchor, mockMeasurement);

        verify(mMockAppOpsManager)
                .noteProxyOpNoThrow(
                        eq(AppOpsManager.OPSTR_FINE_LOCATION),
                        anyString(),
                        anyInt(),
                        any(),
                        anyString());
        verify(mMockCallback, never()).onDlTdoaRangingResult(any(), any());
        verify(mMockCallback).onClosed(eq(InternalReason.SYSTEM_POLICY));
    }

    @Test
    @EnableFlags(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_2)
    public void start_startsDlTdoaSession_inBackground_withoutBgLocationPermission_fails() {
        RangingTag mockRangingTag = mock(RangingTag.class);
        mUwbAdapter =
                new UwbAdapter(
                        mMockContext,
                        mMockRangingInjector,
                        mMockAttributionSource,
                        MoreExecutors.newDirectExecutorService(),
                        new Object(),
                        mockRangingTag);
        UwbAddress deviceAddress = UwbAddress.fromBytes(new byte[] {1, 2});
        UwbComplexChannel complexChannel =
                new UwbComplexChannel.Builder().setChannel(9).setPreambleIndex(10).build();
        DlTdoaRangingParams params =
                new DlTdoaRangingParams.Builder(1)
                        .setComplexChannel(complexChannel)
                        .setDeviceAddress(deviceAddress)
                        .setSessionKeyInfo(new byte[] {1, 2, 3, 4})
                        .build();
        SessionConfig sessionConfig = new SessionConfig.Builder().build();
        RangingDevice rangingDevice = new RangingDevice.Builder().build();
        DlTdoaConfig dlTdoaConfig =
                new DlTdoaConfig(params, sessionConfig, 1, rangingDevice, deviceAddress);

        when(mMockAppOpsManager.startProxyOp(any(), anyInt(), any(), any(), any()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);
        // App is in background
        when(mMockRangingInjector.isForegroundAppOrService(anyInt(), any())).thenReturn(false);
        // Lacks ACCESS_BACKGROUND_LOCATION
        doThrow(new SecurityException("Lacks background location"))
                .when(mMockRangingInjector)
                .enforceBackgroundLocationPermissionForPreflight(any());

        mUwbAdapter.start(dlTdoaConfig, mMockNonPrivilegedAttributionSource, mMockCallback);

        verify(mMockCallback).onClosed(eq(InternalReason.SYSTEM_POLICY));
        verify(mockRangingTag, never()).startRanging(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_2)
    public void start_startsDlTdoaSession_inBackground_withBgLocationPermission_success() {
        RangingTag mockRangingTag = mock(RangingTag.class);
        mUwbAdapter =
                new UwbAdapter(
                        mMockContext,
                        mMockRangingInjector,
                        mMockAttributionSource,
                        MoreExecutors.newDirectExecutorService(),
                        new Object(),
                        mockRangingTag);
        UwbAddress deviceAddress = UwbAddress.fromBytes(new byte[] {1, 2});
        UwbComplexChannel complexChannel =
                new UwbComplexChannel.Builder().setChannel(9).setPreambleIndex(10).build();
        DlTdoaRangingParams params =
                new DlTdoaRangingParams.Builder(1)
                        .setComplexChannel(complexChannel)
                        .setDeviceAddress(deviceAddress)
                        .setSessionKeyInfo(new byte[] {1, 2, 3, 4})
                        .build();
        SessionConfig sessionConfig = new SessionConfig.Builder().build();
        RangingDevice rangingDevice = new RangingDevice.Builder().build();
        DlTdoaConfig dlTdoaConfig =
                new DlTdoaConfig(params, sessionConfig, 1, rangingDevice, deviceAddress);

        when(mMockAppOpsManager.startProxyOp(any(), anyInt(), any(), any(), any()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);
        // App is in background
        when(mMockRangingInjector.isForegroundAppOrService(anyInt(), any())).thenReturn(false);
        // Holds ACCESS_BACKGROUND_LOCATION (doNothing)
        doNothing()
                .when(mMockRangingInjector)
                .enforceBackgroundLocationPermissionForPreflight(any());

        mUwbAdapter.start(dlTdoaConfig, mMockNonPrivilegedAttributionSource, mMockCallback);

        verify(mockRangingTag).startRanging(any());
        // Verify background timeout scheduled
        verify(mMockAlarmManager).setExact(anyInt(), anyLong(), any(), any(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_2)
    public void appMovedToBackground_withoutBgLocationPermission_closesSession() {
        RangingTag mockRangingTag = mock(RangingTag.class);
        mUwbAdapter =
                new UwbAdapter(
                        mMockContext,
                        mMockRangingInjector,
                        mMockAttributionSource,
                        MoreExecutors.newDirectExecutorService(),
                        new Object(),
                        mockRangingTag);
        UwbAddress deviceAddress = UwbAddress.fromBytes(new byte[] {1, 2});
        UwbComplexChannel complexChannel =
                new UwbComplexChannel.Builder().setChannel(9).setPreambleIndex(10).build();
        DlTdoaRangingParams params =
                new DlTdoaRangingParams.Builder(1)
                        .setComplexChannel(complexChannel)
                        .setDeviceAddress(deviceAddress)
                        .setSessionKeyInfo(new byte[] {1, 2, 3, 4})
                        .build();
        SessionConfig sessionConfig = new SessionConfig.Builder().build();
        RangingDevice rangingDevice = new RangingDevice.Builder().build();
        DlTdoaConfig dlTdoaConfig =
                new DlTdoaConfig(params, sessionConfig, 1, rangingDevice, deviceAddress);

        when(mMockAppOpsManager.startProxyOp(any(), anyInt(), any(), any(), any()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);
        // Holds ACCESS_BACKGROUND_LOCATION (doNothing)
        doThrow(new SecurityException("Lacks background location"))
                .when(mMockRangingInjector)
                .enforceBackgroundLocationPermissionForPreflight(any());

        mUwbAdapter.start(dlTdoaConfig, mMockNonPrivilegedAttributionSource, mMockCallback);
        mUwbAdapter.appMovedToBackground();

        verify(mMockCallback).onClosed(eq(InternalReason.SYSTEM_POLICY));
    }

    @Test
    @EnableFlags(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_2)
    public void appMovedToBackground_withBgLocationPermission_schedulesTimeout() {
        RangingTag mockRangingTag = mock(RangingTag.class);
        mUwbAdapter =
                new UwbAdapter(
                        mMockContext,
                        mMockRangingInjector,
                        mMockAttributionSource,
                        MoreExecutors.newDirectExecutorService(),
                        new Object(),
                        mockRangingTag);
        UwbAddress deviceAddress = UwbAddress.fromBytes(new byte[] {1, 2});
        UwbComplexChannel complexChannel =
                new UwbComplexChannel.Builder().setChannel(9).setPreambleIndex(10).build();
        DlTdoaRangingParams params =
                new DlTdoaRangingParams.Builder(1)
                        .setComplexChannel(complexChannel)
                        .setDeviceAddress(deviceAddress)
                        .setSessionKeyInfo(new byte[] {1, 2, 3, 4})
                        .build();
        SessionConfig sessionConfig = new SessionConfig.Builder().build();
        RangingDevice rangingDevice = new RangingDevice.Builder().build();
        DlTdoaConfig dlTdoaConfig =
                new DlTdoaConfig(params, sessionConfig, 1, rangingDevice, deviceAddress);

        when(mMockAppOpsManager.startProxyOp(any(), anyInt(), any(), any(), any()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);
        // Holds ACCESS_BACKGROUND_LOCATION (doNothing)
        doNothing()
                .when(mMockRangingInjector)
                .enforceBackgroundLocationPermissionForPreflight(any());

        mUwbAdapter.start(dlTdoaConfig, mMockNonPrivilegedAttributionSource, mMockCallback);
        mUwbAdapter.appMovedToBackground();

        // Verify background timeout scheduled
        verify(mMockAlarmManager).setExact(anyInt(), anyLong(), any(), any(), any());
    }
}
