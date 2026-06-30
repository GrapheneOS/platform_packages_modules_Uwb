/*
 * Copyright 2025 The Android Open Source Project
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

import static android.ranging.RangingPreference.DEVICE_ROLE_DT_TAG;
import static android.ranging.RangingPreference.DEVICE_ROLE_INITIATOR;
import static android.ranging.RangingPreference.DEVICE_ROLE_RESPONDER;
import static android.ranging.raw.RawRangingDevice.UPDATE_RATE_FREQUENT;
import static android.ranging.raw.RawRangingDevice.UPDATE_RATE_INFREQUENT;
import static android.ranging.raw.RawRangingDevice.UPDATE_RATE_NORMAL;

import android.ranging.RangingDevice;
import android.ranging.RangingManager;
import android.ranging.RangingPreference;
import android.ranging.SessionConfig;
import android.ranging.raw.RawRangingDevice;
import android.ranging.location.LocationRangingParams;
import android.ranging.uwb.DlTdoaRangingParams;
import android.ranging.uwb.Uwb4abRangingParams;
import android.ranging.uwb.UwbAddress;
import android.ranging.uwb.UwbRangingParams;
import android.util.Range;

import androidx.annotation.NonNull;

import com.android.ranging.flags.Flags;
import com.android.ranging.uwb.backend.internal.RangingTimingParams;
import com.android.ranging.uwb.backend.internal.Utils;
import com.android.server.ranging.RangingInjector;
import com.android.server.ranging.RangingTechnology;
import com.android.server.ranging.blerssi.BleRssiConfig;
import com.android.server.ranging.cs.CsConfig;
import com.android.server.ranging.rtt.RttConfig;
import com.android.server.ranging.location.LocationConfig;
import com.android.server.ranging.session.ConfigurationManager.TechnologyConfig;
import com.android.server.ranging.uwb.DlTdoaConfig;
import com.android.server.ranging.uwb.Uwb4abParameters;
import com.android.server.ranging.uwb.UwbConfig;
import com.android.server.ranging.wifipd.WifiPdConfig;

import com.google.common.collect.BiMap;
import com.google.common.collect.HashBiMap;
import com.google.common.collect.ImmutableBiMap;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;

import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public class ConfigurationUtils {
    private static final String TAG = "ConfigurationUtils";
    private ConfigurationUtils() {
        throw new IllegalStateException();
    }

    public static @NonNull ImmutableSet<TechnologyConfig> groupByTechnology(
            @NonNull Collection<RawRangingDevice> deviceConfigs,
            @NonNull SessionConfig sessionConfig,
            @RangingPreference.DeviceRole int role
    ) {
        Set<TechnologyConfig> configs = new HashSet<>();

        if (role == DEVICE_ROLE_DT_TAG){
            // DL-TDOA is a special case that is neither unicast nor multicast.
            for (RawRangingDevice device : deviceConfigs) {
                if (device.getDlTdoaRangingParams() != null) {
                    DlTdoaRangingParams dlTdoaParams = device.getDlTdoaRangingParams();
                    UwbAddress localAddress = dlTdoaParams.getDeviceAddress();
                    configs.add(new DlTdoaConfig(
                            dlTdoaParams, sessionConfig, role,
                            device.getRangingDevice(), localAddress));
                }
            }
            return ImmutableSet.copyOf(configs);
        }

        configs.addAll(extractUnicastTechnologies(deviceConfigs, sessionConfig, role));
        configs.addAll(extractMulticastTechnologies(deviceConfigs, sessionConfig, role));
        configs.addAll(extractLocationTechnologies(deviceConfigs, sessionConfig, role));
        return ImmutableSet.copyOf(configs);
    }

    private static @NonNull Set<TechnologyConfig> extractMulticastTechnologies(
            @NonNull Collection<RawRangingDevice> peerParams,
            SessionConfig sessionConfig, @RangingPreference.DeviceRole int role
    ) {
        Set<TechnologyConfig> configs = new HashSet<>();

        Map<PeerIgnoringParamsHasher<UwbRangingParams>, BiMap<RangingDevice, UwbAddress>>
                uwbPeersByParams = PeerIgnoringParamsHasher.groupUwbPeersByParams(peerParams);

        // Create a config for each unique params. When multiple peers share the same params, this
        // config will specify a multicast session containing all of them.
        for (PeerIgnoringParamsHasher<UwbRangingParams> key : uwbPeersByParams.keySet()) {
            UwbConfig.Builder builder = new UwbConfig.Builder(key.mParams)
                    .setDeviceRole(role)
                    .setPeerAddresses(ImmutableBiMap.copyOf(uwbPeersByParams.get(key)))
                    .setSessionConfig(sessionConfig);
            if (key.mParams.getUwb4abRangingParams() != null) {
                Uwb4abRangingParams params = key.mParams.getUwb4abRangingParams();
                builder.set4abParameters(new Uwb4abParameters.Builder()
                        .setNbChannel(params.getNbChannel())
                        .setRangingMode(params.getRangingMode())
                        .setPhyParameterSet(params.getPhyParameterSet())
                        .build());
            }
            configs.add(builder.build());
        }

        return configs;
    }

    private static @NonNull Set<TechnologyConfig> extractUnicastTechnologies(
            @NonNull Collection<RawRangingDevice> peerParams,
            @NonNull SessionConfig sessionConfig, @RangingPreference.DeviceRole int role
    ) {
        Set<TechnologyConfig> configs = new HashSet<>();

        for (RawRangingDevice peer : peerParams) {
            if (peer.getRangingDevice() == null) continue;

            if (peer.getRttRangingParams() != null) {
                configs.add(new RttConfig(
                        role, peer.getRttRangingParams(), sessionConfig, peer.getRangingDevice()));
            }

            if (peer.getBleRssiRangingParams() != null) {
                if (role == DEVICE_ROLE_INITIATOR) {
                    configs.add(new BleRssiConfig(
                            role, peer.getBleRssiRangingParams(), sessionConfig,
                            peer.getRangingDevice(), null));
                } else {
                    // BLE RSSI responder does not need configuration parameters.
                    configs.add(new EmptyTechnologyConfig(
                            RangingTechnology.RSSI, DEVICE_ROLE_RESPONDER,
                            ImmutableSet.of(peer.getRangingDevice())));
                }
            }

            if (peer.getCsRangingParams() != null) {
                if (role == DEVICE_ROLE_INITIATOR) {
                    configs.add(new CsConfig(
                            peer.getCsRangingParams(), sessionConfig, peer.getRangingDevice(),
                            null));
                } else {
                    // BLE CS responder does not need configuration parameters.
                    configs.add(new EmptyTechnologyConfig(
                            RangingTechnology.CS, DEVICE_ROLE_RESPONDER,
                            ImmutableSet.of(peer.getRangingDevice())));
                }
            }

            if (Flags.rangingStackUpdates25q4() && peer.getRttStationRangingParams() != null) {
                configs.add(new RttConfig(
                        role, peer.getRttStationRangingParams(), sessionConfig,
                        peer.getRangingDevice()));
            }
            if (RangingInjector.isFlagEnabled("rangingStackUpdates26Q2")
                    && peer.getWifiPdRangingParams() != null
            ) {
                configs.add(new WifiPdConfig(role, peer.getWifiPdRangingParams(), sessionConfig,
                        peer.getRangingDevice()));
            }
        }

        return configs;
    }

    public static Optional<@RawRangingDevice.RangingUpdateRate Integer>
    getUpdateRateFromDurationRange(
            Range<Duration> preferred,
            ImmutableMap<@RawRangingDevice.RangingUpdateRate Integer, Duration> allowed
    ) {
        if (preferred.getLower().compareTo(allowed.get(UPDATE_RATE_INFREQUENT)) > 0) {
            // Range of preferred durations lies entirely above allowed durations
            return Optional.of(UPDATE_RATE_INFREQUENT);
        }
        if (preferred.getUpper().compareTo(allowed.get(UPDATE_RATE_FREQUENT)) < 0) {
            // Range of preferred durations lies entirely below allowed durations
            return Optional.of(UPDATE_RATE_FREQUENT);
        }
        // Otherwise, the intervals overlap. Pick fastest we can.
        if (preferred.contains(allowed.get(UPDATE_RATE_FREQUENT))) {
            return Optional.of(UPDATE_RATE_FREQUENT);
        } else if (preferred.contains(allowed.get(UPDATE_RATE_NORMAL))) {
            return Optional.of(UPDATE_RATE_NORMAL);
        } else if (preferred.contains(allowed.get(UPDATE_RATE_INFREQUENT))) {
            return Optional.of(UPDATE_RATE_INFREQUENT);
        } else {
            return Optional.empty();
        }
    }

    /**
     * Throws {@link IllegalArgumentException} if the ranging interval does not correspond to an
     * update rate.
     */
    public static @RawRangingDevice.RangingUpdateRate int getUpdateRateFromIntervalMs(
            int intervalMs, @Utils.UwbConfigId int configId
    ) {
        RangingTimingParams timings = Utils.getRangingTimingParams(configId);

        if (intervalMs == timings.getRangingIntervalFast()) {
            return UPDATE_RATE_FREQUENT;
        } else if (intervalMs == timings.getRangingIntervalNormal()) {
            return UPDATE_RATE_NORMAL;
        } else if (intervalMs == timings.getRangingIntervalInfrequent()) {
            return UPDATE_RATE_INFREQUENT;
        } else {
            throw new IllegalArgumentException("Unsupported ranging interval ms " + intervalMs);
        }
    }

    private static class PeerIgnoringParamsHasher<P> {
        private final P mParams;

        /**
         * Group together UWB peer devices that share the same params so that they can be put into a
         * multicast session.
         */
        public static Map<
                PeerIgnoringParamsHasher<UwbRangingParams>,
                BiMap<RangingDevice, UwbAddress>
                > groupUwbPeersByParams(@NonNull Collection<RawRangingDevice> peerParams) {
            Map<PeerIgnoringParamsHasher<UwbRangingParams>, BiMap<RangingDevice, UwbAddress>>
                    peersByParams = new HashMap<>();
            for (RawRangingDevice peer : peerParams) {
                if (peer.getUwbRangingParams() == null || peer.getRangingDevice() == null) continue;

                PeerIgnoringParamsHasher<UwbRangingParams> key =
                        new PeerIgnoringParamsHasher<>(peer.getUwbRangingParams());

                if (peersByParams.containsKey(key)) {
                    peersByParams.get(key).put(
                            peer.getRangingDevice(),
                            key.mParams.getPeerAddress());
                } else {
                    peersByParams.put(key, HashBiMap.create(Map.of(
                            peer.getRangingDevice(),
                            key.mParams.getPeerAddress())));
                }
            }
            return peersByParams;
        }

        PeerIgnoringParamsHasher(P params) {
            mParams = params;
        }

        @Override
        public int hashCode() {
            if (mParams instanceof UwbRangingParams params) {
                return Objects.hash(RangingManager.UWB, params.peerIgnoringHashCode());
            } else {
                throw new IllegalArgumentException("Provided params object is not supported");
            }
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof PeerIgnoringParamsHasher<?> hasher)) return false;

            if (mParams instanceof UwbRangingParams me
                    && hasher.mParams instanceof UwbRangingParams other
            ) {
                return me.peerIgnoringEquals(other);
            }

            return false;
        }
    }

    private static @NonNull Set<TechnologyConfig> extractLocationTechnologies(
            @NonNull Collection<RawRangingDevice> peerParams,
            @NonNull SessionConfig sessionConfig, @RangingPreference.DeviceRole int role
    ) {
        Set<TechnologyConfig> configs = new HashSet<>();
        if (!Flags.rangingLocationEnabled()) {
            return configs;
        }

        Map<LocationParamsKey, Set<RangingDevice>> locationPeersByParams = new HashMap<>();

        for (RawRangingDevice peer : peerParams) {
            if (peer.getRangingDevice() == null || peer.getLocationRangingParams() == null) {
                continue;
            }
            LocationRangingParams params = peer.getLocationRangingParams();
            LocationParamsKey key = new LocationParamsKey(
                    params.getUpdateInterval(), params.getLocationQuality());
            locationPeersByParams.computeIfAbsent(key, k -> new HashSet<>())
                    .add(peer.getRangingDevice());
        }

        for (Map.Entry<LocationParamsKey, Set<RangingDevice>> entry :
                locationPeersByParams.entrySet()) {
            int quality = android.location.LocationRequest.QUALITY_BALANCED_POWER_ACCURACY;
            if (entry.getKey().mLocationQuality
                    == LocationRangingParams.LOCATION_QUALITY_HIGH_ACCURACY) {
                quality = android.location.LocationRequest.QUALITY_HIGH_ACCURACY;
            } else if (entry.getKey().mLocationQuality
                    == LocationRangingParams.LOCATION_QUALITY_LOW_POWER) {
                quality = android.location.LocationRequest.QUALITY_LOW_POWER;
            }
            configs.add(new LocationConfig(
                    entry.getKey().mUpdateInterval,
                    entry.getKey().mUpdateInterval,
                    quality,
                    entry.getValue(),
                    role
            ));
        }

        return configs;
    }

    private static class LocationParamsKey {
        private final Duration mUpdateInterval;
        private final int mLocationQuality;

        LocationParamsKey(Duration updateInterval, int locationQuality) {
            mUpdateInterval = updateInterval;
            mLocationQuality = locationQuality;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            LocationParamsKey that = (LocationParamsKey) o;
            return mLocationQuality == that.mLocationQuality
                    && Objects.equals(mUpdateInterval, that.mUpdateInterval);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mUpdateInterval, mLocationQuality);
        }
    }
}

