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

import android.ranging.DlTdoaMeasurement;
import android.ranging.MotionState;
import android.ranging.RangingData;
import android.ranging.RangingDevice;
import android.ranging.SessionHandle;
import android.ranging.sensorfusion.OdometryConfig;

/**
 *  @hide
 */
oneway interface IRangingCallbacks {
    void onOpened(in SessionHandle session);
    void onOpenFailed(in SessionHandle session, in int reason);
    void onStarted(in SessionHandle session, in RangingDevice peer, in int technology);
    void onResults(in SessionHandle session, in RangingDevice peer, in RangingData data);
    void onDlTdoaResults(
            in SessionHandle session, in RangingDevice peer, in DlTdoaMeasurement measurement);
    void onStopped(in SessionHandle session, in RangingDevice peer, in int technology);
    void onClosed(in SessionHandle session, in int reason);
    void onMotionReceived(in SessionHandle session, in RangingDevice peer, in MotionState motion);
    void onRangingRoundsUpdateDtTagStatus(in SessionHandle session, in byte[] rangingRoundIndexes);
    void onOdometryConfigured(in SessionHandle session, in OdometryConfig config);
    void onSensorFusionFailed(in SessionHandle session, in int reason);
}
