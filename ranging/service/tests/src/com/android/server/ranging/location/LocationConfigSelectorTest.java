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

package com.android.server.ranging.location;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;

import android.content.AttributionSource;
import android.location.LocationRequest;
import android.ranging.RangingDevice;
import android.ranging.SessionConfig;
import android.ranging.oob.OobInitiatorRangingConfig;

import com.android.server.ranging.oob.packets.Configuration;
import com.android.server.ranging.oob.packets.LocationCapabilities;
import com.android.server.ranging.oob.packets.LocationConfiguration;
import com.android.server.ranging.session.ConfigurationManager.TechnologyConfig;

import com.google.common.collect.ImmutableSet;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import java.time.Duration;
import java.util.Set;

@RunWith(MockitoJUnitRunner.class)
public class LocationConfigSelectorTest {

    private LocationConfigSelector mSelector;

    @Mock private SessionConfig mMockSessionConfig;
    @Mock private OobInitiatorRangingConfig mMockOobConfig;
    @Mock private RangingDevice mMockPeerDevice;

    @Before
    public void setUp() {
        mSelector = new LocationConfigSelector(mMockSessionConfig, mMockOobConfig);
    }

    @Test
    public void testSelectLocalConfigs_withFastInterval_capsAtOneSecond() throws Exception {
        // Client requests aggressive fast intervals e.g. 200ms and 500ms
        when(mMockOobConfig.getRangingMode()).thenReturn(OobInitiatorRangingConfig.RANGING_MODE_HIGH_ACCURACY);
        when(mMockOobConfig.getSlowestRangingInterval()).thenReturn(Duration.ofMillis(500));
        when(mMockOobConfig.getFastestRangingInterval()).thenReturn(Duration.ofMillis(200));

        mSelector.addPeerCapabilities(
                mMockPeerDevice,
                new LocationCapabilities.Builder().build(),
                com.android.server.ranging.oob.packets.DeviceType.Phone);
        Set<TechnologyConfig> result = mSelector.selectLocalConfigs(ImmutableSet.of(mMockPeerDevice));

        assertNotNull(result);
        assertEquals(1, result.size());
        TechnologyConfig config = result.iterator().next();
        assertTrue(config instanceof LocationConfig);
        
        // Both slowest and fastest capped strictly at 1000ms baseline!
        assertEquals(Duration.ofMillis(1000), config.getRangingInterval());
    }

    @Test
    public void testSelectLocalConfigs_withSlowInterval_respectsIntervalValues() throws Exception {
        // Client requests slow intervals e.g. 3000ms and 1500ms
        when(mMockOobConfig.getRangingMode()).thenReturn(OobInitiatorRangingConfig.RANGING_MODE_FUSED);
        when(mMockOobConfig.getSlowestRangingInterval()).thenReturn(Duration.ofMillis(3000));
        when(mMockOobConfig.getFastestRangingInterval()).thenReturn(Duration.ofMillis(1500));

        mSelector.addPeerCapabilities(
                mMockPeerDevice,
                new LocationCapabilities.Builder().build(),
                com.android.server.ranging.oob.packets.DeviceType.Phone);
        Set<TechnologyConfig> result = mSelector.selectLocalConfigs(ImmutableSet.of(mMockPeerDevice));

        assertNotNull(result);
        assertEquals(1, result.size());
        LocationConfig config = (LocationConfig) result.iterator().next();

        // Respects slowest interval greater than 1000ms cleanly!
        assertEquals(Duration.ofMillis(3000), config.getRangingInterval());
    }

    @Test
    public void testSelectRemoteConfig_capsAtOneSecond() throws Exception {
        when(mMockOobConfig.getFastestRangingInterval()).thenReturn(Duration.ofMillis(300));

        Configuration result = mSelector.selectRemoteConfig(mMockPeerDevice);
        assertNotNull(result);
        assertTrue(result instanceof LocationConfiguration);
        LocationConfiguration remoteConfig = (LocationConfiguration) result;

        // Remote configuration capped at 1000ms!
        assertEquals(1000, remoteConfig.getIntervalMs());
    }

    @Test
    public void testLocationConfig_asLocationRequestConversion() {
        LocationConfig config = new LocationConfig(
                Duration.ofMillis(3000), // Slowest = 3000ms (3.0s)
                Duration.ofMillis(1500), // Fastest = 1500ms (1.5s)
                LocationRequest.QUALITY_BALANCED_POWER_ACCURACY,
                ImmutableSet.of(mMockPeerDevice),
                android.ranging.RangingPreference.DEVICE_ROLE_INITIATOR
        );

        AttributionSource dummySource = new AttributionSource.Builder(10001)
                .setPackageName("com.example.test")
                .build();

        LocationRequest request = config.asLocationRequest(dummySource);
        assertNotNull(request);
        assertEquals(3000, request.getIntervalMillis());
        assertEquals(1500, request.getMinUpdateIntervalMillis());
        assertEquals(LocationRequest.QUALITY_BALANCED_POWER_ACCURACY, request.getQuality());
    }
}
