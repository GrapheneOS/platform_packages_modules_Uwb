/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.ranging.location;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.AppOpsManager;
import android.content.AttributionSource;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.location.LocationRequest;
import android.os.UserManager;
import android.ranging.RangingData;
import android.ranging.RangingDevice;

import com.android.server.ranging.RangingAdapter;
import com.android.server.ranging.RangingInjector;
import com.android.server.ranging.RangingTechnology;
import com.android.server.ranging.oob.packets.LocationUpdate;
import com.android.server.ranging.oob.packets.Version;

import com.google.common.collect.ImmutableSet;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.concurrent.Executor;

/**
 * Unit tests for {@link LocationAdapter}. Verifies Geodetic-to-ENU pre-processing math and manual
 * AppOps proxy attribution.
 */
public class LocationAdapterTest {

    private Context mMockContext;
    private LocationManager mMockLocationManager;
    private AppOpsManager mMockAppOpsManager;
    private UserManager mMockUserManager;
    private RangingAdapter.Callback mMockCallback;
    private RangingDevice mMockPeerDevice;
    private LocationConfig mMockConfig;
    private AttributionSource mMockAttributionSource;
    private RangingInjector mMockRangingInjector;

    private LocationAdapter mLocationAdapter;

    @Before
    public void setUp() {
        mMockContext = mock(Context.class);
        mMockLocationManager = mock(LocationManager.class);
        mMockAppOpsManager = mock(AppOpsManager.class);
        mMockUserManager = mock(UserManager.class);
        mMockCallback = mock(RangingAdapter.Callback.class);
        mMockPeerDevice = mock(RangingDevice.class);
        mMockConfig = mock(LocationConfig.class);
        mMockAttributionSource =
                new AttributionSource.Builder(10001)
                        .setPackageName("com.example.seekingapp")
                        .setAttributionTag("seeker_tag")
                        .build();

        when(mMockContext.getSystemService(LocationManager.class)).thenReturn(mMockLocationManager);
        when(mMockContext.getSystemService(AppOpsManager.class)).thenReturn(mMockAppOpsManager);
        when(mMockContext.getSystemService(UserManager.class)).thenReturn(mMockUserManager);
        when(mMockContext.createContextAsUser(any(), anyInt())).thenReturn(mMockContext);
        when(mMockContext.createAttributionContext(anyString())).thenReturn(mMockContext);
        when(mMockContext.getMainExecutor())
                .thenReturn(
                        new Executor() {
                            @Override
                            public void execute(Runnable command) {
                                command.run(); // Synchronous executor for testing
                            }
                        });

        when(mMockConfig.getPeerDevices()).thenReturn(ImmutableSet.of(mMockPeerDevice));
        when(mMockConfig.getTechnology()).thenReturn(RangingTechnology.LOCATION);
        when(mMockConfig.getRangingInterval()).thenReturn(java.time.Duration.ofMillis(5000));
        when(mMockConfig.asLocationRequest(any())).thenReturn(new LocationRequest.Builder(5000).build());

        // Allow AppOps FINE_LOCATION proxying by default
        when(mMockAppOpsManager.startProxyOp(
                        eq(AppOpsManager.OPSTR_FINE_LOCATION),
                        anyInt(),
                        anyString(),
                        anyString(),
                        anyString()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);
        when(mMockAppOpsManager.noteProxyOpNoThrow(
                        eq(AppOpsManager.OPSTR_FINE_LOCATION),
                        anyString(),
                        anyInt(),
                        anyString(),
                        anyString()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);

        mMockRangingInjector = mock(RangingInjector.class);
        when(mMockRangingInjector.isForegroundAppOrService(anyInt(), anyString())).thenReturn(true);

        mLocationAdapter =
                new LocationAdapter(mMockContext, mMockRangingInjector, mMockAttributionSource);
    }

    @Test
    public void testStartAdapterStartsAppOpsProxySession() {
        mLocationAdapter.start(mMockConfig, mMockAttributionSource, mMockCallback);

        // 1. Verify manual AppOps proxyFineLocation session is started using system API signature
        verify(mMockAppOpsManager)
                .startProxyOp(
                        eq(AppOpsManager.OPSTR_FINE_LOCATION),
                        eq(10001),
                        eq("com.example.seekingapp"),
                        eq("seeker_tag"),
                        eq("GRAPI LOCATION Ranging"));

        // 2. Verify LocationListener is registered
        verify(mMockLocationManager)
                .requestLocationUpdates(
                        eq(LocationManager.FUSED_PROVIDER),
                        any(android.location.LocationRequest.class),
                        any(Executor.class),
                        any(LocationListener.class));

        // 3. Verify Callback.onStarted is triggered
        verify(mMockCallback).onStarted(eq(ImmutableSet.of(mMockPeerDevice)));
    }

    @Test
    public void testStopAdapterClosesAppOpsProxySession() {
        mLocationAdapter.start(mMockConfig, mMockAttributionSource, mMockCallback);
        mLocationAdapter.stop();

        // Verify manual AppOps proxyFineLocation session is closed/finished
        // using system API signature
        verify(mMockAppOpsManager)
                .finishProxyOp(
                        eq(AppOpsManager.OPSTR_FINE_LOCATION),
                        eq(10001),
                        eq("com.example.seekingapp"),
                        eq("seeker_tag"));

        // Verify updates are removed
        verify(mMockLocationManager).removeUpdates(any(LocationListener.class));
    }

    @Test
    public void testGeodeticToEnuCoordinateTransformationAndAppOpsAttribution() {
        mLocationAdapter.start(mMockConfig, mMockAttributionSource, mMockCallback);

        // Capture the registered LocationListener
        ArgumentCaptor<LocationListener> listenerCaptor =
                ArgumentCaptor.forClass(LocationListener.class);
        verify(mMockLocationManager)
                .requestLocationUpdates(
                        eq(LocationManager.FUSED_PROVIDER),
                        any(android.location.LocationRequest.class),
                        any(Executor.class),
                        listenerCaptor.capture());
        LocationListener listener = listenerCaptor.getValue();
        assertNotNull(listener);

        // 1. Deliver Local Seeker geodetic coordinates (Established as Ephemeral LTP Origin at t0)
        Location localLoc = new Location(LocationManager.FUSED_PROVIDER);
        localLoc.setLatitude(37.422004); // Googleplex Building 43 Lat
        localLoc.setLongitude(-122.084083); // Googleplex Building 43 Lon
        localLoc.setAltitude(10.0); // 10m Alt
        localLoc.setTime(System.currentTimeMillis());
        localLoc.setElapsedRealtimeNanos(System.nanoTime());

        listener.onLocationChanged(localLoc);

        // 2. Deliver Peer geodetic coordinates over OOB
        LocationUpdate update = new LocationUpdate.Builder()
                .setVersion(Version.Current)
                .setLatitude(Double.doubleToRawLongBits(37.422354))
                .setLongitude(Double.doubleToRawLongBits(-122.084083))
                .setAltitude(Float.floatToRawIntBits((float) 12.0))
                .setAccuracy((short) 1.0)
                .build();

        mLocationAdapter.handlePeerLocationUpdate(mMockPeerDevice, update);

        // Verify discrete location noteProxyOp audit check is triggered using system API signature on delivery
        verify(mMockAppOpsManager)
                .noteProxyOpNoThrow(
                        eq(AppOpsManager.OPSTR_FINE_LOCATION),
                        eq("com.example.seekingapp"),
                        eq(10001),
                        eq("seeker_tag"),
                        eq("GRAPI LOCATION Ranging Data Delivery"));

        // 3. Capture the computed relative ENU distance and bearing
        // delivered to FusionEngine callback
        ArgumentCaptor<RangingData> dataCaptor = ArgumentCaptor.forClass(RangingData.class);
        verify(mMockCallback).onRangingData(eq(mMockPeerDevice), dataCaptor.capture());

        RangingData rangingData = dataCaptor.getValue();
        assertNotNull(rangingData);
        assertNotNull(rangingData.getDistance());
        assertNotNull(rangingData.getAzimuth());

        // Verified calculated linear distance (39m North^2 + 2m Alt^2)
        // = sqrt(1521 + 4) = sqrt(1525) = ~39.05 meters
        double expectedDistance = 39.05;
        assertEquals(expectedDistance, rangingData.getDistance().getMeasurement(), 0.5);

        // Verified azimuth bearing: target is exactly North, so bearing is 0 degrees
        double expectedBearing = 0.0;
        assertEquals(expectedBearing, rangingData.getAzimuth().getMeasurement(), 1.0);
    }

    @Test(expected = SecurityException.class)
    public void testStartAdapterWithoutLocationPermissionThrowsSecurityException() {
        doThrow(new SecurityException("Caller does not hold ACCESS_FINE_LOCATION permission"))
                .when(mMockRangingInjector)
                .enforceLocationPermissionForPreflight(eq(mMockAttributionSource));

        mLocationAdapter.start(mMockConfig, mMockAttributionSource, mMockCallback);
    }

    @Test
    public void testStartAdapterWithPrivilegedCallerStartsAppOpsProxySessionOnInitiatingApp() {
        mLocationAdapter.start(mMockConfig, null, mMockCallback);

        // 1. Verify manual AppOps proxyFineLocation session is started on mMockAttributionSource
        verify(mMockAppOpsManager)
                .startProxyOp(
                        eq(AppOpsManager.OPSTR_FINE_LOCATION),
                        eq(10001),
                        eq("com.example.seekingapp"),
                        eq("seeker_tag"),
                        eq("GRAPI LOCATION Ranging"));

        // 2. Verify permission preflight check is still executed on mMockAttributionSource
        verify(mMockRangingInjector)
                .enforceLocationPermissionForPreflight(eq(mMockAttributionSource));
    }

    @Test
    public void testStartAdapterWithLocationRestrictionEnabledClosesSession() {
        when(mMockUserManager.hasUserRestrictionForUser(
                eq(UserManager.DISALLOW_SHARE_LOCATION), any()))
                .thenReturn(true);

        mLocationAdapter.start(mMockConfig, mMockAttributionSource, mMockCallback);

        verify(mMockCallback).onClosed(anyInt());
    }

    @Test
    public void testLocationRestrictionEnabledDynamicallyClosesSession() {
        when(mMockUserManager.hasUserRestrictionForUser(
                eq(UserManager.DISALLOW_SHARE_LOCATION), any()))
                .thenReturn(false);

        mLocationAdapter.start(mMockConfig, mMockAttributionSource, mMockCallback);

        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        verify(mMockContext).registerReceiverForAllUsers(
                receiverCaptor.capture(), any(), any(), any());

        when(mMockUserManager.hasUserRestrictionForUser(
                eq(UserManager.DISALLOW_SHARE_LOCATION), any()))
                .thenReturn(true);

        android.content.Intent intent =
                new android.content.Intent(UserManager.ACTION_USER_RESTRICTIONS_CHANGED);
        receiverCaptor.getValue().onReceive(mMockContext, intent);

        verify(mMockCallback).onClosed(anyInt());
    }
}
