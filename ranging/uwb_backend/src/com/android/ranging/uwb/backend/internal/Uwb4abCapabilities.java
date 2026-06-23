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

import java.util.List;

public class Uwb4abCapabilities {
    private final List<Integer> mSupportedRangingModes;
    private final List<Integer> mSupportedPhyParameterSets;

    private Uwb4abCapabilities(Builder builder) {
        mSupportedRangingModes = builder.mSupportedRangingModes;
        mSupportedPhyParameterSets = builder.mSupportedPhyParameterSets;
    }

    public List<Integer> getSupportedRangingModes() {
        return mSupportedRangingModes;
    }

    public List<Integer> getSupportedPhyParameterSets() {
        return mSupportedPhyParameterSets;
    }

    @Override
    public String toString() {
        return "Uwb4abCapabilities{ "
                + "mSupportedRangingModes="
                + mSupportedRangingModes
                + ", mSupportedPhyParameterSets="
                + mSupportedPhyParameterSets
                + " }";
    }

    public static class Builder {
        private List<Integer> mSupportedRangingModes = List.of();
        private List<Integer> mSupportedPhyParameterSets = List.of();

        public Builder setSupportedRangingModes(List<Integer> supportedRangingModes) {
            mSupportedRangingModes = supportedRangingModes;
            return this;
        }

        public Builder setSupportedPhyParameterSets(List<Integer> supportedPhyParameterSets) {
            mSupportedPhyParameterSets = supportedPhyParameterSets;
            return this;
        }

        public Uwb4abCapabilities build() {
            return new Uwb4abCapabilities(this);
        }
    }
}
