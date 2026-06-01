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

import static android.ranging.RangingPreference.DEVICE_ROLE_INITIATOR;
import static android.ranging.location.LocationRangingParams.LOCATION_QUALITY_BALANCED;
import static android.ranging.location.LocationRangingParams.LOCATION_QUALITY_HIGH_ACCURACY;
import static android.ranging.location.LocationRangingParams.LOCATION_QUALITY_LOW_POWER;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;

import android.location.LocationRequest;
import android.ranging.RangingDevice;
import android.ranging.location.LocationRangingParams;
import android.ranging.oob.TransportHandle;

import androidx.test.filters.SmallTest;

import com.android.server.ranging.RangingTechnology;

import com.google.common.collect.ImmutableSet;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.time.Duration;

@RunWith(JUnit4.class)
@SmallTest
public class LocationConfigTest {

    @Mock
    private TransportHandle mMockTransportHandle;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
    }

    @Test
    public void testLocationConfig_highAccuracy() {
        RangingDevice peerDevice = new RangingDevice.Builder().build();
        Duration interval = Duration.ofSeconds(2);
        LocationRangingParams params = new LocationRangingParams.Builder(mMockTransportHandle)
                .setUpdateInterval(interval)
                .setLocationQuality(LOCATION_QUALITY_HIGH_ACCURACY)
                .build();

        LocationConfig config = new LocationConfig(DEVICE_ROLE_INITIATOR, params, peerDevice);

        assertEquals(DEVICE_ROLE_INITIATOR, config.getDeviceRole());
        assertEquals(ImmutableSet.of(peerDevice), config.getPeerDevices());
        assertEquals(interval, config.getRangingInterval());
        assertEquals(interval, config.getFastestRangingInterval());
        assertEquals(LocationRequest.QUALITY_HIGH_ACCURACY, config.getLocationQuality());

        assertEquals(RangingTechnology.LOCATION, config.getTechnology());
    }

    @Test
    public void testLocationConfig_balanced() {
        RangingDevice peerDevice = new RangingDevice.Builder().build();
        Duration interval = Duration.ofSeconds(3);
        LocationRangingParams params = new LocationRangingParams.Builder(mMockTransportHandle)
                .setUpdateInterval(interval)
                .setLocationQuality(LOCATION_QUALITY_BALANCED)
                .build();

        LocationConfig config = new LocationConfig(DEVICE_ROLE_INITIATOR, params, peerDevice);

        assertEquals(LocationRequest.QUALITY_BALANCED_POWER_ACCURACY, config.getLocationQuality());
    }

    @Test
    public void testLocationConfig_lowPower() {
        RangingDevice peerDevice = new RangingDevice.Builder().build();
        Duration interval = Duration.ofSeconds(5);
        LocationRangingParams params = new LocationRangingParams.Builder(mMockTransportHandle)
                .setUpdateInterval(interval)
                .setLocationQuality(LOCATION_QUALITY_LOW_POWER)
                .build();

        LocationConfig config = new LocationConfig(DEVICE_ROLE_INITIATOR, params, peerDevice);

        assertEquals(LocationRequest.QUALITY_LOW_POWER, config.getLocationQuality());
    }
}
