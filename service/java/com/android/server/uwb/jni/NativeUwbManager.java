/*
 * Copyright (C) 2021 The Android Open Source Project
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
package com.android.server.uwb.jni;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.util.Log;

import com.android.internal.annotations.Keep;
import com.android.server.uwb.UciLogModeStore;
import com.android.server.uwb.UwbInjector;
import com.android.server.uwb.data.DtTagUpdateRangingRoundsStatus;
import com.android.server.uwb.data.UwbConfigStatusData;
import com.android.server.uwb.data.UwbDeviceInfoResponse;
import com.android.server.uwb.data.UwbLogicalLinkCreateResponse;
import com.android.server.uwb.data.UwbLogicalLinkGetParamsResponse;
import com.android.server.uwb.data.UwbMulticastListUpdateStatus;
import com.android.server.uwb.data.UwbRadarData;
import com.android.server.uwb.data.UwbRangingData;
import com.android.server.uwb.data.UwbTlvData;
import com.android.server.uwb.data.UwbUciConstants;
import com.android.server.uwb.data.UwbVendorUciResponse;
import com.android.server.uwb.info.UwbPowerStats;
import com.android.server.uwb.multchip.UwbMultichipData;
import com.android.server.uwb.rftest.UwbTestLoopbackResult;
import com.android.server.uwb.rftest.UwbTestPerRxResult;
import com.android.server.uwb.rftest.UwbTestPeriodicTxResult;
import com.android.server.uwb.rftest.UwbTestRxResult;
import com.android.server.uwb.rftest.UwbTestSrRxResult;
import com.android.server.uwb.rftest.UwbTestSsTwrResult;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Keep
public class NativeUwbManager {
    private static final String TAG = NativeUwbManager.class.getSimpleName();

    public final Object mNativeLock = new Object();
    private final UwbInjector mUwbInjector;
    private final UciLogModeStore mUciLogModeStore;
    private final UwbMultichipData mUwbMultichipData;
    protected INativeUwbManager.DeviceNotification mDeviceListener;
    protected INativeUwbManager.SessionNotification mSessionListener;
    private long mDispatcherPointer;
    protected INativeUwbManager.VendorNotification mVendorListener;
    private final Map<String, UwbTlvData> mCachedCapsInfo = new ConcurrentHashMap<>();

    public NativeUwbManager(@NonNull UwbInjector uwbInjector, UciLogModeStore uciLogModeStore,
            UwbMultichipData uwbMultichipData) {
        mUwbInjector = uwbInjector;
        mUciLogModeStore = uciLogModeStore;
        mUwbMultichipData = uwbMultichipData;
        loadLibrary();
    }

    protected void loadLibrary() {
        System.loadLibrary("uwb_uci_jni_rust");
        synchronized (mNativeLock) {
            nativeInit();
        }
    }

    public void setDeviceListener(INativeUwbManager.DeviceNotification deviceListener) {
        mDeviceListener = deviceListener;
    }

    public void setSessionListener(INativeUwbManager.SessionNotification sessionListener) {
        mSessionListener = sessionListener;
    }

    public void setVendorListener(INativeUwbManager.VendorNotification vendorListener) {
        mVendorListener = vendorListener;
    }

    /**
     * Device status callback invoked via the JNI
     */
    public void onDeviceStatusNotificationReceived(int deviceState, String chipId) {
        Log.d(TAG, "onDeviceStatusNotificationReceived(" + deviceState + ", " + chipId + ")");
        mDeviceListener.onDeviceStatusNotificationReceived(deviceState, chipId);
    }

    /**
     * Error callback invoked via the JNI
     */
    public void onCoreGenericErrorNotificationReceived(int status, String chipId) {
        Log.d(TAG, "onCoreGenericErrorNotificationReceived(" + status + ", " + chipId + ")");
        mDeviceListener.onCoreGenericErrorNotificationReceived(status, chipId);
    }

    public void onSessionStatusNotificationReceived(long id, int token, int state, int reasonCode) {
        Log.d(TAG, "onSessionStatusNotificationReceived(" + id + ", " + token + ", "
                + state + ", " + reasonCode + ")");
        mSessionListener.onSessionStatusNotificationReceived(id, token, state, reasonCode);
    }

    public void onRangeDataNotificationReceived(UwbRangingData rangeData) {
        Log.d(TAG, "onRangeDataNotificationReceived : " + rangeData);
        mSessionListener.onRangeDataNotificationReceived(rangeData);
    }

    public void onMulticastListUpdateNotificationReceived(
            UwbMulticastListUpdateStatus multicastListUpdateData) {
        Log.d(TAG, "onMulticastListUpdateNotificationReceived : " + multicastListUpdateData);
        mSessionListener.onMulticastListUpdateNotificationReceived(multicastListUpdateData);
    }

    /**
     * Radar data message callback invoked via the JNI
     */
    public void onRadarDataMessageReceived(UwbRadarData radarData) {
        Log.d(TAG, "onRadarDataMessageReceived : " + radarData);
        mSessionListener.onRadarDataMessageReceived(radarData);
    }

    /**
     * Vendor callback invoked via the JNI
     */
    public void onVendorUciNotificationReceived(int gid, int oid, byte[] payload) {
        Log.d(TAG, "onVendorUciNotificationReceived: " + gid + ", " + oid + ", "
                + Arrays.toString(payload));
        mVendorListener.onVendorUciNotificationReceived(gid, oid, payload);
    }

    /**
     * RfTestPeriodicTx callback invoked via the JNI
     */
    public void onPeriodicTxDataNotificationReceived(UwbTestPeriodicTxResult periodicTx) {
        Log.d(TAG, "onPeriodicTxDataNotificationReceived : " + periodicTx);
        mSessionListener.onRfTestNotificationReceived(periodicTx);
    }

    /**
     * RfTestPerRx callback invoked via the JNI
     */
    public void onPerRxDataNotificationReceived(UwbTestPerRxResult perRxResult) {
        Log.d(TAG, "onPerRxDataNotificationReceived : " + perRxResult);
        mSessionListener.onRfTestNotificationReceived(perRxResult);
    }

    /**
     * RfTestLoopback callback invoked via the JNI
     */
    public void onLoopbackDataNotificationReceived(UwbTestLoopbackResult loopbackResult) {
        Log.d(TAG, "onLoopbackDataNotificationReceived : " + loopbackResult);
        mSessionListener.onRfTestNotificationReceived(loopbackResult);
    }

    /**
     * RfTestRx callback invoked via the JNI
     */
    public void onRxDataNotificationReceived(UwbTestRxResult rxTestResult) {
        Log.d(TAG, "onRxDataNotificationReceived : " + rxTestResult);
        mSessionListener.onRfTestNotificationReceived(rxTestResult);
    }

    /**
     * RfTestSrRx callback invoked via the JNI
     */
    public void onSrRxDataNotificationReceived(UwbTestSrRxResult srRxResult) {
        Log.d(TAG, "onSrRxDataNotificationReceived : " + srRxResult);
        mSessionListener.onRfTestNotificationReceived(srRxResult);
    }

    /**
     * RfTestSsTwr callback invoked via the JNI
     */
    public void onSsTwrDataNotificationReceived(UwbTestSsTwrResult result) {
        Log.d(TAG, "onSsTwrDataNotificationReceived : " + result);
        mSessionListener.onRfTestNotificationReceived(result);
    }

    /**
     * Notifies the creation status of a logical link command.
     */
    public void onLogicalLinkCreateNotification(long connectId, int status, int maxSduSizeLen,
            int maxSduSizeValue) {
        Log.d(TAG, "onLogicalLinkCreateNotification connectId: " + connectId + " status: "
                + status + " maxSduSizeLen:" + maxSduSizeLen + " maxSduSizeValue:"
                + maxSduSizeValue);
        mSessionListener.onLogicalLinkCreateNotification(connectId, status, maxSduSizeLen,
                maxSduSizeValue);
    }

    /**
     * Receive the close uwbs logical link notification.
     */
    public void onLogicalLinkClosed(long connectId, int reason) {
        mSessionListener.onLogicalLinkClosed(connectId, reason);
    }

    /**
     * Receive the create uwbs logical link notification.
     */
    public void onRemoteLogicalLinkRequested(long sessionId, long connectId,
            int linkLayerMode, byte[] address, int maxSduSizeLen, int maxSduSizeValue) {
        mSessionListener.onRemoteLogicalLinkRequested(sessionId, connectId,
                linkLayerMode, address, maxSduSizeLen, maxSduSizeValue);
    }

    /**
     * Enable UWB hardware.
     *
     * @return : {@code Map<String,UwbDeviceInfoResponse>}, error is indicated by it being null.
     *           The key for the map is the ChipId (string).
     */
    @Nullable
    public Map<String, UwbDeviceInfoResponse> doInitialize() {
        UwbDeviceInfoResponse deviceInfoResponse = null;
        Map<String, UwbDeviceInfoResponse> chipIdToDeviceInfoResponseMap = new HashMap<>();
        synchronized (mNativeLock) {
            mDispatcherPointer = nativeDispatcherNew(mUwbMultichipData.getChipIds().toArray());
            for (String chipId : mUwbMultichipData.getChipIds()) {
                deviceInfoResponse = nativeDoInitialize(chipId);
                if (deviceInfoResponse == null
                            || deviceInfoResponse.mStatusCode != UwbUciConstants.STATUS_CODE_OK) {
                    return null;
                }
                chipIdToDeviceInfoResponseMap.put(chipId, deviceInfoResponse);
            }
            nativeSetLogMode(mUciLogModeStore.getMode());
        }
        return chipIdToDeviceInfoResponseMap;
    }

    /**
     * Disable UWB hardware.
     *
     * @return : If this returns true, UWB is off
     */
    public boolean doDeinitialize() {
        synchronized (mNativeLock) {
            for (String chipId : mUwbMultichipData.getChipIds()) {
                nativeDoDeinitialize(chipId);
            }

            nativeDispatcherDestroy();
            mDispatcherPointer = 0L;
            mCachedCapsInfo.clear();
        }
        return true;
    }

    /**
     * Gets the timestamp resolution in nanosecond
     *
     * @return : timestamp resolution in nanosecond
     */
    public long getTimestampResolutionNanos() {
        return 0L;
        /* TODO: Not Implemented in native stack
        return nativeGetTimestampResolutionNanos(); */
    }

    /**
     * Retrieves power related stats
     */
    public UwbPowerStats getPowerStats(String chipId) {
        synchronized (mNativeLock) {
            return nativeGetPowerStats(chipId);
        }
    }

    /**
     * Creates the new UWB session with parameter session ID and type of the session.
     *
     * @param sessionId   : Session ID is 4 Octets unique random number generated by application
     * @param sessionType : Type of session 0x00: Ranging session 0x01: Data transfer 0x02-0x9F: RFU
     *                    0xA0-0xCF: Reserved for Vendor Specific use case 0xD0: Device Test Mode
     *                    0xD1-0xDF: RFU 0xE0-0xFF: Vendor Specific use
     * @param chipId      : Identifier of UWB chip for multi-HAL devices
     * @return : {@link UwbUciConstants}  Status code
     */
    public byte initSession(int sessionId, byte sessionType, String chipId) {
        synchronized (mNativeLock) {
            return nativeSessionInit(sessionId, sessionType, chipId);
        }
    }

    /**
     * De-initializes the session.
     *
     * @param sessionId : Session ID for which session to be de-initialized
     * @param chipId    : Identifier of UWB chip for multi-HAL devices
     * @return : {@link UwbUciConstants}  Status code
     */
    public byte deInitSession(int sessionId, String chipId) {
        synchronized (mNativeLock) {
            return nativeSessionDeInit(sessionId, chipId);
        }
    }

    /**
     * reset the UWBs
     *
     * @param resetConfig : Reset config
     * @param chipId      : Identifier of UWB chip for multi-HAL devices
     * @return : {@link UwbUciConstants}  Status code
     */
    public byte deviceReset(byte resetConfig, String chipId) {
        synchronized (mNativeLock) {
            return nativeDeviceReset(resetConfig, chipId);
        }
    }

    /**
     * Retrieves number of UWB sessions in the UWBS.
     *
     * @param chipId : Identifier of UWB chip for multi-HAL devices
     * @return : Number of UWB sessions present in the UWBS.
     */
    public byte getSessionCount(String chipId) {
        synchronized (mNativeLock) {
            return nativeGetSessionCount(chipId);
        }
    }

    /**
     * Queries the current state of the UWB session.
     *
     * @param sessionId : Session of the UWB session for which current session state to be queried
     * @param chipId    : Identifier of UWB chip for multi-HAL devices
     * @return : {@link UwbUciConstants}  Session State
     */
    public byte getSessionState(int sessionId, String chipId) {
        synchronized (mNativeLock) {
            return nativeGetSessionState(sessionId, chipId);
        }
    }

    /**
     * Starts a UWB session.
     *
     * @param sessionId : Session ID for which ranging shall start
     * @param chipId    : Identifier of UWB chip for multi-HAL devices
     * @return : {@link UwbUciConstants}  Status code
     */
    public byte startRanging(int sessionId, String chipId) {
        synchronized (mNativeLock) {
            return nativeRangingStart(sessionId, chipId);
        }
    }

    /**
     * Stops the ongoing UWB session.
     *
     * @param sessionId : Stop the requested ranging session.
     * @param chipId    : Identifier of UWB chip for multi-HAL devices
     * @return : {@link UwbUciConstants}  Status code
     */
    public byte stopRanging(int sessionId, String chipId) {
        synchronized (mNativeLock) {
            return nativeRangingStop(sessionId, chipId);
        }
    }

    /**
     * Set APP Configuration Parameters for the requested UWB session
     *
     * @param noOfParams        : The number (n) of APP Configuration Parameters
     * @param appConfigParamLen : The length of APP Configuration Parameters
     * @param appConfigParams   : APP Configuration Parameter
     * @param chipId            : Identifier of UWB chip for multi-HAL devices
     * @return : {@link UwbConfigStatusData} : Contains statuses for all cfg_id
     */
    public UwbConfigStatusData setAppConfigurations(int sessionId, int noOfParams,
            int appConfigParamLen, byte[] appConfigParams, String chipId) {
        synchronized (mNativeLock) {
            return nativeSetAppConfigurations(sessionId, noOfParams, appConfigParamLen,
                    appConfigParams, chipId);
        }
    }

    /**
     * set RF Test Configuration Parameters for the requested UWB Test session
     *
     * @param noOfParams        : The number (n) of APP Configuration Parameters
     * @param appConfigParamLen : The length of APP Configuration Parameters
     * @param appConfigParams   : APP Configuration Parameter
     * @param chipId            : Identifier of UWB chip for multi-HAL devices
     * @return : {@link UwbConfigStatusData} : Contains statuses for all cfg_id
     */
    public UwbConfigStatusData setRfTestAppConfigurations(int sessionId, int noOfParams,
            int appConfigParamLen, byte[] appConfigParams, String chipId) {
        synchronized (mNativeLock) {
            return nativeSetRfTestAppConfigurations(sessionId, noOfParams, appConfigParamLen,
                    appConfigParams, chipId);
        }
    }

    /**
     * Starts a Periodic Tx test
     *
     * @param psduData : PSDU data
     * @param chipId   : Identifier of UWB chip for multi-HAL devices
     * @return : {@link UwbUciConstants}  Status code
     */
    public byte testPeriodicTx(byte[] psduData, String chipId) {
        synchronized (mNativeLock) {
            return nativeTestPeriodicTx(psduData, chipId);
        }
    }

    /**
     * Starts a Per Rx test
     *
     * @param psduData : PSDU data
     * @param chipId   : Identifier of UWB chip for multi-HAL devices
     * @return : {@link UwbUciConstants}  Status code
     */
    public byte testPerRx(byte[] psduData, String chipId) {
        synchronized (mNativeLock) {
            return nativeTestPerRx(psduData, chipId);
        }
    }

    /**
     * Starts a Loopback test
     *
     * @param psduData : PSDU data
     * @param chipId   : Identifier of UWB chip for multi-HAL devices
     * @return : {@link UwbUciConstants}  Status code
     */
    public byte testLoopback(byte[] psduData, String chipId) {
        synchronized (mNativeLock) {
            return nativeTestLoopback(psduData, chipId);
        }
    }

    /**
     * Starts a Rx test
     *
     * @param chipId   : Identifier of UWB chip for multi-HAL devices
     * @return : {@link UwbUciConstants}  Status code
     */
    public byte testRx(String chipId) {
        synchronized (mNativeLock) {
            return nativeTestRx(chipId);
        }
    }

    /**
     * Starts a Sr Rx test
     *
     * @param chipId   : Identifier of UWB chip for multi-HAL devices
     * @return : {@link UwbUciConstants}  Status code
     */
    public byte testSrRx(String chipId) {
        synchronized (mNativeLock) {
            return nativeTestSrRx(chipId);
        }
    }

    /**
     * Starts a SS TWR test
     *
     * @param chipId   : Identifier of UWB chip for multi-HAL devices
     * @return : {@link UwbUciConstants}  Status code
     */
    public byte testSsTwr(String chipId) {
        synchronized (mNativeLock) {
            return nativeTestSsTwr(chipId);
        }
    }

    /**
     * Stops the ongoing Rf test session.
     *
     * @param chipId    : Identifier of UWB chip for multi-HAL devices
     * @return          : {@link UwbUciConstants}  Status code
     */
    public byte stopRfTest(String chipId) {
        synchronized (mNativeLock) {
            return nativeStopRfTest(chipId);
        }
    }

    /**
     * Set radar APP Configuration Parameters for the requested UWB radar session
     *
     * @param noOfParams        : The number (n) of APP Configuration Parameters
     * @param appConfigParamLen : The length of APP Configuration Parameters
     * @param appConfigParams   : APP Configuration Parameter
     * @param chipId            : Identifier of UWB chip for multi-HAL devices
     * @return : {@link UwbConfigStatusData} : Contains statuses for all cfg_id
     */
    public UwbConfigStatusData setRadarAppConfigurations(int sessionId, int noOfParams,
            int appConfigParamLen, byte[] appConfigParams, String chipId) {
        synchronized (mNativeLock) {
            return nativeSetRadarAppConfigurations(sessionId, noOfParams, appConfigParamLen,
                    appConfigParams, chipId);
        }
    }

    /**
     * Get radar APP Configuration Parameters for the requested UWB radar session
     *
     * @param noOfParams        : The number (n) of APP Configuration Parameters
     * @param appConfigParamLen : The length of APP Configuration Parameters
     * @param appConfigIds      : APP Configuration Parameter
     * @param chipId            : Identifier of UWB chip for multi-HAL devices
     * @return : {@link UwbConfigStatusData} : Contains statuses for all cfg_id
     */
    public UwbTlvData getRadarAppConfigurations(int sessionId, int noOfParams,
            int appConfigParamLen, byte[] appConfigIds, String chipId) {
        synchronized (mNativeLock) {
            return nativeGetRadarAppConfigurations(sessionId, noOfParams, appConfigParamLen,
                    appConfigIds, chipId);
        }
    }

    /**
     * Get APP Configuration Parameters for the requested UWB session
     *
     * @param noOfParams        : The number (n) of APP Configuration Parameters
     * @param appConfigParamLen : The length of APP Configuration Parameters
     * @param appConfigIds      : APP Configuration Parameter
     * @param chipId            : Identifier of UWB chip for multi-HAL devices
     * @return :  {@link UwbTlvData} : All tlvs that are to be decoded
     */
    public UwbTlvData getAppConfigurations(int sessionId, int noOfParams, int appConfigParamLen,
            byte[] appConfigIds, String chipId) {
        synchronized (mNativeLock) {
            return nativeGetAppConfigurations(sessionId, noOfParams, appConfigParamLen,
                    appConfigIds, chipId);
        }
    }

    /**
     * Get Core Capabilities information
     *
     * @param chipId : Identifier of UWB chip for multi-HAL devices
     * @return :  {@link UwbTlvData} : All tlvs that are to be decoded
     */
    public UwbTlvData getCapsInfo(String chipId) {
        String safeChipId = chipId != null ? chipId : "";
        UwbTlvData cachedData = mCachedCapsInfo.get(safeChipId);
        if (cachedData != null) {
            return cachedData;
        }

        synchronized (mNativeLock) {
            // Double-check inside lock for correctness
            cachedData = mCachedCapsInfo.get(safeChipId);
            if (cachedData != null) {
                return cachedData;
            }
            UwbTlvData freshData = nativeGetCapsInfo(chipId);
            if (freshData != null && freshData.status == UwbUciConstants.STATUS_CODE_OK) {
                mCachedCapsInfo.put(safeChipId, freshData);
            }
            return freshData;
        }
    }

    /** Clear cached capability information. */
    public void clearCapsInfoCache() {
        synchronized (mNativeLock) {
            mCachedCapsInfo.clear();
        }
    }

    /**
     * Update Multicast list for the requested UWB session using V1 command.
     *
     * @param sessionId         : Session ID to which multicast list to be updated
     * @param action            : Update the multicast list by adding or removing
     *                          0x00 - Adding
     *                          0x01 - removing
     *                          0x02 - Adding with 16 bits sub-session key
     *                          0x03 - Adding with 32 bits sub-session key
     * @param noOfControlee     : The number(n) of Controlees
     * @param addresses         : address list of Controlees
     * @param subSessionIds     : Specific sub-session ID list of Controlees
     * @param subSessionKeyList : Sub-session key list of Controlees
     * @return : refer to SESSION_SET_APP_CONFIG_RSP
     * in the Table 16: Control messages to set Application configurations
     */
    public UwbMulticastListUpdateStatus controllerMulticastListUpdate(int sessionId, int action,
            int noOfControlee, byte[] addresses, int[] subSessionIds, byte[] subSessionKeyList,
            String chipId) {
        synchronized (mNativeLock) {
            return nativeControllerMulticastListUpdate(sessionId, (byte) action,
                    (byte) noOfControlee, addresses, subSessionIds, subSessionKeyList, chipId,
                    mUwbInjector.isMulticastListNtfV2Supported(),
                    mUwbInjector.isMulticastListRspV2Supported());
        }
    }

    /**
     * Set country code.
     *
     * @param countryCode 2 char ISO country code
     */
    public byte setCountryCode(byte[] countryCode) {
        Log.i(TAG, "setCountryCode: " + new String(countryCode));

        synchronized (mNativeLock) {
            for (String chipId : mUwbMultichipData.getChipIds()) {
                byte status = nativeSetCountryCode(countryCode, chipId);
                if (status != UwbUciConstants.STATUS_CODE_OK) {
                    return status;
                }
            }
            return UwbUciConstants.STATUS_CODE_OK;
        }
    }

    /**
     * Sets the log mode for the current and future UWB UCI messages.
     *
     * @param logModeStr is one of Disabled, Filtered, or Unfiltered (case insensitive).
     * @return true if the log mode is set successfully, false otherwise.
     */
    public boolean setLogMode(String logModeStr) {
        synchronized (mNativeLock) {
            return nativeSetLogMode(mUciLogModeStore.getMode());
        }
    }

    @NonNull
    public UwbVendorUciResponse sendRawVendorCmd(int mt, int gid, int oid, byte[] payload,
            String chipId) {
        synchronized (mNativeLock) {
            return nativeSendRawVendorCmd(mt, gid, oid, payload, chipId);
        }
    }

    /**
     * Set UCI passthrough mode.
     */
    public byte setUciPassthroughMode(boolean enable, String chipId) {
        synchronized (mNativeLock) {
            byte[] payload = new byte[] {(byte) (enable ? 1 : 0)};
            UwbVendorUciResponse response =
                    nativeSendRawVendorCmd(0xFF, 0xFF, 0xFF, payload, chipId);
            return response != null ? response.status : UwbUciConstants.STATUS_CODE_FAILED;
        }
    }

    /**
     * Receive payload data from a remote device in a UWB ranging session.
     */
    public void onDataReceived(long connectId, int linkLayerMode, int status, long sequenceNum,
            byte[] address, byte[] data) {
        Log.d(TAG, "onDataReceived ");
        mSessionListener.onDataReceived(connectId, linkLayerMode, status, sequenceNum, address,
                data);
    }

    /**
     * Send payload data to a remote device in a UWB ranging session.
     */
    public byte sendData(int connectId, byte linkLayerMode, byte[] address, short sequenceNum,
            byte[] appData, String chipId) {
        synchronized (mNativeLock) {
            return nativeSendData(connectId, linkLayerMode, address, sequenceNum, appData, chipId);
        }
    }

    /**
     * Receive the data transfer status for a UCI data packet earlier sent from Host to UWBS.
     */
    public void onDataSendStatus(long connectId, int dataTransferStatus, long sequenceNum,
            int txCount) {
        Log.d(TAG, "onDataSendStatus ");
        mSessionListener.onDataSendStatus(connectId, dataTransferStatus, sequenceNum, txCount);
    }

    /**
     * Set Data transfer phase configuration
     */
    public byte setDataTransferPhaseConfig(int sessionId, byte dtpcmRepetition,
            byte dataTransferControl, byte dtpmlSize, byte[] macAddress, byte[] slotBitmap,
                    byte[] stopDataTransfer, String chipId) {
        synchronized (mNativeLock) {
            return nativeSessionDataTransferPhaseConfig(sessionId, dtpcmRepetition,
                dataTransferControl, dtpmlSize, macAddress, slotBitmap, stopDataTransfer, chipId);
        }
    }

    /**
     * Receive the data transfer phase config status
     */
    public void onDataTransferPhaseConfigNotificationReceived(long sessionId,
            int dataTransferPhaseConfigStatus) {
        Log.d(TAG, "onDataTransferPhaseConfigNotificationReceived ");
        mSessionListener.onDataTransferPhaseConfigNotificationReceived(sessionId,
                dataTransferPhaseConfigStatus);
    }

    /**
     * Receives controlee device role change notification from UWBS
     */
    public void onControleeRoleChanged(long sessionId, int deviceRole) {
        mSessionListener.onControleeRoleChanged(sessionId, deviceRole);
    }

    /**
     * Update Ranging Rounds for DT Tag
     *
     * @param sessionId Session ID to which ranging round to be updated
     * @param noOfRangingRounds new active ranging round
     * @param rangingRoundIndexes Indexes of ranging rounds
     * @return refer to SESSION_SET_APP_CONFIG_RSP
     * in the Table 16: Control messages to set Application configurations
     */
    public DtTagUpdateRangingRoundsStatus sessionUpdateDtTagRangingRounds(int sessionId,
            int noOfRangingRounds, byte[] rangingRoundIndexes, String chipId) {
        synchronized (mNativeLock) {
            return nativeSessionUpdateDtTagRangingRounds(sessionId, noOfRangingRounds,
                    rangingRoundIndexes, chipId);
        }
    }

    /**
     * The Host shall use the get logical link param command to get the Logical Link parameters
     * associated with the LL_CONNECT_ID
     *
     * @param connectId logical link connection identifier
     * @return refer to {@link UwbLogicalLinkGetParamsResponse}
     */
    public UwbLogicalLinkGetParamsResponse getLogicalLinkCreationParams(int connectId,
            String chipId) {
        synchronized (mNativeLock) {
            return nativeGetLogicalLinkParams(connectId, chipId);
        }
    }

    /**
     * Queries the maximum size of application data (in bytes) that the UWBS can transmit for the
     * given connection identifier on the specified UWB chip.
     *
     * <p>This API supports both session-based and logical link-based data transfer.
     * The {@code connectId} can represent either a session ID or a logical link connection ID,
     * depending on the link layer mode.</p>
     *
     * @param connectId the session ID or logical link connection ID for which to query
     *                             the maximum data size.
     * @param chipId Identifier of UWB chip for multi-HAL devices.
     * @return Maximum application data size that can be sent by UWBS.
     */
    public int queryMaxDataSizeBytes(int connectId, String chipId) {
        synchronized (mNativeLock) {
            return nativeQueryDataSize(connectId, chipId);
        }
    }

    /**
     * query device timestamp
     *
     * @return :  uwb device timestamp
     */
    public long queryUwbsTimestamp(String chipId) {
        synchronized (mNativeLock) {
            return nativeQueryUwbTimestamp(chipId);
        }
    }

    /**
     * Get session token from session id.
     *
     * @param sessionId : session id of uwb session
     * @param chipId : Identifier of UWB chip for multi-HAL devices
     * @return : session token generated for the session.
     */
    public int getSessionToken(int sessionId, String chipId) {
        synchronized (mNativeLock) {
            return nativeGetSessionToken(sessionId, chipId);
        }
    }

    /**
     * Sets the Hybrid UWB Session Controller Configuration
     *
     * @param sessionId : Primary session ID
     * @param numberOfPhases : Number of secondary sessions
     * @param phaseList : list of secondary sessions which have been previously initialized and
     *                  configured
     * @param chipId : Identifier of UWB chip for multi-HAL devices
     * @return Byte representing the status of the operation
     */
    public byte setHybridSessionControllerConfiguration(int sessionId, int numberOfPhases,
                byte[] phaseList, String chipId) {
        synchronized (mNativeLock) {
            return nativeSetHybridSessionControllerConfigurations(sessionId, numberOfPhases,
                phaseList, chipId);
        }
    }

    /**
     * Sets the Hybrid UWB Session Controlee Configuration
     *
     * @param sessionId : Primary session ID
     * @param numberOfPhases : Number of secondary sessions
     * @param phaseList : list of secondary sessions
     * @param chipId : Identifier of UWB chip for multi-HAL devices
     * @return Byte representing the status of the operation
     */
    public byte setHybridSessionControleeConfiguration(int sessionId, int numberOfPhases,
            byte[] phaseList, String chipId) {
        synchronized (mNativeLock) {
            return nativeSetHybridSessionControleeConfigurations(sessionId, numberOfPhases,
                phaseList, chipId);
        }
    }

    /**
     * Creates a logical link to a remote device in an active UWB ranging session.
     *
     * @param sessionId The ID of the UWB ranging session.
     * @param linkLayerMode The link layer mode (CL/CO).
     * @param address The MAC address of the remote device.
     * @param maxSduSizeLen The max sdu size length.
     * @param maxSduSizeValue The max sdu size value.
     * @param chipId The UWB chip ID.
     * @return UwbLogicalLinkCreateResponse Protocol specific params.
     */
    public UwbLogicalLinkCreateResponse createLogicalLink(int sessionId, byte linkLayerMode,
            byte[] address, byte maxSduSizeLen, byte maxSduSizeValue, String chipId) {
        synchronized (mNativeLock) {
            return nativeCreateLogicalLayer(sessionId, linkLayerMode, address,
                    maxSduSizeLen, maxSduSizeValue, chipId);
        }
    }

    /**
     * Sends a request to close an existing logical link identified by {@code connectId}.
     *
     * @param connectId The unique identifier of the logical link to be closed.
     * @param chipId The identifier of the UWB chip handling the logical link.
     *
     * @return The status response of the logical link close command.
     */
    public int closeLogicalLink(int connectId, String chipId) {
        synchronized (mNativeLock) {
            return nativeCloseLogicalLink(connectId, chipId);
        }
    }

    private native byte nativeSendData(int connectId, byte linkLayerMode, byte[] address,
            short sequenceNum, byte[] appData, String chipId);

    private native byte nativeSessionDataTransferPhaseConfig(int sessionId, byte dtpcmRepetition,
            byte dataTransferControl, byte dtpmlSize, byte[] macAddress, byte[] slotBitmap,
            byte[] stopDataTransfer, String chipId);

    private native long nativeDispatcherNew(Object[] chipIds);

    private native void nativeDispatcherDestroy();

    private native boolean nativeInit();

    private native UwbDeviceInfoResponse nativeDoInitialize(String chipIds);

    private native boolean nativeDoDeinitialize(String chipId);

    private native long nativeGetTimestampResolutionNanos();

    private native UwbPowerStats nativeGetPowerStats(String chipId);

    private native byte nativeDeviceReset(byte resetConfig, String chipId);

    private native byte nativeSessionInit(int sessionId, byte sessionType, String chipId);

    private native byte nativeSessionDeInit(int sessionId, String chipId);

    private native byte nativeGetSessionCount(String chipId);

    private native byte nativeRangingStart(int sessionId, String chipId);

    private native byte nativeRangingStop(int sessionId, String chipId);

    private native byte nativeGetSessionState(int sessionId, String chipId);

    private native UwbConfigStatusData nativeSetAppConfigurations(int sessionId, int noOfParams,
            int appConfigParamLen, byte[] appConfigParams, String chipId);

    private native UwbTlvData nativeGetRadarAppConfigurations(int sessionId, int noOfParams,
            int appConfigParamLen, byte[] appConfigParams, String chipId);

    private native UwbTlvData nativeGetAppConfigurations(int sessionId, int noOfParams,
            int appConfigParamLen, byte[] appConfigParams, String chipId);

    private native UwbConfigStatusData nativeSetRadarAppConfigurations(int sessionId,
            int noOfParams, int appConfigParamLen, byte[] appConfigParams, String chipId);

    private native UwbTlvData nativeGetCapsInfo(String chipId);

    private native UwbMulticastListUpdateStatus nativeControllerMulticastListUpdate(int sessionId,
            byte action, byte noOfControlee, byte[] address, int[] subSessionId,
            byte[] subSessionKeyList, String chipId, boolean isMulticastListNtfV2Supported,
            boolean isMulticastListRspV2Supported);

    private native byte nativeSetCountryCode(byte[] countryCode, String chipId);

    private native boolean nativeSetLogMode(String logMode);

    private native UwbVendorUciResponse nativeSendRawVendorCmd(int mt, int gid, int oid,
            byte[] payload, String chipId);

    private native DtTagUpdateRangingRoundsStatus nativeSessionUpdateDtTagRangingRounds(
            int sessionId, int noOfActiveRangingRounds, byte[] rangingRoundIndexes, String chipId);

    private native UwbLogicalLinkGetParamsResponse nativeGetLogicalLinkParams(
            int connectId, String chipId);

    private native short nativeQueryDataSize(int sessionId, String chipId);

    private native long nativeQueryUwbTimestamp(String chipId);

    private native int nativeGetSessionToken(int sessionId, String chipId);

    private native byte nativeSetHybridSessionControllerConfigurations(int sessionId,
            int noOfPhases, byte[] phaseList, String chipId);

    private native byte nativeSetHybridSessionControleeConfigurations(int sessionId,
            int noOfPhases, byte[] phaseList, String chipId);

    private native UwbLogicalLinkCreateResponse nativeCreateLogicalLayer(int sessionId,
            byte linkLayerMode, byte[] address, byte maxSduSizeLen, byte maxSduSizeValue,
            String chipId);

    public native int nativeCloseLogicalLink(int connectId, String chipId);

    private native UwbConfigStatusData nativeSetRfTestAppConfigurations(int sessionId,
            int noOfParams, int appConfigParamLen, byte[] appConfigParams, String chipId);

    private native byte nativeTestPeriodicTx(byte[] psduData, String chipId);

    private native byte nativeTestPerRx(byte[] psduData, String chipId);

    private native byte nativeTestLoopback(byte[] psduData, String chipId);

    private native byte nativeTestRx(String chipId);

    private native byte nativeTestSrRx(String chipId);

    private native byte nativeTestSsTwr(String chipId);

    private native byte nativeStopRfTest(String chipId);
}
