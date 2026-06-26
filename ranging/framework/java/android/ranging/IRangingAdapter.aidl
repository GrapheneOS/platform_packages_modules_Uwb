/*
 * Copyright 2024 The Android Open Source Project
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

import android.content.AttributionSource;
import android.ranging.IRangingCallbacks;
import android.ranging.IRangingCapabilitiesCallback;
import android.ranging.RangingData;
import android.ranging.RangingDevice;
import android.ranging.RangingPreference;
import android.ranging.SessionHandle;
import android.ranging.oob.IOobSendDataListener;
import android.ranging.oob.OobHandle;
import android.ranging.oob.OobResponderRangingConfig;
import android.ranging.raw.RawResponderRangingConfig;
import android.ranging.sensorfusion.Odometry;

/**
 *  @hide
 */
interface IRangingAdapter {
    void startRanging(in AttributionSource attributionSource, in SessionHandle sessionHandle,
            in RangingPreference rangingPreference, in IRangingCallbacks callbacks);

    void reconfigureRangingInterval(in SessionHandle sessionHandle, int intervalSkipCount);

    void updateRangingRoundsDtTag(in SessionHandle sessionHandle, in byte[] rangingRoundIndexes);

    void addRawDevice(in SessionHandle sessionHandle, in RawResponderRangingConfig rangingConfig);

    void addOobDevice(in SessionHandle sessionHandle, in OobResponderRangingConfig rangingConfig);

    void removeDevice(in SessionHandle sessionHandle, in RangingDevice rangingDevice);

    void stopRanging(in SessionHandle sessionHandle);

    void registerCapabilitiesCallback(in IRangingCapabilitiesCallback rangingCapabilitiesCallback);

    void unregisterCapabilitiesCallback(
            in IRangingCapabilitiesCallback rangingCapabilitiesCallback);

    void addOdometry(in SessionHandle sessionHandle, in Odometry odometry);

    void oobDataReceived(in OobHandle oobHandle, in byte[] data);
    void deviceOobDisconnected(in OobHandle oobHandle);
    void deviceOobReconnected(in OobHandle oobHandle);
    void deviceOobClosed(in OobHandle oobHandle);
    void registerOobSendDataListener(in IOobSendDataListener oobSendDataListener);

    void updateForegroundStateForTesting(in SessionHandle sessionHandle, boolean appInForeground);

    void injectDataForTesting(in SessionHandle sessionHandle, in RangingDevice rangingDevice,
            in List<RangingData> rangingData);
}
