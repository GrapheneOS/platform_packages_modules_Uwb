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

package android.ranging.ble.cs;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.os.Parcel;
import android.os.Parcelable;
import android.ranging.RangingCapabilities.TechnologyCapabilities;
import android.ranging.RangingManager;

import com.android.ranging.flags.Flags;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Represents the capabilities of the Bluetooth-based Channel Sounding (CS) ranging.
 */
@FlaggedApi(Flags.FLAG_RANGING_CS_ENABLED)
public final class BleCsRangingCapabilities implements Parcelable, TechnologyCapabilities {

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @Target({ElementType.TYPE_USE})
    @IntDef({
            CS_SECURITY_LEVEL_ONE,
            CS_SECURITY_LEVEL_FOUR,
    })
    public @interface SecurityLevel {
    }

    /**
     * Security Level 1:
     * Either CS tone or CS RTT..
     */
    public static final int CS_SECURITY_LEVEL_ONE = 1;

    /**
     * Security Level 4:
     * 10 ns CS RTT accuracy and CS tones with the addition of CS RTT sounding sequence or random
     * sequence payloads, and support of the Normalized Attack Detector Metric requirements.
     */
    public static final int CS_SECURITY_LEVEL_FOUR = 4;

    private final List<Integer> mSupportedSecurityLevels;

    /**
     * Returns a list of the supported security levels.
     *
     * @return a {@link Set} of integers representing the security levels,
     * where each level is one of {@link SecurityLevel}.
     */
    @NonNull
    @SecurityLevel
    public Set<Integer> getSupportedSecurityLevels() {
        return new HashSet<>(mSupportedSecurityLevels);
    }

    private BleCsRangingCapabilities(Builder builder) {
        mSupportedSecurityLevels = builder.mSupportedSecurityLevels;
    }

    /**
     * For security reasons, use a fake mac address to prevent the actual device mac address from
     * being leaked to user apps.
     */
    private BleCsRangingCapabilities(Parcel in) {
        List<Integer> supportedSecurityLevels = new ArrayList<>();
        in.readList(
                supportedSecurityLevels,
                Integer.class.getClassLoader(),
                Integer.class);
        mSupportedSecurityLevels =
                supportedSecurityLevels.stream().distinct().sorted().toList();
    }

    @NonNull
    public static final Creator<BleCsRangingCapabilities> CREATOR =
            new Creator<BleCsRangingCapabilities>() {
                @Override
                public BleCsRangingCapabilities createFromParcel(Parcel in) {
                    return new BleCsRangingCapabilities(in);
                }

                @Override
                public BleCsRangingCapabilities[] newArray(int size) {
                    return new BleCsRangingCapabilities[size];
                }
            };


    @Hide
    @Override
    public int getTechnology() {
        return RangingManager.BLE_CS;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    /** For security reasons, do not write actual mac address to the parcel */
    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeList(mSupportedSecurityLevels);
    }

    /**
     * Builder class for {@link BleCsRangingCapabilities}.
     * This class provides a fluent API for constructing instances of
     * {@link BleCsRangingCapabilities}.
     */
    @Hide
    public static final class Builder {
        private List<Integer> mSupportedSecurityLevels = new ArrayList<>();

        /**
         * Set supported security levels to the capabilities.
         *
         * @param supportedSecurityLevels the supported security levels {@link SecurityLevel}.
         * @return this {@link Builder} instance for chaining calls.
         * @throws NullPointerException if supportedSecurityLevels is null.
         * TODO(b/361634062): Make this a set in the API to match CS API.
         */
        @NonNull
        public Builder setSupportedSecurityLevels(
                @NonNull List<Integer> supportedSecurityLevels) {
            Objects.requireNonNull(supportedSecurityLevels);
            this.mSupportedSecurityLevels =
                    supportedSecurityLevels.stream().distinct().sorted().toList();
            return this;
        }

        /**
         * Builds and returns a {@link BleCsRangingCapabilities} instance.
         *
         * @return a new {@link BleCsRangingCapabilities} object.
         */
        @NonNull
        public BleCsRangingCapabilities build() {
            return new BleCsRangingCapabilities(this);
        }
    }

    @Override
    public String toString() {
        return "BleCsRangingCapabilities{ "
                + "mSupportedSecurityLevels="
                + mSupportedSecurityLevels
                + " }";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof BleCsRangingCapabilities that)) return false;
        return Objects.equals(mSupportedSecurityLevels, that.mSupportedSecurityLevels);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(mSupportedSecurityLevels);
    }
}
