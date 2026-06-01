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
import android.content.AttributionSource;
import android.location.LocationRequest;
import android.ranging.location.LocationRangingParams;
import android.ranging.RangingDevice;
import android.ranging.RangingPreference;

import com.android.server.ranging.RangingTechnology;
import com.android.server.ranging.session.ConfigurationManager.TechnologyConfig;
import com.google.common.collect.ImmutableSet;

import java.time.Duration;
import java.util.Objects;
import java.util.Set;

/**
 * Represents Fused Location Provider (FLP) specific technology parameters for a ranging session.
 * Encapsulates desired update intervals, quality/power constraints, peers, and session roles.
 */
public class LocationConfig implements TechnologyConfig {

    private final Duration mSlowestInterval;
    private final Duration mFastestInterval;
    private final int mLocationQuality;
    private final ImmutableSet<RangingDevice> mPeerDevices;
    private final @RangingPreference.DeviceRole int mDeviceRole;

    public LocationConfig(
            @NonNull Duration slowestInterval,
            @NonNull Duration fastestInterval,
            int locationQuality,
            @NonNull Set<RangingDevice> peerDevices,
            @RangingPreference.DeviceRole int deviceRole) {
        mSlowestInterval = slowestInterval;
        mFastestInterval = fastestInterval;
        mLocationQuality = locationQuality;
        mPeerDevices = ImmutableSet.copyOf(peerDevices);
        mDeviceRole = deviceRole;
    }

    public LocationConfig(
            @RangingPreference.DeviceRole int role,
            @NonNull LocationRangingParams params,
            @NonNull RangingDevice peerDevice) {
        mDeviceRole = role;
        mPeerDevices = ImmutableSet.of(peerDevice);
        mSlowestInterval = params.getUpdateInterval();
        mFastestInterval = params.getUpdateInterval();

        int quality = android.location.LocationRequest.QUALITY_BALANCED_POWER_ACCURACY;
        if (params.getLocationQuality()
                == LocationRangingParams.LOCATION_QUALITY_HIGH_ACCURACY) {
            quality = android.location.LocationRequest.QUALITY_HIGH_ACCURACY;
        } else if (params.getLocationQuality()
                == LocationRangingParams.LOCATION_QUALITY_LOW_POWER) {
            quality = android.location.LocationRequest.QUALITY_LOW_POWER;
        }
        mLocationQuality = quality;
    }

    @Override
    public @NonNull RangingTechnology getTechnology() {
        return RangingTechnology.LOCATION;
    }

    @Override
    public @NonNull Duration getRangingInterval() {
        return mSlowestInterval;
    }

    @NonNull
    public Duration getFastestRangingInterval() {
        return mFastestInterval;
    }

    public int getLocationQuality() {
        return mLocationQuality;
    }

    @Override
    public @RangingPreference.DeviceRole int getDeviceRole() {
        return mDeviceRole;
    }

    @Override
    public @NonNull ImmutableSet<RangingDevice> getPeerDevices() {
        return mPeerDevices;
    }

    /**
     * Builds framework LocationRequest directly using configured interval and quality.
     * Explicitly configures WorkSource for battery blame and sets setHiddenFromAppOps(true) to
     * prevent redundant AppOps logging by the privileged system service.
     */
    @NonNull
    public LocationRequest asLocationRequest(@NonNull AttributionSource attributionSource) {
        // Derive WorkSource from client AttributionSource for battery blame
        android.os.WorkSource workSource =
                new android.os.WorkSource(
                        attributionSource.getUid(), attributionSource.getPackageName());

        return new LocationRequest.Builder(mSlowestInterval.toMillis())
                .setQuality(mLocationQuality)
                .setMinUpdateIntervalMillis(mFastestInterval.toMillis())
                .setWorkSource(workSource)
                .setHiddenFromAppOps(true) // Sanitize system UID AppOps duplicates
                .build();
    }

    @Override
    public String toString() {
        return "LocationConfig{ "
                + "mSlowestInterval=" + mSlowestInterval
                + ", mFastestInterval=" + mFastestInterval
                + ", mLocationQuality=" + mLocationQuality
                + ", mPeerDevices=" + mPeerDevices
                + ", mDeviceRole=" + mDeviceRole
                + " }";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof LocationConfig that)) return false;
        return mLocationQuality == that.mLocationQuality
                && mDeviceRole == that.mDeviceRole
                && Objects.equals(mSlowestInterval, that.mSlowestInterval)
                && Objects.equals(mFastestInterval, that.mFastestInterval)
                && Objects.equals(mPeerDevices, that.mPeerDevices);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mSlowestInterval, mFastestInterval, mLocationQuality, mPeerDevices, mDeviceRole);
    }
}
