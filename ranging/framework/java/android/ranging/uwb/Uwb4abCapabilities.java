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

package android.ranging.uwb;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.os.Parcel;
import android.os.Parcelable;

import com.android.ranging.flags.Flags;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Represents the 15.4ab Narrow-Band Assisted (NBA) ranging capabilities. */
@FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
public final class Uwb4abCapabilities implements Parcelable {

    /** 15.4abNbMms Ranging Modes. */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef({
        RANGING_MODE_4AB_NB_MMS_INTERLEAVED,
        RANGING_MODE_4AB_NB_MMS_NON_INTERLEAVED,
    })
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public @interface Uwb4abNbMmsRangingMode {}

    /** Interleaved 15.4abNbMms ranging mode. */
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public static final int RANGING_MODE_4AB_NB_MMS_INTERLEAVED = 0;

    /** Non-interleaved 15.4abNbMms ranging mode. */
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public static final int RANGING_MODE_4AB_NB_MMS_NON_INTERLEAVED = 1;

    /** 15.4abNbMms PHY Parameter Sets. */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef({
        PHY_PARAMETER_SET_4AB_NB_MMS_1,
        PHY_PARAMETER_SET_4AB_NB_MMS_2,
        PHY_PARAMETER_SET_4AB_NB_MMS_3,
        PHY_PARAMETER_SET_4AB_NB_MMS_4,
        PHY_PARAMETER_SET_4AB_NB_MMS_5,
        PHY_PARAMETER_SET_4AB_NB_MMS_6,
        PHY_PARAMETER_SET_4AB_NB_MMS_7,
        PHY_PARAMETER_SET_4AB_NB_MMS_8,
    })
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public @interface Uwb4abNbMmsPhyParameterSet {}

    /** 15.4abNbMms PHY parameter set 1. */
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public static final int PHY_PARAMETER_SET_4AB_NB_MMS_1 = 1;

    /** 15.4abNbMms PHY parameter set 2. */
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public static final int PHY_PARAMETER_SET_4AB_NB_MMS_2 = 2;

    /** 15.4abNbMms PHY parameter set 3. */
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public static final int PHY_PARAMETER_SET_4AB_NB_MMS_3 = 3;

    /** 15.4abNbMms PHY parameter set 4. */
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public static final int PHY_PARAMETER_SET_4AB_NB_MMS_4 = 4;

    /** 15.4abNbMms PHY parameter set 5. */
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public static final int PHY_PARAMETER_SET_4AB_NB_MMS_5 = 5;

    /** 15.4abNbMms PHY parameter set 6. */
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public static final int PHY_PARAMETER_SET_4AB_NB_MMS_6 = 6;

    /** 15.4abNbMms PHY parameter set 7. */
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public static final int PHY_PARAMETER_SET_4AB_NB_MMS_7 = 7;

    /** 15.4abNbMms PHY parameter set 8. */
    @FlaggedApi(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public static final int PHY_PARAMETER_SET_4AB_NB_MMS_8 = 8;

    private final List<Integer> mSupported4abNbMmsRangingModes;
    private final List<Integer> mSupported4abNbMmsPhyParameterSets;

    private Uwb4abCapabilities(Builder builder) {
        mSupported4abNbMmsRangingModes = builder.mSupported4abNbMmsRangingModes;
        mSupported4abNbMmsPhyParameterSets = builder.mSupported4abNbMmsPhyParameterSets;
    }

    private Uwb4abCapabilities(Parcel in) {
        List<Integer> supported4abNbMmsRangingModes = new ArrayList<>();
        in.readList(
                supported4abNbMmsRangingModes,
                Integer.class.getClassLoader(),
                Integer.class);
        mSupported4abNbMmsRangingModes =
                supported4abNbMmsRangingModes.stream()
                        .distinct()
                        .sorted()
                        .toList();

        List<Integer> supported4abNbMmsPhyParameterSets = new ArrayList<>();
        in.readList(
                supported4abNbMmsPhyParameterSets,
                Integer.class.getClassLoader(),
                Integer.class);
        mSupported4abNbMmsPhyParameterSets =
                supported4abNbMmsPhyParameterSets.stream()
                        .distinct()
                        .sorted()
                        .toList();
    }

    @NonNull
    public static final Creator<Uwb4abCapabilities> CREATOR =
            new Creator<Uwb4abCapabilities>() {
                @Override
                public Uwb4abCapabilities createFromParcel(Parcel in) {
                    return new Uwb4abCapabilities(in);
                }

                @Override
                public Uwb4abCapabilities[] newArray(int size) {
                    return new Uwb4abCapabilities[size];
                }
            };

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeList(mSupported4abNbMmsRangingModes);
        dest.writeList(mSupported4abNbMmsPhyParameterSets);
    }

    /**
     * Gets the list of supported 15.4abNbMms ranging modes.
     *
     * @return list of supported ranging modes.
     */
    @NonNull
    @Uwb4abNbMmsRangingMode
    public List<Integer> getSupported4abNbMmsRangingModes() {
        return List.copyOf(mSupported4abNbMmsRangingModes);
    }

    /**
     * Gets the list of supported 15.4abNbMms PHY parameter sets.
     *
     * @return list of supported PHY parameter sets.
     */
    @NonNull
    @Uwb4abNbMmsPhyParameterSet
    public List<Integer> getSupported4abNbMmsPhyParameterSets() {
        return List.copyOf(mSupported4abNbMmsPhyParameterSets);
    }

    @Override
    public String toString() {
        return "Uwb4abCapabilities{ "
                + "mSupported4abNbMmsRangingModes="
                + mSupported4abNbMmsRangingModes
                + ", mSupported4abNbMmsPhyParameterSets="
                + mSupported4abNbMmsPhyParameterSets
                + " }";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Uwb4abCapabilities that)) return false;
        return Objects.equals(
                mSupported4abNbMmsRangingModes, that.mSupported4abNbMmsRangingModes)
                && Objects.equals(
                        mSupported4abNbMmsPhyParameterSets,
                        that.mSupported4abNbMmsPhyParameterSets);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                mSupported4abNbMmsRangingModes, mSupported4abNbMmsPhyParameterSets);
    }

    /** Builder class for {@link Uwb4abCapabilities}. */
    public static final class Builder {
        private List<Integer> mSupported4abNbMmsRangingModes = new ArrayList<>();
        private List<Integer> mSupported4abNbMmsPhyParameterSets = new ArrayList<>();

        /**
         * Sets the list of supported 15.4abNbMms ranging modes.
         *
         * @param supported4abNbMmsRangingModes list of supported ranging modes.
         * @throws NullPointerException if supported4abNbMmsRangingModes is null.
         */
        @NonNull
        public Builder setSupported4abNbMmsRangingModes(
                @NonNull @Uwb4abNbMmsRangingMode
                        List<Integer> supported4abNbMmsRangingModes) {
            Objects.requireNonNull(supported4abNbMmsRangingModes);
            this.mSupported4abNbMmsRangingModes =
                    supported4abNbMmsRangingModes.stream()
                            .distinct()
                            .sorted()
                            .toList();
            return this;
        }

        /**
         * Sets the list of supported 15.4abNbMms PHY parameter sets.
         *
         * @param supported4abNbMmsPhyParameterSets list of supported PHY parameter sets.
         * @throws NullPointerException if supported4abNbMmsPhyParameterSets is null.
         */
        @NonNull
        public Builder setSupported4abNbMmsPhyParameterSets(
                @NonNull @Uwb4abNbMmsPhyParameterSet
                        List<Integer> supported4abNbMmsPhyParameterSets) {
            Objects.requireNonNull(supported4abNbMmsPhyParameterSets);
            this.mSupported4abNbMmsPhyParameterSets =
                    supported4abNbMmsPhyParameterSets.stream()
                            .distinct()
                            .sorted()
                            .toList();
            return this;
        }

        /**
         * Builds a {@link Uwb4abCapabilities} object.
         *
         * @return a new {@link Uwb4abCapabilities} instance.
         */
        @NonNull
        public Uwb4abCapabilities build() {
            return new Uwb4abCapabilities(this);
        }
    }
}
