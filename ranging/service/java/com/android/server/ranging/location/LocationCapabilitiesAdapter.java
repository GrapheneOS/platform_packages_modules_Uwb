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

import static android.ranging.RangingCapabilities.DISABLED_USER;
import static android.ranging.RangingCapabilities.ENABLED;
import static android.ranging.RangingCapabilities.NOT_SUPPORTED;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.location.LocationManager;
import android.os.UserHandle;
import android.os.UserManager;
import android.ranging.RangingCapabilities;
import android.ranging.RangingCapabilities.TechnologyCapabilities;
import android.util.Log;

import com.android.ranging.flags.Flags;
import com.android.server.ranging.CapabilitiesProvider;
import com.android.server.ranging.CapabilitiesProvider.TechnologyAvailabilityListener;
import com.android.server.ranging.RangingInjector;

/**
 * LocationCapabilitiesAdapter tracks global system location setting availability. Listens for
 * LocationManager.MODE_CHANGED_ACTION system broadcasts to dynamically update Generic Ranging stack
 * capabilities when user toggles location services.
 */
public class LocationCapabilitiesAdapter extends CapabilitiesProvider.CapabilitiesAdapter {

    private static final String TAG = "LocationCapabilitiesAdapter";

    private final Context mContext;
    private final LocationManager mLocationManager;
    private UserManager mUserManager;

    private LocationModeReceiver mReceiver = null;

    public LocationCapabilitiesAdapter(
            @NonNull Context context,
            @NonNull TechnologyAvailabilityListener listener,
            @NonNull RangingInjector injector) {
        super(listener);
        mContext = context;
        mLocationManager = context.getSystemService(LocationManager.class);
        mUserManager = context.getSystemService(UserManager.class);

        // Register context broadcast receiver to capture real-time user toggles only when flag is
        // active
        if (Flags.rangingLocationEnabled()) {
            mReceiver = new LocationModeReceiver();
            IntentFilter filter = new IntentFilter();
            filter.addAction(LocationManager.MODE_CHANGED_ACTION);
            filter.addAction(UserManager.ACTION_USER_RESTRICTIONS_CHANGED);
            filter.addAction(Intent.ACTION_USER_SWITCHED);
            mContext.registerReceiverForAllUsers(mReceiver, filter, null, null);
        }
    }

    @Override
    public void shutdown() {
        if (mReceiver != null) {
            mContext.unregisterReceiver(mReceiver);
            mReceiver = null;
        }
    }

    private class LocationModeReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (LocationManager.MODE_CHANGED_ACTION.equals(intent.getAction())
                    || UserManager.ACTION_USER_RESTRICTIONS_CHANGED.equals(intent.getAction())
                    || Intent.ACTION_USER_SWITCHED.equals(intent.getAction())) {
                Log.i(TAG, "Location mode or restriction change broadcast received.");
                TechnologyAvailabilityListener listener = getAvailabilityListener();
                if (listener != null) {
                    listener.onAvailabilityChange(getAvailability(), 0);
                }
            }
        }
    }

    public static boolean isSupported(Context context, RangingInjector injector) {
        if (!Flags.rangingLocationEnabled()) {
            return false;
        }
        LocationManager lm = context.getSystemService(LocationManager.class);
        return lm != null && lm.getProvider(LocationManager.FUSED_PROVIDER) != null;
    }

    @Override
    public @RangingCapabilities.RangingTechnologyAvailability int getAvailability() {
        if (!Flags.rangingLocationEnabled() || mLocationManager == null) {
            return NOT_SUPPORTED;
        } else if (isAvailable()) {
            return ENABLED;
        } else {
            return DISABLED_USER;
        }
    }

    public boolean isAvailable() {
        if (mLocationManager == null
                || !mLocationManager.isLocationEnabledForUser(UserHandle.CURRENT)) {
            return false;
        }
        if (mUserManager != null
                && mUserManager.hasUserRestrictionForUser(
                        UserManager.DISALLOW_SHARE_LOCATION, UserHandle.CURRENT)) {
            return false;
        }
        return true;
    }

    @Nullable
    @Override
    public TechnologyCapabilities getCapabilities() {
        // Fused Location Provider doesn't require custom capabilities stubs.
        return null;
    }
}
