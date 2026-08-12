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
package com.android.server.uwb.data;

import static android.hardware.uwb.fira_android.UwbVendorStatusCodes.STATUS_ERROR_CCC_LIFECYCLE;
import static android.hardware.uwb.fira_android.UwbVendorStatusCodes.STATUS_ERROR_CCC_SE_BUSY;
import static android.hardware.uwb.fira_android.UwbVendorStatusCodes.STATUS_REGULATION_UWB_OFF;

import android.hardware.uwb.fira_android.UwbVendorReasonCodes;
import android.uwb.LogicalLinkConnectionParams;
import android.uwb.LogicalLinkCreationParams;

import com.google.uwb.support.aliro.AliroParams;
import com.google.uwb.support.ccc.CccParams;
import com.google.uwb.support.fira.FiraParams;

public class UwbUciConstants {
    /**
     * Table 10:Device State Values
     */
    public static final byte DEVICE_STATE_OFF = 0x00; //NOT defined in the UCI spec
    public static final byte DEVICE_STATE_READY = 0x01;
    public static final byte DEVICE_STATE_ACTIVE = 0x02;
    /**
     * This is NOT defined in the UCI spec. It exists so that OEMs can trace initialization
     * failures from IUwbOemExtensionCallback#onDeviceStatusNotificationReceived.
     */
    public static final byte DEVICE_STATE_INIT_ERROR = (byte) 0xFE;
    public static final byte DEVICE_STATE_ERROR = (byte) 0xFF;

    public static final byte UWBS_RESET = 0x00;

    /**
     * Table 13: Control Messages to Initialize UWB session
     */
    public static final byte SESSION_TYPE_RANGING = FiraParams.SESSION_TYPE_RANGING;
    public static final byte SESSION_TYPE_DATA_TRANSFER =
            FiraParams.SESSION_TYPE_RANGING_AND_IN_BAND_DATA;
    public static final byte SESSION_TYPE_ALIRO = (byte) AliroParams.SESSION_TYPE_ALIRO;
    public static final byte SESSION_TYPE_CCC = (byte) CccParams.SESSION_TYPE_CCC;
    public static final byte SESSION_TYPE_HUS_PRIMARY_SESSION =
            (byte) FiraParams.SESSION_TYPE_HUS_PRIMARY_SESSION;
    public static final byte SESSION_TYPE_DEVICE_TEST_MODE =
            (byte) FiraParams.SESSION_TYPE_DEVICE_TEST_MODE;
    public static final byte SESSION_TYPE_RANGING_WITH_DATA_PHASE =
            (byte) FiraParams.SESSION_TYPE_RANGING_WITH_DATA_PHASE;
    public static final byte SESSION_TYPE_RANGING_AND_IN_BAND_DATA =
            (byte) FiraParams.SESSION_TYPE_RANGING_AND_IN_BAND_DATA;

    /**
     * Table 14: Control Messages to De-Initialize UWB session - SESSION_STATUS_NTF
     * RangingSession.State
     */
    public static final int UWB_SESSION_STATE_INIT = 0x00;
    public static final int UWB_SESSION_STATE_DEINIT = 0x01;
    public static final int UWB_SESSION_STATE_ACTIVE = 0x02;
    public static final int UWB_SESSION_STATE_IDLE = 0x03;
    public static final int UWB_SESSION_STATE_ERROR = 0xFF;

    /**
     * Table 16: state change with reason codes
     */
    public static final int REASON_STATE_CHANGE_WITH_SESSION_MANAGEMENT_COMMANDS = 0x00;
    /* Below reason codes shall be reported with SESSION_STATE_IDLE state only. */
    public static final int REASON_MAX_RANGING_ROUND_RETRY_COUNT_REACHED = 0x01;
    public static final int REASON_MAX_NUMBER_OF_MEASUREMENTS_REACHED = 0x02;
    public static final int REASON_SESSION_SUSPENDED_DUE_TO_INBAND_SIGNAL = 0x03;
    public static final int REASON_SESSION_RESUMED_DUE_TO_INBAND_SIGNAL = 0x04;
    public static final int REASON_SESSION_STOPPED_DUE_TO_INBAND_SIGNAL = 0X05;
    public static final int REASON_ERROR_INVALID_UL_TDOA_RANDOM_WINDOW = 0x1D;
    public static final int REASON_ERROR_SLOT_LENGTH_NOT_SUPPORTED = 0x20;
    public static final int REASON_ERROR_INSUFFICIENT_SLOTS_PER_RR = 0x21;
    public static final int REASON_ERROR_MAC_ADDRESS_MODE_NOT_SUPPORTED = 0x22;
    public static final int REASON_ERROR_INVALID_RANGING_INTERVAL = 0x23;
    public static final int REASON_ERROR_INVALID_STS_CONFIG = 0x24;
    public static final int REASON_ERROR_INVALID_RFRAME_CONFIG = 0x25;
    public static final int REASON_ERROR_HUS_NOT_ENOUGH_SLOTS = 0x26;
    public static final int REASON_ERROR_HUS_CFP_PHASE_TOO_SHORT = 0x27;
    public static final int REASON_ERROR_HUS_CAP_PHASE_TOO_SHORT = 0x28;
    public static final int REASON_ERROR_HUS_OTHERS = 0x29;
    public static final int REASON_ERROR_SESSION_KEY_NOT_FOUND = 0x2A;
    public static final int REASON_ERROR_SUB_SESSION_KEY_NOT_FOUND = 0x2B;
    public static final int REASON_SESSION_STOPPED_DUE_TO_MAX_STS_INDEX_VALUE = 0xA2;
    public static final int REASON_ERROR_UWB_INITIATION_TIME_EXPIRED =
            FiraParams.STATE_CHANGE_REASON_CODE_ERROR_UWB_INITIATION_TIME_EXPIRED;
    public static final int REASON_ERROR_HUS_INVALID_SLOT_DURATION =
            FiraParams.STATE_CHANGE_REASON_CODE_ERROR_HUS_INVALID_SLOT_DURATION;
    public static final int REASON_ERROR_STATUS_CMT3_SEGMENTATION_NOT_POSSIBLE =
            FiraParams.STATE_CHANGE_REASON_CODE_ERROR_STATUS_CMT3_SEGMENTATION_NOT_POSSIBLE;
    public static final int REASON_ERROR_HOPPING_NOT_ALLOWED_ON_REF_SESSION =
            FiraParams.STATE_CHANGE_REASON_CODE_ERROR_HOPPING_NOT_ALLOWED_ON_REF_SESSION;
    public static final int REASON_ERROR_BLOCK_STRIDING_NOT_ALLOWED_ON_REF_SESSION =
            FiraParams.STATE_CHANGE_REASON_CODE_ERROR_BLOCK_STRIDING_NOT_ALLOWED_ON_REF_SESSION;
    /* Vendor Specific reason codes */
    public static final int REASON_REGULATION_UWB_OFF =
            UwbVendorReasonCodes.REASON_REGULATION_UWB_OFF;

    /**
     * Table 27: Multicast list update status codes
     */
    /* Multicast update status codes */
    public static final int MULTICAST_LIST_UPDATE_STATUS_OK =
            FiraParams.MULTICAST_LIST_UPDATE_STATUS_OK;
    public static final int MULTICAST_LIST_UPDATE_STATUS_ERROR_FULL =
            FiraParams.MULTICAST_LIST_UPDATE_STATUS_ERROR_MULTICAST_LIST_FULL;
    public static final int MULTICAST_LIST_UPDATE_STATUS_ERROR_KEY_FETCH_FAIL =
            FiraParams.MULTICAST_LIST_UPDATE_STATUS_ERROR_KEY_FETCH_FAIL;
    public static final int MULTICAST_LIST_UPDATE_STATUS_ERROR_SUB_SESSION_ID_NOT_FOUND =
            FiraParams.MULTICAST_LIST_UPDATE_STATUS_ERROR_SUB_SESSION_ID_NOT_FOUND;
    public static final int MULTICAST_LIST_UPDATE_STATUS_ERROR_SUB_SESSION_KEY_NOT_FOUND =
            FiraParams.MULTICAST_LIST_UPDATE_STATUS_ERROR_SUB_SESSION_KEY_NOT_FOUND;
    public static final int MULTICAST_LIST_UPDATE_STATUS_ERROR_SUB_SESSION_KEY_NOT_APPLICABLE =
            FiraParams.MULTICAST_LIST_UPDATE_STATUS_ERROR_SUB_SESSION_KEY_NOT_APPLICABLE;
    public static final int MULTICAST_LIST_UPDATE_STATUS_ERROR_SESSION_KEY_NOT_FOUND =
            FiraParams.MULTICAST_LIST_UPDATE_STATUS_ERROR_SESSION_KEY_NOT_FOUND;
    public static final int MULTICAST_LIST_UPDATE_STATUS_ERROR_ADDRESS_NOT_FOUND =
            FiraParams.MULTICAST_LIST_UPDATE_STATUS_ERROR_ADDRESS_NOT_FOUND;
    public static final int MULTICAST_LIST_UPDATE_STATUS_ERROR_ADDRESS_ALREADY_PRESENT =
            FiraParams.MULTICAST_LIST_UPDATE_STATUS_ERROR_ADDRESS_ALREADY_PRESENT;
    /**
     * Table 29:APP Configuration Parameters IDs
     */
    public static final int DEVICE_TYPE_CONTROLEE = FiraParams.RANGING_DEVICE_TYPE_CONTROLEE;
    public static final int DEVICE_TYPE_CONTROLLER = FiraParams.RANGING_DEVICE_TYPE_CONTROLLER;

    public static final int CCC_DEVICE_TYPE_CONTROLLER = CccParams.CCC_DEVICE_TYPE_CONTROLLER;

    public static final int ROUND_USAGE_SS_TWR_DEFERRED_MODE =
            FiraParams.RANGING_ROUND_USAGE_SS_TWR_DEFERRED_MODE;
    public static final int ROUND_USAGE_DS_TWR_DEFERRED_MODE =
            FiraParams.RANGING_ROUND_USAGE_DS_TWR_DEFERRED_MODE;
    public static final int ROUND_USAGE_SS_TWR_NON_DEFERRED_MODE =
            FiraParams.RANGING_ROUND_USAGE_SS_TWR_NON_DEFERRED_MODE;
    public static final int ROUND_USAGE_DS_TWR_NON_DEFERRED_MODE =
            FiraParams.RANGING_ROUND_USAGE_DS_TWR_NON_DEFERRED_MODE;
    public static final int ROUND_USAGE_OWR_AOA_MEASUREMENT =
            FiraParams.RANGING_ROUND_USAGE_OWR_AOA_MEASUREMENT;

    public static final int MULTI_NODE_MODE_UNICAST = FiraParams.MULTI_NODE_MODE_UNICAST;
    public static final int MULTI_NODE_MODE_ONE_TO_MANY = FiraParams.MULTI_NODE_MODE_ONE_TO_MANY;
    public static final int MULTI_NODE_MODE_MANY_TO_MANY = FiraParams.MULTI_NODE_MODE_MANY_TO_MANY;

    public static final int INTERVAL_BASED_SCHEDULING = FiraParams.INTERVAL_BASED_SCHEDULING;
    public static final int BLOCK_BASED_SCHEDULING = FiraParams.BLOCK_BASED_SCHEDULING;

    public static final int CONTENTION_BASED_RANGING = FiraParams.CONTENTION_BASED_RANGING;
    public static final int TIME_SCHEDULED_RANGING = FiraParams.TIME_SCHEDULED_RANGING;
    public static final int HYBRID_SCHEDULED_RANGING = FiraParams.HYBRID_SCHEDULED_RANGING;

    public static final int CONSTRAINT_LENGTH_3 = FiraParams.CONSTRAINT_LENGTH_3;
    public static final int CONSTRAINT_LENGTH_7 = FiraParams.CONSTRAINT_LENGTH_7;

    public static final int CHANNEL_5 = FiraParams.UWB_CHANNEL_5;
    public static final int CHANNEL_6 = FiraParams.UWB_CHANNEL_6;
    public static final int CHANNEL_8 = FiraParams.UWB_CHANNEL_8;
    public static final int CHANNEL_9 = FiraParams.UWB_CHANNEL_9;
    public static final int CHANNEL_10 = FiraParams.UWB_CHANNEL_10;
    public static final int CHANNEL_12 = FiraParams.UWB_CHANNEL_12;
    public static final int CHANNEL_13 = FiraParams.UWB_CHANNEL_13;
    public static final int CHANNEL_14 = FiraParams.UWB_CHANNEL_14;

    public static final int MAC_FCS_TYPE_CRC_16 = FiraParams.MAC_FCS_TYPE_CRC_16;
    public static final int MAC_FCS_TYPE_CRC_32 = FiraParams.MAC_FCS_TYPE_CRC_32;

    public static final int AOA_RESULT_REQ_DISABLE = 0x00;
    public static final int AOA_RESULT_REQ_ENABLE = 0x01;

    public static final int RANGE_DATA_NTF_CONFIG_DISABLE =
            FiraParams.RANGE_DATA_NTF_CONFIG_DISABLE;
    public static final int RANGE_DATA_NTF_CONFIG_ENABLE = FiraParams.RANGE_DATA_NTF_CONFIG_ENABLE;
    public static final int RANGE_DATA_NTF_CONFIG_ENABLE_PROXIMITY =
            FiraParams.RANGE_DATA_NTF_CONFIG_ENABLE_PROXIMITY_LEVEL_TRIG;

    public static final int LINK_LAYER_MODE_BYPASS = FiraParams.LINK_LAYER_MODE_BYPASS;
    public static final int LINK_LAYER_MODE_LOGICAL_LINK = FiraParams.LINK_LAYER_MODE_LOGICAL_LINK;

    /**
     * Table 54: APP Configuration Parameter IDs
     */
    public static final int RANGING_DEVICE_ROLE_RESPONDER =
            FiraParams.RANGING_DEVICE_ROLE_RESPONDER;
    public static final int RANGING_DEVICE_ROLE_INITIATOR =
            FiraParams.RANGING_DEVICE_ROLE_INITIATOR;
    public static final int RANGING_DEVICE_ROLE_ADVERTISER =
            FiraParams.RANGING_DEVICE_ROLE_ADVERTISER;
    public static final int RANGING_DEVICE_ROLE_OBSERVER =
            FiraParams.RANGING_DEVICE_ROLE_OBSERVER;

    /**
     * Table 37: Ranging Data Notification
     */
    public static final byte RANGING_MEASUREMENT_TYPE_TWO_WAY = 0X01;
    public static final byte RANGING_MEASUREMENT_TYPE_DL_TDOA = 0x02;
    public static final byte RANGING_MEASUREMENT_TYPE_OWR_AOA = 0x03;
    public static final byte RANGING_MEASUREMENT_TYPE_DL_TDOA_V2 = 0x06;
    public static final int RANGING_MEASUREMENT_TYPE_UWB_4AB_NB_MMS = 255;

    public static final byte MAC_ADDRESSING_MODE_SHORT = 0x00;
    public static final byte MAC_ADDRESSING_MODE_EXTENDED = 0x01;

    /**
     * Table 32: Status Codes
     */
    /* Generic Status Codes */
    public static final int STATUS_CODE_OK = FiraParams.STATUS_CODE_OK;
    public static final int STATUS_CODE_REJECTED = FiraParams.STATUS_CODE_REJECTED;
    public static final int STATUS_CODE_FAILED = FiraParams.STATUS_CODE_FAILED;
    public static final int STATUS_CODE_SYNTAX_ERROR = FiraParams.STATUS_CODE_SYNTAX_ERROR;
    public static final int STATUS_CODE_INVALID_PARAM = FiraParams.STATUS_CODE_INVALID_PARAM;
    public static final int STATUS_CODE_INVALID_RANGE = FiraParams.STATUS_CODE_INVALID_RANGE;
    public static final int STATUS_CODE_INVALID_MESSAGE_SIZE =
            FiraParams.STATUS_CODE_INVALID_MESSAGE_SIZE;
    public static final int STATUS_CODE_UNKNOWN_GID = FiraParams.STATUS_CODE_UNKNOWN_GID;
    public static final int STATUS_CODE_UNKNOWN_OID = FiraParams.STATUS_CODE_UNKNOWN_OID;
    public static final int STATUS_CODE_READ_ONLY = FiraParams.STATUS_CODE_READ_ONLY;
    public static final int STATUS_CODE_COMMAND_RETRY = FiraParams.STATUS_CODE_COMMAND_RETRY;
    public static final int STATUS_CODE_UNKNOWN = FiraParams.STATUS_CODE_UNKNOWN;
    /* UWB Session Specific Status Codes */
    public static final int STATUS_CODE_ERROR_SESSION_NOT_EXIST =
            FiraParams.STATUS_CODE_ERROR_SESSION_NOT_EXIST;
    public static final int STATUS_CODE_ERROR_SESSION_DUPLICATE =
            FiraParams.STATUS_CODE_ERROR_SESSION_DUPLICATE;
    public static final int STATUS_CODE_ERROR_SESSION_ACTIVE =
            FiraParams.STATUS_CODE_ERROR_SESSION_ACTIVE;
    public static final int STATUS_CODE_ERROR_MAX_SESSIONS_EXCEEDED =
            FiraParams.STATUS_CODE_ERROR_MAX_SESSIONS_EXCEEDED;
    public static final int STATUS_CODE_ERROR_SESSION_NOT_CONFIGURED =
            FiraParams.STATUS_CODE_ERROR_SESSION_NOT_CONFIGURED;
    public static final int STATUS_CODE_ERROR_ACTIVE_SESSIONS_ONGOING =
            FiraParams.STATUS_CODE_ERROR_ACTIVE_SESSIONS_ONGOING;
    public static final int STATUS_CODE_ERROR_MULTICAST_LIST_FULL =
            FiraParams.STATUS_CODE_ERROR_MULTICAST_LIST_FULL;
    public static final int STATUS_CODE_ERROR_ADDRESS_NOT_FOUND =
            FiraParams.STATUS_CODE_ERROR_ADDRESS_NOT_FOUND;
    public static final int STATUS_CODE_ERROR_ADDRESS_ALREADY_PRESENT =
            FiraParams.STATUS_CODE_ERROR_ADDRESS_ALREADY_PRESENT;
    public static final int STATUS_CODE_OK_NEGATIVE_DISTANCE_REPORT =
            FiraParams.STATUS_CODE_OK_NEGATIVE_DISTANCE_REPORT;
    public static final int STATUS_CODE_ERROR_CMT3_SEGMENTATION_NOT_POSSIBLE =
            FiraParams.STATUS_CODE_ERROR_CMT3_SEGMENTATION_NOT_POSSIBLE;
    public static final int STATUS_CODE_ERROR_PHASE_DURATION_CHANGE_PROHIBITED =
            FiraParams.STATUS_CODE_ERROR_PHASE_DURATION_CHANGE_PROHIBITED;
    /* UWB Ranging Session Specific Status Codes */
    public static final int STATUS_CODE_RANGING_TX_FAILED =
            FiraParams.STATUS_CODE_RANGING_TX_FAILED;
    public static final int STATUS_CODE_RANGING_RX_TIMEOUT =
            FiraParams.STATUS_CODE_RANGING_RX_TIMEOUT;
    public static final int STATUS_CODE_RANGING_RX_PHY_DEC_FAILED =
            FiraParams.STATUS_CODE_RANGING_RX_PHY_DEC_FAILED;
    public static final int STATUS_CODE_RANGING_RX_PHY_TOA_FAILED =
            FiraParams.STATUS_CODE_RANGING_RX_PHY_TOA_FAILED;
    public static final int STATUS_CODE_RANGING_RX_PHY_STS_FAILED =
            FiraParams.STATUS_CODE_RANGING_RX_PHY_STS_FAILED;
    public static final int STATUS_CODE_RANGING_RX_MAC_DEC_FAILED =
            FiraParams.STATUS_CODE_RANGING_RX_MAC_DEC_FAILED;
    public static final int STATUS_CODE_RANGING_RX_MAC_IE_DEC_FAILED =
            FiraParams.STATUS_CODE_RANGING_RX_MAC_IE_DEC_FAILED;
    public static final int STATUS_CODE_RANGING_RX_MAC_IE_MISSING =
            FiraParams.STATUS_CODE_RANGING_RX_MAC_IE_MISSING;
    public static final int STATUS_CODE_ERROR_ROUND_INDEX_NOT_ACTIVATED =
            FiraParams.STATUS_CODE_ERROR_ROUND_INDEX_NOT_ACTIVATED;
    public static final int STATUS_CODE_ERROR_NUMBER_OF_ACTIVE_RANGING_ROUNDS_EXCEEDED =
            FiraParams.STATUS_CODE_ERROR_NUMBER_OF_ACTIVE_RANGING_ROUNDS_EXCEEDED;
    public static final int STATUS_CODE_ERROR_ROUND_INDEX_NOT_SET_AS_INITIATOR =
            FiraParams.STATUS_CODE_ERROR_ROUND_INDEX_NOT_SET_AS_INITIATOR;
    public static final int
                STATUS_CODE_ERROR_DL_TDOA_DEVICE_ADDRESS_NOT_MATCHING_IN_REPLY_TIME_LIST =
            FiraParams.STATUS_CODE_ERROR_DL_TDOA_DEVICE_ADDRESS_NOT_MATCHING_IN_REPLY_TIME_LIST;

    /* Vendor-dependent UCI status codes */
    public static final int STATUS_CODE_CCC_SE_BUSY = STATUS_ERROR_CCC_SE_BUSY;
    public static final int STATUS_CODE_CCC_LIFECYCLE = STATUS_ERROR_CCC_LIFECYCLE;
    public static final int STATUS_CODE_ANDROID_REGULATION_UWB_OFF = STATUS_REGULATION_UWB_OFF;

    /**
     * Table 36: Status codes in the DATA_TRANSFER_STATUS_NTF.
     */
    public static final int STATUS_CODE_DATA_TRANSFER_REPETITION_OK =
            FiraParams.STATUS_CODE_DATA_TRANSFER_NTF_REPETITION_OK;
    public static final int STATUS_CODE_DATA_TRANSFER_OK =
            FiraParams.STATUS_CODE_DATA_TRANSFER_NTF_OK;
    public static final int STATUS_CODE_DATA_TRANSFER_ERROR_DATA_TRANSFER =
            FiraParams.STATUS_CODE_DATA_TRANSFER_NTF_ERROR_DATA_TRANSFER;
    public static final int STATUS_CODE_DATA_TRANSFER_NTF_ERROR_NO_CREDIT_AVAILABLE =
            FiraParams.STATUS_CODE_DATA_TRANSFER_NTF_ERROR_NO_CREDIT_AVAILABLE;
    public static final int STATUS_CODE_DATA_TRANSFER_NTF_ERROR_REJECTED =
            FiraParams.STATUS_CODE_DATA_TRANSFER_NTF_ERROR_REJECTED;
    public static final int STATUS_CODE_DATA_TRANSFER_NTF_SESSION_TYPE_NOT_SUPPORTED =
            FiraParams.STATUS_CODE_DATA_TRANSFER_NTF_SESSION_TYPE_NOT_SUPPORTED;
    public static final int STATUS_CODE_DATA_TRANSFER_NTF_ERROR_DATA_TRANSFER_IS_ONGOING =
            FiraParams.STATUS_CODE_DATA_TRANSFER_NTF_ERROR_DATA_TRANSFER_IS_ONGOING;
    public static final int STATUS_CODE_DATA_TRANSFER_NTF_STATUS_INVALID_FORMAT =
            FiraParams.STATUS_CODE_DATA_TRANSFER_NTF_STATUS_INVALID_FORMAT;
    public static final int STATUS_CODE_DATA_TRANSFER_NTF_STATUS_INVALID_LL_CONNECT_ID =
            FiraParams.STATUS_CODE_DATA_TRANSFER_NTF_STATUS_INVALID_LL_CONNECT_ID;
    public static final int STATUS_CODE_DATA_TRANSFER_NTF_STATUS_SDU_SIZE_ERROR =
            FiraParams.STATUS_CODE_DATA_TRANSFER_NTF_STATUS_SDU_SIZE_ERROR;
    public static final int STATUS_CODE_DATA_TRANSFER_NTF_STATUS_ERROR_RANGING_ROUND_IS_SUSPENDED =
            FiraParams.STATUS_CODE_DATA_TRANSFER_NTF_STATUS_ERROR_RANGING_ROUND_IS_SUSPENDED;

    /**
     * Table 60: Status codes in the DATA_TRANSFER_PHASE_CONFIGURATION_NTF
     */
    public static final int STATUS_CODE_DATA_TRANSFER_PHASE_CONFIG_DTPCM_CONFIG_SUCCESS =
            FiraParams.STATUS_CODE_DATA_TRANSFER_PHASE_CONFIG_DTPCM_CONFIG_SUCCESS;
    public static final int STATUS_CODE_DATA_TRANSFER_PHASE_CONFIG_ERROR_DUPLICATE_SLOT_ASSIGNMENT =
            FiraParams.STATUS_CODE_DATA_TRANSFER_PHASE_CONFIG_ERROR_DUPLICATE_SLOT_ASSIGNMENT;
    public static final int STATUS_CODE_DATA_TRANSFER_PHASE_CONFIG_ERROR_DTPML_OVERSIZE =
            FiraParams.STATUS_CODE_DATA_TRANSFER_PHASE_CONFIG_ERROR_DTPML_OVERSIZE;
    public static final int STATUS_CODE_DATA_TRANSFER_PHASE_CONFIG_DTPML_REPETITION_DISABLED =
            FiraParams.STATUS_CODE_DATA_TRANSFER_PHASE_CONFIG_DTPML_REPETITION_DISABLED;

    /* UWB Device Extended Mac address length */
    public static final int UWB_DEVICE_SHORT_MAC_ADDRESS_LEN = 2;
    public static final int UWB_DEVICE_EXT_MAC_ADDRESS_LEN = 8;

    /* UWB Data Session Specific Status Codes */
    public static final int STATUS_CODE_DATA_MAX_TX_APDU_SIZE_EXCEEDED = 0x30;
    public static final int STATUS_CODE_DATA_RX_CRC_ERROR = 0x31;

    /* UWB STS Mode Codes */
    public static final int STS_MODE_STATIC = 0x00;
    public static final int STS_MODE_DYNAMIC = 0x01;

    /**
     * FiRa Major versions
     */
    public static final int FIRA_VERSION_MAJOR_1 = 1;
    public static final int FIRA_VERSION_MAJOR_2 = 2;

    /**
     * Link layer mode
     */
    public static final byte LINK_LAYER_MODE_CONNECTIONLESS_NON_SECURE =
            (byte) LogicalLinkCreationParams.LINK_LAYER_MODE_CONNECTIONLESS_NON_SECURE;
    public static final byte LINK_LAYER_MODE_CONNECTIONLESS_SECURE =
            (byte) LogicalLinkCreationParams.LINK_LAYER_MODE_CONNECTIONLESS_SECURE;
    public static final byte LINK_LAYER_MODE_CONNECTION_ORIENTED_NON_SECURE =
            (byte) LogicalLinkCreationParams.LINK_LAYER_MODE_CONNECTION_ORIENTED_NON_SECURE;
    public static final byte LINK_LAYER_MODE_CONNECTION_ORIENTED_SECURE =
            (byte) LogicalLinkCreationParams.LINK_LAYER_MODE_CONNECTION_ORIENTED_SECURE;
    public static final byte LINK_LAYER_MODE_CONNECTIONLESS_UWBS_TO_UWBS =
            (byte) LogicalLinkCreationParams.LINK_LAYER_MODE_CONNECTIONLESS_UWBS_TO_UWBS;
    public static final byte LINK_LAYER_MODE_CONNECTION_ORIENTED_UWBS_UWBS =
            (byte) LogicalLinkCreationParams.LINK_LAYER_MODE_CONNECTION_ORIENTED_UWBS_UWBS;

    /**
     * Table 42: Status code of LOGICAL_LINK_CREATE_NTF
     */
    public static final int LOGICAL_LINK_STATUS_ACCEPTED = 0x00;
    public static final int LOGICAL_LINK_STATUS_REJECTED = 0x01;
    public static final int LOGICAL_LINK_STATUS_CONNECTION_ORIENTED_CONNECTED = 0x02;
    public static final int LOGICAL_LINK_STATUS_ERROR = 0x03;

    /**
     * Logical link status code
     */
    public static final int LOGICAL_LINK_STATUS_OK =
            LogicalLinkCreationParams.LOGICAL_LINK_STATUS_OK;
    public static final int LOGICAL_LINK_STATUS_FAILED =
            LogicalLinkCreationParams.LOGICAL_LINK_STATUS_FAILED;

    /**
     * Control fields for the logical link
     */
    public static final int CONTROL_FIELD_MAX_LL_SDU_SIZE =
            LogicalLinkConnectionParams.CONTROL_FIELD_MAX_LL_SDU_SIZE;
    public static final int CONTROL_FIELD_MAX_LL_PDU_SIZE =
            LogicalLinkConnectionParams.CONTROL_FIELD_MAX_LL_PDU_SIZE;
    public static final int CONTROL_FIELD_TRANSMIT_WINDOW_SIZE =
            LogicalLinkConnectionParams.CONTROL_FIELD_TRANSMIT_WINDOW_SIZE;
    public static final int CONTROL_FIELD_RECEIVE_WINDOW_SIZE =
            LogicalLinkConnectionParams.CONTROL_FIELD_RECEIVE_WINDOW_SIZE;
    public static final int CONTROL_FIELD_REPEAT_COUNT_MAX =
            LogicalLinkConnectionParams.CONTROL_FIELD_REPEAT_COUNT_MAX;
    public static final int CONTROL_FIELD_LINK_TIMEOUT =
            LogicalLinkConnectionParams.CONTROL_FIELD_LINK_TIMEOUT;
    public static final int CONTROL_FIELD_PORT =
            LogicalLinkConnectionParams.CONTROL_FIELD_PORT;
    public static final int CONTROL_FIELD_MAX_TRANSCEIVE_LL_SDU_SIZE =
            LogicalLinkConnectionParams.CONTROL_FIELD_MAX_TRANSCEIVE_LL_SDU_SIZE;

    /* Used by DATA_TRANSFER_PHASE_CONFIG and Hybrid config updates */
    public static final int SHORT_MAC_ADDRESS = 0;
}
