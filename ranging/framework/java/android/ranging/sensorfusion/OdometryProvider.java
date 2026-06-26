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

package android.ranging.sensorfusion;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.os.RemoteException;
import android.ranging.IRangingAdapter;
import android.ranging.SessionHandle;
import android.util.Log;

import com.android.ranging.flags.Flags;

/**
 * Provides odometry to an advanced sensor fusion algorithm.
 *
 * <p>For now, only ARCore-based odometry is supported.
 */
@FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
public interface OdometryProvider {

    /** Callback on which the ranging stack will receive odometry from the client. */
    final class Callback {
        private static final String TAG = OdometryProvider.class.getSimpleName();

        private final SessionHandle mSessionHandle;
        private final IRangingAdapter mAdapter;

        @Hide
        public Callback(SessionHandle sessionHandle, IRangingAdapter adapter) {
            mSessionHandle = sessionHandle;
            mAdapter = adapter;
        }

        /**
         * Provide odometry to the sensor fusion algorithm.
         *
         * @param odometry to provide.
         */
        public void provideOdometry(@NonNull Odometry odometry) {
            try {
                mAdapter.addOdometry(mSessionHandle, odometry);
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to provide odometry ", e);
            }
        }
    }

    /**
     * Called by the ranging stack to indicate that the client should start polling for odometry.
     *
     * <p>The client is expected to deliver {@link Odometry} to the {@code callback} according to
     * the provided {@code config}.
     *
     * @param config for polling that the client is required to respect
     * @param callback to which the odometry should be delivered
     */
    void onStartPolling(@NonNull OdometryConfig config, @NonNull Callback callback);

    /** Called by the ranging stack to indicate that the client should stop polling for odometry. */
    void onStopPolling();
}
