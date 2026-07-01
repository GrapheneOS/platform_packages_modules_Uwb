/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-;
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.ranging.uwb;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.os.Parcel;
import android.os.Parcelable;

import com.android.ranging.flags.Flags;

/** Uwb4abRangingParams encapsulates the 4ab-specific parameters required for a UWB 4ab session. */
@FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
public final class Uwb4abRangingParams implements Parcelable {
    private final int mNbChannel;
    private final int mRangingMode;
    private final int mPhyParameterSet;

    private Uwb4abRangingParams(Builder builder) {
        mNbChannel = builder.mNbChannel;
        mRangingMode = builder.mRangingMode;
        mPhyParameterSet = builder.mPhyParameterSet;
    }

    private Uwb4abRangingParams(Parcel in) {
        mNbChannel = in.readInt();
        mRangingMode = in.readInt();
        mPhyParameterSet = in.readInt();
    }

    /**
     * Returns the configured Narrow-Band channel.
     *
     * @return the configured Narrow-Band channel.
     */
    public int getNbChannel() {
        return mNbChannel;
    }

    /**
     * Returns the configured ranging mode.
     *
     * @return the configured ranging mode.
     */
    @Uwb4abCapabilities.Uwb4abNbMmsRangingMode
    public int getRangingMode() {
        return mRangingMode;
    }

    /**
     * Returns the configured physical layer parameter set.
     *
     * @return the configured physical layer parameter set.
     */
    @Uwb4abCapabilities.Uwb4abNbMmsPhyParameterSet
    public int getPhyParameterSet() {
        return mPhyParameterSet;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(mNbChannel);
        dest.writeInt(mRangingMode);
        dest.writeInt(mPhyParameterSet);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @NonNull
    public static final Creator<Uwb4abRangingParams> CREATOR =
            new Creator<Uwb4abRangingParams>() {
                @Override
                public Uwb4abRangingParams createFromParcel(Parcel in) {
                    return new Uwb4abRangingParams(in);
                }

                @Override
                public Uwb4abRangingParams[] newArray(int size) {
                    return new Uwb4abRangingParams[size];
                }
            };

    /**
     * Builder for {@link Uwb4abRangingParams}.
     */
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public static final class Builder {
        private int mNbChannel = 0;
        private int mRangingMode = Uwb4abCapabilities.RANGING_MODE_4AB_NB_MMS_INTERLEAVED;
        private int mPhyParameterSet = Uwb4abCapabilities.PHY_PARAMETER_SET_4AB_NB_MMS_1;

        public Builder() {}

        /**
         * Sets the Narrow-Band channel.
         * Default value is 0.
         *
         * @param nbChannel Narrow-Band channel.
         * @return this {@link Builder} instance.
         */
        @NonNull
        public Builder setNbChannel(int nbChannel) {
            mNbChannel = nbChannel;
            return this;
        }

        /**
         * Sets the ranging mode.
         * Default value is {@link Uwb4abCapabilities#RANGING_MODE_4AB_NB_MMS_INTERLEAVED}.
         *
         * @param rangingMode ranging mode.
         * @return this {@link Builder} instance.
         */
        @NonNull
        public Builder setRangingMode(@Uwb4abCapabilities.Uwb4abNbMmsRangingMode int rangingMode) {
            mRangingMode = rangingMode;
            return this;
        }

        /**
         * Sets the physical layer parameter set.
         * Default value is {@link Uwb4abCapabilities#PHY_PARAMETER_SET_4AB_NB_MMS_1}.
         *
         * @param phyParameterSet physical layer parameter set.
         * @return this {@link Builder} instance.
         */
        @NonNull
        public Builder setPhyParameterSet(
                @Uwb4abCapabilities.Uwb4abNbMmsPhyParameterSet int phyParameterSet) {
            mPhyParameterSet = phyParameterSet;
            return this;
        }

        /**
         * Builds a {@link Uwb4abRangingParams} instance.
         *
         * @return a new {@link Uwb4abRangingParams} instance.
         */
        @NonNull
        public Uwb4abRangingParams build() {
            return new Uwb4abRangingParams(this);
        }
    }
}
