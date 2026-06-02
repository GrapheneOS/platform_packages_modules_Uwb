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

package com.android.server.ranging.common;

import static android.ranging.RangingPreference.DEVICE_ROLE_INITIATOR;
import static android.ranging.location.LocationRangingParams.LOCATION_QUALITY_BALANCED;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.ranging.RangingDevice;
import android.ranging.SessionConfig;
import android.ranging.location.LocationRangingParams;
import android.ranging.oob.TransportHandle;
import android.ranging.raw.RawRangingDevice;

import androidx.test.filters.SmallTest;

import com.android.ranging.flags.Flags;
import com.android.server.ranging.location.LocationConfig;
import com.android.server.ranging.session.ConfigurationManager.TechnologyConfig;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;

import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.time.Duration;

@RunWith(JUnit4.class)
@SmallTest
public class ConfigurationUtilsTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private TransportHandle mMockTransportHandle;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
    }

    @Test
    @EnableFlags(Flags.FLAG_RANGING_LOCATION_ENABLED)
    public void testGroupByTechnology_includesLocationConfig_whenEnabled() {
        // Ideally we would use a FeatureResourceRule or similar to set flags,
        // but assuming the flag is enabled for this test environment as per setup.
        // If needed, we can mock Flags if it's mockable, but usually it's a static class.
        // In AOSP, we often use CompatChanges or DeviceConfig rules,
        // but here we just assume it's enabled
        // since we are testing the code that runs when it IS enabled.
        // Actually, Flags.rangingLocationEnabled() is checked.

        RangingDevice peerDevice = new RangingDevice.Builder().build();
        LocationRangingParams locationParams =
                new LocationRangingParams.Builder(mMockTransportHandle)
                .setUpdateInterval(Duration.ofSeconds(1))
                .setLocationQuality(LOCATION_QUALITY_BALANCED)
                .build();

        RawRangingDevice rawDevice = new RawRangingDevice.Builder()
                .setRangingDevice(peerDevice)
                .setLocationRangingParams(locationParams)
                .build();

        SessionConfig sessionConfig = new SessionConfig.Builder().build();

        ImmutableSet<TechnologyConfig> configs = ConfigurationUtils.groupByTechnology(
                ImmutableList.of(rawDevice), sessionConfig, DEVICE_ROLE_INITIATOR);

        assertEquals(1, configs.size());
        TechnologyConfig config = configs.iterator().next();
        assertTrue(config instanceof LocationConfig);
        LocationConfig locationConfig = (LocationConfig) config;
        assertEquals(DEVICE_ROLE_INITIATOR, locationConfig.getDeviceRole());
        assertEquals(ImmutableSet.of(peerDevice), locationConfig.getPeerDevices());
    }
}
