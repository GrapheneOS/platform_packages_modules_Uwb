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
import android.annotation.Nullable;
import android.app.AppOpsManager;
import android.content.AttributionSource;
import android.content.Context;
import android.location.LastLocationRequest;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.ranging.RangingData;
import android.ranging.RangingDevice;
import android.ranging.RangingMeasurement;
import android.ranging.raw.RawResponderRangingConfig;
import android.util.Log;

import com.android.server.ranging.RangingAdapter;
import com.android.server.ranging.RangingInjector;
import com.android.server.ranging.RangingTechnology;
import com.android.server.ranging.common.RangingUtils;
import com.android.server.ranging.oob.packets.LocationUpdate;
import com.android.server.ranging.oob.packets.Version;
import com.android.server.ranging.session.ConfigurationManager.TechnologyConfig;

import com.google.common.collect.ImmutableSet;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * LocationAdapter manages FLP location updates, manual AppOps proxy blaming, and geodetic-to-ENU
 * Cartesian relative coordinate transformation.
 */
public class LocationAdapter implements RangingAdapter {
    private static final String TAG = "LocationAdapter";
    private final Context mContext;
    private final RangingInjector mRangingInjector;
    private final AttributionSource mAttributionSource;
    private final LocationManager mLocationManager;
    private final AppOpsManager mAppOpsManager;

    private RangingAdapter.Callback mCallback;
    private final Set<RangingDevice> mPeerDevices = ConcurrentHashMap.newKeySet();
    private LocationListener mLocationListener;
    private AttributionSource mNonPrivilegedAttributionSource;
    private LocationConfig mConfig;
    private boolean mIsBackgroundPaused = false;
    private LocationAppOpsBlamer mAppOpsBlamer;
    private android.os.UserManager mUserManager;

    private final android.content.BroadcastReceiver mUserRestrictionReceiver =
            new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(Context context, android.content.Intent intent) {
                    if (android.os.UserManager.ACTION_USER_RESTRICTIONS_CHANGED.equals(
                            intent.getAction())) {
                        if (mUserManager != null
                                && mUserManager.hasUserRestrictionForUser(
                                        android.os.UserManager.DISALLOW_SHARE_LOCATION,
                                        android.os.UserHandle.getUserHandleForUid(
                                                mAttributionSource.getUid()))) {
                            Log.w(
                                    TAG,
                                    "Location restriction enabled dynamically. "
                                            + "Closing session.");
                            if (mCallback != null) {
                                mCallback.onClosed(RangingUtils.InternalReason.SYSTEM_POLICY);
                            }
                        }
                    }
                }
            };

    // Ranging Session geodetic states
    private Location mLocalLocation;
    private final Map<RangingDevice, Location> mPeerLocations = new ConcurrentHashMap<>();

    public LocationAdapter(
            @NonNull Context context,
            @NonNull RangingInjector rangingInjector,
            @NonNull AttributionSource attributionSource) {
        mContext = context;
        mRangingInjector = rangingInjector;
        mAttributionSource = attributionSource;
        mLocationManager = context.getSystemService(LocationManager.class);
        mAppOpsManager = context.getSystemService(AppOpsManager.class);
    }

    public Set<RangingDevice> getPeerDevices() {
        return mPeerDevices;
    }

    @Override
    public @NonNull RangingTechnology getTechnology() {
        return RangingTechnology.LOCATION;
    }

    @Override
    public void start(
            @NonNull TechnologyConfig config,
            @Nullable AttributionSource nonPrivilegedAttributionSource,
            @NonNull RangingAdapter.Callback callback) {
        Log.i(TAG, "Starting LOCATION ranging adapter...");
        mCallback = callback;
        mNonPrivilegedAttributionSource = nonPrivilegedAttributionSource;

        mRangingInjector.enforceLocationPermissionForPreflight(mAttributionSource);

        if (mNonPrivilegedAttributionSource != null && !mRangingInjector.isForegroundAppOrService(
                mNonPrivilegedAttributionSource.getUid(),
                mNonPrivilegedAttributionSource.getPackageName())) {
            Log.e(TAG, "Background Location ranging start is not supported");
            mCallback.onClosed(RangingUtils.InternalReason.BACKGROUND_RANGING_POLICY);
            return;
        }

        if (config instanceof LocationConfig) {
            mConfig = (LocationConfig) config;
        } else {
            Log.e(TAG, "Config must be an instance of LocationConfig.");
            mCallback.onClosed(RangingUtils.InternalReason.INTERNAL_ERROR);
            return;
        }

        if (mConfig.getPeerDevices().isEmpty()) {
            Log.e(TAG, "No peer devices specified.");
            mCallback.onClosed(RangingUtils.InternalReason.UNKNOWN);
            return;
        }
        mPeerDevices.addAll(mConfig.getPeerDevices());

        if (mLocationManager == null || mAppOpsManager == null) {
            Log.e(TAG, "LocationManager or AppOpsManager not available.");
            mCallback.onClosed(RangingUtils.InternalReason.INTERNAL_ERROR);
            return;
        }

        mUserManager = mContext.getSystemService(android.os.UserManager.class);
        if (mUserManager != null
                && mUserManager.hasUserRestrictionForUser(
                        android.os.UserManager.DISALLOW_SHARE_LOCATION,
                        android.os.UserHandle.getUserHandleForUid(mAttributionSource.getUid()))) {
            Log.e(TAG, "Location restriction enabled. Cannot start session.");
            mCallback.onClosed(RangingUtils.InternalReason.SYSTEM_POLICY);
            return;
        }

        android.content.IntentFilter filter =
                new android.content.IntentFilter(
                        android.os.UserManager.ACTION_USER_RESTRICTIONS_CHANGED);
        mContext.registerReceiverForAllUsers(
                mUserRestrictionReceiver, filter, null, null);

        mAppOpsBlamer = new LocationAppOpsBlamer(mAppOpsManager, mAttributionSource);

        if (!mAppOpsBlamer.startBlame()) {
            mCallback.onClosed(RangingUtils.InternalReason.SYSTEM_POLICY);
            return;
        }

        mLocationListener = new LocationListener() {
            @Override
            public void onLocationChanged(@NonNull Location location) {
                handleLocalLocationUpdate(location);
            }

            @Override
            public void onProviderDisabled(@NonNull String provider) {
                Log.w(TAG, "Location provider disabled: " + provider);
            }
        };

        try {
            registerLocationUpdates();
        } catch (SecurityException e) {
            Log.e(TAG, "SecurityException registering location updates", e);
            mAppOpsBlamer.finishBlame();
            mCallback.onClosed(RangingUtils.InternalReason.SYSTEM_POLICY);
        }
    }

    /**
     * Registers location updates with Fused Location Provider using context attribution.
     */
    private void registerLocationUpdates() {
        LocationManager locationManager = getAttributionLocationManager();

        locationManager.requestLocationUpdates(
                LocationManager.FUSED_PROVIDER,
                mConfig.asLocationRequest(mAttributionSource),
                mContext.getMainExecutor(),
                mLocationListener);

        mContext.getMainExecutor().execute(() ->
                mCallback.onStarted(ImmutableSet.copyOf(mPeerDevices)));

        // Attempt instant capture of Fused last known location
        try {
            LastLocationRequest lastLocationRequest =
                    new LastLocationRequest.Builder().setHiddenFromAppOps(true).build();
            Location lastKnown = locationManager.getLastKnownLocation(
                    LocationManager.FUSED_PROVIDER, lastLocationRequest);
            if (lastKnown != null) {
                Log.i(TAG, "Fused last known location captured instantly: " + lastKnown);
                mAppOpsBlamer.noteBlame();
                handleLocalLocationUpdate(lastKnown);
            }
        } catch (SecurityException e) {
            Log.w(TAG, "Failed to fetch last known location instantly", e);
        }
    }

    /**
     * Returns a context-specific LocationManager blaming the client attribution source if available.
     * If no client attribution source is provided, fallback-attributes location queries directly to
     * the Generic Ranging system service context under the default "LocationService" tag.
     */
    @NonNull
    private LocationManager getAttributionLocationManager() {
        String attributionTag = mAttributionSource.getAttributionTag();
        if (attributionTag == null || attributionTag.isEmpty()) {
            attributionTag = "LocationService";
        }

        Context targetContext = mContext;
        try {
            targetContext =
                    mContext.createContextAsUser(
                            android.os.UserHandle.getUserHandleForUid(mAttributionSource.getUid()),
                            0);
        } catch (Exception e) {
            Log.w(TAG, "Failed to create context as user, falling back to default Context", e);
        }

        Context attributionContext = targetContext;
        try {
            Context tempContext = targetContext.createAttributionContext(attributionTag);
            if (tempContext != null) {
                attributionContext = tempContext;
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to create attribution context, falling back to default Context", e);
        }
        LocationManager manager = attributionContext.getSystemService(LocationManager.class);
        return manager != null ? manager : mLocationManager;
    }

    @Override
    public void stop() {
        Log.i(TAG, "Stopping LOCATION ranging adapter...");
        LocationManager locationManager = getAttributionLocationManager();
        if (locationManager != null && mLocationListener != null) {
            locationManager.removeUpdates(mLocationListener);
        }
        try {
            mContext.unregisterReceiver(mUserRestrictionReceiver);
        } catch (IllegalArgumentException e) {
            // Receiver was not registered
        }
        if (mAppOpsBlamer != null) {
            mAppOpsBlamer.finishBlame();
        }
        mCallback.onClosed(RangingUtils.InternalReason.LOCAL_REQUEST);
    }

    @Override
    public boolean isDynamicUpdatePeersSupported() {
        return true;
    }

    @Override
    public void addPeer(RawResponderRangingConfig params) {
        RangingDevice peer = params.getRawRangingDevice().getRangingDevice();
        Log.i(TAG, "Dynamically adding location ranging peer: " + peer);
        mPeerDevices.add(peer);
    }

    @Override
    public void removePeer(RangingDevice device) {
        Log.i(TAG, "Dynamically removing location ranging peer: " + device);
        mPeerDevices.remove(device);
        mPeerLocations.remove(device);
    }

    /**
     * Injected locally by the platform LocationListener callback.
     */
    public void handleLocalLocationUpdate(@NonNull Location location) {
        mLocalLocation = location;
        for (RangingDevice peer : mPeerDevices) {
            computeAndDeliverRangingData(peer);
        }

        LocationUpdate update = new LocationUpdate.Builder()
                .setVersion(Version.Current)
                .setLatitude(Double.doubleToRawLongBits(location.getLatitude()))
                .setLongitude(Double.doubleToRawLongBits(location.getLongitude()))
                .setAltitude(Float.floatToRawIntBits((float) location.getAltitude()))
                .setAccuracy((short) location.getAccuracy())
                .build();

        for (RangingDevice peer : mPeerDevices) {
            mCallback.onLocalLocationUpdate(peer, update);
        }
    }

    public void handlePeerLocationUpdate(
            @NonNull RangingDevice peer, @NonNull LocationUpdate update
    ) {
        Location peerLoc = new Location(LocationManager.FUSED_PROVIDER);
        peerLoc.setLatitude(Double.longBitsToDouble(update.getLatitude()));
        peerLoc.setLongitude(Double.longBitsToDouble(update.getLongitude()));
        peerLoc.setAltitude(Float.intBitsToFloat(update.getAltitude()));
        peerLoc.setTime(System.currentTimeMillis());
        peerLoc.setElapsedRealtimeNanos(System.nanoTime());

        mPeerLocations.put(peer, peerLoc);
        computeAndDeliverRangingData(peer);
    }

    /**
     * Computes relative flat ENU Cartesian distance/bearing measurements and delivers to EKF.
     */
    private void computeAndDeliverRangingData(RangingDevice peer) {
        Location peerLocation = mPeerLocations.get(peer);
        if (mLocalLocation == null || peerLocation == null) {
            return; // Need coordinates from both devices to compute relative ranging
        }

        if (mAppOpsBlamer != null && !mAppOpsBlamer.noteBlame()) {
            mCallback.onClosed(RangingUtils.InternalReason.SYSTEM_POLICY);
            return;
        }

        float[] results = new float[2];
        Location.distanceBetween(
                mLocalLocation.getLatitude(), mLocalLocation.getLongitude(),
                peerLocation.getLatitude(), peerLocation.getLongitude(),
                results
        );
        double horizontalDistance = results[0];
        double bearingDegrees = results[1];
        if (bearingDegrees < 0) {
            bearingDegrees += 360.0;
        }

        double dz = 0;
        if (mLocalLocation.hasAltitude() && peerLocation.hasAltitude()) {
            dz = peerLocation.getAltitude() - mLocalLocation.getAltitude();
        }
        double distanceMeters = Math.sqrt(horizontalDistance * horizontalDistance + dz * dz);

        double localAccuracy = mLocalLocation.hasAccuracy() ? mLocalLocation.getAccuracy() : 0.0;
        double peerAccuracy = peerLocation.hasAccuracy() ? peerLocation.getAccuracy() : 0.0;
        double combinedError = Math.sqrt(
                localAccuracy * localAccuracy + peerAccuracy * peerAccuracy);

        RangingMeasurement distance = new RangingMeasurement.Builder()
                .setMeasurement(distanceMeters)
                .setConfidence(RangingMeasurement.CONFIDENCE_HIGH)
                .setError(combinedError)
                .build();

        RangingMeasurement bearing = new RangingMeasurement.Builder()
                .setMeasurement(bearingDegrees)
                .setConfidence(RangingMeasurement.CONFIDENCE_HIGH)
                .build();

        RangingData data = new RangingData.Builder()
                .setRangingTechnology(RangingTechnology.LOCATION.getValue())
                .setDistance(distance)
                .setAzimuth(bearing)
                .setTimestampMillis(mLocalLocation.getTime())
                .build();

        mCallback.onRangingData(peer, data);
    }

    @Override
    public void appMovedToBackground() {
        Log.i(TAG, "App moved to background, background location constraints active...");
        if (mNonPrivilegedAttributionSource != null) {
            mIsBackgroundPaused = true;
            if (mLocationManager != null && mLocationListener != null) {
                Log.i(TAG, "Background-pausing Location ranging updates.");
                mLocationManager.removeUpdates(mLocationListener);
            }
        }
    }

    @Override
    public void appMovedToForeground() {
        Log.i(TAG, "App moved to foreground, checking if background-paused...");
        if (mNonPrivilegedAttributionSource != null && mIsBackgroundPaused) {
            mIsBackgroundPaused = false;
            Log.i(TAG, "Restoring Location ranging updates for foreground client.");
            try {
                registerLocationUpdates();
            } catch (SecurityException e) {
                Log.e(TAG, "SecurityException restoring location updates in foreground", e);
                mCallback.onClosed(RangingUtils.InternalReason.SYSTEM_POLICY);
            }
        }
    }

    @Override
    public void appInBackgroundTimeout() {
        Log.w(TAG, "App in background timeout reached. Stopping session.");
        if (mNonPrivilegedAttributionSource != null) {
            stop();
        }
    }
}
