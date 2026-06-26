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
import android.ranging.RangingMeasurement;

import androidx.annotation.IntDef;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.ranging.flags.Flags;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.Objects;

/**
 * Fields specific to ranging data produced from a sensor fusion algorithm.
 *
 * <p>Precise estimates are produced when the session is configured for sensor fusion and may be
 * transiently available.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
public final class SensorFusionSpecificData implements Parcelable {

    /** Estimate backed by both odometry data and range data. */
    public static final int ESTIMATE_KIND_FUSED = 0;

    /** The odometry sensor has failed and so the estimate is backed by raw range data only. */
    public static final int ESTIMATE_KIND_RAW = 1;

    /** Raw range has failed and so the estimate is backed by odometry data only. */
    public static final int ESTIMATE_KIND_DRIFTING = 2;

    /**
     * Raw range has failed and so the estimate is redirecting the user to the location where raw
     * range was last successfully received.
     *
     * <p>Not all algorithms produce this estimate kind.
     */
    public static final int ESTIMATE_KIND_REDIRECT = 3;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef({
        ESTIMATE_KIND_FUSED,
        ESTIMATE_KIND_RAW,
        ESTIMATE_KIND_DRIFTING,
        ESTIMATE_KIND_REDIRECT,
    })
    @Target(ElementType.TYPE_USE)
    public @interface EstimateKind {}

    private final @EstimateKind int mEstimateKind;

    /** Sensor fusion is performing as expected. */
    public static final int DEGRADING_REASON_NONE = 0;

    /**
     * Sensor fusion performance is degrading for an expected reason, such as during initialization.
     * This should resolve itself soon.
     */
    public static final int DEGRADING_REASON_NOT_AVAILABLE = 1;

    /**
     * Sensor fusion performance is degrading because the estimation algorithm produced a bimodal or
     * otherwise inconclusive result. Ask the user to move in a different direction than was done
     * previously.
     */
    public static final int DEGRADING_REASON_INCONCLUSIVE_ESTIMATE = 2;

    /**
     * Sensor fusion performance is degrading because excessive peer motion was detected. The
     * algorithm works best when the peer is stationary.
     */
    public static final int DEGRADING_REASON_PEER_MOVING = 3;

    /**
     * Sensor fusion performance is degrading because the estimation algorithm reached a bad state.
     */
    public static final int DEGRADING_REASON_BAD_STATE = 4;

    /**
     * ARCore-based odometry failed due to poor lighting conditions. Ask the user to move to a more
     * brightly lit area.
     */
    public static final int DEGRADING_REASON_INSUFFICIENT_LIGHT = 6;

    /**
     * ARCore-based odometry failed due to excessive motion. Ask the user to move the device more
     * slowly.
     */
    public static final int DEGRADING_REASON_EXCESSIVE_MOTION = 7;

    /**
     * ARCore-based odometry failed due to insufficient visual features. Ask the user to move to a
     * different area and to avoid blank walls and surfaces without detail.
     */
    public static final int DEGRADING_REASON_INSUFFICIENT_FEATURES = 8;

    /**
     * ARCore-based odometry failed because the camera is in use by another application. Odometry
     * will resume once this app regains priority, or once all apps with higher priority have
     * stopped using the camera.
     */
    public static final int DEGRADING_REASON_CAMERA_NOT_AVAILABLE = 9;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef({
        DEGRADING_REASON_NONE,
        DEGRADING_REASON_NOT_AVAILABLE,
        DEGRADING_REASON_INCONCLUSIVE_ESTIMATE,
        DEGRADING_REASON_PEER_MOVING,
        DEGRADING_REASON_BAD_STATE,
        DEGRADING_REASON_INSUFFICIENT_LIGHT,
        DEGRADING_REASON_EXCESSIVE_MOTION,
        DEGRADING_REASON_INSUFFICIENT_FEATURES,
        DEGRADING_REASON_CAMERA_NOT_AVAILABLE,
    })
    @Target(ElementType.TYPE_USE)
    public @interface DegradingReason {}

    private final @DegradingReason int mDegradingReason;
    @Nullable private final RangingMeasurement mPeerVectorAzimuth;
    @Nullable private final RangingMeasurement mPeerVectorElevation;

    private SensorFusionSpecificData(Builder builder) {
        if (builder.mEstimateKind == null) {
            throw new IllegalArgumentException("Estimate kind must be provided");
        }

        this.mEstimateKind = builder.mEstimateKind;
        this.mDegradingReason = builder.mDegradingReason;
        this.mPeerVectorAzimuth = builder.mPeerVectorAzimuth;
        this.mPeerVectorElevation = builder.mPeerVectorElevation;
    }

    private SensorFusionSpecificData(Parcel in) {
        this.mEstimateKind = in.readInt();
        this.mDegradingReason = in.readInt();
        this.mPeerVectorAzimuth =
                in.readParcelable(
                        RangingMeasurement.class.getClassLoader(), RangingMeasurement.class);
        this.mPeerVectorElevation =
                in.readParcelable(
                        RangingMeasurement.class.getClassLoader(), RangingMeasurement.class);
    }

    @NonNull
    public static final Creator<SensorFusionSpecificData> CREATOR =
            new Creator<>() {
                @Override
                public SensorFusionSpecificData createFromParcel(Parcel in) {
                    return new SensorFusionSpecificData(in);
                }

                @Override
                public SensorFusionSpecificData[] newArray(int size) {
                    return new SensorFusionSpecificData[size];
                }
            };

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(mEstimateKind);
        dest.writeInt(mDegradingReason);
        dest.writeParcelable(mPeerVectorAzimuth, flags);
        dest.writeParcelable(mPeerVectorElevation, flags);
    }

    /**
     * Gets the kind of the estimate, which may indicate failure of one of the fused sensor inputs.
     */
    public @EstimateKind int getEstimateKind() {
        return mEstimateKind;
    }

    /**
     * Gets the reason why sensor fusion performance is degrading, or {@link #DEGRADING_REASON_NONE}
     * if it's performing as expected.
     *
     * <p>These reason codes indicate that algorithm performance is being affected by external
     * conditions.
     */
    public @DegradingReason int getDegradingReason() {
        return mDegradingReason;
    }

    /**
     * Returns the azimuth of the vector to the peer in the local device frame (not accounting for
     * device orientation), or {@code null} if not available.
     *
     * <p>This field must be set unless estimate kind is {@link #ESTIMATE_KIND_RAW}.
     *
     * @return The {@link RangingMeasurement} representing the azimuth of the unit vector to the
     *     peer, or {@code null}.
     */
    @Nullable
    public RangingMeasurement getPeerVectorAzimuth() {
        return mPeerVectorAzimuth;
    }

    /**
     * Returns the elevation of the vector to the peer in the local device frame (not accounting for
     * device orientation), or {@code null} if not available.
     *
     * <p>This field must be set unless estimate kind is {@link #ESTIMATE_KIND_RAW}.
     *
     * @return The {@link RangingMeasurement} representing the elevation of the unit vector to the
     *     peer, or {@code null}.
     */
    @Nullable
    public RangingMeasurement getPeerVectorElevation() {
        return mPeerVectorElevation;
    }

    /** Builder for {@link SensorFusionSpecificData}. */
    @SystemApi
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public static final class Builder {
        private @EstimateKind Integer mEstimateKind = null;
        private @DegradingReason int mDegradingReason = DEGRADING_REASON_NONE;
        @Nullable private RangingMeasurement mPeerVectorAzimuth = null;
        @Nullable private RangingMeasurement mPeerVectorElevation = null;

        public Builder() {}

        /**
         * Sets the estimate kind.
         *
         * @param estimateKind the estimate kind.
         * @return this builder.
         */
        @NonNull
        public Builder setEstimateKind(@EstimateKind int estimateKind) {
            mEstimateKind = estimateKind;
            return this;
        }

        /**
         * Sets the reason why sensor fusion performance is degrading.
         *
         * <p>Defaults to {@link #DEGRADING_REASON_NONE}
         *
         * @param degradingReason the degrading reason.
         * @return this builder.
         */
        @NonNull
        public Builder setDegradingReason(@DegradingReason int degradingReason) {
            mDegradingReason = degradingReason;
            return this;
        }

        /**
         * Sets the azimuth of the vector to the peer in the local device frame (not accounting for
         * device orientation).
         *
         * <p>This field must be set unless estimate kind is {@link
         * SensorFusionSpecificData#ESTIMATE_KIND_RAW}.
         *
         * @param peerVectorAzimuth The {@link RangingMeasurement} representing the azimuth of the
         *     unit vector to the peer, or {@code null}.
         * @return this builder.
         */
        @NonNull
        public Builder setPeerVectorAzimuth(@Nullable RangingMeasurement peerVectorAzimuth) {
            mPeerVectorAzimuth = peerVectorAzimuth;
            return this;
        }

        /**
         * Sets the elevation of the vector to the peer in the local device frame (not accounting
         * for device orientation).
         *
         * <p>This field must be set unless estimate kind is {@link
         * SensorFusionSpecificData#ESTIMATE_KIND_RAW}.
         *
         * @param peerVectorElevation The {@link RangingMeasurement} representing the elevation of
         *     the unit vector to the peer, or {@code null}.
         * @return this builder.
         */
        @NonNull
        public Builder setPeerVectorElevation(@Nullable RangingMeasurement peerVectorElevation) {
            mPeerVectorElevation = peerVectorElevation;
            return this;
        }

        /**
         * Builds the {@link SensorFusionSpecificData} instance.
         *
         * @return the new {@link SensorFusionSpecificData} instance.
         */
        @NonNull
        public SensorFusionSpecificData build() {
            return new SensorFusionSpecificData(this);
        }
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                mEstimateKind, mDegradingReason, mPeerVectorAzimuth, mPeerVectorElevation);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        if (other instanceof SensorFusionSpecificData that) {
            return mEstimateKind == that.mEstimateKind
                    && mDegradingReason == that.mDegradingReason
                    && Objects.equals(mPeerVectorAzimuth, that.mPeerVectorAzimuth)
                    && Objects.equals(mPeerVectorElevation, that.mPeerVectorElevation);
        }
        return false;
    }

    @Override
    public String toString() {
        return "SensorFusionSpecificData{"
                + "estimateKind="
                + mEstimateKind
                + ", degradingReason="
                + mDegradingReason
                + ", peerVectorAzimuth="
                + mPeerVectorAzimuth
                + ", peerVectorElevation="
                + mPeerVectorElevation
                + '}';
    }
}
