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
import android.os.Parcel;
import android.os.Parcelable;

import androidx.annotation.IntDef;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.ranging.flags.Flags;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.Objects;

/** Odometry provided to an advanced sensor fusion algorithm. */
@FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
public final class Odometry implements Parcelable {

    /** The odometry provider is functioning normally and providing valid poses. */
    public static final int STATE_OK = 0;

    /** The odometry provider is initializing and poses are not yet available. */
    public static final int STATE_INITIALIZING = 1;

    /** The odometry provider failed and no user action is likely to resolve the issue. */
    public static final int STATE_FAILED = 2;

    /** The odometry provider failed because the sensor is no longer available. */
    public static final int STATE_FAILED_SENSOR_UNAVAILABLE = 3;

    /** The odometry provider failed due to excessive motion. */
    public static final int STATE_FAILED_EXCESSIVE_MOTION = 4;

    /** The odometry provider failed due to insufficient features in the sensor input. */
    public static final int STATE_FAILED_INSUFFICIENT_FEATURES = 5;

    /** The odometry provider failed due to insufficient light. */
    public static final int STATE_FAILED_INSUFFICIENT_LIGHT = 6;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef({
        STATE_OK,
        STATE_INITIALIZING,
        STATE_FAILED,
        STATE_FAILED_SENSOR_UNAVAILABLE,
        STATE_FAILED_EXCESSIVE_MOTION,
        STATE_FAILED_INSUFFICIENT_FEATURES,
        STATE_FAILED_INSUFFICIENT_LIGHT
    })
    @Target(ElementType.TYPE_USE)
    public @interface State {}

    private final Pose mPose;
    private final long mTimestampNanos;
    private final @State int mState;

    private Odometry(Builder builder) {
        boolean shouldHavePose = builder.mState == STATE_OK;
        boolean hasPose = builder.mPose != null;
        if (shouldHavePose != hasPose) {
            throw new IllegalArgumentException(
                    "State can only be OK if and only if pose is provided");
        }

        this.mPose = builder.mPose;
        this.mTimestampNanos = builder.mTimestampNanos;
        this.mState = builder.mState;
    }

    /**
     * Gets the pose of the <a
     * href="https://developer.android.com/guide/topics/sensors/sensors_overview#sensors-coords">
     * Android Sensor Coordinate System</a> in a right-handed world coordinate space with the z-axis
     * pointing up.
     *
     * <p>Guaranteed to be non-{@code null} if and only if {@link #getState()} is {@link
     * Odometry#STATE_OK}.
     */
    @Nullable
    public Pose getPose() {
        return mPose;
    }

    /**
     * Gets the timestamp of the odometry measurement as reported by {@link
     * android.os.SystemClock#elapsedRealtimeNanos()}.
     */
    public long getTimestampNanos() {
        return mTimestampNanos;
    }

    /**
     * Gets the state of the odometry measurement.
     *
     * <p>Guaranteed to be {@link Odometry#STATE_OK} if and only if {@link #getPose()} is non-{@code
     * null}.
     */
    public @State int getState() {
        return mState;
    }

    /** Builder for {@link Odometry}. */
    public static final class Builder {
        @Nullable private Pose mPose;
        private long mTimestampNanos;
        private @State int mState;

        public Builder() {}

        /**
         * Builds and returns an {@link Odometry} instance.
         *
         * @return the new {@link Odometry} instance.
         */
        @NonNull
        public Odometry build() {
            return new Odometry(this);
        }

        /**
         * Sets the pose of the odometry measurement.
         *
         * <p>Must be provided if the state is {@link Odometry#STATE_OK}.
         */
        @NonNull
        public Builder setPose(@Nullable Pose pose) {
            this.mPose = pose;
            return this;
        }

        /**
         * Sets the timestamp of the odometry measurement as reported by {@link
         * android.os.SystemClock#elapsedRealtimeNanos()}.
         */
        @NonNull
        public Builder setTimestampNanos(long timestampNanos) {
            this.mTimestampNanos = timestampNanos;
            return this;
        }

        /**
         * Sets the state of the odometry measurement.
         *
         * <p>Must be {@link Odometry#STATE_OK} if a pose is provided.
         */
        @NonNull
        public Builder setState(@State int state) {
            this.mState = state;
            return this;
        }
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Odometry odometry)) return false;
        return mTimestampNanos == odometry.mTimestampNanos
                && mState == odometry.mState
                && Objects.equals(mPose, odometry.mPose);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mPose, mTimestampNanos, mState);
    }

    @Override
    public String toString() {
        return "Odometry{"
                + "mPose="
                + mPose
                + ", mTimestampNanos="
                + mTimestampNanos
                + ", mState="
                + mState
                + '}';
    }

    /** @hide */
    @Hide
    private Odometry(Parcel in) {
        this.mPose = in.readTypedObject(Pose.CREATOR);
        this.mTimestampNanos = in.readLong();
        this.mState = in.readInt();

        boolean shouldHavePose = mState == STATE_OK;
        boolean hasPose = mPose != null;
        if (shouldHavePose != hasPose) {
            throw new IllegalArgumentException(
                    "State can only be OK if and only if pose is provided");
        }
    }

    @Hide
    @Override
    public int describeContents() {
        return 0;
    }

    @Hide
    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(mPose, flags);
        dest.writeLong(mTimestampNanos);
        dest.writeInt(mState);
    }

    @NonNull
    public static final Creator<Odometry> CREATOR =
            new Creator<>() {
                @Override
                public Odometry createFromParcel(Parcel in) {
                    return new Odometry(in);
                }

                @Override
                public Odometry[] newArray(int size) {
                    return new Odometry[size];
                }
            };
}
