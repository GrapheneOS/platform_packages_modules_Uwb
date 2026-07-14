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

import androidx.annotation.IntRange;
import androidx.annotation.NonNull;

import com.android.ranging.flags.Flags;

import java.util.Objects;

/**
 * A configuration for odometry polling requested by a {@link SensorFusionService} to the ranging
 * stack
 */
@FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
public final class OdometryConfig implements Parcelable {

    private final int mPollingRateHz;

    private OdometryConfig(Builder builder) {
        this.mPollingRateHz = builder.mPollingRateHz;
    }

    /**
     * Gets the polling rate in Hz.
     *
     * @return the polling rate in Hz.
     */
    @IntRange(from = 0, to = (long) Integer.MAX_VALUE)
    public int getPollingRateHz() {
        return this.mPollingRateHz;
    }

    /** Builder for {@link OdometryConfig}. */
    @SystemApi
    public static final class Builder {
        private int mPollingRateHz;

        public Builder() {}

        /**
         * Builds and returns an {@link OdometryConfig} instance.
         *
         * @return the new {@link OdometryConfig} instance.
         */
        @NonNull
        public OdometryConfig build() {
            return new OdometryConfig(this);
        }

        /**
         * Sets the polling rate in Hz.
         *
         * @param pollingRateHz the polling rate in Hz.
         * @return this Builder instance.
         */
        @NonNull
        public Builder setPollingRateHz(
                @IntRange(from = 0, to = (long) Integer.MAX_VALUE) int pollingRateHz) {
            this.mPollingRateHz = pollingRateHz;
            return this;
        }
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof OdometryConfig that)) return false;
        return mPollingRateHz == that.mPollingRateHz;
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(mPollingRateHz);
    }

    @Override
    public String toString() {
        return "OdometryConfig{" + "pollingRateHz=" + mPollingRateHz + '}';
    }

    @Hide
    @Override
    public int describeContents() {
        return 0;
    }

    @Hide
    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(mPollingRateHz);
    }

    private OdometryConfig(Parcel in) {
        mPollingRateHz = in.readInt();
    }

    @NonNull
    public static final Creator<OdometryConfig> CREATOR =
            new Creator<OdometryConfig>() {
                @Override
                public OdometryConfig createFromParcel(Parcel in) {
                    return new OdometryConfig(in);
                }

                @Override
                public OdometryConfig[] newArray(int size) {
                    return new OdometryConfig[size];
                }
            };
}
