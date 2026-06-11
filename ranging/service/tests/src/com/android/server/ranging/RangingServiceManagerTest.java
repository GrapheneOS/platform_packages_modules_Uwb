/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.server.ranging;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.content.AttributionSource;
import android.os.IBinder;
import android.os.Looper;
import android.ranging.DlTdoaMeasurement;
import android.ranging.IRangingCallbacks;
import android.ranging.RangingData;
import android.ranging.RangingDevice;
import android.ranging.RangingManager;
import android.ranging.SessionHandle;

import androidx.test.filters.SmallTest;

import com.android.server.ranging.telemetry.SessionTelemetryLogger;
import com.android.server.ranging.telemetry.TelemetryManager;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

@RunWith(JUnit4.class)
@SmallTest
public class RangingServiceManagerTest {

    @Rule
    public final MockitoRule mMockito = MockitoJUnit.rule();

    @Mock
    private RangingInjector mMockInjector;
    @Mock
    private TelemetryManager mMockTelemetryManager;
    @Mock
    private SessionTelemetryLogger mMockTelemetryLogger;
    @Mock
    private IRangingCallbacks mMockCallbacks;
    @Mock
    private IBinder mMockBinder;

    private RangingServiceManager mRangingServiceManager;

    private final AttributionSource mAttributionSource = mock(AttributionSource.class);
    private final RangingDevice mPeerDevice = mock(RangingDevice.class);
    private SessionHandle mSessionHandle;

    private RangingServiceManager.SessionListener mSessionListener;

    @Before
    public void setUp() {
        mSessionHandle = new SessionHandle(123, mAttributionSource, 456);
        when(mMockCallbacks.asBinder()).thenReturn(mMockBinder);
        when(mMockInjector.getTelemetryManager()).thenReturn(mMockTelemetryManager);
        when(mMockTelemetryManager.getLogger(any())).thenReturn(mMockTelemetryLogger);

        mRangingServiceManager = new RangingServiceManager(
                mMockInjector, mock(ActivityManager.class), Looper.getMainLooper());

        mSessionListener = mRangingServiceManager
                .new SessionListener(mSessionHandle, mMockCallbacks, mAttributionSource);
    }

    @Test
    public void testOnResults_withRangingPermissionGranted_deliversResults() throws Exception {
        RangingData data = mock(RangingData.class);
        when(data.getRangingTechnology()).thenReturn(RangingManager.UWB);
        when(mMockInjector.checkRangingPermissionForStartDataDelivery(any(), any()))
                .thenReturn(true);

        mSessionListener.onResults(mPeerDevice, data);

        verify(mMockCallbacks, times(1)).onResults(eq(mSessionHandle), eq(mPeerDevice), eq(data));

        // Subsequent delivery should not check permission again.
        mSessionListener.onResults(mPeerDevice, data);
        verify(mMockInjector, times(1))
                .checkRangingPermissionForStartDataDelivery(any(), any());
        verify(mMockCallbacks, times(2)).onResults(eq(mSessionHandle), eq(mPeerDevice), eq(data));
    }

    @Test
    public void testOnResults_withRangingPermissionDenied_dropsResults() throws Exception {
        RangingData data = mock(RangingData.class);
        when(data.getRangingTechnology()).thenReturn(RangingManager.UWB);
        when(mMockInjector.checkRangingPermissionForStartDataDelivery(any(), any()))
                .thenReturn(false);

        mSessionListener.onResults(mPeerDevice, data);

        verify(mMockCallbacks, never()).onResults(any(), any(), any());
    }

    @Test
    public void testOnResults_withLocationPermissionGranted_deliversResults()
            throws Exception {
        RangingData data = mock(RangingData.class);
        when(data.getRangingTechnology()).thenReturn(RangingManager.LOCATION);
        when(mMockInjector.checkLocationPermissionForStartDataDelivery(any(), any()))
                .thenReturn(true);

        mSessionListener.onResults(mPeerDevice, data);

        verify(mMockCallbacks, times(1)).onResults(eq(mSessionHandle), eq(mPeerDevice), eq(data));

        // Subsequent delivery should not check permission again.
        mSessionListener.onResults(mPeerDevice, data);
        verify(mMockInjector, times(1))
                .checkLocationPermissionForStartDataDelivery(any(), any());
        verify(mMockCallbacks, times(2)).onResults(eq(mSessionHandle), eq(mPeerDevice), eq(data));
    }

    @Test
    public void testOnResults_withLocationPermissionDenied_dropsResults() throws Exception {
        RangingData data = mock(RangingData.class);
        when(data.getRangingTechnology()).thenReturn(RangingManager.LOCATION);
        when(mMockInjector.checkLocationPermissionForStartDataDelivery(any(), any()))
                .thenReturn(false);

        mSessionListener.onResults(mPeerDevice, data);

        verify(mMockCallbacks, never()).onResults(any(), any(), any());
    }

    @Test
    public void testOnDlTdoaResults_withLocationPermissionGranted_deliversResults()
            throws Exception {
        DlTdoaMeasurement measurement = mock(DlTdoaMeasurement.class);
        when(mMockInjector.checkLocationPermissionForStartDataDelivery(any(), any()))
                .thenReturn(true);

        mSessionListener.onDlTdoaResults(mPeerDevice, measurement);

        verify(mMockCallbacks, times(1)).onDlTdoaResults(eq(mSessionHandle), eq(mPeerDevice),
                eq(measurement));

        // Subsequent delivery should not check permission again.
        mSessionListener.onDlTdoaResults(mPeerDevice, measurement);
        verify(mMockInjector, times(1))
                .checkLocationPermissionForStartDataDelivery(any(), any());
        verify(mMockCallbacks, times(2)).onDlTdoaResults(eq(mSessionHandle), eq(mPeerDevice),
                eq(measurement));
    }

    @Test
    public void testOnDlTdoaResults_withLocationPermissionDenied_dropsResults()
            throws Exception {
        DlTdoaMeasurement measurement = mock(DlTdoaMeasurement.class);
        when(mMockInjector.checkLocationPermissionForStartDataDelivery(any(), any()))
                .thenReturn(false);

        mSessionListener.onDlTdoaResults(mPeerDevice, measurement);

        verify(mMockCallbacks, never()).onDlTdoaResults(any(), any(), any());
    }

    @Test
    public void testOnSessionClosed_afterRangingPermissionStarted_finishesRangingPermission()
            throws Exception {
        RangingData data = mock(RangingData.class);
        when(data.getRangingTechnology()).thenReturn(RangingManager.UWB);
        when(mMockInjector.checkRangingPermissionForStartDataDelivery(any(), any()))
                .thenReturn(true);

        // Start ranging permission
        mSessionListener.onResults(mPeerDevice, data);

        mSessionListener.onSessionClosed(0);

        verify(mMockInjector, times(1))
                .finishRangingPermissionForDataDelivery(eq(mAttributionSource));
        verify(mMockInjector, never()).finishLocationPermissionForDataDelivery(any());
    }

    @Test
    public void testOnSessionClosed_afterLocationPermissionStarted_finishesLocationPermission()
            throws Exception {
        RangingData data = mock(RangingData.class);
        when(data.getRangingTechnology()).thenReturn(RangingManager.LOCATION);
        when(mMockInjector.checkLocationPermissionForStartDataDelivery(any(), any()))
                .thenReturn(true);

        // Start location permission
        mSessionListener.onResults(mPeerDevice, data);

        mSessionListener.onSessionClosed(0);

        verify(mMockInjector, times(1))
                .finishLocationPermissionForDataDelivery(eq(mAttributionSource));
        verify(mMockInjector, never()).finishRangingPermissionForDataDelivery(any());
    }

    @Test
    public void testOnSessionClosed_withoutPermissionStarted_doesNotCallFinish()
            throws Exception {
        mSessionListener.onSessionClosed(0);

        verify(mMockInjector, never()).finishRangingPermissionForDataDelivery(any());
        verify(mMockInjector, never()).finishLocationPermissionForDataDelivery(any());
    }
}
