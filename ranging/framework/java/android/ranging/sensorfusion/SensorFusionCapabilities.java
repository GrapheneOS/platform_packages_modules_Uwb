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
import android.annotation.SystemApi;
import android.os.Parcel;
import android.os.Parcelable;
import android.ranging.RangingData;
import android.ranging.RangingManager.RangingTechnology;
import android.ranging.RangingMeasurement;

import androidx.annotation.NonNull;

import com.android.ranging.flags.Flags;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/** Capabilities of an OEM-provided {@link SensorFusionService}. */
@SystemApi
@FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
public final class SensorFusionCapabilities implements Parcelable {
    private final Set<@RangingTechnology Integer> mSupportedTechnologies;
    private final boolean mPeerMotionSupported;
    private final Set<@RangingTechnology Integer> mAoaEstimationSupportedTechnologies;
    private final boolean mOrientationAdjustmentSupported;

    private SensorFusionCapabilities(Builder builder) {
        mSupportedTechnologies = builder.mSupportedTechnologies;
        mPeerMotionSupported = builder.mPeerMotionSupported;
        mAoaEstimationSupportedTechnologies = builder.mAoaEstimationSupportedTechnologies;
        mOrientationAdjustmentSupported = builder.mOrientationAdjustmentSupported;
    }

    /**
     * Returns the technologies supported by the sensor fusion algorithm.
     *
     * @return the set of technologies supported by the algorithm, or an empty set if all
     *     technologies are supported.
     */
    @NonNull
    public Set<@RangingTechnology Integer> getSupportedTechnologies() {
        return Set.copyOf(mSupportedTechnologies);
    }

    /**
     * Returns whether peer motion is supported by the sensor fusion algorithm.
     *
     * @return {@code true} if peer motion is supported; {@code false} otherwise.
     */
    public boolean isPeerMotionSupported() {
        return mPeerMotionSupported;
    }

    /**
     * Returns the technologies for which AoA estimation is supported by the sensor fusion
     * algorithm.
     *
     * @return the set of technologies for which AoA estimation is supported.
     */
    @NonNull
    public Set<@RangingTechnology Integer> getAoaEstimationSupportedTechnologies() {
        return Set.copyOf(mAoaEstimationSupportedTechnologies);
    }

    /**
     * Returns whether the sensor fusion algorithm is capable of adjusting AoA for device
     * orientation.
     *
     * <p>If it is, the algorithm is expected to populate {@link
     * RangingData.Builder#setAzimuth(RangingMeasurement)} and {@link
     * RangingData.Builder#setElevation(RangingMeasurement)} with the orientation-adjusted angle.
     * Otherwise, the ranging stack will populate these fields automatically from {@link
     * SensorFusionSpecificData#getPeerVectorAzimuth()}, {@link
     * SensorFusionSpecificData#getPeerVectorElevation()}, and {@link
     * android.view.Display#getRotation()}.
     *
     * @return {@code true} if the algorithm is capable of correcting angle for device orientation;
     *     {@code false} otherwise.
     */
    public boolean isOrientationAdjustmentSupported() {
        return mOrientationAdjustmentSupported;
    }

    /** Builder for {@link SensorFusionCapabilities}. */
    @SystemApi
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public static final class Builder {
        private Set<@RangingTechnology Integer> mSupportedTechnologies = Set.of();
        private boolean mPeerMotionSupported = false;
        private Set<@RangingTechnology Integer> mAoaEstimationSupportedTechnologies = Set.of();
        private boolean mOrientationAdjustmentSupported = false;

        public Builder() {}

        /**
         * Builds and returns a {@link SensorFusionCapabilities} instance.
         *
         * @return the new {@link SensorFusionCapabilities} instance.
         */
        @NonNull
        public SensorFusionCapabilities build() {
            return new SensorFusionCapabilities(this);
        }

        /**
         * Sets the ranging technologies supported by this sensor fusion service. Raw ranging data
         * from these technologies will be delivered via {@link
         * SensorFusionSession#onRangingData(RangingData)}.
         *
         * <p>Defaults to <b>all</b> technologies (empty set).
         *
         * @param technologies the set of supported {@link RangingTechnology}s, or an empty set if
         *     all technologies are supported.
         * @return this Builder instance.
         */
        @NonNull
        public Builder setSupportedTechnologies(
                @NonNull Set<@RangingTechnology Integer> technologies) {
            mSupportedTechnologies = Set.copyOf(technologies);
            return this;
        }

        /**
         * Sets whether peer motion is supported by the sensor fusion service.
         *
         * <p>Defaults to {@code false}.
         *
         * @param peerMotionSupported {@code true} if peer motion is supported; {@code false}
         *     otherwise.
         * @return this Builder instance.
         */
        @NonNull
        public Builder setPeerMotionSupported(boolean peerMotionSupported) {
            mPeerMotionSupported = peerMotionSupported;
            return this;
        }

        /**
         * Sets the technologies for which AoA estimation is supported by the sensor fusion service.
         *
         * <p>Defaults to empty.
         *
         * @param technologies the set of technologies for which AoA estimation is supported.
         * @return this Builder instance.
         */
        @NonNull
        public Builder setAoaEstimationSupportedTechnologies(
                @NonNull Set<@RangingTechnology Integer> technologies) {
            mAoaEstimationSupportedTechnologies = Set.copyOf(technologies);
            return this;
        }

        /**
         * Sets whether correcting angle for device orientation is supported by the sensor fusion
         * service.
         *
         * <p>If this is not supported, the ranging stack will account for device orientation using
         * {@link android.view.Display#getRotation()}.
         *
         * <p>Defaults to {@code false}.
         *
         * @param orientationAdjustmentSupported {@code true} if correcting angle for device
         *     orientation is supported; {@code false} otherwise.
         * @return this Builder instance.
         */
        @NonNull
        public Builder setOrientationAdjustmentSupported(boolean orientationAdjustmentSupported) {
            mOrientationAdjustmentSupported = orientationAdjustmentSupported;
            return this;
        }
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof SensorFusionCapabilities that)) return false;
        return mPeerMotionSupported == that.mPeerMotionSupported
                && mOrientationAdjustmentSupported == that.mOrientationAdjustmentSupported
                && Objects.equals(mSupportedTechnologies, that.mSupportedTechnologies)
                && Objects.equals(
                        mAoaEstimationSupportedTechnologies,
                        that.mAoaEstimationSupportedTechnologies);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                mSupportedTechnologies,
                mPeerMotionSupported,
                mAoaEstimationSupportedTechnologies,
                mOrientationAdjustmentSupported);
    }

    @Override
    public String toString() {
        return "SensorFusionCapabilities{"
                + "mSupportedTechnologies="
                + mSupportedTechnologies
                + ", mPeerMotionSupported="
                + mPeerMotionSupported
                + ", mAoaEstimationSupportedTechnologies="
                + mAoaEstimationSupportedTechnologies
                + ", mOrientationAdjustmentSupported="
                + mOrientationAdjustmentSupported
                + '}';
    }

    @Hide
    @Override
    public int describeContents() {
        return 0;
    }

    @Hide
    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeIntArray(mSupportedTechnologies.stream().mapToInt(Integer::intValue).toArray());
        dest.writeBoolean(mPeerMotionSupported);
        dest.writeIntArray(
                mAoaEstimationSupportedTechnologies.stream().mapToInt(Integer::intValue).toArray());
        dest.writeBoolean(mOrientationAdjustmentSupported);
    }

    private SensorFusionCapabilities(Parcel in) {
        int[] technologiesArray = in.createIntArray();
        Set<Integer> supportedTechnologies = new HashSet<>();
        if (technologiesArray != null) {
            for (int tech : technologiesArray) {
                supportedTechnologies.add(tech);
            }
        }
        mSupportedTechnologies = Set.copyOf(supportedTechnologies);
        mPeerMotionSupported = in.readBoolean();
        int[] aoaTechsArray = in.createIntArray();
        Set<Integer> aoaTechs = new HashSet<>();
        if (aoaTechsArray != null) {
            for (int tech : aoaTechsArray) {
                aoaTechs.add(tech);
            }
        }
        mAoaEstimationSupportedTechnologies = Set.copyOf(aoaTechs);
        mOrientationAdjustmentSupported = in.readBoolean();
    }

    @NonNull
    public static final Creator<SensorFusionCapabilities> CREATOR =
            new Creator<SensorFusionCapabilities>() {
                @Override
                public SensorFusionCapabilities createFromParcel(Parcel in) {
                    return new SensorFusionCapabilities(in);
                }

                @Override
                public SensorFusionCapabilities[] newArray(int size) {
                    return new SensorFusionCapabilities[size];
                }
            };
}
