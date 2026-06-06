/*
 * Copyright (C) 2022 The Android Open Source Project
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

import androidx.annotation.IntDef;

/** Callbacks used by startRanging. */
public interface RangingSessionCallback {

    /** Callback when a ranging session has been initiated. */
    void onRangingInitialized(UwbDevice device);

    /** Callback when a ranging device's position is received. */
    void onRangingResult(UwbDevice device, RangingPosition position);

    /** Callback when a DL-TDOA measurement is received. */
    default void onDlTdoaRangingResult(UwbDevice device, DlTdoaMeasurement measurement){};

    /** Callback when a session has been suspended. */
    void onRangingSuspended(UwbDevice device, @RangingSuspendedReason int reason);

    /** Callback when a peer disconnects from the session. */
    void onPeerDisconnected(UwbDevice peer, @PeerDisconnectedReason int reason);

    /** Callback when a peer was added to the session. */
    void onPeerConnected(UwbDevice peer);

    /** Callback when ranging rounds are updated for DT Tag. */
    default void onRangingRoundsUpdateDtTagStatus(UwbDevice device, int status,
            byte[] rangingRoundIndexes) {}

    /** Reason why ranging was stopped. */
    @IntDef({
            REASON_UNKNOWN,
            REASON_WRONG_PARAMETERS,
            REASON_FAILED_TO_START,
            REASON_STOPPED_BY_PEER,
            REASON_STOP_RANGING_CALLED,
            REASON_MAX_RANGING_ROUND_RETRY_REACHED,
            REASON_SYSTEM_POLICY,
    })
    @interface RangingSuspendedReason {
    }

    int REASON_UNKNOWN = 0;
    int REASON_WRONG_PARAMETERS = 1;
    int REASON_FAILED_TO_START = 2;
    int REASON_STOPPED_BY_PEER = 3;
    int REASON_STOP_RANGING_CALLED = 4;
    int REASON_MAX_RANGING_ROUND_RETRY_REACHED = 5;
    int REASON_SYSTEM_POLICY = 6;

    /** Reason why peer disconnected. */
    @IntDef({
            PeerDisconnectedReason.UNKNOWN,
            PeerDisconnectedReason.LOCAL_DEVICE_REQUEST,
            PeerDisconnectedReason.SYSTEM_POLICY,
            PeerDisconnectedReason.FAILED_TO_ADD_CONTROLEE,
    })
    @interface PeerDisconnectedReason {
        int UNKNOWN = 0;
        int LOCAL_DEVICE_REQUEST = 1;
        int SYSTEM_POLICY = 2;
        int FAILED_TO_ADD_CONTROLEE = 3;
    }
}
