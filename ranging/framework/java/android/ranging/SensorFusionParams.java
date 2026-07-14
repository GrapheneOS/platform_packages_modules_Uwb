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

package android.ranging;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.content.ComponentName;
import android.os.Parcel;
import android.os.Parcelable;
import android.ranging.sensorfusion.OdometryProvider;
import android.ranging.sensorfusion.SensorFusionService;
import android.util.ArraySet;

import com.android.ranging.flags.Flags;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;

/**
 * Configuration for the sensor fusion algorithm to use in a ranging session.
 *
 * <p><i>Sensor fusion</i> is the process of adjusting, filtering, and improving range data by
 * fusing it with local device sensors such as IMU, camera-based odometry, etc. Availability and
 * performance of these algorithms may vary from device to device.
 */
@FlaggedApi(Flags.FLAG_RANGING_STACK_ENABLED)
public final class SensorFusionParams implements Parcelable {

    private final boolean mSensorFusionEnabled;
    private final Capabilities mSensorFusionEnabledWithCapabilities;
    private final ComponentName mSensorFusionEnabledByServiceName;
    private final OdometryProvider mOdometryProvider;

    private SensorFusionParams(Builder builder) {
        mSensorFusionEnabled = builder.mSensorFusionEnabled;
        mSensorFusionEnabledWithCapabilities = builder.mSensorFusionEnabledWithCapabilities;
        mSensorFusionEnabledByServiceName = builder.mSensorFusionEnabledByServiceName;
        mOdometryProvider = builder.mOdometryProvider;
    }

    private SensorFusionParams(@NonNull Parcel in) {
        mSensorFusionEnabled = in.readBoolean();
        mSensorFusionEnabledWithCapabilities =
                in.readParcelable(Capabilities.class.getClassLoader(), Capabilities.class);
        mSensorFusionEnabledByServiceName =
                in.readParcelable(ComponentName.class.getClassLoader(), ComponentName.class);
        mOdometryProvider = null;
    }

    /**
     * Gets whether basic sensor fusion was requested.
     *
     * @return true if basic sensor fusion is enabled; false otherwise.
     */
    public boolean isSensorFusionEnabled() {
        return mSensorFusionEnabled;
    }

    /**
     * Gets the sensor fusion capabilities required for the session.
     *
     * @return the required capabilities, or {@code null} if not specified.
     */
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    @Nullable
    public Capabilities getSensorFusionEnabledWithCapabilities() {
        return mSensorFusionEnabledWithCapabilities;
    }

    /**
     * Gets the service name of the {@link SensorFusionService} to use.
     *
     * @return the service name, or {@code null} if not specified.
     */
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    @SystemApi
    @Nullable
    public ComponentName getSensorFusionEnabledByServiceName() {
        return mSensorFusionEnabledByServiceName;
    }

    /**
     * Gets the {@link OdometryProvider} to use for providing odometry.
     *
     * @return the {@link OdometryProvider}, or {@code null} if not specified.
     */
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    @Nullable
    public OdometryProvider getOdometryProvider() {
        return mOdometryProvider;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeBoolean(mSensorFusionEnabled);
        dest.writeParcelable(mSensorFusionEnabledWithCapabilities, flags);
        dest.writeParcelable(mSensorFusionEnabledByServiceName, flags);
    }

    @NonNull
    public static final Creator<SensorFusionParams> CREATOR =
            new Creator<>() {
                @Override
                public SensorFusionParams createFromParcel(Parcel in) {
                    return new SensorFusionParams(in);
                }

                @Override
                public SensorFusionParams[] newArray(int size) {
                    return new SensorFusionParams[size];
                }
            };

    /** Builder class for creating instances of {@link SensorFusionParams}. */
    public static final class Builder {
        private boolean mSensorFusionEnabled = true;
        private Capabilities mSensorFusionEnabledWithCapabilities = null;
        private ComponentName mSensorFusionEnabledByServiceName = null;
        private OdometryProvider mOdometryProvider = null;

        public Builder() {}

        /**
         * Builds a new instance of {@link SensorFusionParams}.
         *
         * @return a new {@link SensorFusionParams} instance.
         */
        @NonNull
        public SensorFusionParams build() {
            return new SensorFusionParams(this);
        }

        /**
         * Sets whether to use a simple sensor fusion algorithm for which advanced capabilities are
         * not necessary.
         *
         * <p>Defaults to {@code true}.
         *
         * @param sensorFusionEnabled true to enable sensor fusion; false to disable it.
         * @return this Builder instance.
         */
        @NonNull
        public Builder setSensorFusionEnabled(boolean sensorFusionEnabled) {
            mSensorFusionEnabled = sensorFusionEnabled;
            return this;
        }

        /**
         * Sets advanced sensor fusion algorithm capabilities to use during the ranging session. The
         * ranging stack will select an available algorithm that supports these capabilities. If no
         * such algorithm is available, {@link
         * android.ranging.RangingSession.Callback#onSensorFusionFailed(int)} will be sent with
         * {@link android.ranging.RangingSession.Callback#FUSION_FAILED_ALGO_NOT_AVAILABLE}.
         *
         * <p>This takes precedence over {@link #setSensorFusionEnabled(boolean)}.
         *
         * <p>Currently, to configure an advanced sensor fusion algorithm using this API, the app
         * <b>must</b> build against the <a
         * href="https://developer.android.com/jetpack/androidx/releases/xr-arcore">ARCore for
         * Jetpack</a> library and specify the following <a
         * href="https://developer.android.com/guide/topics/manifest/meta-data-element">
         * meta-data</a> element in their manifest:
         *
         * <pre>{@code <meta-data
         *     android:name="com.google.ar.core.SESSION_FEATURES"
         *     android:value="MOTION_TRACKING_ODOMETRY" />}</pre>
         *
         * @param capabilities required
         * @return this builder
         */
        @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
        @NonNull
        public Builder setSensorFusionEnabledWithCapabilities(@Nullable Capabilities capabilities) {
            mSensorFusionEnabledWithCapabilities = capabilities;
            return this;
        }

        /**
         * Explicitly specify a {@link SensorFusionService} to use. If a service with the specified
         * name is not registered, the ranging stack will select a fallback service using {@link
         * Capabilities} if they have also been set. Otherwise, {@link
         * android.ranging.RangingSession.Callback#onSensorFusionFailed(int)} will be sent with
         * {@link android.ranging.RangingSession.Callback#FUSION_FAILED_ALGO_NOT_AVAILABLE}.
         *
         * <p>This takes precedence over {@link #setSensorFusionEnabled(boolean)}.
         *
         * <p>Currently, to configure an advanced sensor fusion algorithm using this API, the app
         * <b>must</b> build against the <a
         * href="https://developer.android.com/jetpack/androidx/releases/xr-arcore">ARCore for
         * Jetpack</a> library and specify the following <a
         * href="https://developer.android.com/guide/topics/manifest/meta-data-element">
         * meta-data</a> element in their manifest:
         *
         * <pre>{@code <meta-data
         *     android:name="com.google.ar.core.SESSION_FEATURES"
         *     android:value="MOTION_TRACKING_ODOMETRY" />}</pre>
         *
         * @param serviceName of the service to use.
         * @return this builder
         */
        @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
        @SystemApi
        @NonNull
        public Builder setSensorFusionEnabledByServiceName(@Nullable ComponentName serviceName) {
            mSensorFusionEnabledByServiceName = serviceName;
            return this;
        }

        /**
         * Sets the {@link OdometryProvider} to use for providing odometry.
         *
         * @param odometryProvider the {@link OdometryProvider}.
         * @return this Builder instance.
         */
        @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
        @NonNull
        public Builder setOdometryProvider(@Nullable OdometryProvider odometryProvider) {
            mOdometryProvider = odometryProvider;
            return this;
        }
    }

    @Hide
    @Override
    public String toString() {
        return "SensorFusionParams{ "
                + "mSensorFusionEnabled="
                + mSensorFusionEnabled
                + ", mSensorFusionEnabledWithCapabilities="
                + mSensorFusionEnabledWithCapabilities
                + ", mSensorFusionEnabledByServiceName='"
                + mSensorFusionEnabledByServiceName
                + ", mOdometryProvider="
                + mOdometryProvider
                + " }";
    }

    @Hide
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SensorFusionParams that)) return false;
        return mSensorFusionEnabled == that.mSensorFusionEnabled
                && Objects.equals(
                        mSensorFusionEnabledWithCapabilities,
                        that.mSensorFusionEnabledWithCapabilities)
                && Objects.equals(
                        mSensorFusionEnabledByServiceName, that.mSensorFusionEnabledByServiceName)
                && Objects.equals(mOdometryProvider, that.mOdometryProvider);
    }

    @Hide
    @Override
    public int hashCode() {
        return Objects.hash(
                mSensorFusionEnabled,
                mSensorFusionEnabledWithCapabilities,
                mSensorFusionEnabledByServiceName,
                mOdometryProvider);
    }

    /** Sensor fusion algorithm capabilities required for a particular use-case. */
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public static final class Capabilities implements Parcelable {
        private final boolean mPeerMotionSupported;
        private final Set<Integer> mAoaEstimationSupportedTechnologies;

        private Capabilities(Builder builder) {
            mPeerMotionSupported = builder.mPeerMotionSupported;
            mAoaEstimationSupportedTechnologies = builder.mAoaEstimationSupportedTechnologies;
        }

        private Capabilities(Parcel in) {
            mPeerMotionSupported = in.readBoolean();
            int[] aoaTechs = in.createIntArray();
            if (aoaTechs == null) {
                mAoaEstimationSupportedTechnologies = Set.of();
            } else {
                Set<Integer> set = new ArraySet<>(aoaTechs.length);
                for (int tech : aoaTechs) {
                    set.add(tech);
                }
                mAoaEstimationSupportedTechnologies = Collections.unmodifiableSet(set);
            }
        }

        @NonNull
        public static final Creator<Capabilities> CREATOR =
                new Creator<>() {
                    @Override
                    public Capabilities createFromParcel(Parcel in) {
                        return new Capabilities(in);
                    }

                    @Override
                    public Capabilities[] newArray(int size) {
                        return new Capabilities[size];
                    }
                };

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeBoolean(mPeerMotionSupported);
            int[] aoaTechs = new int[mAoaEstimationSupportedTechnologies.size()];
            int i = 0;
            for (int tech : mAoaEstimationSupportedTechnologies) {
                aoaTechs[i++] = tech;
            }
            dest.writeIntArray(aoaTechs);
        }

        /**
         * Gets whether peer motion support is required.
         *
         * @return true if peer motion support is required, false otherwise
         */
        public boolean isPeerMotionSupported() {
            return mPeerMotionSupported;
        }

        /**
         * Gets the technologies for which support for angle-of-arrival (AoA) estimation is
         * required.
         *
         * @return the set of technologies
         */
        @NonNull
        public Set<@RangingManager.RangingTechnology Integer>
                getAoaEstimationSupportedTechnologies() {
            return mAoaEstimationSupportedTechnologies;
        }

        /** Builder for {@link Capabilities}. */
        public static final class Builder {
            private boolean mPeerMotionSupported = false;
            private Set<Integer> mAoaEstimationSupportedTechnologies = Set.of();

            /**
             * Builds and returns a {@link Capabilities} instance.
             *
             * @return the new {@link Capabilities} instance.
             */
            @NonNull
            public Capabilities build() {
                return new Capabilities(this);
            }

            /**
             * Sets whether support for peer motion is required. Only allowed when the session is
             * also configured to use the ranging Out-of-Band (OOB) protocol.
             *
             * <p>Defaults to {@code false}.
             *
             * @param peerMotionSupported true if support for peer motion is required
             * @return this builder
             */
            @NonNull
            public Builder setPeerMotionSupported(boolean peerMotionSupported) {
                mPeerMotionSupported = peerMotionSupported;
                return this;
            }

            /**
             * Sets the technologies for which support for AoA estimation is required.
             *
             * @param technologies the set of technologies
             * @return this builder
             */
            @NonNull
            public Builder setAoaEstimationSupportedTechnologies(
                    @NonNull Set<@RangingManager.RangingTechnology Integer> technologies) {
                mAoaEstimationSupportedTechnologies = Objects.requireNonNull(technologies);
                return this;
            }
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Capabilities that)) return false;
            return mPeerMotionSupported == that.mPeerMotionSupported
                    && Objects.equals(
                            mAoaEstimationSupportedTechnologies,
                            that.mAoaEstimationSupportedTechnologies);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mPeerMotionSupported, mAoaEstimationSupportedTechnologies);
        }

        @Override
        public String toString() {
            return "Capabilities{"
                    + "mPeerMotionSupported="
                    + mPeerMotionSupported
                    + ", mAoaEstimationSupportedTechnologies="
                    + mAoaEstimationSupportedTechnologies
                    + '}';
        }
    }
}
