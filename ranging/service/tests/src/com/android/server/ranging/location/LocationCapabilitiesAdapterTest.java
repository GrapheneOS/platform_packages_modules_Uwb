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

package com.android.server.ranging.location;

import static android.ranging.RangingCapabilities.DISABLED_USER;
import static android.ranging.RangingCapabilities.ENABLED;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.location.LocationManager;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.ranging.flags.Flags;
import com.android.server.ranging.CapabilitiesProvider;
import com.android.server.ranging.RangingInjector;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class LocationCapabilitiesAdapterTest {

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    private Context mMockContext;
    private LocationManager mMockLocationManager;
    private UserManager mMockUserManager;
    private CapabilitiesProvider.TechnologyAvailabilityListener mMockListener;
    private RangingInjector mMockInjector;

    private LocationCapabilitiesAdapter mAdapter;

    @Before
    public void setUp() {
        mMockContext = mock(Context.class);
        mMockLocationManager = mock(LocationManager.class);
        mMockUserManager = mock(UserManager.class);
        mMockListener = mock(CapabilitiesProvider.TechnologyAvailabilityListener.class);
        mMockInjector = mock(RangingInjector.class);

        when(mMockContext.getSystemService(LocationManager.class)).thenReturn(mMockLocationManager);
        when(mMockContext.getSystemService(UserManager.class)).thenReturn(mMockUserManager);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_RANGING_LOCATION_ENABLED)
    public void testGetAvailability_WhenLocationEnabledAndNoRestriction_ReturnsEnabled() {
        when(mMockLocationManager.isLocationEnabledForUser(UserHandle.CURRENT)).thenReturn(true);
        when(mMockUserManager.hasUserRestrictionForUser(
                        UserManager.DISALLOW_SHARE_LOCATION, UserHandle.CURRENT))
                .thenReturn(false);

        mAdapter = new LocationCapabilitiesAdapter(mMockContext, mMockListener, mMockInjector);

        assertEquals(ENABLED, mAdapter.getAvailability());
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_RANGING_LOCATION_ENABLED)
    public void testGetAvailability_WhenLocationDisabled_ReturnsDisabledUser() {
        when(mMockLocationManager.isLocationEnabledForUser(UserHandle.CURRENT)).thenReturn(false);
        when(mMockUserManager.hasUserRestrictionForUser(
                        UserManager.DISALLOW_SHARE_LOCATION, UserHandle.CURRENT))
                .thenReturn(false);

        mAdapter = new LocationCapabilitiesAdapter(mMockContext, mMockListener, mMockInjector);

        assertEquals(DISABLED_USER, mAdapter.getAvailability());
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_RANGING_LOCATION_ENABLED)
    public void testGetAvailability_WhenRestrictionEnabled_ReturnsDisabledUser() {
        when(mMockLocationManager.isLocationEnabledForUser(UserHandle.CURRENT)).thenReturn(true);
        when(mMockUserManager.hasUserRestrictionForUser(
                        UserManager.DISALLOW_SHARE_LOCATION, UserHandle.CURRENT))
                .thenReturn(true);

        mAdapter = new LocationCapabilitiesAdapter(mMockContext, mMockListener, mMockInjector);

        assertEquals(DISABLED_USER, mAdapter.getAvailability());
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_RANGING_LOCATION_ENABLED)
    public void testReceiver_NotifiesListenerOnUserRestrictionChanged() {
        when(mMockLocationManager.isLocationEnabledForUser(UserHandle.CURRENT)).thenReturn(true);
        when(mMockUserManager.hasUserRestrictionForUser(
                        UserManager.DISALLOW_SHARE_LOCATION, UserHandle.CURRENT))
                .thenReturn(true);

        mAdapter = new LocationCapabilitiesAdapter(mMockContext, mMockListener, mMockInjector);

        ArgumentCaptor<BroadcastReceiver> captor = ArgumentCaptor.forClass(BroadcastReceiver.class);
        verify(mMockContext).registerReceiverForAllUsers(captor.capture(), any(), any(), any());

        Intent intent = new Intent(UserManager.ACTION_USER_RESTRICTIONS_CHANGED);
        captor.getValue().onReceive(mMockContext, intent);

        verify(mMockListener).onAvailabilityChange(DISABLED_USER, 0);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_RANGING_LOCATION_ENABLED)
    public void testShutdown_unregistersReceiver() {
        mAdapter = new LocationCapabilitiesAdapter(mMockContext, mMockListener, mMockInjector);
        mAdapter.shutdown();

        verify(mMockContext).unregisterReceiver(any());
    }
}
