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
import android.annotation.SystemApi;
import android.ranging.MotionState;
import android.ranging.RangingData;

import androidx.annotation.NonNull;

import com.android.ranging.flags.Flags;

/**
 * An OEM-provided implementation of a <i>sensor fusion</i> algorithm, which may improve, smoothen,
 * or otherwise adjust ranging data by fusing it with local device odometry.
 *
 * <p>Local device odometry is currently estimated using ARCore. Apps are expected to build against
 * <a href="https://developer.android.com/jetpack/androidx/releases/xr-arcore">ARCore for Jetpack
 * XR</a> to use this feature.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
public interface SensorFusionSession extends AutoCloseable {

    /** Starts the sensor fusion session. */
    void start();

    /**
     * Called when new ranging data is available.
     *
     * @param data the {@link RangingData}.
     */
    void onRangingData(@NonNull RangingData data);

    /**
     * Called when new odometry data is available.
     *
     * @param odometry the {@link Odometry} data.
     */
    void onOdometryData(@NonNull Odometry odometry);

    /**
     * Called when the peer motion state changes.
     *
     * @param motion the new motion state.
     */
    void onPeerMotionStateChanged(@MotionState.Motion int motion);

    /** Stops the sensor fusion session. */
    void stop();

    @Override
    default void close() {
        stop();
    }
}
