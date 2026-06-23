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

package com.android.ranging.uwb.backend.internal;

public class Uwb4abParameters {
    private final int mNbChannel;
    private final int mRangingMode;
    private final int mPhyParameterSet;

    private Uwb4abParameters(Builder builder) {
        mNbChannel = builder.mNbChannel;
        mRangingMode = builder.mRangingMode;
        mPhyParameterSet = builder.mPhyParameterSet;
    }

    public int getNbChannel() {
        return mNbChannel;
    }

    public int getRangingMode() {
        return mRangingMode;
    }

    public int getPhyParameterSet() {
        return mPhyParameterSet;
    }

    @Override
    public String toString() {
        return "Uwb4abParameters{ "
                + "mNbChannel="
                + mNbChannel
                + ", mRangingMode="
                + mRangingMode
                + ", mPhyParameterSet="
                + mPhyParameterSet
                + " }";
    }

    public static class Builder {
        private int mNbChannel = 0;
        private int mRangingMode = 0;
        private int mPhyParameterSet = 0;

        public Builder setNbChannel(int channel) {
            mNbChannel = channel;
            return this;
        }

        public Builder setRangingMode(int mode) {
            mRangingMode = mode;
            return this;
        }

        public Builder setPhyParameterSet(int set) {
            mPhyParameterSet = set;
            return this;
        }

        public Uwb4abParameters build() {
            return new Uwb4abParameters(this);
        }
    }
}
