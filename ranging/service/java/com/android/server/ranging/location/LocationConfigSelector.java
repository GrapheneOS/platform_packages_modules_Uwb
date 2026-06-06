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

import android.annotation.NonNull;
import android.ranging.RangingDevice;
import android.ranging.SessionConfig;
import android.ranging.oob.OobInitiatorRangingConfig;

import com.android.server.ranging.oob.packets.Capabilities;
import com.android.server.ranging.oob.packets.Configuration;
import com.android.server.ranging.oob.packets.LocationConfiguration;
import com.android.server.ranging.session.ConfigurationManager;
import com.android.server.ranging.session.ConfigurationManager.ConfigSelectionException;
import com.android.server.ranging.session.ConfigurationManager.TechnologyConfig;

import com.google.common.collect.ImmutableSet;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

/** LocationConfigSelector maps generic OobInitiator RangingMode and Interval to FLP settings. */
public class LocationConfigSelector extends ConfigurationManager.ConfigSelector {

    private final SessionConfig mSessionConfig;
    private final OobInitiatorRangingConfig mOobConfig;
    private final Set<RangingDevice> mPeers = new HashSet<>();

    public LocationConfigSelector(
            @NonNull SessionConfig sessionConfig, @NonNull OobInitiatorRangingConfig oobConfig) {
        mSessionConfig = sessionConfig;
        mOobConfig = oobConfig;
    }

    @Override
    public void addPeerCapabilities(
            @NonNull RangingDevice peer,
            @NonNull Capabilities baseCapabilities,
            @NonNull com.android.server.ranging.oob.packets.DeviceType deviceType)
            throws ConfigSelectionException {
        mPeers.add(peer);
    }

    @Override
    public @NonNull Set<TechnologyConfig> selectLocalConfigs(@NonNull Set<RangingDevice> peers)
            throws ConfigSelectionException {

        int quality = android.location.LocationRequest.QUALITY_BALANCED_POWER_ACCURACY;
        int rangingMode = mOobConfig.getRangingMode();
        if (rangingMode == OobInitiatorRangingConfig.RANGING_MODE_HIGH_ACCURACY
                || rangingMode == OobInitiatorRangingConfig.RANGING_MODE_HIGH_ACCURACY_PREFERRED) {
            quality = android.location.LocationRequest.QUALITY_HIGH_ACCURACY;
        }

        LocationConfig config = new LocationConfig(
                Duration.ofMillis(Math.max(1000, mOobConfig.getSlowestRangingInterval().toMillis())),
                Duration.ofMillis(Math.max(1000, mOobConfig.getFastestRangingInterval().toMillis())),
                quality,
                peers,
                android.ranging.RangingPreference.DEVICE_ROLE_INITIATOR
        );
        return ImmutableSet.of(config);
    }

    @Override
    public @NonNull Configuration selectRemoteConfig(@NonNull RangingDevice peer)
            throws ConfigSelectionException {
        return new LocationConfiguration.Builder()
                .setActive((byte) 1)
                .setIntervalMs((int) Math.max(1000, mOobConfig.getFastestRangingInterval().toMillis()))
                .build();
    }
}
