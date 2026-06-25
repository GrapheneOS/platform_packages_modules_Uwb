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

package com.android.server.ranging;

import static android.content.pm.PackageManager.PERMISSION_GRANTED;

import android.annotation.NonNull;
import android.content.AttributionSource;
import android.content.Context;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.ranging.IRangingAdapter;
import android.ranging.IRangingCallbacks;
import android.ranging.IRangingCapabilitiesCallback;
import android.ranging.RangingConfig;
import android.ranging.RangingData;
import android.ranging.RangingDevice;
import android.ranging.RangingPreference;
import android.ranging.SessionHandle;
import android.ranging.oob.IOobSendDataListener;
import android.ranging.oob.OobHandle;
import android.ranging.oob.OobResponderRangingConfig;
import android.ranging.raw.RawDtTagRangingConfig;
import android.ranging.raw.RawInitiatorRangingConfig;
import android.ranging.raw.RawRangingDevice;
import android.ranging.raw.RawResponderRangingConfig;
import android.ranging.sensorfusion.Odometry;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;

public class RangingServiceImpl extends IRangingAdapter.Stub {

    private static final String TAG = "RangingServiceImpl";
    private final RangingInjector mRangingInjector;
    private final Context mContext;

    RangingServiceImpl(@NonNull Context context, @NonNull RangingInjector rangingInjector) {
        mContext = context;
        mRangingInjector = rangingInjector;
    }

    @Override
    public int handleShellCommand(@NonNull ParcelFileDescriptor in,
            @NonNull ParcelFileDescriptor out, @NonNull ParcelFileDescriptor err,
            @NonNull String[] args) {

        RangingShellCommand shellCommand = mRangingInjector.makeRangingShellCommand(this);
        return shellCommand.exec(this, in.getFileDescriptor(), out.getFileDescriptor(),
                err.getFileDescriptor(), args);
    }


    @Override
    public void registerCapabilitiesCallback(IRangingCapabilitiesCallback callback)
            throws RemoteException {
        mRangingInjector.getRangingServiceManager().registerCapabilitiesCallback(callback);
    }

    @Override
    public void unregisterCapabilitiesCallback(IRangingCapabilitiesCallback callback)
            throws RemoteException {
        mRangingInjector.getRangingServiceManager().unregisterCapabilitiesCallback(callback);
    }

    @Override
    public void startRanging(AttributionSource attributionSource, SessionHandle sessionHandle,
            RangingPreference rangingPreference, IRangingCallbacks callbacks) {
        boolean requiresRanging = false;
        boolean requiresLocation = false;

        RangingConfig config = rangingPreference.getRangingParams();
        if (config != null) {
            if (config.getRangingSessionType() == RangingConfig.RANGING_SESSION_OOB) {
                requiresRanging = true;
            } else {
                List<RawRangingDevice> devices = new ArrayList<>();
                if (config instanceof RawInitiatorRangingConfig rawInitiatorConfig) {
                    devices.addAll(rawInitiatorConfig.getRawRangingDevices());
                } else if (config instanceof RawResponderRangingConfig rawResponderConfig) {
                    devices.add(rawResponderConfig.getRawRangingDevice());
                } else if (config instanceof RawDtTagRangingConfig rawDtTagConfig) {
                    devices.add(rawDtTagConfig.getDtTag());
                }
                for (RawRangingDevice device : devices) {
                    if (device.getUwbRangingParams() != null
                            || device.getCsRangingParams() != null
                            || device.getBleRssiRangingParams() != null
                            || device.getRttRangingParams() != null
                            || device.getRttStationRangingParams() != null
                            || device.getWifiPdRangingParams() != null
                            || device.getDlTdoaRangingParams() != null) {
                        requiresRanging = true;
                    }
                    if (device.getDlTdoaRangingParams() != null
                            || device.getLocationRangingParams() != null) {
                        requiresLocation = true;
                    }
                }
            }
        }

        if (requiresRanging) {
            mRangingInjector.enforceRangingPermissionForPreflight(attributionSource);
        }
        if (requiresLocation) {
            mRangingInjector.enforceLocationPermissionForPreflight(attributionSource);
        }
        mRangingInjector.getRangingServiceManager().startRanging(attributionSource, sessionHandle,
                rangingPreference, callbacks);
    }

    @Override
    public void reconfigureRangingInterval(SessionHandle sessionHandle, int intervalSkipCount) {
        enforceRangingPermission();
        mRangingInjector.getRangingServiceManager().reconfigureInterval(sessionHandle,
                intervalSkipCount);
    }

    @Override
    public void updateRangingRoundsDtTag(SessionHandle sessionHandle, byte[] rangingRoundIndexes) {
        enforceRangingPermission();
        mRangingInjector.getRangingServiceManager().updateRangingRoundsDtTag(sessionHandle,
                rangingRoundIndexes);
    }

    @Override
    public void addOdometry(SessionHandle sessionHandle, Odometry odometry) {
        enforceRangingPermission();
        mRangingInjector.getRangingServiceManager().addOdometry(sessionHandle, odometry);
    }

    @Override
    public void addRawDevice(SessionHandle sessionHandle, RawResponderRangingConfig rangingParams) {
        enforceRangingPermission();
        mRangingInjector.getRangingServiceManager().addRawPeer(sessionHandle, rangingParams);
    }

    @Override
    public void addOobDevice(SessionHandle sessionHandle, OobResponderRangingConfig rangingParams) {
        enforceRangingPermission();
        throw new IllegalArgumentException("Dynamic addition of oob peer not supported yet");
    }

    @Override
    public void removeDevice(SessionHandle sessionHandle, RangingDevice rangingDevice) {
        enforceRangingPermission();
        mRangingInjector.getRangingServiceManager().removePeer(sessionHandle, rangingDevice);
    }

    @Override
    public void stopRanging(SessionHandle sessionHandle) {
        enforceRangingPermission();
        mRangingInjector.getRangingServiceManager().stopRanging(sessionHandle);
    }

    @Override
    public void oobDataReceived(OobHandle oobHandle, byte[] data) {
        enforceRangingPermission();
        final long identity = Binder.clearCallingIdentity();
        try {
            mRangingInjector.getRangingServiceManager().oobDataReceived(oobHandle, data);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @Override
    public void deviceOobDisconnected(OobHandle oobHandle) {
        enforceRangingPermission();
        mRangingInjector.getRangingServiceManager().deviceOobDisconnected(oobHandle);
    }

    @Override
    public void deviceOobReconnected(OobHandle oobHandle) {
        enforceRangingPermission();
        mRangingInjector.getRangingServiceManager().deviceOobReconnected(oobHandle);
    }

    @Override
    public void deviceOobClosed(OobHandle oobHandle) {
        enforceRangingPermission();
        mRangingInjector.getRangingServiceManager().deviceOobClosed(oobHandle);
    }

    @Override
    public void registerOobSendDataListener(IOobSendDataListener oobSendDataListener) {
        enforceRangingPermission();
        mRangingInjector.getRangingServiceManager().registerOobSendDataListener(
                oobSendDataListener);
    }

    @Override
    public void updateForegroundStateForTesting(SessionHandle sessionHandle,
            boolean appInForeground) {
        enforceRangingPermission();
        mRangingInjector
                .getRangingServiceManager()
                .updateForegroundStateForTesting(sessionHandle, appInForeground);
    }

    @Override
    public void injectDataForTesting(SessionHandle sessionHandle, RangingDevice rangingDevice,
            List<RangingData> rangingData) {
        enforceRangingPermission();
        mRangingInjector.getRangingServiceManager().injectDataForTesting(
                sessionHandle, rangingDevice, rangingData);
    }

    private void enforceRangingPermission() {
        mContext.enforceCallingOrSelfPermission(android.Manifest.permission.RANGING,
                "RangingService");
    }

    @Override
    public void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        if (mContext.checkCallingOrSelfPermission(android.Manifest.permission.DUMP)
                != PERMISSION_GRANTED) {
            pw.println("Permission Denial: can't dump RangingService from pid="
                    + Binder.getCallingPid() + ", uid=" + Binder.getCallingUid());
            return;
        }
        mRangingInjector.getRangingServiceManager().dump(fd, pw, args);
    }
}
