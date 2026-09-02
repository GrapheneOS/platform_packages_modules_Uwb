/*
 * Copyright 2022 The Android Open Source Project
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

package com.google.snippet.uwb;

import android.app.UiAutomation;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.os.SystemClock;
import android.uwb.AngleMeasurement;
import android.uwb.AngleOfArrivalMeasurement;
import android.uwb.DistanceMeasurement;
import android.uwb.LogicalLinkConnectionParams;
import android.uwb.LogicalLinkConnectionRequest;
import android.uwb.LogicalLinkCreationParams;
import android.uwb.RangingMeasurement;
import android.uwb.RangingReport;
import android.uwb.RangingSession;
import android.uwb.UwbAddress;
import android.uwb.UwbManager;
import android.uwb.timesync.TimesyncEvent;

import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.mobly.snippet.Snippet;
import com.google.android.mobly.snippet.event.EventCache;
import com.google.android.mobly.snippet.event.SnippetEvent;
import com.google.android.mobly.snippet.rpc.AsyncRpc;
import com.google.android.mobly.snippet.rpc.Rpc;
import com.google.android.mobly.snippet.util.Log;
import com.google.uwb.support.aliro.AliroOpenRangingParams;
import com.google.uwb.support.aliro.AliroParams;
import com.google.uwb.support.aliro.AliroProtocolVersion;
import com.google.uwb.support.aliro.AliroPulseShapeCombo;
import com.google.uwb.support.ccc.CccOpenRangingParams;
import com.google.uwb.support.ccc.CccParams;
import com.google.uwb.support.ccc.CccPulseShapeCombo;
import com.google.uwb.support.ccc.CccRangingStartedParams;
import com.google.uwb.support.dltdoa.DlTDoARangingRoundsUpdate;
import com.google.uwb.support.fira.FiraControleeParams;
import com.google.uwb.support.fira.FiraDataTransferPhaseConfig;
import com.google.uwb.support.fira.FiraLogicalLinkInfo;
import com.google.uwb.support.fira.FiraOpenSessionParams;
import com.google.uwb.support.fira.FiraParams;
import com.google.uwb.support.fira.FiraProtocolVersion;
import com.google.uwb.support.fira.FiraRangingReconfigureParams;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/** Snippet class exposing Android APIs for Uwb. */
public class UwbManagerSnippet implements Snippet {
    private static class UwbManagerSnippetException extends Exception {

        UwbManagerSnippetException(String msg) {
            super(msg);
        }

        UwbManagerSnippetException(String msg, Throwable err) {
            super(msg, err);
        }
    }

    private static final String TAG = "UwbManagerSnippet: ";
    private final UwbManager mUwbManager;
    private final ConnectivityManager mConnectivityManager;
    private final Context mContext;
    private final Executor mExecutor = Executors.newSingleThreadExecutor();
    private final EventCache mEventCache = EventCache.getInstance();
    private static HashMap<String, RangingSessionCallback> sRangingSessionCallbackMap =
            new HashMap<String, RangingSessionCallback>();
    private static HashMap<String, UwbAdapterStateCallback> sUwbAdapterStateCallbackMap =
            new HashMap<String, UwbAdapterStateCallback>();
    private static HashMap<String, TimesyncCallbackImpl> sTimesyncCallbackMap =
            new HashMap<String, TimesyncCallbackImpl>();

    public UwbManagerSnippet() {
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mUwbManager = mContext.getSystemService(UwbManager.class);
        mConnectivityManager = mContext.getSystemService(ConnectivityManager.class);
    }

    private enum Event {
        Invalid(0),
        Opened(1 << 0),
        Started(1 << 1),
        Reconfigured(1 << 2),
        Stopped(1 << 3),
        Closed(1 << 4),
        OpenFailed(1 << 5),
        StartFailed(1 << 6),
        ReconfigureFailed(1 << 7),
        StopFailed(1 << 8),
        CloseFailed(1 << 9),
        ReportReceived(1 << 10),
        ControleeAdded(1 << 11),
        ControleeAddFailed(1 << 12),
        ControleeRemoved(1 << 13),
        ControleeRemoveFailed(1 << 14),
        Paused(1 << 15),
        PauseFailed(1 << 16),
        Resumed(1 << 17),
        ResumeFailed(1 << 18),
        DataSent(1 << 19),
        DataSendFailed(1 << 20),
        DataReceived(1 << 21),
        DataReceiveFailed(1 << 22),
        ServiceDiscovered(1 << 23),
        ServiceConnected(1 << 24),
        RangingRoundsUpdateDtTagStatus(1 << 25),
        LogicalLinkCreated(1 << 26),
        LogicalLinkClosed(1 << 27),
        RemoteLogicalLinkRequested(1 << 28),
        EventAll(
                1 << 0
                | 1 << 1
                | 1 << 2
                | 1 << 3
                | 1 << 4
                | 1 << 5
                | 1 << 6
                | 1 << 7
                | 1 << 8
                | 1 << 9
                | 1 << 10
                | 1 << 11
                | 1 << 12
                | 1 << 13
                | 1 << 14
                | 1 << 15
                | 1 << 16
                | 1 << 17
                | 1 << 18
                | 1 << 19
                | 1 << 20
                | 1 << 21
                | 1 << 22
                | 1 << 23
                | 1 << 24
                | 1 << 25
                | 1 << 26
                | 1 << 27
                | 1 << 28
        );

        private final int mType;
        Event(int type) {
            mType = type;
        }
        private int getType() {
            return mType;
        }
    }

    class UwbAdapterStateCallback implements UwbManager.AdapterStateCallback {

        public String mId;

        UwbAdapterStateCallback(String id) {
            mId = id;
        }

        public String toString(int state) {
            switch (state) {
                case 1: return "Inactive";
                case 2: return "Active";
                case 3: return "HwIdle";
                default: return "Disabled";
            }
        }

        @Override
        public void onStateChanged(int state, int reason) {
            Log.d(TAG + "UwbAdapterStateCallback#onStateChanged() called");
            Log.d(TAG + "Adapter state " + String.valueOf(state)
                    + ", state changed reason " + String.valueOf(reason));
            SnippetEvent event = new SnippetEvent(mId, "UwbAdapterStateCallback");
            event.getData().putString("uwbAdapterStateEvent", toString(state));
            mEventCache.postEvent(event);
        }
    }

    class RangingSessionCallback implements RangingSession.Callback {

        public RangingSession rangingSession;
        public PersistableBundle persistableBundle;
        public PersistableBundle sessionInfo;
        public RangingReport rangingReport;
        public String mId;
        public UwbAddress uwbAddress;
        public byte[] dataReceived;
        public int mConnectId;
        public int mDeviceRole = -1;
        public int mSessionType = -1;

        private final Object mDataReceivedLock = new Object();
        private int mExpectedPackets = 0;
        private int mReceivedPacketsCount = 0;
        private long mLastPacketTime = 0;

        private final Object mDataSentLock = new Object();
        private boolean mDataSentPending = false;
        private int mDataSentStatus = 0;
        public boolean mBatchSendActive = false;

        public void prepareReceiveBatch(int count) {
            synchronized(mDataReceivedLock) {
                mExpectedPackets = count;
                mReceivedPacketsCount = 0;
                mLastPacketTime = 0;
            }
        }

        public long waitForReceiveBatch(long timeoutMs)
                throws UwbManagerSnippetException, InterruptedException {
            synchronized(mDataReceivedLock) {
                long startTime = System.currentTimeMillis();
                long remaining = timeoutMs;
                while (mReceivedPacketsCount < mExpectedPackets && remaining > 0) {
                    mDataReceivedLock.wait(remaining);
                    remaining = timeoutMs - (System.currentTimeMillis() - startTime);
                }
                if (mReceivedPacketsCount < mExpectedPackets) {
                     throw new UwbManagerSnippetException(
                             "Timed out waiting for batch receive. Expected: "
                             + mExpectedPackets + ", Received: " + mReceivedPacketsCount);
                }
                return mLastPacketTime;
            }
        }

        public void setPendingDataSent() {
            synchronized(mDataSentLock) {
                mDataSentPending = true;
                mDataSentStatus = 0;
            }
        }

        public void waitForDataSent(long timeoutMs)
                throws UwbManagerSnippetException, InterruptedException {
            synchronized(mDataSentLock) {
                long startTime = System.currentTimeMillis();
                long remaining = timeoutMs;
                while (mDataSentPending && remaining > 0) {
                    mDataSentLock.wait(remaining);
                    remaining = timeoutMs - (System.currentTimeMillis() - startTime);
                }
                if (mDataSentPending) {
                    throw new UwbManagerSnippetException(
                            "Timed out waiting for onDataSent callback");
                }
                if (mDataSentStatus != 0) {
                    throw new UwbManagerSnippetException(
                            "Data send failed with reason: " + mDataSentStatus);
                }
            }
        }

        RangingSessionCallback(String id, int events) {
            mId = id;
        }

        private void handleEvent(Event e) {
            Log.d(TAG + "RangingSessionCallback#handleEvent() for " + e.toString());
            SnippetEvent event = new SnippetEvent(mId, "RangingSessionCallback");
            event.getData().putString("rangingSessionEvent", e.toString());
            mEventCache.postEvent(event);
        }

        private void handleEvent(Event e, int reason) {
            Log.d(TAG + "RangingSessionCallback#handleEvent() for " + e.toString());
            SnippetEvent event = new SnippetEvent(mId, "RangingSessionCallback");
            event.getData().putString("rangingSessionEvent", e.toString());
            event.getData().putInt("reasonCode", reason);
            mEventCache.postEvent(event);
        }

        private void handleEvent(Event e, RangingReport report) {
            Log.d(TAG + "RangingSessionCallback#handleEvent() for " + e.toString());
            SnippetEvent event = new SnippetEvent(mId, "RangingSessionCallback");
            event.getData().putString("rangingSessionEvent", e.toString());
            event.getData().putBundle("rangingReport", getRangingReportBundle(report));
            mEventCache.postEvent(event);
        }

        @Override
        public void onOpened(RangingSession session) {
            Log.d(TAG + "RangingSessionCallback#onOpened() called");
            rangingSession = session;
            handleEvent(Event.Opened);
        }

        @Override
        public void onOpenFailed(int reason, PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onOpenedFailed() called");
            Log.d(TAG + "OpenFailed reason " + String.valueOf(reason));
            persistableBundle = params;
            handleEvent(Event.OpenFailed, reason);
        }

        @Override
        public void onStarted(PersistableBundle info) {
            Log.d(TAG + "RangingSessionCallback#onStarted() called");
            sessionInfo = info;
            handleEvent(Event.Started);
        }

        @Override
        public void onStartFailed(int reason, PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onStartFailed() called");
            Log.d(TAG + "StartFailed reason " + String.valueOf(reason));
            persistableBundle = params;
            handleEvent(Event.StartFailed, reason);
        }

        @Override
        public void onReconfigured(PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#oniReconfigured() called");
            persistableBundle = params;
            handleEvent(Event.Reconfigured);
        }

        @Override
        public void onReconfigureFailed(int reason, PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onReconfigureFailed() called");
            Log.d(TAG + "ReconfigureFailed reason " + String.valueOf(reason));
            persistableBundle = params;
            handleEvent(Event.ReconfigureFailed, reason);
        }

        @Override
        public void onStopped(int reason, PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onStopped() called");
            Log.d(TAG + "Stopped reason " + String.valueOf(reason));
            persistableBundle = params;
            handleEvent(Event.Stopped, reason);
        }

        @Override
        public void onStopFailed(int reason, PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onStopFailed() called");
            Log.d(TAG + "StopFailed reason " + String.valueOf(reason));
            persistableBundle = params;
            handleEvent(Event.StopFailed, reason);
        }

        @Override
        public void onClosed(int reason, PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onClosed() called");
            Log.d(TAG + "Closed reason " + String.valueOf(reason));
            persistableBundle = params;
            handleEvent(Event.Closed, reason);
        }

        @Override
        public void onReportReceived(RangingReport report) {
            Log.d(TAG + "RangingSessionCallback#onReportReceived() called");
            rangingReport = report;
            handleEvent(Event.ReportReceived, report);
        }

        @Override
        public void onControleeAdded(PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onControleeAdded() called");
            persistableBundle = params;
            handleEvent(Event.ControleeAdded);

        }

        @Override
        public void onControleeAddFailed(
                int reason, PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onControleeAddFailed() called");
            Log.d(TAG + "ControleeAddFailed reason " + String.valueOf(reason));
            persistableBundle = params;
            handleEvent(Event.ControleeAddFailed, reason);

        }

        @Override
        public void onControleeRemoved(PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onControleeRemoved() called");
            persistableBundle = params;
            handleEvent(Event.ControleeRemoved);
        }

        @Override
        public void onControleeRemoveFailed(
                int reason, PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onControleeRemoveFailed() called");
            Log.d(TAG + "ControleeRemoveFailed reason " + String.valueOf(reason));
            persistableBundle = params;
            handleEvent(Event.ControleeRemoveFailed, reason);
        }

        @Override
        public void onPaused(PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onPaused() called");
            persistableBundle = params;
            handleEvent(Event.Paused);
        }

        @Override
        public void onPauseFailed(int reason, PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onPauseFailed() called");
            Log.d(TAG + "PauseFailed reason " + String.valueOf(reason));
            persistableBundle = params;
            handleEvent(Event.PauseFailed, reason);
        }

        @Override
        public void onResumed(PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onResumed() called");
            persistableBundle = params;
            handleEvent(Event.Resumed);
        }

        @Override
        public void onResumeFailed(int reason, PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onResumeFailed() called");
            Log.d(TAG + "ResumeFailed reason " + String.valueOf(reason));
            persistableBundle = params;
            handleEvent(Event.ResumeFailed, reason);
        }

        @Override
        public void onDataSent(UwbAddress remoteDeviceAddress,
                PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onDataSent() called");
            uwbAddress = getComputedMacAddress(remoteDeviceAddress);
            persistableBundle = params;
            synchronized(mDataSentLock) {
                mDataSentPending = false;
                mDataSentStatus = 0;
                mDataSentLock.notifyAll();
            }
            if (!mBatchSendActive) {
                handleEvent(Event.DataSent);
            }
        }

        @Override
        public void onDataSendFailed(UwbAddress remoteDeviceAddress,
                int reason, PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onDataSendFailed() called");
            Log.d(TAG + "DataSendFailed reason " + String.valueOf(reason));
            uwbAddress = getComputedMacAddress(remoteDeviceAddress);
            persistableBundle = params;
            synchronized(mDataSentLock) {
                mDataSentPending = false;
                mDataSentStatus = reason;
                mDataSentLock.notifyAll();
            }
            if (!mBatchSendActive) {
                handleEvent(Event.DataSendFailed, reason);
            }
        }

        @Override
        public void onDataReceived(UwbAddress remoteDeviceAddress,
                PersistableBundle params, byte[] data) {
            Log.d(TAG + "RangingSessionCallback#onDataReceived() called");
            uwbAddress = getComputedMacAddress(remoteDeviceAddress);
            dataReceived = data;
            persistableBundle = params;
            if (params != null && !params.isEmpty()) {
              mConnectId = FiraLogicalLinkInfo.fromBundle(persistableBundle)
                    .getLogicalLinkConnectId();
            }
            synchronized(mDataReceivedLock) {
                if (mExpectedPackets > 0 && mReceivedPacketsCount < mExpectedPackets) {
                    mReceivedPacketsCount++;
                    if (mReceivedPacketsCount == mExpectedPackets) {
                        mLastPacketTime = System.currentTimeMillis();
                        mDataReceivedLock.notifyAll();
                    }
                }
            }
            if (mExpectedPackets == 0) {
                handleEvent(Event.DataReceived);
            }
        }

        @Override
        public void onDataReceiveFailed(UwbAddress remoteDeviceAddress,
                int reason, PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onDataReceiveFailed() called");
            Log.d(TAG + "DataReceiveFailed reason " + String.valueOf(reason));
            uwbAddress = getComputedMacAddress(remoteDeviceAddress);
            persistableBundle = params;
            handleEvent(Event.DataReceiveFailed, reason);
        }

        @Override
        public void onServiceDiscovered(PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onServiceDiscovered() called");
            persistableBundle = params;
            handleEvent(Event.ServiceDiscovered);
        }

        @Override
        public void onServiceConnected(PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onServiceConnected() called");
            persistableBundle = params;
            handleEvent(Event.ServiceConnected);
        }

        @Override
        public void onLogicalLinkCreated(LogicalLinkCreationParams params, int connectId) {
            Log.d(TAG + "RangingSessionCallback#onLogicalLinkCreated() called");
            mConnectId = connectId;
            handleEvent(Event.LogicalLinkCreated);
        }

        @Override
        public void onLogicalLinkClosed(int connectId, int reason) {
            Log.d(TAG + "RangingSessionCallback#onLogicalLinkClosed() called");
            handleEvent(Event.LogicalLinkClosed);
        }

        @Override
        public void onRemoteLogicalLinkRequested(LogicalLinkConnectionRequest linkInfo) {
            Log.d(TAG + "RangingSessionCallback#onRemoteLogicalLinkRequested() called");
            mConnectId = linkInfo.getConnectId();
            handleEvent(Event.RemoteLogicalLinkRequested);
        }

        // TODO: This is only available in Android U SDK. So, expose it there only.
        public void onRangingRoundsUpdateDtTagStatus(PersistableBundle params) {
            Log.d(TAG + "RangingSessionCallback#onRangingRoundsUpdateDtTagStatus() called");
            persistableBundle = params;
            handleEvent(Event.RangingRoundsUpdateDtTagStatus);
        }
    }

    class TimesyncCallbackImpl implements UwbManager.TimesyncCallback {
        public String mId;

        TimesyncCallbackImpl(String id) {
            mId = id;
        }

        @Override
        public void onRegistered() {
            Log.d(TAG + "TimesyncCallback#onRegistered() called");
            SnippetEvent event = new SnippetEvent(mId, "TimesyncCallback");
            event.getData().putString("timesyncEvent", "onRegistered");
            mEventCache.postEvent(event);
        }

        @Override
        public void onRegisteredFailed() {
            Log.d(TAG + "TimesyncCallback#onRegisteredFailed() called");
            SnippetEvent event = new SnippetEvent(mId, "TimesyncCallback");
            event.getData().putString("timesyncEvent", "onRegisteredFailed");
            mEventCache.postEvent(event);
        }

        @Override
        public void onTimesyncEvent(TimesyncEvent event) {
            int status = TimesyncEvent.STATUS_SUCCESS;
            try {
                status = event.getEventStatus();
            } catch (NoSuchMethodError e) { //This catch can be removed in 27Q2
                Log.i(TAG + "TimesyncEvent.getEventStatus() not available on this device", e);
            }
            Log.d(TAG + "onTimesyncEvent: mac=" + event.getMacAddress() + " type="
                    + event.getAddressType()
                    + " event=" + event.getEvent() + " direction=" + event.getDirection()
                    + " uwbTimestampUs=" + event.getUwbTimestampUs()
                    + " status=" + status);
            if (status != TimesyncEvent.STATUS_SUCCESS) {
                Log.w(TAG + "TimesyncEvent failure status: " + status);
            }
            SnippetEvent snippetEvent = new SnippetEvent(mId, "TimesyncCallback");
            snippetEvent.getData().putString("timesyncEvent", "onTimesyncEvent");
            snippetEvent.getData().putString("macAddress", event.getMacAddress());
            snippetEvent.getData().putInt("status", status);
            snippetEvent.getData().putInt("event", event.getEvent());
            snippetEvent.getData().putInt("direction", event.getDirection());
            snippetEvent.getData().putLong("uwbTimestampUs", event.getUwbTimestampUs());
            snippetEvent.getData().putLong("deviceTimeUncertaintyUs",
                    event.getDeviceTimeUncertaintyUs());
            snippetEvent.getData().putInt("maxClockSkewPpm", event.getMaxClockSkewPpm());
            snippetEvent.getData().putInt("eventCounter", event.getEventCounter());
            mEventCache.postEvent(snippetEvent);
        }
    }

    /** Register uwb adapter state callback. */
    @AsyncRpc(description = "Register uwb adapter state callback")
    public void registerUwbAdapterStateCallback(String callbackId, String key) throws Throwable {
        UwbAdapterStateCallback uwbAdapterStateCallback = new UwbAdapterStateCallback(callbackId);
        sUwbAdapterStateCallbackMap.put(key, uwbAdapterStateCallback);
        runWithShellPermission(() ->
                mUwbManager.registerAdapterStateCallback(mExecutor, uwbAdapterStateCallback));
    }

    /** Unregister uwb adapter state callback. */
    @Rpc(description = "Unregister uwb adapter state callback.")
    public void unregisterUwbAdapterStateCallback(String key) throws Throwable {
        UwbAdapterStateCallback uwbAdapterStateCallback = sUwbAdapterStateCallbackMap.get(key);
        runWithShellPermission(() ->
                mUwbManager.unregisterAdapterStateCallback(uwbAdapterStateCallback));
        sUwbAdapterStateCallbackMap.remove(key);
    }

    /** Register timesync callback. */
    @AsyncRpc(description = "Register timesync callback")
    public void registerTimesyncCallback(String callbackId, String key, String macAddress,
            int addressType)
            throws Throwable {
        Log.d(TAG + "registerTimesyncCallback: mac=" + macAddress + " type=" + addressType);
        TimesyncCallbackImpl timesyncCallback = new TimesyncCallbackImpl(callbackId);
        sTimesyncCallbackMap.put(key, timesyncCallback);
        runWithShellPermission(() ->
                mUwbManager.registerTimesyncCallback(mExecutor, macAddress, addressType,
                        timesyncCallback));
    }

    /** Unregister timesync callback. */
    @Rpc(description = "Unregister timesync callback")
    public void unregisterTimesyncCallback(String key) throws Throwable {
        TimesyncCallbackImpl timesyncCallback = sTimesyncCallbackMap.remove(key);
        if (timesyncCallback != null) {
            runWithShellPermission(() ->
                    mUwbManager.unregisterTimesyncCallback(timesyncCallback));
        }
    }

    /** Get UWB adapter state. */
    @Rpc(description = "Get Uwb adapter state")
    public int getAdapterState() throws Throwable {
        return runWithShellPermission(() -> mUwbManager.getAdapterState());
    }

    @Rpc(description = "Get Uwb supported")
    public boolean isUwbSupported() throws Throwable {
        return mContext.getPackageManager().hasSystemFeature(PackageManager.FEATURE_UWB);
    }

    /** Get the UWB state. */
    @Rpc(description = "Get Uwb state")
    public boolean isUwbEnabled() throws Throwable {
        return runWithShellPermission(() -> mUwbManager.isUwbEnabled());
    }

    /** Set the UWB state. */
    @Rpc(description = "Set Uwb state")
    public void setUwbEnabled(boolean enabled) throws Throwable {
        runWithShellPermission(() -> mUwbManager.setUwbEnabled(enabled));
    }

    /** Get the UWB hardware state. */
    @Rpc(description = "Get Uwb hardware state")
    public boolean isUwbHwEnableRequested() throws Throwable {
        return runWithShellPermission(() -> mUwbManager.isUwbHwEnableRequested());
    }

    /** Set the UWB hardware state. */
    @Rpc(description = "Set Uwb hardware state")
    public void requestUwbHwEnabled(boolean enabled) throws Throwable {
        runWithShellPermission(() -> mUwbManager.requestUwbHwEnabled(enabled));
    }

    /** Get UWB HW idle feature state. */
    @Rpc(description = "Get Uwb hardware idle feature state")
    public boolean isUwbHwIdleTurnOffEnabled() throws Throwable {
        return runWithShellPermission(() -> mUwbManager.isUwbHwIdleTurnOffEnabled());
    }

    /** Get UWB HW Time Stamp. */
    @Rpc(description = "Query UWBS Time Stamp")
    public long queryUwbsTimestampMicros() throws Throwable {
        return runWithShellPermission(() -> mUwbManager.queryUwbsTimestampMicros());
    }


    private byte[] convertJSONArrayToByteArray(JSONArray jArray) throws JSONException {
        if (jArray == null) {
            return null;
        }
        byte[] bArray = new byte[jArray.length()];
        for (int i = 0; i < jArray.length(); i++) {
            bArray[i] = (byte) jArray.getInt(i);
        }
        return bArray;
    }

    private FiraRangingReconfigureParams generateFiraRangingReconfigureParams(JSONObject j)
            throws JSONException {
        if (j == null) {
            return null;
        }
        FiraRangingReconfigureParams.Builder builder = new FiraRangingReconfigureParams.Builder();

        // keep-sorted start block=yes
        if (j.has("action")) {
            builder.setAction(j.getInt("action"));
        }
        if (j.has("addressList")) {
            JSONArray jArray = j.getJSONArray("addressList");
            UwbAddress[] addressList = new UwbAddress[jArray.length()];
            for (int i = 0; i < jArray.length(); i++) {
                addressList[i] = getComputedMacAddress(UwbAddress.fromBytes(
                        convertJSONArrayToByteArray(jArray.getJSONArray(i))));
            }
            builder.setAddressList(addressList);
        }
        if (j.has("blockStrideLength")) {
            builder.setBlockStrideLength(j.getInt("blockStrideLength"));
        }
        if (j.has("subSessionIdList")) {
            JSONArray jArray = j.getJSONArray("subSessionIdList");
            int[] subSessionIdList = new int[jArray.length()];
            for (int i = 0; i < jArray.length(); i++) {
                subSessionIdList[i] = jArray.getInt(i);
            }
            builder.setSubSessionIdList(subSessionIdList);
        }
        if (j.has("subSessionKeyList")) {
            JSONArray jSubSessionKeyListArray = j.getJSONArray("subSessionKeyList");
            builder.setSubSessionKeyList(convertJSONArrayToByteArray(jSubSessionKeyListArray));
        }
        // keep-sorted end
        return builder.build();
    }

    private FiraControleeParams generateFiraControleeParams(JSONObject j) throws JSONException {
        if (j == null) {
            return null;
        }
        FiraControleeParams.Builder builder = new FiraControleeParams.Builder();
        // keep-sorted start block=yes
        if (j.has("action")) {
            builder.setAction(j.getInt("action"));
        }
        if (j.has("addressList")) {
            JSONArray jArray = j.getJSONArray("addressList");
            UwbAddress[] addressList = new UwbAddress[jArray.length()];
            for (int i = 0; i < jArray.length(); i++) {
                addressList[i] = getComputedMacAddress(UwbAddress.fromBytes(
                        convertJSONArrayToByteArray(jArray.getJSONArray(i))));
            }
            builder.setAddressList(addressList);
        }
        if (j.has("subSessionIdList")) {
            JSONArray jArray = j.getJSONArray("subSessionIdList");
            int[] subSessionIdList = new int[jArray.length()];
            for (int i = 0; i < jArray.length(); i++) {
                subSessionIdList[i] = jArray.getInt(i);
            }
            builder.setSubSessionIdList(subSessionIdList);
        }
        if (j.has("subSessionKeyList")) {
            JSONArray jSubSessionKeyListArray = j.getJSONArray("subSessionKeyList");
            builder.setSubSessionKeyList(convertJSONArrayToByteArray(jSubSessionKeyListArray));
        }
        // keep-sorted end
        return builder.build();
    }

    private CccRangingStartedParams generateCccRangingStartedParams(JSONObject j)
            throws JSONException {
        if (j == null) {
            return null;
        }
        CccRangingStartedParams.Builder builder = new CccRangingStartedParams.Builder();
        // keep-sorted start block=yes
        if (j.has("hopModeKey")) {
            builder.setHopModeKey(j.getInt("hopModeKey"));
        }
        if (j.has("ranMultiplier")) {
            builder.setRanMultiplier(j.getInt("ranMultiplier"));
        }
        if (j.has("stsIndex")) {
            builder.setStartingStsIndex(j.getInt("stsIndex"));
        }
        if (j.has("syncCodeIndex")) {
            builder.setSyncCodeIndex(j.getInt("syncCodeIndex"));
        }
        if (j.has("uwbTime")) {
            builder.setUwbTime0(j.getInt("uwbTime"));
        }
        // keep-sorted end

        return builder.build();
    }

    private CccOpenRangingParams generateCccOpenRangingParams(JSONObject j) throws JSONException {
        if (j == null) {
            return null;
        }
        CccOpenRangingParams.Builder builder = new CccOpenRangingParams.Builder();
        builder.setProtocolVersion(CccParams.PROTOCOL_VERSION_1_0);
        // keep-sorted start block=yes
        if (j.has("channel")) {
            builder.setChannel(j.getInt("channel"));
        }
        if (j.has("chapsPerSlot")) {
            builder.setNumChapsPerSlot(j.getInt("chapsPerSlot"));
        }
        if (j.has("hoppingConfigMode")) {
            builder.setHoppingConfigMode(j.getInt("hoppingConfigMode"));
        }
        if (j.has("hoppingMode")) { // Legacy name for hoppingConfigMode
            builder.setHoppingConfigMode(j.getInt("hoppingMode"));
        }
        if (j.has("hoppingSequence")) {
            builder.setHoppingSequence(j.getInt("hoppingSequence"));
        }
        if (j.has("pulseShapeCombo")) {
            JSONObject pulseShapeCombo = j.getJSONObject("pulseShapeCombo");
            builder.setPulseShapeCombo(new CccPulseShapeCombo(
                    pulseShapeCombo.getInt("pulseShapeComboTx"),
                    pulseShapeCombo.getInt("pulseShapeComboRx")));
        }
        if (j.has("ranMultiplier")) {
            builder.setRanMultiplier(j.getInt("ranMultiplier"));
        }
        if (j.has("responderNodes")) {
            builder.setNumResponderNodes(j.getInt("responderNodes"));
        }
        if (j.has("sessionId")) {
            builder.setSessionId(j.getInt("sessionId"));
        }
        if (j.has("slotsPerRangingRound")) { // to be consistent with FiRa
            builder.setNumSlotsPerRound(j.getInt("slotsPerRangingRound"));
        }
        if (j.has("slotsPerRound")) {
            builder.setNumSlotsPerRound(j.getInt("slotsPerRound"));
        }
        if (j.has("syncCodeIndex")) {
            builder.setSyncCodeIndex(j.getInt("syncCodeIndex"));
        }
        if (j.has("uwbConfig")) {
            builder.setUwbConfig(j.getInt("uwbConfig"));
        }
        // keep-sorted end

        return builder.build();
    }

    private FiraOpenSessionParams generateFiraOpenSessionParams(JSONObject j) throws JSONException {
        if (j == null) {
            return null;
        }
        FiraOpenSessionParams.Builder builder = new FiraOpenSessionParams.Builder();

        if (j.has("protocolVersion")) {
            JSONObject protocolVersion = j.getJSONObject("protocolVersion");
            builder.setProtocolVersion(new FiraProtocolVersion(
                    protocolVersion.getInt("major"),
                    protocolVersion.getInt("minor")));
        } else {
            // Default to 1.1
            builder.setProtocolVersion(FiraParams.PROTOCOL_VERSION_1_1);
        }

        // keep-sorted start block=yes
        if (j.has("absoluteInitiationTime")) {
            builder.setAbsoluteInitiationTime(j.getLong("absoluteInitiationTime"));
        }
        if (j.has("aoaResultRequest")) {
            builder.setAoaResultRequest(j.getInt("aoaResultRequest"));
        }
        if (j.has("blockStrideLength")) {
            builder.setBlockStrideLength(j.getInt("blockStrideLength"));
        }
        if (j.has("channel")) {
            builder.setChannelNumber(j.getInt("channel"));
        }
        if (j.has("destinationAddresses")) {
            JSONArray jArray = j.getJSONArray("destinationAddresses");
            UwbAddress[] destinationUwbAddresses = new UwbAddress[jArray.length()];
            for (int i = 0; i < jArray.length(); i++) {
                destinationUwbAddresses[i] = getComputedMacAddress(UwbAddress.fromBytes(
                        convertJSONArrayToByteArray(jArray.getJSONArray(i))));
            }
            builder.setDestAddressList(Arrays.asList(destinationUwbAddresses));
        }
        if (j.has("deviceAddress")) {
            JSONArray jArray = j.getJSONArray("deviceAddress");
            byte[] bArray = convertJSONArrayToByteArray(jArray);
            UwbAddress deviceAddress = getComputedMacAddress(UwbAddress.fromBytes(bArray));
            builder.setDeviceAddress(deviceAddress);
        }
        if (j.has("deviceRole")) {
            builder.setDeviceRole(j.getInt("deviceRole"));
        }
        if (j.has("deviceType")) {
            builder.setDeviceType(j.getInt("deviceType"));
        }
        if (j.has("filterType")) {
            builder.setFilterType(j.getInt("filterType"));
        }
        if (j.has("fourAbCcaDuration")) {
            builder.set4abNbMmsCcaDuration(j.getInt("fourAbCcaDuration"));
        }
        if (j.has("fourAbCcaMode")) {
            builder.set4abNbMmsCcaMode(j.getBoolean("fourAbCcaMode"));
        }
        if (j.has("fourAbDeviceIrk")) {
            JSONArray jArray = j.getJSONArray("fourAbDeviceIrk");
            byte[] bArray = convertJSONArrayToByteArray(jArray);
            builder.set4abNbMmsDeviceIrk(bArray);
        }
        if (j.has("fourAbDstIrk")) {
            JSONArray jArray = j.getJSONArray("fourAbDstIrk");
            byte[] bArray = convertJSONArrayToByteArray(jArray);
            builder.set4abNbMmsDstIrk(bArray);
        }
        if (j.has("fourAbDstRpaPrand")) {
            JSONArray jArray = j.getJSONArray("fourAbDstRpaPrand");
            byte[] bArray = convertJSONArrayToByteArray(jArray);
            builder.set4abNbMmsDstRpaPrand(bArray);
        }
        if (j.has("fourAbMsr")) {
            builder.set4abNbMmsMsr(j.getInt("fourAbMsr"));
        }
        if (j.has("fourAbNbChannel")) {
            builder.set4abNbMmsNbChannel(j.getInt("fourAbNbChannel"));
        }
        if (j.has("fourAbNumFragments")) {
            builder.set4abNbMmsNumFragments(j.getInt("fourAbNumFragments"));
        }
        if (j.has("fourAbPhyParameterSet")) {
            builder.set4abNbMmsPhyParameterSet(j.getInt("fourAbPhyParameterSet"));
        }
        if (j.has("fourAbRangingMode")) {
            builder.set4abNbMmsRangingMode(j.getInt("fourAbRangingMode"));
        }
        if (j.has("fourAbReportMode")) {
            builder.set4abNbMmsReportMode(j.getInt("fourAbReportMode"));
        }
        if (j.has("fourAbRifLength")) {
            builder.set4abNbMmsRifLength(j.getInt("fourAbRifLength"));
        }
        if (j.has("fourAbRpSlotNb")) {
            builder.set4abNbMmsRpSlotNb(j.getInt("fourAbRpSlotNb"));
        }
        if (j.has("fourAbRsfCodeIdx")) {
            builder.set4abNbMmsRsfCodeIdx(j.getInt("fourAbRsfCodeIdx"));
        }
        if (j.has("fourAbRsfZeros")) {
            builder.set4abNbMmsRsfZeros(j.getInt("fourAbRsfZeros"));
        }
        if (j.has("hasRangingResultReportMessage")) {
            builder.setHasRangingResultReportMessage(j.getBoolean("hasRangingResultReportMessage"));
        }
        if (j.has("hoppingMode")) {
            builder.setHoppingMode(j.getInt("hoppingMode"));
        }
        if (j.has("inBandTerminationAttemptCount")) {
            builder.setInBandTerminationAttemptCount(j.getInt("inBandTerminationAttemptCount"));
        }
        if (j.has("initiationTimeMs")) {
            builder.setInitiationTime(j.getInt("initiationTimeMs"));
        }
        if (j.has("isKeyRotationEnabled")) {
            builder.setIsKeyRotationEnabled(j.getBoolean("isKeyRotationEnabled"));
        }
        if (j.has("keyRotationRate")) {
            builder.setKeyRotationRate(j.getInt("keyRotationRate"));
        }
        if (j.has("linkLayerMode")) {
            builder.setLinkLayerMode(j.getInt("linkLayerMode"));
        }
        if (j.has("macAddressMode")) {
            builder.setMacAddressMode(j.getInt("macAddressMode"));
        }
        if (j.has("maxCapSize") && j.has("minCapSize")) {
            builder.setCapSize(new byte[] {
                (byte) j.getInt("maxCapSize"), (byte) j.getInt("minCapSize")
            });
        }
        if (j.has("maxNumberOfMeasurements")) {
            builder.setMaxNumberOfMeasurements(j.getInt("maxNumberOfMeasurements"));
        }
        if (j.has("maxRangingRoundRetries")) {
            builder.setMaxRangingRoundRetries(j.getInt("maxRangingRoundRetries"));
        }
        if (j.has("multiNodeMode")) {
            builder.setMultiNodeMode(j.getInt("multiNodeMode"));
        }
        if (j.has("preamble")) {
            builder.setPreambleCodeIndex(j.getInt("preamble"));
        }
        if (j.has("prfMode")) {
            builder.setPrfMode(j.getInt("prfMode"));
            if (j.getInt("prfMode") == FiraParams.PRF_MODE_HPRF) {
                builder.setPsduDataRate(FiraParams.PSDU_DATA_RATE_6M81);
            }
        }
        if (j.has("rangeDataNtfConfig")) {
            builder.setRangeDataNtfConfig(j.getInt("rangeDataNtfConfig"));
        }
        if (j.has("rangingErrorStreakTimeoutMs")) {
            builder.setRangingErrorStreakTimeoutMs(j.getLong("rangingErrorStreakTimeoutMs"));
        }
        if (j.has("rangingIntervalMs")) {
            builder.setRangingIntervalMs(j.getInt("rangingIntervalMs"));
        }
        if (j.has("rangingRoundControl")) {
            int rangingRoundControl = j.getInt("rangingRoundControl");
            builder.setHasRangingResultReportMessage((rangingRoundControl & 0x01) != 0);
            builder.setHasControlMessage((rangingRoundControl & 0x02) != 0);
            builder.setHasRangingControlPhase((rangingRoundControl & 0x04) != 0);
            builder.setMeasurementReportPhase(
                    ((rangingRoundControl & 0x40) != 0)
                            ? FiraParams.MEASUREMENT_REPORT_PHASE_SET
                            : FiraParams.MEASUREMENT_REPORT_PHASE_NOTSET);
            builder.setMeasurementReportType(
                    ((rangingRoundControl & 0x80) != 0)
                            ? FiraParams.MEASUREMENT_REPORT_TYPE_RESPONDER_TO_INITIATOR
                            : FiraParams.MEASUREMENT_REPORT_TYPE_INITIATOR_TO_RESPONDER);
        }
        if (j.has("rangingRoundUsage")) {
            builder.setRangingRoundUsage(j.getInt("rangingRoundUsage"));
        }
        if (j.has("rframeConfig")) {
            builder.setRframeConfig(j.getInt("rframeConfig"));
        }
        if (j.has("scheduleMode")) {
            builder.setScheduledMode(j.getInt("scheduleMode"));
        }
        if (j.has("sessionDataTransferStatusNtfConfig")) {
            builder.setSessionDataTransferStatusNtfConfig(
                    j.getBoolean("sessionDataTransferStatusNtfConfig"));
        }
        if (j.has("sessionId")) {
            builder.setSessionId(j.getInt("sessionId"));
        }
        if (j.has("sessionPriority")) {
            builder.setSessionPriority(j.getInt("sessionPriority"));
        }
        if (j.has("sessionType")) {
            builder.setSessionType(j.getInt("sessionType"));
        }
        if (j.has("sfdId")) {
            builder.setSfdId(j.getInt("sfdId"));
        }
        if (j.has("slotDurationRstu")) {
            builder.setSlotDurationRstu(j.getInt("slotDurationRstu"));
        }
        if (j.has("slotsPerRangingRound")) {
            builder.setSlotsPerRangingRound(j.getInt("slotsPerRangingRound"));
        }
        if (j.has("stsConfig")) {
            if (j.getInt("stsConfig") == FiraParams.STS_CONFIG_PROVISIONED) {
                builder.setStsConfig(j.getInt("stsConfig"));
                JSONArray jSessionKeyArray = j.getJSONArray("sessionKey");
                builder.setSessionKey(convertJSONArrayToByteArray(jSessionKeyArray));
            } else if (j.getInt("stsConfig")
                       == FiraParams.STS_CONFIG_PROVISIONED_FOR_CONTROLEE_INDIVIDUAL_KEY) {
                builder.setStsConfig(j.getInt("stsConfig"));
                JSONArray jSessionKeyArray = j.getJSONArray("sessionKey");
                builder.setSessionKey(convertJSONArrayToByteArray(jSessionKeyArray));
                if (j.getInt("deviceType") == FiraParams.RANGING_DEVICE_TYPE_CONTROLEE) {
                    JSONArray jSubSessionKeyArray = j.getJSONArray("subSessionKey");
                    builder.setSubsessionKey(convertJSONArrayToByteArray(jSubSessionKeyArray));
                    builder.setSubSessionId(j.getInt("subSessionId"));
                }
            } else if (j.getInt("stsConfig") == FiraParams.STS_CONFIG_STATIC) {
                JSONArray jVendorIdArray = j.getJSONArray("vendorId");
                builder.setVendorId(
                        getComputedVendorId(convertJSONArrayToByteArray(jVendorIdArray)));
                JSONArray jStatisStsIVArray = j.getJSONArray("staticStsIV");
                builder.setStaticStsIV(convertJSONArrayToByteArray(jStatisStsIVArray));
            }
        }
        // keep-sorted end

        return builder.build();
    }

    private AliroOpenRangingParams generateAliroOpenRangingParams(JSONObject j)
            throws JSONException {
        if (j == null) {
            return null;
        }
        AliroOpenRangingParams.Builder builder = new AliroOpenRangingParams.Builder();

        if (j.has("protocolVersion")) {
            JSONObject protocolVersion = j.getJSONObject("protocolVersion");
            builder.setProtocolVersion(new AliroProtocolVersion(
                    protocolVersion.getInt("major"),
                    protocolVersion.getInt("minor")));
        } else {
            // Default to 1.0
            builder.setProtocolVersion(AliroParams.PROTOCOL_VERSION_1_0);
        }

        // keep-sorted start block=yes
        if (j.has("absoluteInitiationTimeUs")) {
            builder.setAbsoluteInitiationTimeUs(j.getLong("absoluteInitiationTimeUs"));
        }
        if (j.has("channel")) {
            builder.setChannel(j.getInt("channel"));
        }
        if (j.has("chapsPerSlot")) {
            builder.setNumChapsPerSlot(j.getInt("chapsPerSlot"));
        }
        if (j.has("hopModeKey")) {
            builder.setHopModeKey(j.getInt("hopModeKey"));
        }
        if (j.has("hoppingConfigMode")) {
            builder.setHoppingConfigMode(j.getInt("hoppingConfigMode"));
        }
        if (j.has("hoppingMode")) { // To be consistent with FiRa
            builder.setHoppingConfigMode(j.getInt("hoppingMode"));
        }
        if (j.has("hoppingSequence")) {
            builder.setHoppingSequence(j.getInt("hoppingSequence"));
        }
        if (j.has("initiationTimeMs")) {
            builder.setInitiationTimeMs(j.getLong("initiationTimeMs"));
        }
        if (j.has("macModeOffset")) {
            builder.setMacModeOffset(j.getInt("macModeOffset"));
        }
        if (j.has("macModeRound")) {
            builder.setMacModeRound(j.getInt("macModeRound"));
        }
        if (j.has("pulseShapeCombo")) {
            JSONObject pulseShapeCombo = j.getJSONObject("pulseShapeCombo");
            builder.setPulseShapeCombo(new AliroPulseShapeCombo(
                    pulseShapeCombo.getInt("pulseShapeComboTx"),
                    pulseShapeCombo.getInt("pulseShapeComboRx")));
        }
        if (j.has("ranMultiplier")) {
            builder.setRanMultiplier(j.getInt("ranMultiplier"));
        }
        if (j.has("rangeDataNtfAoaAzimuthLower")) {
            builder.setRangeDataNtfAoaAzimuthLower(j.getDouble("rangeDataNtfAoaAzimuthLower"));
        }
        if (j.has("rangeDataNtfAoaAzimuthUpper")) {
            builder.setRangeDataNtfAoaAzimuthUpper(j.getDouble("rangeDataNtfAoaAzimuthUpper"));
        }
        if (j.has("rangeDataNtfAoaElevationLower")) {
            builder.setRangeDataNtfAoaElevationLower(j.getDouble("rangeDataNtfAoaElevationLower"));
        }
        if (j.has("rangeDataNtfAoaElevationUpper")) {
            builder.setRangeDataNtfAoaElevationUpper(j.getDouble("rangeDataNtfAoaElevationUpper"));
        }
        if (j.has("rangeDataNtfConfig")) {
            builder.setRangeDataNtfConfig(j.getInt("rangeDataNtfConfig"));
        }
        if (j.has("rangeDataNtfProximityFar")) {
            builder.setRangeDataNtfProximityFar(j.getInt("rangeDataNtfProximityFar"));
        }
        if (j.has("rangeDataNtfProximityNear")) {
            builder.setRangeDataNtfProximityNear(j.getInt("rangeDataNtfProximityNear"));
        }
        if (j.has("responderNodes")) {
            builder.setNumResponderNodes(j.getInt("responderNodes"));
        }
        if (j.has("sessionId")) {
            builder.setSessionId(j.getInt("sessionId"));
        }
        if (j.has("sessionKey")) {
            JSONArray jSessionKeyArray = j.getJSONArray("sessionKey");
            builder.setSessionKey(convertJSONArrayToByteArray(jSessionKeyArray));
        }
        if (j.has("slotsPerRangingRound")) { // to be consistent with FiRa
            builder.setNumSlotsPerRound(j.getInt("slotsPerRangingRound"));
        }
        if (j.has("slotsPerRound")) {
            builder.setNumSlotsPerRound(j.getInt("slotsPerRound"));
        }
        if (j.has("stsConfig")) {
            builder.setStsConfig(j.getInt("stsConfig"));
        }
        if (j.has("stsIndex")) {
            builder.setStsIndex(j.getInt("stsIndex"));
        }
        if (j.has("syncCodeIndex")) {
            builder.setSyncCodeIndex(j.getInt("syncCodeIndex"));
        }
        if (j.has("uwbConfig")) {
            builder.setUwbConfig(j.getInt("uwbConfig"));
        }
        // keep-sorted end

        return builder.build();
    }

    private DlTDoARangingRoundsUpdate generateDlTDoARangingRoundsUpdate(JSONObject j)
            throws JSONException {
        if (j == null) {
            return null;
        }
        DlTDoARangingRoundsUpdate.Builder builder = new DlTDoARangingRoundsUpdate.Builder();

        // keep-sorted start block=yes
        if (j.has("noOfRangingRounds")) {
            builder.setNoOfRangingRounds(j.getInt("noOfRangingRounds"));
        }
        if (j.has("rangingRoundIndexes")) {
            JSONArray jRangingRoundIndexesArray = j.getJSONArray("rangingRoundIndexes");
            builder.setRangingRoundIndexes(convertJSONArrayToByteArray(jRangingRoundIndexesArray));
        }
        if (j.has("sessionId")) {
            builder.setSessionId(j.getLong("sessionId"));
        }
        // keep-sorted end

        return builder.build();
    }


    private RangingMeasurement getRangingMeasurement(String key, JSONArray jArray)
            throws JSONException {
        byte[] bArray = convertJSONArrayToByteArray(jArray);
        UwbAddress peerAddress = getComputedMacAddress(UwbAddress.fromBytes(bArray));
        RangingSessionCallback rangingSessionCallback = sRangingSessionCallbackMap.get(key);
        List<RangingMeasurement> rangingMeasurements =
                rangingSessionCallback.rangingReport.getMeasurements();
        for (RangingMeasurement r: rangingMeasurements) {
            if (r.getStatus() == RangingMeasurement.RANGING_STATUS_SUCCESS
                    && r.getRemoteDeviceAddress().equals(peerAddress)) {
                Log.d(TAG + "Found peer " + peerAddress.toString());
                return r;
            }
        }
        Log.w(TAG + "Invalid ranging status or peer not found.");
        return null;
    }

    /** Open FIRA UWB ranging session. */
    @AsyncRpc(description = "Open FIRA UWB ranging session")
    public void openFiraRangingSession(String callbackId, String key, JSONObject config)
            throws Throwable {
        RangingSessionCallback rangingSessionCallback = new RangingSessionCallback(
                callbackId, Event.EventAll.getType());
        if (config.has("deviceRole")) {
            rangingSessionCallback.mDeviceRole = config.getInt("deviceRole");
        }
        if (config.has("sessionType")) {
            rangingSessionCallback.mSessionType = config.getInt("sessionType");
        }
        FiraOpenSessionParams params = generateFiraOpenSessionParams(config);
        runWithShellPermission(() ->
                mUwbManager.openRangingSession(
                        params.toBundle(), mExecutor, rangingSessionCallback));
        sRangingSessionCallbackMap.put(key, rangingSessionCallback);
    }

    /** Open CCC UWB ranging session. */
    @AsyncRpc(description = "Open CCC UWB ranging session")
    public void openCccRangingSession(String callbackId, String key, JSONObject config)
            throws Throwable {
        RangingSessionCallback rangingSessionCallback = new RangingSessionCallback(
                callbackId, Event.EventAll.getType());
        CccOpenRangingParams params = generateCccOpenRangingParams(config);
        runWithShellPermission(() ->
                mUwbManager.openRangingSession(
                        params.toBundle(), mExecutor, rangingSessionCallback));
        sRangingSessionCallbackMap.put(key, rangingSessionCallback);
    }

    /** Open ALIRO UWB ranging session. */
    @AsyncRpc(description = "Open ALIRO UWB ranging session")
    public void openAliroRangingSession(String callbackId, String key, JSONObject config)
            throws Throwable {
        RangingSessionCallback rangingSessionCallback = new RangingSessionCallback(
                callbackId, Event.EventAll.getType());
        AliroOpenRangingParams params = generateAliroOpenRangingParams(config);
        runWithShellPermission(() ->
                mUwbManager.openRangingSession(
                        params.toBundle(), mExecutor, rangingSessionCallback));
        sRangingSessionCallbackMap.put(key, rangingSessionCallback);
    }

    /** Start FIRA UWB ranging. */
    @Rpc(description = "Start FIRA UWB ranging")
    public void startFiraRangingSession(String key) throws Throwable {
        RangingSessionCallback rangingSessionCallback = sRangingSessionCallbackMap.get(key);
        runWithShellPermission(() ->
                rangingSessionCallback.rangingSession.start(new PersistableBundle()));
    }

    /** Start CCC UWB ranging. */
    @Rpc(description = "Start CCC UWB ranging")
    public void startCccRangingSession(String key, JSONObject config) throws Throwable {
        RangingSessionCallback rangingSessionCallback = sRangingSessionCallbackMap.get(key);
        CccRangingStartedParams params = generateCccRangingStartedParams(config);
        runWithShellPermission(() ->
                rangingSessionCallback.rangingSession.start(params.toBundle()));
    }

    /** Reconfigures FIRA UWB ranging session. */
    @Rpc(description = "Reconfigure FIRA UWB ranging session")
    public void reconfigureFiraRangingSession(String key, JSONObject config) throws Throwable {
        RangingSessionCallback rangingSessionCallback = sRangingSessionCallbackMap.get(key);
        FiraRangingReconfigureParams params = generateFiraRangingReconfigureParams(config);
        runWithShellPermission(() ->
                rangingSessionCallback.rangingSession.reconfigure(params.toBundle()));
    }

    /** Reconfigures FIRA UWB ranging session to add controlee. */
    @Rpc(description = "Reconfigure FIRA UWB ranging session to add controlee")
    public void addControleeFiraRangingSession(String key, JSONObject config) throws Throwable {
        RangingSessionCallback rangingSessionCallback = sRangingSessionCallbackMap.get(key);
        FiraControleeParams params = generateFiraControleeParams(config);
        runWithShellPermission(() ->
                rangingSessionCallback.rangingSession.addControlee(params.toBundle()));
    }

    /** Reconfigures FIRA UWB ranging session to remove controlee. */
    @Rpc(description = "Reconfigure FIRA UWB ranging session to remove controlee")
    public void removeControleeFiraRangingSession(String key, JSONObject config)
            throws Throwable {
        RangingSessionCallback rangingSessionCallback = sRangingSessionCallbackMap.get(key);
        FiraControleeParams params = generateFiraControleeParams(config);
        runWithShellPermission(() ->
                rangingSessionCallback.rangingSession.removeControlee(params.toBundle()));
    }

    /** Reconfigures DL TDoA ranging rounds. */
    @Rpc(description = "DL TDoA Ranging rounds update")
    public void updateRangingRoundsDtTagFiraRangingSession(String key, JSONObject config)
            throws Throwable {
        RangingSessionCallback rangingSessionCallback = sRangingSessionCallbackMap.get(key);
        DlTDoARangingRoundsUpdate params = generateDlTDoARangingRoundsUpdate(config);
        runWithShellPermission(() ->
                rangingSessionCallback.rangingSession.updateRangingRoundsDtTag(
                        params.toBundle()));
    }

    /**
     * Find if UWB peer is found.
     */
    @Rpc(description = "Find if UWB peer is found")
    public boolean isUwbPeerFound(String key, JSONArray jArray) throws JSONException {
        return getRangingMeasurement(key, jArray) != null;
    }

    /** Get UWB distance measurement. */
    @Rpc(description = "Get UWB ranging distance measurement with peer.")
    public double getDistanceMeasurement(String key, JSONArray jArray) throws JSONException {
        RangingMeasurement rangingMeasurement = getRangingMeasurement(key, jArray);
        if (rangingMeasurement == null || rangingMeasurement.getDistanceMeasurement() == null) {
            throw new NullPointerException("Cannot get Distance Measurement on null object.");
        }
        return rangingMeasurement.getDistanceMeasurement().getMeters();
    }

    /** Get angle of arrival azimuth measurement. */
    @Rpc(description = "Get UWB AoA Azimuth measurement.")
    public double getAoAAzimuthMeasurement(String key, JSONArray jArray) throws JSONException {
        RangingMeasurement rangingMeasurement = getRangingMeasurement(key, jArray);
        if (rangingMeasurement == null
                || rangingMeasurement.getAngleOfArrivalMeasurement() == null
                || rangingMeasurement.getAngleOfArrivalMeasurement().getAzimuth() == null) {
            throw new NullPointerException("Cannot get AoA azimuth measurement on null object.");
        }
        return rangingMeasurement.getAngleOfArrivalMeasurement().getAzimuth().getRadians();
    }

    /** Get angle of arrival altitude measurement. */
    @Rpc(description = "Get UWB AoA Altitude measurement.")
    public double getAoAAltitudeMeasurement(String key, JSONArray jArray) throws JSONException {
        RangingMeasurement rangingMeasurement = getRangingMeasurement(key, jArray);
        if (rangingMeasurement == null
                || rangingMeasurement.getAngleOfArrivalMeasurement() == null
                || rangingMeasurement.getAngleOfArrivalMeasurement().getAltitude() == null) {
            throw new NullPointerException("Cannot get AoA altitude measurement on null object.");
        }
        return rangingMeasurement.getAngleOfArrivalMeasurement().getAltitude().getRadians();
    }

    /** Get RSSI measurement. */
    @Rpc(description = "Get RSSI measurement.")
    public int getRssiDbmMeasurement(String key, JSONArray jArray) throws JSONException {
        RangingMeasurement rangingMeasurement = getRangingMeasurement(key, jArray);
        if (rangingMeasurement == null) {
            throw new NullPointerException("Cannot get RSSI dBm measurement on null object.");
        }
        return rangingMeasurement.getRssiDbm();
    }

    /** Stop UWB ranging. */
    @Rpc(description = "Stop UWB ranging")
    public void stopRangingSession(String key) throws Throwable {
        RangingSessionCallback rangingSessionCallback = sRangingSessionCallbackMap.get(key);
        runWithShellPermission(() ->
                rangingSessionCallback.rangingSession.stop());
    }

    /** Close UWB ranging session. */
    @Rpc(description = "Close UWB ranging session")
    public void closeRangingSession(String key) throws Throwable {
        RangingSessionCallback rangingSessionCallback = sRangingSessionCallbackMap.remove(key);
        if (rangingSessionCallback != null && rangingSessionCallback.rangingSession != null) {
            runWithShellPermission(() ->
                    rangingSessionCallback.rangingSession.close());
        }
    }

    private LogicalLinkCreationParams generateLogicalLinkParams(JSONObject json)
            throws JSONException {
        int linkLayerMode = json.getInt("linkLayerMode");
        byte[] destinationAddress = convertJSONArrayToByteArray(
                json.getJSONArray("destinationAddress"));

        LogicalLinkCreationParams.Builder builder = new LogicalLinkCreationParams.Builder(
            linkLayerMode, UwbAddress.fromBytes(destinationAddress)
        );

        if (json.has("logicalLinkClassLength")) {
            builder.setLogicalLinkClassLength(json.getInt("logicalLinkClassLength"));
        }

        if (json.has("maxSduTransmitSize")) {
            builder.setMaxSduTransmitSize(json.getInt("maxSduTransmitSize"));
        }

        if (json.has("maxSduReceiveSize")) {
            builder.setMaxSduReceiveSize(json.getInt("maxSduReceiveSize"));
        }

        return builder.build();
    }

    @Rpc(description = "Create a UWB logical link")
    public void firaCreateLogicalLink(String key, JSONObject config)
            throws Throwable {
        RangingSessionCallback rangingSessionCallback = sRangingSessionCallbackMap.get(key);
        LogicalLinkCreationParams params = generateLogicalLinkParams(config);

        // Hold on to the shell permission until the session is stopped.
        runWithShellPermission(() ->
                rangingSessionCallback.rangingSession.createLogicalLink(params));
    }

    @Rpc(description = "Get parameters of a UWB logical link")
    public boolean getLogicalLinkParams(String key) throws Throwable {
        RangingSessionCallback rangingSessionCallback = sRangingSessionCallbackMap.get(key);

        LogicalLinkConnectionParams getParamsResponse = runWithShellPermission(() ->
                rangingSessionCallback.rangingSession.getLogicalLinkCreationParams(
                    rangingSessionCallback.mConnectId));

        Log.d(TAG + " logical link params: " + getParamsResponse) ;

        return getParamsResponse != null;
    }

    @Rpc(description = "Query max data size of a UWB logical link")
    public int queryLogicalLinkMaxDataSizeBytes(String key) throws Throwable {
        RangingSessionCallback rangingSessionCallback = sRangingSessionCallbackMap.get(key);

        int maxDataSize = runWithShellPermission(() ->
            rangingSessionCallback.rangingSession.queryLogicalLinkMaxDataSizeBytes(
                rangingSessionCallback.mConnectId));
        Log.d(TAG + "Logical link max data size: " + maxDataSize);
        return maxDataSize;
    }

    /**
     * Get max SDU size from logical link params.
     *
     * @param key the ranging session callback key
     * @param connectId the connection ID of the logical link
     * @return the max SDU size, or negative value on error
     * @throws Throwable if an error occurs
     */
    @Rpc(description = "Get max SDU size from logical link params")
    public int getLogicalLinkMaxSduSize(String key, int connectId) throws Throwable {
        RangingSessionCallback cb = sRangingSessionCallbackMap.get(key);
        LogicalLinkConnectionParams params =
                runWithShellPermission(
                        () -> cb.rangingSession.getLogicalLinkCreationParams(connectId));
        if (params == null) {
            return -1;
        }
        return params.hasMaxLinkLayerSduSize() ? params.getMaxLinkLayerSduSize() : -2;
    }

    @Rpc(description = "Query max data size of a UWB session")
    public int queryMaxDataSizeBytes(String key) throws Throwable {
        RangingSessionCallback rangingSessionCallback = sRangingSessionCallbackMap.get(key);

        int maxDataSize = runWithShellPermission(() ->
                rangingSessionCallback.rangingSession.queryMaxDataSizeBytes());
        Log.d(TAG + "Session max data size: " + maxDataSize);
        return maxDataSize;
    }

    /**
     * Set data transfer phase configuration.
     *
     * @param key the ranging session callback key
     * @param config the configuration JSON object
     * @throws Throwable if an error occurs
     */
    @Rpc(description = "Set data transfer phase configuration")
    public void setDataTransferPhaseConfig(String key, JSONObject config) throws Throwable {
        RangingSessionCallback cb = sRangingSessionCallbackMap.get(key);
        FiraDataTransferPhaseConfig params = generateFiraDataTransferPhaseConfig(config);
        runWithShellPermission(
                () -> cb.rangingSession.setDataTransferPhaseConfig(params.toBundle()));
    }

    private FiraDataTransferPhaseConfig generateFiraDataTransferPhaseConfig(JSONObject j)
            throws JSONException {
        if (j == null) {
            return null;
        }
        FiraDataTransferPhaseConfig.Builder builder = new FiraDataTransferPhaseConfig.Builder();

        if (j.has("dtpcmRepetition")) {
            builder.setDtpcmRepetition((byte) j.getInt("dtpcmRepetition"));
        }
        if (j.has("macAddressMode")) {
            builder.setMacAddressMode((byte) j.getInt("macAddressMode"));
        }
        if (j.has("slotBitmapSize")) {
            builder.setSlotBitmapSize((byte) j.getInt("slotBitmapSize"));
        }

        if (j.has("phaseList")) {
            JSONArray jArray = j.getJSONArray("phaseList");
            List<FiraDataTransferPhaseConfig.FiraDataTransferPhaseManagementList> phaseList =
                    new ArrayList<>();
            for (int i = 0; i < jArray.length(); i++) {
                JSONObject item = jArray.getJSONObject(i);
                JSONArray addrArray = item.getJSONArray("address");
                byte[] addrBytes = convertJSONArrayToByteArray(addrArray);
                UwbAddress address = getComputedMacAddress(UwbAddress.fromBytes(addrBytes));

                JSONArray bitmapArray = item.getJSONArray("slotBitmap");
                byte[] slotBitmap = convertJSONArrayToByteArray(bitmapArray);

                byte stopDataTransfer = 0;
                if (item.has("stopDataTransfer")) {
                    stopDataTransfer = (byte) item.getInt("stopDataTransfer");
                }

                phaseList.add(
                        new FiraDataTransferPhaseConfig.FiraDataTransferPhaseManagementList(
                                address, slotBitmap, stopDataTransfer));
            }
            builder.setDataTransferPhaseManagementList(phaseList);
        }

        return builder.build();
    }

    @Rpc(description = "Send data over a UWB logical link")
    public void sendLogicalLinkData(String key, byte[] address, byte[] data) throws Throwable {
        RangingSessionCallback rangingSessionCallback = sRangingSessionCallbackMap.get(key);
        PersistableBundle bundle = new FiraLogicalLinkInfo.Builder(
                rangingSessionCallback.mConnectId).build().toBundle();
        UwbAddress uwbAddress = UwbAddress.fromBytes(address);

        runWithShellPermission(() ->
                rangingSessionCallback.rangingSession.sendData(uwbAddress, bundle, data));
    }

    @Rpc(description = "Send bypass mode data to a remote device")
    public void sendBypassData(String key, byte[] address, byte[] data) throws Throwable {
        RangingSessionCallback rangingSessionCallback = sRangingSessionCallbackMap.get(key);
        UwbAddress uwbAddress = UwbAddress.fromBytes(address);
        PersistableBundle bundle = new PersistableBundle();
        runWithShellPermission(() ->
                rangingSessionCallback.rangingSession.sendData(uwbAddress, bundle, data));
    }

    @Rpc(description = "Verify received logical link data")
    public boolean verifyData(String key, byte[] expectedData) {
        RangingSessionCallback rangingSessionCallback = sRangingSessionCallbackMap.get(key);

        if (rangingSessionCallback.dataReceived == null) {
            Log.e("No data received on logical link");
            return false;
        }

        return Arrays.equals(expectedData, rangingSessionCallback.dataReceived);
    }

    @Rpc(description = "Prepare to receive a batch of logical link data")
    public void prepareReceiveLogicalLinkDataBatch(String key, int count) {
        RangingSessionCallback callback = sRangingSessionCallbackMap.get(key);
        callback.prepareReceiveBatch(count);
    }

    @Rpc(description = "Wait for a batch of logical link data to be received")
    public long waitForReceiveLogicalLinkDataBatch(String key, long timeoutMs) throws Throwable {
        RangingSessionCallback callback = sRangingSessionCallbackMap.get(key);
        return callback.waitForReceiveBatch(timeoutMs);
    }

    @Rpc(description = "Send a batch of data over UWB logical link")
    public long sendLogicalLinkDataBatch(
            String key, byte[] address, int count, int size) throws Throwable {
        RangingSessionCallback callback = sRangingSessionCallbackMap.get(key);
        PersistableBundle bundle = new FiraLogicalLinkInfo.Builder(
                callback.mConnectId).build().toBundle();
        UwbAddress uwbAddress = UwbAddress.fromBytes(address);

        byte[] payload = new byte[size];
        for (int i = 0; i < size; i++) {
            payload[i] = (byte) (i & 0xff);
        }

        callback.mBatchSendActive = true;
        long startTime = System.currentTimeMillis();
        try {
            for (int i = 0; i < count; i++) {
                callback.setPendingDataSent();
                runWithShellPermission(() ->
                        callback.rangingSession.sendData(uwbAddress, bundle, payload));
                // Add a small delay between subsequent send data.
                SystemClock.sleep(5);
            }
        } finally {
            callback.mBatchSendActive = false;
        }
        return startTime;
    }

    private JSONObject convertPersistableBundleToJson(PersistableBundle bundle)
            throws JSONException {
        JSONObject jsonObj = new JSONObject();
        Set<String> keys = bundle.keySet();
        for (String key: keys) {
            if (bundle.get(key) instanceof PersistableBundle) {
                jsonObj.put(key, convertPersistableBundleToJson(
                        (PersistableBundle) bundle.get(key)));
            } else {
                jsonObj.put(key, JSONObject.wrap(bundle.get(key)));
            }
        }
        return jsonObj;
    }

    /** Get UWB specification info */
    @Rpc(description = "Get Uwb specification info")
    public JSONObject getSpecificationInfo() throws Throwable {
        return runWithShellPermission(() ->
                       convertPersistableBundleToJson(mUwbManager.getSpecificationInfo()));
    }

    /** Set airplane mode to True or False */
    @Rpc(description = "Set airplane mode")
    public void setAirplaneMode(Boolean enabled) throws Throwable {
        runWithShellPermission(() -> mConnectivityManager.setAirplaneMode(enabled));
    }

    @Rpc(description = "Log info level message to device logcat")
    public void logInfo(String message) throws JSONException {
        Log.i(TAG + message);
    }

    @Override
    public void shutdown() {}

    private void adoptShellPermission() {
        try {
            UiAutomation uia = InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation(UiAutomation.FLAG_DONT_USE_ACCESSIBILITY);
            if (uia != null) {
                uia.adoptShellPermissionIdentity();
                if (android.os.Build.VERSION.SDK_INT < 37) {
                    // On SDK < 37, destroying the UiAutomation instance releases the global
                    // accessibility connection while retaining the adopted Shell identity.
                    try {
                        Class<?> cls = Class.forName("android.app.UiAutomation");
                        Method destroyMethod = cls.getDeclaredMethod("destroy");
                        destroyMethod.invoke(uia);
                    } catch (Throwable t) {
                        android.util.Log.e(
                                TAG, "Failed to destroy ui automation in adoptShellPermission", t);
                    }
                }
            }
        } catch (Throwable t) {
            android.util.Log.e(TAG, "Failed to adopt shell permission in adoptShellPermission", t);
            throw new RuntimeException(t);
        }
    }

    private void dropShellPermission() {
        try {
            UiAutomation uia = InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation(UiAutomation.FLAG_DONT_USE_ACCESSIBILITY);
            if (uia != null) {
                try {
                    uia.dropShellPermissionIdentity();
                } catch (Throwable t) {
                    android.util.Log.e(TAG, "Failed to drop shell permission identity", t);
                }
                if (android.os.Build.VERSION.SDK_INT >= 37) {
                    // On SDK 37+, destroying the UiAutomation instance releases both the
                    // global connection AND the adopted Shell identity, allowing the next
                    // instrumentation to safely adopt it.
                    try {
                        Class<?> cls = Class.forName("android.app.UiAutomation");
                        Method destroyMethod = cls.getDeclaredMethod("destroy");
                        destroyMethod.invoke(uia);
                    } catch (Throwable t) {
                        android.util.Log.e(
                                TAG, "Failed to destroy ui automation in dropShellPermission", t);
                    }
                }
            }
        } catch (Throwable t) {
            android.util.Log.e(TAG, "Failed to get UiAutomation in dropShellPermission", t);
        }
    }

    private static byte[] getReverseBytes(byte[] data) {
        byte[] buffer = new byte[data.length];
        for (int i = 0; i < data.length; i++) {
            buffer[i] = data[data.length - 1 - i];
        }
        return buffer;
    }
    private static UwbAddress getComputedMacAddress(UwbAddress address) {
        if (android.os.Build.VERSION.SDK_INT <= Build.VERSION_CODES.TIRAMISU) {
            return UwbAddress.fromBytes(getReverseBytes(address.toBytes()));
        }
        return address;
    }

    private static byte[] getComputedVendorId(byte[] data) {
        if (android.os.Build.VERSION.SDK_INT <= Build.VERSION_CODES.TIRAMISU) {
            return getReverseBytes(data);
        }
        return data;
    }

    private static Bundle getRangingReportBundle(RangingReport report) {
        Bundle bundle = new Bundle();
        ArrayList<Bundle> measurements = new ArrayList<>();
        for (RangingMeasurement measurement : report.getMeasurements()) {
            measurements.add(getMeasurementBundle(measurement));
        }
        bundle.putParcelableArrayList("measurements", measurements);
        return bundle;
    }

    private static Bundle getMeasurementBundle(RangingMeasurement measurement) {
        Bundle bundle = new Bundle();
        bundle.putByteArray("remoteDeviceAddress", measurement.getRemoteDeviceAddress().toBytes());
        bundle.putInt("status", measurement.getStatus());
        bundle.putLong("elapsedRealtimeNanos", measurement.getElapsedRealtimeNanos());
        bundle.putBundle("distanceMeasurement",
                getDistanceMeasurementBundle(measurement.getDistanceMeasurement()));
        bundle.putBundle("angleOfArrivalMeasurement",
                getAngleOfArrivalMeasurementBundle(measurement.getAngleOfArrivalMeasurement()));
        bundle.putBundle(
                "destinationAngleOfArrivalMeasurement",
                getAngleOfArrivalMeasurementBundle(
                        measurement.getDestinationAngleOfArrivalMeasurement()));
        bundle.putInt("lineOfSight", measurement.getLineOfSight());
        bundle.putInt("rssiDbm", measurement.getRssiDbm());
        bundle.putLong("husPrimarySessionId", measurement.getHusPrimarySessionId());
        bundle.putInt("measurementFocus", measurement.getMeasurementFocus());
        // TODO: add fields for measurement.getRangingMeasurementMetadata()
        return bundle;
    }

    private static Bundle getDistanceMeasurementBundle(DistanceMeasurement distanceMeasurement) {
        if (distanceMeasurement == null) {
            return null;
        }
        Bundle bundle = new Bundle();
        bundle.putDouble("meters", distanceMeasurement.getMeters());
        bundle.putDouble("errorMeters", distanceMeasurement.getErrorMeters());
        bundle.putDouble("confidenceLevel", distanceMeasurement.getConfidenceLevel());
        return bundle;
    }

    private static Bundle getAngleOfArrivalMeasurementBundle(
            AngleOfArrivalMeasurement angleOfArrivalMeasurement) {
        if (angleOfArrivalMeasurement == null) {
            return null;
        }
        Bundle bundle = new Bundle();
        bundle.putBundle("azimuth",
                getAngleMeasurementBundle(angleOfArrivalMeasurement.getAzimuth()));
        bundle.putBundle("altitude",
                getAngleMeasurementBundle(angleOfArrivalMeasurement.getAltitude()));
        return bundle;
    }

    private static Bundle getAngleMeasurementBundle(AngleMeasurement angleMeasurement) {
        if (angleMeasurement == null) {
            return null;
        }
        Bundle bundle = new Bundle();
        bundle.putDouble("radians", angleMeasurement.getRadians());
        bundle.putDouble("errorRadians", angleMeasurement.getErrorRadians());
        bundle.putDouble("confidenceLevel", angleMeasurement.getConfidenceLevel());
        return bundle;
    }

    public void runWithShellPermission(Runnable action) throws Throwable {
        try {
            adoptShellPermission();
            action.run();
        } finally {
            dropShellPermission();
        }
    }

    public <T> T runWithShellPermission(ThrowingSupplier<T> action) throws Throwable {
        try {
            adoptShellPermission();
            return action.get();
        } finally {
            dropShellPermission();
        }
    }

    /**
     * Similar to {@link Supplier} but has {@code throws Exception}.
     *
     * @param <T> type of the value produced
     */
    public interface ThrowingSupplier<T> {
        /**
         * Similar to {@link Supplier#get} but has {@code throws Exception}.
         */
        T get() throws Exception;
    }
}
