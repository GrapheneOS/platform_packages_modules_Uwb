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

import androidx.annotation.NonNull;

import com.android.ranging.flags.Flags;

import java.util.Arrays;
import java.util.Objects;

/**
 * Pose data for calculating local device Odometry.
 *
 * <p>Mirrors <a href="https://developers.google.com/ar/reference/java/com/google/ar/core/Pose">
 * ARCore's Pose</a>
 */
@FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
public final class Pose implements Parcelable {
    private final float[] mTranslation;
    private final float[] mRotation;

    private Pose(Builder builder) {
        this.mTranslation = Objects.requireNonNull(builder.mTranslation);
        this.mRotation = Objects.requireNonNull(builder.mRotation);
    }

    /**
     * Get the translation of the pose in meters: {@code [x, y, z]}
     *
     * <p>Warning: Does not defensive copy.
     */
    @NonNull
    public float[] getTranslation() {
        return mTranslation;
    }

    /**
     * Get the rotation of the pose as a quaternion: {@code [qx, qy, qz, qw]}
     *
     * <p>Warning: Does not defensive copy.
     */
    @NonNull
    public float[] getRotation() {
        return mRotation;
    }

    /** Builder for {@link Pose}. */
    public static final class Builder {
        private float[] mTranslation;
        private float[] mRotation;

        public Builder() {}

        /**
         * Builds and returns a {@link Pose} instance.
         *
         * @return the new {@link Pose} instance.
         */
        @NonNull
        public Pose build() {
            return new Pose(this);
        }

        /**
         * Sets the translation of the pose in meters: {@code [x, y, z]}
         *
         * <p>Warning: Does not defensive copy.
         */
        @NonNull
        public Builder setTranslation(@NonNull float[] translation) {
            if (translation.length != 3) {
                throw new IllegalArgumentException("Translation must have 3 elements");
            }
            this.mTranslation = translation;
            return this;
        }

        /**
         * Sets the rotation of the pose as a quaternion: {@code [qx, qy, qz, qw]}
         *
         * <p>Warning: Does not defensive copy.
         */
        @NonNull
        public Builder setRotation(@NonNull float[] rotation) {
            if (rotation.length != 4) {
                throw new IllegalArgumentException("Rotation must have 4 elements");
            }
            this.mRotation = rotation;
            return this;
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Pose pose)) return false;
        return Arrays.equals(mTranslation, pose.mTranslation)
                && Arrays.equals(mRotation, pose.mRotation);
    }

    @Override
    public int hashCode() {
        return Objects.hash(Arrays.hashCode(mTranslation), Arrays.hashCode(mRotation));
    }

    @Override
    public String toString() {
        return "Pose{"
                + "mTranslation="
                + Arrays.toString(mTranslation)
                + ", mRotation="
                + Arrays.toString(mRotation)
                + '}';
    }

    @Hide
    private Pose(Parcel in) {
        mTranslation = in.createFloatArray();
        mRotation = in.createFloatArray();
        if (mTranslation == null || mRotation == null) {
            throw new IllegalArgumentException("Translation and rotation must not be null");
        }
        if (mTranslation.length != 3) {
            throw new IllegalArgumentException("Translation must have 3 elements");
        }
        if (mRotation.length != 4) {
            throw new IllegalArgumentException("Rotation must have 4 elements");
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
        dest.writeFloatArray(mTranslation);
        dest.writeFloatArray(mRotation);
    }

    @NonNull
    public static final Creator<Pose> CREATOR =
            new Creator<>() {
                @Override
                public Pose createFromParcel(Parcel in) {
                    return new Pose(in);
                }

                @Override
                public Pose[] newArray(int size) {
                    return new Pose[size];
                }
            };
}
