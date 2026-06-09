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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.AppOpsManager;
import android.content.AttributionSource;
import android.util.Log;

/**
 * Helper class to handle AppOps proxy blame sessions for Location access. Encapsulates start, note,
 * and finish calls cleanly.
 */
public class LocationAppOpsBlamer {
    private static final String TAG = "LocationAppOpsBlamer";

    private final AppOpsManager mAppOpsManager;
    private final AttributionSource mAttributionSource;

    public LocationAppOpsBlamer(
            @NonNull AppOpsManager appOpsManager, @Nullable AttributionSource attributionSource) {
        mAppOpsManager = appOpsManager;
        mAttributionSource = attributionSource;
    }

    /** Starts proxy attribution blame. Returns true if allowed, false otherwise. */
    public boolean startBlame() {
        if (mAttributionSource == null) {
            return true;
        }
        int op = mAppOpsManager.startProxyOp(
                AppOpsManager.OPSTR_FINE_LOCATION,
                mAttributionSource.getUid(),
                mAttributionSource.getPackageName(),
                mAttributionSource.getAttributionTag(),
                "GRAPI LOCATION Ranging");
        if (op != AppOpsManager.MODE_ALLOWED) {
            Log.e(
                    TAG,
                    "AppOps proxy location access denied for package: "
                            + mAttributionSource.getPackageName());
            return false;
        }
        return true;
    }

    /** Notes proxy op for active location fetch. Returns true if allowed, false otherwise. */
    public boolean noteBlame() {
        if (mAttributionSource == null) {
            return true;
        }
        int op = mAppOpsManager.noteProxyOpNoThrow(
                AppOpsManager.OPSTR_FINE_LOCATION,
                mAttributionSource.getPackageName(),
                mAttributionSource.getUid(),
                mAttributionSource.getAttributionTag(),
                "GRAPI LOCATION Ranging Data Delivery");
        if (op != AppOpsManager.MODE_ALLOWED) {
            Log.e(TAG, "Discrete AppOps noteProxyOp rejected location access blame for package: "
                    + mAttributionSource.getPackageName());
            return false;
        }
        return true;
    }

    /** Finishes proxy attribution blame. */
    public void finishBlame() {
        if (mAttributionSource == null) {
            return;
        }
        mAppOpsManager.finishProxyOp(
                AppOpsManager.OPSTR_FINE_LOCATION,
                mAttributionSource.getUid(),
                mAttributionSource.getPackageName(),
                mAttributionSource.getAttributionTag());
    }
}
