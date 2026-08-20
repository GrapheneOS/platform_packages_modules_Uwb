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

package com.android.server.uwb;

import static android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_BACKGROUND;
import static android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND;
import static android.uwb.UwbAddress.SHORT_ADDRESS_BYTE_LENGTH;

import static com.google.uwb.support.ccc.CccParams.CHAPS_PER_SLOT_3;
import static com.google.uwb.support.ccc.CccParams.HOPPING_CONFIG_MODE_ADAPTIVE;
import static com.google.uwb.support.ccc.CccParams.HOPPING_CONFIG_MODE_CONTINUOUS;
import static com.google.uwb.support.ccc.CccParams.HOPPING_SEQUENCE_AES;
import static com.google.uwb.support.ccc.CccParams.HOPPING_SEQUENCE_DEFAULT;
import static com.google.uwb.support.ccc.CccParams.PULSE_SHAPE_SYMMETRICAL_ROOT_RAISED_COSINE;
import static com.google.uwb.support.ccc.CccParams.SLOTS_PER_ROUND_6;
import static com.google.uwb.support.ccc.CccParams.UWB_CHANNEL_9;
import static com.google.uwb.support.fira.FiraParams.ANTENNA_MODE_DIRECTIONAL;
import static com.google.uwb.support.fira.FiraParams.ANTENNA_MODE_OMNI;
import static com.google.uwb.support.fira.FiraParams.ANTENNA_MODE_UNSET;
import static com.google.uwb.support.fira.FiraParams.AOA_RESULT_REQUEST_MODE_NO_AOA_REPORT;
import static com.google.uwb.support.fira.FiraParams.AOA_RESULT_REQUEST_MODE_REQ_AOA_RESULTS;
import static com.google.uwb.support.fira.FiraParams.AOA_RESULT_REQUEST_MODE_REQ_AOA_RESULTS_AZIMUTH_ONLY;
import static com.google.uwb.support.fira.FiraParams.AOA_RESULT_REQUEST_MODE_REQ_AOA_RESULTS_ELEVATION_ONLY;
import static com.google.uwb.support.fira.FiraParams.AOA_RESULT_REQUEST_MODE_REQ_AOA_RESULTS_INTERLEAVED;
import static com.google.uwb.support.fira.FiraParams.BPRF_PHR_DATA_RATE_6M81;
import static com.google.uwb.support.fira.FiraParams.BPRF_PHR_DATA_RATE_850K;
import static com.google.uwb.support.fira.FiraParams.CONTENTION_BASED_RANGING;
import static com.google.uwb.support.fira.FiraParams.HOPPING_MODE_DISABLE;
import static com.google.uwb.support.fira.FiraParams.MEASUREMENT_REPORT_PHASE_NOTSET;
import static com.google.uwb.support.fira.FiraParams.MEASUREMENT_REPORT_PHASE_SET;
import static com.google.uwb.support.fira.FiraParams.MIN_CAP_SIZE;
import static com.google.uwb.support.fira.FiraParams.MULTICAST_LIST_UPDATE_ACTION_ADD;
import static com.google.uwb.support.fira.FiraParams.MULTICAST_LIST_UPDATE_ACTION_DELETE;
import static com.google.uwb.support.fira.FiraParams.MULTI_NODE_MODE_MANY_TO_MANY;
import static com.google.uwb.support.fira.FiraParams.MULTI_NODE_MODE_ONE_TO_MANY;
import static com.google.uwb.support.fira.FiraParams.MULTI_NODE_MODE_UNICAST;
import static com.google.uwb.support.fira.FiraParams.PREAMBLE_DURATION_T64_SYMBOLS;
import static com.google.uwb.support.fira.FiraParams.PRF_MODE_BPRF;
import static com.google.uwb.support.fira.FiraParams.PRF_MODE_HPRF;
import static com.google.uwb.support.fira.FiraParams.PSDU_DATA_RATE_27M2;
import static com.google.uwb.support.fira.FiraParams.PSDU_DATA_RATE_31M2;
import static com.google.uwb.support.fira.FiraParams.PSDU_DATA_RATE_6M81;
import static com.google.uwb.support.fira.FiraParams.PSDU_DATA_RATE_7M80;
import static com.google.uwb.support.fira.FiraParams.RANGE_DATA_NTF_CONFIG_ENABLE_PROXIMITY_LEVEL_TRIG;
import static com.google.uwb.support.fira.FiraParams.RANGING_DEVICE_DT_TAG;
import static com.google.uwb.support.fira.FiraParams.RANGING_DEVICE_ROLE_INITIATOR;
import static com.google.uwb.support.fira.FiraParams.RANGING_DEVICE_ROLE_RESPONDER;
import static com.google.uwb.support.fira.FiraParams.RANGING_DEVICE_TYPE_CONTROLEE;
import static com.google.uwb.support.fira.FiraParams.RANGING_DEVICE_TYPE_CONTROLLER;
import static com.google.uwb.support.fira.FiraParams.RANGING_DEVICE_TYPE_DT_TAG;
import static com.google.uwb.support.fira.FiraParams.RANGING_ROUND_USAGE_ADS_TWR_NON_DEFERRED_MODE_CONTENTION_BASED;
import static com.google.uwb.support.fira.FiraParams.RANGING_ROUND_USAGE_DL_TDOA;
import static com.google.uwb.support.fira.FiraParams.RANGING_ROUND_USAGE_DS_TWR_DEFERRED_MODE;
import static com.google.uwb.support.fira.FiraParams.RANGING_ROUND_USAGE_DS_TWR_NON_DEFERRED_MODE;
import static com.google.uwb.support.fira.FiraParams.RANGING_ROUND_USAGE_ESS_TWR_NON_DEFERRED_MODE_CONTENTION_BASED;
import static com.google.uwb.support.fira.FiraParams.RANGING_ROUND_USAGE_SS_TWR_DEFERRED_MODE;
import static com.google.uwb.support.fira.FiraParams.RANGING_ROUND_USAGE_SS_TWR_NON_DEFERRED_MODE;
import static com.google.uwb.support.fira.FiraParams.RFRAME_CONFIG_SP1;
import static com.google.uwb.support.fira.FiraParams.RFRAME_CONFIG_SP3;
import static com.google.uwb.support.fira.FiraParams.SFD_ID_VALUE_2;
import static com.google.uwb.support.fira.FiraParams.STS_CONFIG_PROVISIONED;
import static com.google.uwb.support.fira.FiraParams.STS_CONFIG_STATIC;
import static com.google.uwb.support.radar.RadarParams.BITS_PER_SAMPLES_32;
import static com.google.uwb.support.radar.RadarParams.NUMBER_OF_BURSTS_DEFAULT;
import static com.google.uwb.support.radar.RadarParams.RADAR_DATA_TYPE_RADAR_SWEEP_SAMPLES;
import static com.google.uwb.support.radar.RadarParams.SAMPLES_PER_SWEEP_DEFAULT;
import static com.google.uwb.support.radar.RadarParams.SESSION_PRIORITY_DEFAULT;
import static com.google.uwb.support.radar.RadarParams.SWEEP_OFFSET_DEFAULT;

import static java.util.concurrent.TimeUnit.MILLISECONDS;

import android.annotation.NonNull;
import android.content.AttributionSource;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.os.Process;
import android.os.RemoteException;
import android.util.ArrayMap;
import android.util.Log;
import android.util.Pair;
import android.uwb.IUwbRangingCallbacks;
import android.uwb.IUwbVendorUciCallback;
import android.uwb.LogicalLinkConnectionRequest;
import android.uwb.LogicalLinkCreationParams;
import android.uwb.RangingReport;
import android.uwb.SessionHandle;
import android.uwb.UwbAddress;
import android.uwb.UwbManager;

import androidx.annotation.Nullable;

import com.android.internal.annotations.VisibleForTesting;
import com.android.modules.utils.BasicShellCommandHandler;
import com.android.server.uwb.data.UwbVendorUciResponse;
import com.android.server.uwb.jni.NativeUwbManager;
import com.android.server.uwb.util.ArrayUtils;
import com.android.uwb.flags.Flags;

import com.google.common.base.Ascii;
import com.google.common.io.BaseEncoding;
import com.google.uwb.support.aliro.AliroOpenRangingParams;
import com.google.uwb.support.aliro.AliroParams;
import com.google.uwb.support.aliro.AliroPulseShapeCombo;
import com.google.uwb.support.aliro.AliroStartRangingParams;
import com.google.uwb.support.base.Params;
import com.google.uwb.support.ccc.CccOpenRangingParams;
import com.google.uwb.support.ccc.CccParams;
import com.google.uwb.support.ccc.CccPulseShapeCombo;
import com.google.uwb.support.ccc.CccStartRangingParams;
import com.google.uwb.support.dltdoa.DlTDoARangingRoundsUpdate;
import com.google.uwb.support.fira.FiraHybridSessionControleeConfig;
import com.google.uwb.support.fira.FiraHybridSessionControllerConfig;
import com.google.uwb.support.fira.FiraOpenSessionParams;
import com.google.uwb.support.fira.FiraParams;
import com.google.uwb.support.fira.FiraRangingReconfigureParams;
import com.google.uwb.support.generic.GenericSpecificationParams;
import com.google.uwb.support.radar.RadarOpenSessionParams;

import java.io.PrintWriter;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Interprets and executes 'adb shell cmd uwb <command> [args]'.
 *
 * To add new commands:
 * - onCommand: Add a case "<command>" execute. Return a 0
 *   if command executed successfully.
 * - onHelp: add a description string.
 *
 * Permissions: currently root permission is required for some commands. Others will
 * enforce the corresponding API permissions.
 *
 * Usage:
 * $ adb shell cmd uwb <command> [args]
 *
 * Example: Contention-based ranging session (Controller)
 * $ adb shell cmd uwb start-contention-ranging-session \
 *     --session-id 305419896 --channel-number 9 --device-type controller \
 *     --round-usage ss-twr-non-deferred --slots-per-ranging-round 10 \
 *     --slot-duration-rstu 2400 --ranging-interval-ms 1000 \
 *     --preamble-code-index 12 --sts-iv 334455667788 --vendor-id 2211 \
 *     --device-address 258
 *
 * Example: Contention-based ranging session (Controlee)
 * $ adb shell cmd uwb start-contention-ranging-session \
 *     --session-id 305419896 --channel-number 9 --device-type controlee \
 *     --round-usage ss-twr-non-deferred --slots-per-ranging-round 10 \
 *     --slot-duration-rstu 2400 --ranging-interval-ms 1000 \
 *     --preamble-code-index 12 --sts-iv 334455667788 --vendor-id 2211 \
 *     --device-address 772
 *
 * Example: Hybrid UWB Session (Controller) with two secondary sessions
 * $ adb shell cmd uwb create-hus-primary-session \
 *     --session-id 12 --channel-number 9 --device-type controller \
 *     --slots-per-ranging-round 250 --slot-duration-rstu 2400 --ranging-interval-ms 1000 \
 *     --preamble-code-index 12 --device-address 258
 * $ adb shell cmd uwb create-hus-time-scheduled-session \
 *     --session-id 34 --channel-number 9 --device-type controller \
 *     --device-role initiator --round-usage ds-twr --slots-per-ranging-round 10 \
 *     --slot-duration-rstu 2400 --ranging-interval-ms 200 --preamble-code-index 12 \
 *     --sts-iv 334455667788 --vendor-id 2211 --device-address 772 \
 *     --dest-addresses 4884 --multi-node-mode one-to-many
 * $ adb shell cmd uwb create-hus-contention-based-session \
 *     --session-id 56 --channel-number 9 --device-type controller \
 *     --round-usage ss-twr-non-deferred --slots-per-ranging-round 10 \
 *     --slot-duration-rstu 2400 --ranging-interval-ms 100 \
 *     --preamble-code-index 12 --sts-iv 334455667788 --vendor-id 2211 \
 *     --device-address 1286
 * $ adb shell cmd uwb reconfigure-hus-controller-session 12 \
 *     --number-of-phases 2 --phase-list 34:1:100:772,56:101:200:1286
 * $ adb shell cmd uwb start-hus-ranging-session 12
 *
 * Example: Hybrid UWB Session (Controlee) with two secondary sessions
 * $ adb shell cmd uwb create-hus-primary-session \
 *     --session-id 12 --channel-number 9 --device-type controlee \
 *     --slots-per-ranging-round 250 --slot-duration-rstu 2400 --ranging-interval-ms 1000 \
 *     --preamble-code-index 12 --device-address 4370
 * $ adb shell cmd uwb create-hus-time-scheduled-session \
 *     --session-id 34 --channel-number 9 --device-type controlee \
 *     --device-role responder --round-usage ds-twr --slots-per-ranging-round 10 \
 *     --slot-duration-rstu 2400 --ranging-interval-ms 200 --preamble-code-index 12 \
 *     --sts-iv 334455667788 --vendor-id 2211 --device-address 4884 \
 *     --dest-addresses 772 --multi-node-mode one-to-many
 * $ adb shell cmd uwb create-hus-contention-based-session \
 *     --session-id 56 --channel-number 9 --device-type controlee \
 *     --round-usage ss-twr-non-deferred --slots-per-ranging-round 10 \
 *     --slot-duration-rstu 2400 --ranging-interval-ms 100 --preamble-code-index 12 \
 *     --sts-iv 334455667788 --vendor-id 2211 --device-address 5398
 * $ adb shell cmd uwb reconfigure-hus-controlee-session 12 \
 *     --number-of-phases 2 --phase-list 34,56
 * $ adb shell cmd uwb start-hus-ranging-session 12
 */
public class UwbShellCommand extends BasicShellCommandHandler {
    @VisibleForTesting
    public static String SHELL_PACKAGE_NAME = "com.android.shell";
    private static final long RANGE_CTL_TIMEOUT_MILLIS = 10_000;
    private static final int RSSI_FLAG = 1;
    private static final int AOA_FLAG = 1 << 1;
    private static final int CIR_FLAG = 1 << 2;
    private static final int SEGMENT_METRICS_FLAG = 1 << 5;
    private static final int CMD_TIMEOUT_MS = 10_000;

    // These don't require root access.
    // However, these do perform permission checks in the corresponding UwbService methods.
    private static final String[] NON_PRIVILEGED_COMMANDS = {
            "help",
            "status",
            "get-country-code",
            "get-log-mode",
            "enable-uwb",
            "disable-uwb",
            "enable-uwb-hw",
            "disable-uwb-hw",
            "simulate-app-state-change",
            "start-fira-ranging-session",
            "start-contention-ranging-session",
            "start-dl-tdoa-ranging-session",
            "start-ccc-ranging-session",
            "start-aliro-ranging-session",
            "start-radar-session",
            "reconfigure-fira-ranging-session",
            "update-dl-tdoa-ranging-rounds",
            "create-hus-primary-session",
            "reconfigure-hus-controller-session",
            "reconfigure-hus-controlee-session",
            "create-hus-time-scheduled-session",
            "create-hus-contention-based-session",
            "start-hus-ranging-session",
            "stop-hus-ranging-session",
            "destroy-hus-ranging-session",
            "get-ranging-session-reports",
            "get-all-ranging-session-reports",
            "stop-ranging-session",
            "stop-radar-session",
            "stop-all-ranging-sessions",
            "stop-all-radar-sessions",
            "get-specification-info",
            "enable-diagnostics-notification",
            "disable-diagnostics-notification",
            "take-bugreport",
            "get-device-config",
    };

    @VisibleForTesting
    public static final FiraOpenSessionParams.Builder DEFAULT_FIRA_OPEN_SESSION_PARAMS =
            new FiraOpenSessionParams.Builder()
                    .setProtocolVersion(FiraParams.PROTOCOL_VERSION_1_1)
                    .setSessionId(1)
                    .setSessionType(FiraParams.SESSION_TYPE_RANGING)
                    .setChannelNumber(9)
                    .setDeviceType(RANGING_DEVICE_TYPE_CONTROLLER)
                    .setDeviceRole(RANGING_DEVICE_ROLE_INITIATOR)
                    .setDeviceAddress(UwbAddress.fromBytes(new byte[] { 0x4, 0x6}))
                    .setDestAddressList(Arrays.asList(UwbAddress.fromBytes(new byte[] { 0x4, 0x6})))
                    .setMultiNodeMode(MULTI_NODE_MODE_UNICAST)
                    .setRangingRoundUsage(RANGING_ROUND_USAGE_DS_TWR_DEFERRED_MODE)
                    .setVendorId(new byte[]{0x8, 0x7})
                    .setStaticStsIV(new byte[]{0x1, 0x2, 0x3, 0x4, 0x5, 0x6});

    @VisibleForTesting
    public static final FiraOpenSessionParams.Builder DEFAULT_CONTENTION_OPEN_RANGING_PARAMS =
            new FiraOpenSessionParams.Builder()
                    // Static parameters for contention-based ranging
                    .setProtocolVersion(FiraParams.PROTOCOL_VERSION_2_0)
                    .setSessionType(FiraParams.SESSION_TYPE_RANGING)
                    .setScheduledMode(CONTENTION_BASED_RANGING)
                    .setMultiNodeMode(MULTI_NODE_MODE_ONE_TO_MANY)
                    .setRframeConfig(RFRAME_CONFIG_SP1) // shall use SP1 as the RFRAME Configuration
                    .setHasRangingControlPhase(true) // the RCP and RIP shall be merged into the RIP
                    // Dynamic parameters for contention-based ranging
                    .setSessionId(1)
                    .setChannelNumber(9)
                    .setDeviceType(RANGING_DEVICE_TYPE_CONTROLLER)
                    .setDeviceRole(RANGING_DEVICE_ROLE_INITIATOR)
                    .setDeviceAddress(UwbAddress.fromBytes(new byte[] {0x4, 0x6}))
                    .setRangingRoundUsage(
                            RANGING_ROUND_USAGE_ADS_TWR_NON_DEFERRED_MODE_CONTENTION_BASED)
                    .setMeasurementReportPhase(MEASUREMENT_REPORT_PHASE_SET)
                    .setVendorId(new byte[]{0x8, 0x7})
                    .setStaticStsIV(new byte[]{0x1, 0x2, 0x3, 0x4, 0x5, 0x6});

    @VisibleForTesting
    public static final FiraOpenSessionParams.Builder DEFAULT_DL_TDOA_OPEN_SESSION_PARAMS =
            new FiraOpenSessionParams.Builder()
                    // Static parameters for DT Tag
                    .setProtocolVersion(FiraParams.PROTOCOL_VERSION_2_0)
                    .setSessionType(FiraParams.SESSION_TYPE_RANGING)
                    .setDeviceType(RANGING_DEVICE_TYPE_DT_TAG)
                    .setDeviceRole(RANGING_DEVICE_DT_TAG)
                    .setMultiNodeMode(MULTI_NODE_MODE_ONE_TO_MANY)
                    .setRangingRoundUsage(RANGING_ROUND_USAGE_DL_TDOA)
                    .setRframeConfig(RFRAME_CONFIG_SP1)
                    // Dynamic parameters for DT Tag
                    .setSessionId(1)
                    .setSfdId(SFD_ID_VALUE_2)
                    .setDeviceAddress(UwbAddress.fromBytes(new byte[] {0x4, 0x6}))
                    .setVendorId(new byte[]{0x08, 0x07})
                    .setStaticStsIV(new byte[]{0x1, 0x2, 0x3, 0x4, 0x5, 0x6});

    @VisibleForTesting
    public static final DlTDoARangingRoundsUpdate.Builder DEFAULT_DL_TDOA_RANGING_ROUNDS_UPDATE =
            new DlTDoARangingRoundsUpdate.Builder()
                    .setSessionId(1)
                    .setNoOfRangingRounds(1)
                    .setRangingRoundIndexes(new byte[]{0});

    @VisibleForTesting
    public static final CccOpenRangingParams.Builder DEFAULT_CCC_OPEN_RANGING_PARAMS =
            new CccOpenRangingParams.Builder()
                    .setProtocolVersion(CccParams.PROTOCOL_VERSION_1_0)
                    .setUwbConfig(CccParams.UWB_CONFIG_0)
                    .setPulseShapeCombo(
                            new CccPulseShapeCombo(
                                    PULSE_SHAPE_SYMMETRICAL_ROOT_RAISED_COSINE,
                                    PULSE_SHAPE_SYMMETRICAL_ROOT_RAISED_COSINE))
                    .setSessionId(1)
                    .setRanMultiplier(4)
                    .setChannel(UWB_CHANNEL_9)
                    .setNumChapsPerSlot(CHAPS_PER_SLOT_3)
                    .setNumResponderNodes(1)
                    .setNumSlotsPerRound(SLOTS_PER_ROUND_6)
                    .setSyncCodeIndex(1)
                    .setHoppingConfigMode(HOPPING_MODE_DISABLE)
                    .setHoppingSequence(HOPPING_SEQUENCE_DEFAULT);

    @VisibleForTesting
    public static final AliroOpenRangingParams.Builder DEFAULT_ALIRO_OPEN_RANGING_PARAMS =
            new AliroOpenRangingParams.Builder()
                    .setProtocolVersion(AliroParams.PROTOCOL_VERSION_1_0)
                    .setUwbConfig(AliroParams.UWB_CONFIG_0)
                    .setPulseShapeCombo(
                            new AliroPulseShapeCombo(
                                    AliroParams.PULSE_SHAPE_PRECURSOR_FREE,
                                    AliroParams.PULSE_SHAPE_PRECURSOR_FREE))
                    .setSessionId(1)
                    .setRanMultiplier(4)
                    .setChannel(AliroParams.UWB_CHANNEL_9)
                    .setNumChapsPerSlot(AliroParams.CHAPS_PER_SLOT_3)
                    .setNumResponderNodes(1)
                    .setHoppingConfigMode(HOPPING_MODE_DISABLE)
                    .setHoppingSequence(AliroParams.HOPPING_SEQUENCE_DEFAULT)
                    .setNumSlotsPerRound(AliroParams.SLOTS_PER_ROUND_6)
                    .setSyncCodeIndex(9)
                    .setSessionKey(new byte[] {0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09,
                            0x0a, 0x0b, 0x0c, 0x0d, 0x0e, 0x0f, 0x10, 0x01, 0x02, 0x03, 0x04, 0x05,
                            0x06, 0x07, 0x08, 0x09, 0x0a, 0x0b, 0x0c, 0x0d, 0x0e, 0x0f, 0x10});

    @VisibleForTesting
    public static final RadarOpenSessionParams.Builder DEFAULT_RADAR_OPEN_SESSION_PARAMS =
            new RadarOpenSessionParams.Builder()
                    .setSessionId(3)
                        .setBurstPeriod(64)
                        .setSweepPeriod(4800)
                        .setSweepsPerBurst(16)
                        .setSamplesPerSweep(SAMPLES_PER_SWEEP_DEFAULT)
                        .setChannelNumber(FiraParams.UWB_CHANNEL_9)
                        .setSweepOffset(SWEEP_OFFSET_DEFAULT)
                        .setRframeConfig(RFRAME_CONFIG_SP3)
                        .setPreambleDuration(PREAMBLE_DURATION_T64_SYMBOLS)
                        .setPreambleCodeIndex(11)
                        .setSessionPriority(SESSION_PRIORITY_DEFAULT)
                        .setBitsPerSample(BITS_PER_SAMPLES_32)
                        .setPrfMode(PRF_MODE_BPRF)
                        .setNumberOfBursts(NUMBER_OF_BURSTS_DEFAULT)
                        .setRadarDataType(RADAR_DATA_TYPE_RADAR_SWEEP_SAMPLES);

    @VisibleForTesting
    public static final FiraOpenSessionParams.Builder DEFAULT_HUS_PRIMARY_OPEN_SESSION_PARAMS =
            new FiraOpenSessionParams.Builder()
                    // Static parameters for HUS primary session
                    .setProtocolVersion(FiraParams.PROTOCOL_VERSION_3_0)
                    .setSessionType(FiraParams.SESSION_TYPE_HUS_PRIMARY_SESSION)
                    .setRangingRoundUsage(FiraParams.RANGING_ROUND_USAGE_HYBRID_RANGING_MODE)
                    .setScheduledMode(FiraParams.HYBRID_SCHEDULED_RANGING)
                    .setStsConfig(FiraParams.STS_CONFIG_STATIC)
                    .setMultiNodeMode(FiraParams.MULTI_NODE_MODE_ONE_TO_MANY)
                    .setRangingTimeStruct(FiraParams.BLOCK_BASED_SCHEDULING)
                    // Dynamic parameters for HUS primary session
                    .setSessionId(1)
                    .setChannelNumber(9)
                    .setDeviceType(FiraParams.RANGING_DEVICE_TYPE_CONTROLLER)
                    .setDeviceRole(FiraParams.RANGING_DEVICE_ROLE_INITIATOR)
                    .setDeviceAddress(UwbAddress.fromBytes(new byte[] { 0x4, 0x6}));

    @VisibleForTesting
    public static final FiraOpenSessionParams.Builder DEFAULT_HUS_SCHEDULED_OPEN_SESSION_PARAMS =
            new FiraOpenSessionParams.Builder()
                    // Static parameters for HUS secondary time scheduled session
                    .setProtocolVersion(FiraParams.PROTOCOL_VERSION_3_0)
                    .setScheduledMode(FiraParams.TIME_SCHEDULED_RANGING)
                    .setRangingTimeStruct(FiraParams.BLOCK_BASED_SCHEDULING)
                    // Dynamic parameters for HUS secondary time scheduled session
                    .setSessionId(1)
                    .setChannelNumber(9)
                    .setDeviceType(FiraParams.RANGING_DEVICE_TYPE_CONTROLLER)
                    .setDeviceRole(FiraParams.RANGING_DEVICE_ROLE_INITIATOR)
                    .setDeviceAddress(UwbAddress.fromBytes(new byte[] { 0x4, 0x6}))
                    .setDestAddressList(Arrays.asList(UwbAddress.fromBytes(new byte[] { 0x4, 0x6})))
                    .setMultiNodeMode(FiraParams.MULTI_NODE_MODE_ONE_TO_MANY)
                    .setRangingRoundUsage(FiraParams.RANGING_ROUND_USAGE_DS_TWR_DEFERRED_MODE)
                    .setSessionType(FiraParams.SESSION_TYPE_RANGING_ONLY_PHASE)
                    .setRframeConfig(FiraParams.RFRAME_CONFIG_SP3)
                    .setVendorId(new byte[]{0x8, 0x7})
                    .setStaticStsIV(new byte[]{0x1, 0x2, 0x3, 0x4, 0x5, 0x6});

    @VisibleForTesting
    public static final FiraOpenSessionParams.Builder DEFAULT_HUS_CONTENTION_OPEN_RANGING_PARAMS =
            new FiraOpenSessionParams.Builder()
                    // Static parameters for contention-based ranging
                    .setProtocolVersion(FiraParams.PROTOCOL_VERSION_2_0)
                    .setScheduledMode(FiraParams.CONTENTION_BASED_RANGING)
                    .setMultiNodeMode(FiraParams.MULTI_NODE_MODE_ONE_TO_MANY)
                    .setRframeConfig(FiraParams.RFRAME_CONFIG_SP1)
                    .setHasRangingControlPhase(true)
                    // Dynamic parameters for contention-based ranging
                    .setSessionId(1)
                    .setChannelNumber(9)
                    .setDeviceType(FiraParams.RANGING_DEVICE_TYPE_CONTROLLER)
                    .setDeviceRole(FiraParams.RANGING_DEVICE_ROLE_INITIATOR)
                    .setSessionType(FiraParams.SESSION_TYPE_RANGING_ONLY_PHASE)
                    .setDeviceAddress(UwbAddress.fromBytes(new byte[] {0x4, 0x6}))
                    .setRangingRoundUsage(FiraParams
                            .RANGING_ROUND_USAGE_ADS_TWR_NON_DEFERRED_MODE_CONTENTION_BASED)
                    .setMeasurementReportPhase(FiraParams.MEASUREMENT_REPORT_PHASE_SET)
                    .setVendorId(new byte[]{0x8, 0x7})
                    .setStaticStsIV(new byte[]{0x1, 0x2, 0x3, 0x4, 0x5, 0x6});

    private static final Map<Integer, SessionInfo> sSessionIdToInfo = new ArrayMap<>();
    private static int sSessionHandleIdNext = 0;
    private static final Map<Integer, LinkedHashSet<Integer>> sSessionIdPrimaryToSecondary =
            new ArrayMap<>();

    private final UwbInjector mUwbInjector;
    private final UwbServiceImpl mUwbService;
    private final UwbServiceCore mUwbServiceCore;
    private final UwbCountryCode mUwbCountryCode;
    private final UciLogModeStore mUciLogModeStore;
    private final NativeUwbManager mNativeUwbManager;
    private final UwbDiagnostics mUwbDiagnostics;
    private final DeviceConfigFacade mDeviceConfig;
    private final Looper mLooper;
    private final Context mContext;

    UwbShellCommand(UwbInjector uwbInjector, UwbServiceImpl uwbService, Context context) {
        mUwbInjector = uwbInjector;
        mUwbService = uwbService;
        mContext = context;
        mUwbCountryCode = uwbInjector.getUwbCountryCode();
        mUciLogModeStore = uwbInjector.getUciLogModeStore();
        mNativeUwbManager = uwbInjector.getNativeUwbManager();
        mUwbServiceCore = uwbInjector.getUwbServiceCore();
        mUwbDiagnostics = uwbInjector.getUwbDiagnostics();
        mDeviceConfig = uwbInjector.getDeviceConfigFacade();
        mLooper = uwbInjector.getUwbServiceLooper();
    }

    private static String bundleToString(@Nullable PersistableBundle bundle) {
        if (bundle != null) {
            // Need to defuse any local bundles before printing. Use isEmpty() triggers unparcel.
            bundle.isEmpty();
            return bundle.toString();
        } else {
            return "null";
        }
    }

    private static final class UwbRangingCallbacks extends IUwbRangingCallbacks.Stub {
        private final SessionInfo mSessionInfo;
        private final PrintWriter mPw;
        private final CompletableFuture mRangingOpenedFuture;
        private final CompletableFuture mRangingStartedFuture;
        private final CompletableFuture mRangingStoppedFuture;
        private final CompletableFuture mRangingClosedFuture;
        private final CompletableFuture mRangingReconfiguredFuture;
        private final CompletableFuture mHusControllerReconfiguredFuture;
        private final CompletableFuture mHusControleeReconfiguredFuture;

        UwbRangingCallbacks(@NonNull SessionInfo sessionInfo, @NonNull PrintWriter pw,
                @NonNull CompletableFuture rangingOpenedFuture,
                @NonNull CompletableFuture rangingStartedFuture,
                @NonNull CompletableFuture rangingStoppedFuture,
                @NonNull CompletableFuture rangingClosedFuture,
                @NonNull CompletableFuture rangingReconfiguredFuture,
                @NonNull CompletableFuture husControllerReconfiguredFuture,
                @NonNull CompletableFuture husControleeReconfiguredFuture) {
            mSessionInfo = sessionInfo;
            mPw = pw;
            mRangingOpenedFuture = rangingOpenedFuture;
            mRangingStartedFuture = rangingStartedFuture;
            mRangingStoppedFuture = rangingStoppedFuture;
            mRangingClosedFuture = rangingClosedFuture;
            mRangingReconfiguredFuture = rangingReconfiguredFuture;
            mHusControllerReconfiguredFuture = husControllerReconfiguredFuture;
            mHusControleeReconfiguredFuture = husControleeReconfiguredFuture;
        }

        public void onRangingOpened(SessionHandle sessionHandle) {
            mPw.println("Ranging session opened");
            mRangingOpenedFuture.complete(true);
        }

        public void onRangingOpenFailed(SessionHandle sessionHandle, int reason,
                PersistableBundle params) {
            mPw.println("Ranging session open failed with reason: " + reason + " and params: "
                    + bundleToString(params));
            mRangingOpenedFuture.complete(false);
        }

        public void onRangingStarted(SessionHandle sessionHandle, PersistableBundle params) {
            mPw.println("Ranging session started with params: " + bundleToString(params));
            mRangingStartedFuture.complete(true);
        }

        public void onRangingStartFailed(SessionHandle sessionHandle, int reason,
                PersistableBundle params) {
            mPw.println("Ranging session start failed with reason: " + reason + " and params: "
                    + bundleToString(params));
            mRangingStartedFuture.complete(false);
        }

        public void onRangingReconfigured(SessionHandle sessionHandle, PersistableBundle params) {
            mPw.println("Ranging reconfigured with params: " + bundleToString(params));
            mRangingReconfiguredFuture.complete(true);
        }

        public void onRangingReconfigureFailed(SessionHandle sessionHandle, int reason,
                PersistableBundle params) {
            mPw.println("Ranging reconfigure failed with reason: " + reason + " and params: "
                    + bundleToString(params));
            mRangingReconfiguredFuture.complete(true);

        }

        public void onRangingStopped(SessionHandle sessionHandle, int reason,
                PersistableBundle params) {
            mPw.println("Ranging session stopped with reason: " + reason + " and params: "
                    + bundleToString(params));
            mRangingStoppedFuture.complete(true);
        }

        public void onRangingStopFailed(SessionHandle sessionHandle, int reason,
                PersistableBundle params) {
            mPw.println("Ranging session stop failed with reason: " + reason + " and params: "
                    + bundleToString(params));
            mRangingStoppedFuture.complete(false);
        }

        public void onRangingClosed(SessionHandle sessionHandle, int reason,
                PersistableBundle params) {
            mPw.println("Ranging session closed with reason: " + reason + " and params: "
                    + bundleToString(params));

            // clear session info
            sSessionIdToInfo.remove(mSessionInfo.sessionId);

            synchronized (sSessionIdPrimaryToSecondary) {
                // clear session id mapping from primary to secondary if it is a secondary session
                for (LinkedHashSet<Integer> secondarySessionIds :
                        sSessionIdPrimaryToSecondary.values()) {
                    secondarySessionIds.remove(mSessionInfo.sessionId);
                }

                // clear session id mapping from primary to secondary if it is a primary session
                sSessionIdPrimaryToSecondary.remove(mSessionInfo.sessionId);
            }

            mRangingClosedFuture.complete(true);
        }

        public void onRangingResult(SessionHandle sessionHandle, RangingReport rangingReport) {
            mPw.println("Ranging Result: " + rangingReport);
            mSessionInfo.addRangingReport(rangingReport);
        }

        public void onControleeAdded(SessionHandle sessionHandle, PersistableBundle params) {}

        public void onControleeAddFailed(SessionHandle sessionHandle, int reason,
                PersistableBundle params) {}

        public void onControleeRemoved(SessionHandle sessionHandle, PersistableBundle params) {}

        public void onControleeRemoveFailed(SessionHandle sessionHandle, int reason,
                PersistableBundle params) {}

        public void onRangingPaused(SessionHandle sessionHandle, PersistableBundle params) {}

        public void onRangingPauseFailed(SessionHandle sessionHandle, int reason,
                PersistableBundle params) {}

        public void onRangingResumed(SessionHandle sessionHandle, PersistableBundle params) {}

        public void onRangingResumeFailed(SessionHandle sessionHandle, int reason,
                PersistableBundle params) {}

        public void onDataSent(SessionHandle sessionHandle, UwbAddress uwbAddress,
                PersistableBundle params) {}

        public void onDataSendFailed(SessionHandle sessionHandle, UwbAddress uwbAddress, int reason,
                PersistableBundle params) {}

        public void onDataTransferPhaseConfigured(SessionHandle sessionHandle,
                  PersistableBundle params) {
        }

        public void onDataTransferPhaseConfigFailed(SessionHandle sessionHandle, int reason,
                PersistableBundle params) {}

        public void onDataReceived(SessionHandle sessionHandle, UwbAddress uwbAddress,
                PersistableBundle params, byte[] data) {}

        public void onDataReceiveFailed(SessionHandle sessionHandle, UwbAddress uwbAddress,
                int reason, PersistableBundle params) {}

        public void onControleeRoleChanged(SessionHandle sessionHandle, int deviceRole) {}

        public void onServiceDiscovered(SessionHandle sessionHandle, PersistableBundle params) {}

        public void onServiceConnected(SessionHandle sessionHandle, PersistableBundle params) {}

        public void onRangingRoundsUpdateDtTagStatus(SessionHandle sessionHandle,
                PersistableBundle params) {}

        public void onHybridSessionControllerConfigured(SessionHandle sessionHandle,
                PersistableBundle parameters) {
            mPw.println("Hybrid session controller configured with params: "
                    + bundleToString(parameters));
            mHusControllerReconfiguredFuture.complete(true);
        }

        public void onHybridSessionControllerConfigurationFailed(SessionHandle sessionHandle,
                int reason, PersistableBundle parameters) {
            mPw.println("Hybrid session controller configuration failed with reason: " + reason
                    + " and params: " + bundleToString(parameters));
            mHusControllerReconfiguredFuture.complete(false);
        }

        public void onHybridSessionControleeConfigured(SessionHandle sessionHandle,
                PersistableBundle parameters) {
            mPw.println("Hybrid session controlee configured with params: "
                    + bundleToString(parameters));
            mHusControleeReconfiguredFuture.complete(true);
        }

        public void onHybridSessionControleeConfigurationFailed(SessionHandle sessionHandle,
                int reason, PersistableBundle parameters) {
            mPw.println("Hybrid session controlee configuration failed with reason: " + reason
                    + " and params: " + bundleToString(parameters));
            mHusControleeReconfiguredFuture.complete(false);
        }

        public void onRfTestNotificationReceived(SessionHandle sessionHandle,
                PersistableBundle parameters) {}

        public void onLogicalLinkCreated(SessionHandle sessionHandle,
                LogicalLinkCreationParams params, int connectId) {}

        public void onLogicalLinkCreationFailed(SessionHandle sessionHandle,
                LogicalLinkCreationParams params, int status) {}

        public void onLogicalLinkClosed(SessionHandle sessionHandle, int connectId, int reason) {}

        public void onLogicalLinkClosureFailed(SessionHandle sessionHandle, int connectId,
                int status) {}

        public void onRemoteLogicalLinkRequested(SessionHandle sessionHandle,
                LogicalLinkConnectionRequest linkInfo) {}
    }

    private class SessionInfo {
        private static final int LAST_NUM_RANGING_REPORTS = 20;

        public final SessionHandle sessionHandle;
        public final int sessionId;
        public final Params openRangingParams;
        public final UwbRangingCallbacks uwbRangingCbs;
        public final boolean isRadarSession;
        public final ArrayDeque<RangingReport> lastRangingReports =
                new ArrayDeque<>(LAST_NUM_RANGING_REPORTS);

        public final CompletableFuture<Boolean> rangingOpenedFuture = new CompletableFuture<>();
        public final CompletableFuture<Boolean> rangingStartedFuture = new CompletableFuture<>();
        public final CompletableFuture<Boolean> rangingStoppedFuture = new CompletableFuture<>();
        public final CompletableFuture<Boolean> rangingClosedFuture = new CompletableFuture<>();
        public final CompletableFuture<Boolean> rangingReconfiguredFuture =
                new CompletableFuture<>();
        public final CompletableFuture<Boolean> husControllerReconfiguredFuture =
                new CompletableFuture<>();
        public final CompletableFuture<Boolean> husControleeReconfiguredFuture =
                new CompletableFuture<>();

        SessionInfo(int sessionId, SessionHandle sessionHandle, @NonNull Params openRangingParams,
                @NonNull PrintWriter pw, boolean isRadarSession) {
            this.sessionId = sessionId;
            this.sessionHandle = sessionHandle;
            this.openRangingParams = openRangingParams;
            this.isRadarSession = isRadarSession;
            uwbRangingCbs = new UwbRangingCallbacks(this, pw, rangingOpenedFuture,
                    rangingStartedFuture, rangingStoppedFuture, rangingClosedFuture,
                    rangingReconfiguredFuture, husControllerReconfiguredFuture,
                    husControleeReconfiguredFuture);
        }

        public void addRangingReport(@NonNull RangingReport rangingReport) {
            if (lastRangingReports.size() == LAST_NUM_RANGING_REPORTS) {
                lastRangingReports.remove();
            }
            lastRangingReports.add(rangingReport);
        }
    }

    private Pair<FiraOpenSessionParams, Boolean> buildFiraOpenSessionParams(
            GenericSpecificationParams specificationParams) {
        FiraOpenSessionParams.Builder builder =
                new FiraOpenSessionParams.Builder(DEFAULT_FIRA_OPEN_SESSION_PARAMS);
        boolean shouldBlockCall = false;
        boolean interleavingEnabled = false;
        boolean aoaResultReqEnabled = false;
        for (String option = getNextOption(); option != null; option = getNextOption()) {
            switch (option) {
                case "-b", "--blocking" -> shouldBlockCall = true;
                case "-i", "--session-id" ->
                        builder.setSessionId(Integer.parseInt(getNextArgRequired()));
                case "-c", "--channel-number" ->
                        builder.setChannelNumber(Integer.parseInt(getNextArgRequired()));
                case "-t", "--device-type" -> {
                    String type = getNextArgRequired();
                    switch (type) {
                        case "controller" -> builder.setDeviceType(RANGING_DEVICE_TYPE_CONTROLLER);
                        case "controlee" -> builder.setDeviceType(RANGING_DEVICE_TYPE_CONTROLEE);
                        default ->
                                throw new IllegalArgumentException("Unknown device type: " + type);
                    }
                }
                case "-r", "--device-role" -> {
                    String role = getNextArgRequired();
                    switch (role) {
                        case "initiator" -> builder.setDeviceRole(RANGING_DEVICE_ROLE_INITIATOR);
                        case "responder" -> builder.setDeviceRole(RANGING_DEVICE_ROLE_RESPONDER);
                        default ->
                                throw new IllegalArgumentException("Unknown device role: " + role);
                    }
                }
                case "-a", "--device-address" ->
                        builder.setDeviceAddress(
                                UwbAddress.fromBytes(
                                        ByteBuffer.allocate(SHORT_ADDRESS_BYTE_LENGTH)
                                                .putShort(Short.parseShort(getNextArgRequired()))
                                                .array()));
                case "-d", "--dest-addresses" -> {
                    String[] destAddressesString = getNextArgRequired().split(",");
                    List<UwbAddress> destAddresses = new ArrayList<>();
                    for (String destAddressString : destAddressesString) {
                        destAddresses.add(
                                UwbAddress.fromBytes(
                                        ByteBuffer.allocate(SHORT_ADDRESS_BYTE_LENGTH)
                                                .putShort(Short.parseShort(destAddressString))
                                                .array()));
                    }
                    builder.setDestAddressList(destAddresses);
                    builder.setMultiNodeMode(
                            destAddresses.size() > 1
                                    ? MULTI_NODE_MODE_ONE_TO_MANY
                                    : MULTI_NODE_MODE_UNICAST);
                }
                case "-m", "--multi-node-mode" -> {
                    String mode = getNextArgRequired();
                    switch (mode) {
                        case "unicast" -> builder.setMultiNodeMode(MULTI_NODE_MODE_UNICAST);
                        case "one-to-many" -> builder.setMultiNodeMode(MULTI_NODE_MODE_ONE_TO_MANY);
                        case "many-to-many" ->
                                builder.setMultiNodeMode(MULTI_NODE_MODE_MANY_TO_MANY);
                        default ->
                                throw new IllegalArgumentException(
                                        "Unknown multi-node-mode: " + mode);
                    }
                }
                case "-u", "--round-usage" -> {
                    String usage = getNextArgRequired();
                    switch (usage) {
                        case "ds-twr" ->
                                builder.setRangingRoundUsage(
                                        RANGING_ROUND_USAGE_DS_TWR_DEFERRED_MODE);
                        case "ss-twr" ->
                                builder.setRangingRoundUsage(
                                        RANGING_ROUND_USAGE_SS_TWR_DEFERRED_MODE);
                        case "ds-twr-non-deferred" ->
                                builder.setRangingRoundUsage(
                                        RANGING_ROUND_USAGE_DS_TWR_NON_DEFERRED_MODE);
                        case "ss-twr-non-deferred" ->
                                builder.setRangingRoundUsage(
                                        RANGING_ROUND_USAGE_SS_TWR_NON_DEFERRED_MODE);
                        default ->
                                throw new IllegalArgumentException("Unknown round usage: " + usage);
                    }
                }
                case "-l", "--ranging-interval-ms" ->
                        builder.setRangingIntervalMs(Integer.parseInt(getNextArgRequired()));
                case "-s", "--slots-per-ranging-round" ->
                        builder.setSlotsPerRangingRound(Integer.parseInt(getNextArgRequired()));
                case "-x", "--range-data-ntf-proximity" -> {
                    String[] rangeDataNtfProximityString = getNextArgRequired().split(",");
                    if (rangeDataNtfProximityString.length != 2) {
                        throw new IllegalArgumentException(
                                "Unexpected range data ntf proximity range:"
                                        + Arrays.toString(rangeDataNtfProximityString)
                                        + " expected to be <proximity-near-cm, proximity-far-cm>");
                    }
                    int rangeDataNtfProximityNearCm =
                            Integer.parseInt(rangeDataNtfProximityString[0]);
                    int rangeDataNtfProximityFarCm =
                            Integer.parseInt(rangeDataNtfProximityString[1]);
                    // Enable range data ntf while inside proximity range
                    builder.setRangeDataNtfConfig(
                            RANGE_DATA_NTF_CONFIG_ENABLE_PROXIMITY_LEVEL_TRIG);
                    builder.setRangeDataNtfProximityNear(rangeDataNtfProximityNearCm);
                    builder.setRangeDataNtfProximityFar(rangeDataNtfProximityFarCm);
                }
                case "-R", "--range-data-notification" -> {
                    // enable / disable range data NTFs
                    // range-data-notification
                    String range_data_ntf = getNextArgRequired();
                    switch (range_data_ntf) {
                        case "disabled" ->
                                builder.setRangeDataNtfConfig(
                                        FiraParams.RANGE_DATA_NTF_CONFIG_DISABLE);
                        case "enabled" ->
                                builder.setRangeDataNtfConfig(
                                        FiraParams.RANGE_DATA_NTF_CONFIG_ENABLE);
                        default ->
                                throw new IllegalArgumentException(
                                        "Unknown range data ntf setting: " + range_data_ntf);
                    }
                }
                case "-z", "--interleaving-ratio" -> {
                    String[] interleaveRatioString = getNextArgRequired().split(",");
                    if (interleaveRatioString.length != 3) {
                        throw new IllegalArgumentException(
                                "Unexpected interleaving ratio: "
                                        + Arrays.toString(interleaveRatioString)
                                        + " expected to be <numRange, numAoaAzimuth,"
                                        + " numAoaElevation>");
                    }
                    int numOfRangeMsrmts = Integer.parseInt(interleaveRatioString[0]);
                    int numOfAoaAzimuthMrmts = Integer.parseInt(interleaveRatioString[1]);
                    int numOfAoaElevationMrmts = Integer.parseInt(interleaveRatioString[2]);
                    // Set to interleaving mode
                    builder.setAoaResultRequest(
                            AOA_RESULT_REQUEST_MODE_REQ_AOA_RESULTS_INTERLEAVED);
                    builder.setMeasurementFocusRatio(
                            numOfRangeMsrmts, numOfAoaAzimuthMrmts, numOfAoaElevationMrmts);
                    interleavingEnabled = true;
                }
                case "-e", "--aoa-result-request" -> {
                    String aoaType = getNextArgRequired();
                    switch (aoaType) {
                        case "none" ->
                                builder.setAoaResultRequest(AOA_RESULT_REQUEST_MODE_NO_AOA_REPORT);
                        case "enabled" ->
                                builder.setAoaResultRequest(
                                        AOA_RESULT_REQUEST_MODE_REQ_AOA_RESULTS);
                        case "azimuth-only" ->
                                builder.setAoaResultRequest(
                                        AOA_RESULT_REQUEST_MODE_REQ_AOA_RESULTS_AZIMUTH_ONLY);
                        case "elevation-only" ->
                                builder.setAoaResultRequest(
                                        AOA_RESULT_REQUEST_MODE_REQ_AOA_RESULTS_ELEVATION_ONLY);
                        default ->
                                throw new IllegalArgumentException("Unknown aoa type: " + aoaType);
                    }
                    aoaResultReqEnabled = true;
                }
                case "-f", "--result-report-config" -> {
                    String[] resultReportConfigs = getNextArgRequired().split(",");
                    for (String resultReportConfig : resultReportConfigs) {
                        switch (resultReportConfig) {
                            case "tof" -> builder.setHasTimeOfFlightReport(true);
                            case "azimuth" -> builder.setHasAngleOfArrivalAzimuthReport(true);
                            case "elevation" -> builder.setHasAngleOfArrivalElevationReport(true);
                            case "aoa-fom" -> builder.setHasAngleOfArrivalFigureOfMeritReport(true);
                            default ->
                                    throw new IllegalArgumentException(
                                            "Unknown result report config: " + resultReportConfig);
                        }
                    }
                }
                case "-g", "--sts-iv" -> {
                    String staticSTSIV = getNextArgRequired();
                    if (staticSTSIV.length() == 12) {
                        builder.setStaticStsIV(
                                BaseEncoding.base16().decode(staticSTSIV.toUpperCase()));
                    } else {
                        throw new IllegalArgumentException("staticSTSIV expecting 6 bytes");
                    }
                }
                case "-v", "--vendor-id" -> {
                    String vendorId = getNextArgRequired();
                    if (vendorId.length() == 4) {
                        builder.setVendorId(BaseEncoding.base16().decode(vendorId.toUpperCase()));
                    } else {
                        throw new IllegalArgumentException("vendorId expecting 2 bytes");
                    }
                }
                case "-h", "--slot-duration-rstu" -> {
                    int slotDurationRstu = Integer.parseInt(getNextArgRequired());
                    builder.setSlotDurationRstu(slotDurationRstu);
                }
                case "-w", "--has-result-report-phase" -> {
                    boolean hasRangingResultReportMessage =
                            getNextArgRequiredTrueOrFalse("enabled", "disabled");
                    builder.setHasRangingResultReportMessage(hasRangingResultReportMessage);
                }
                case "-y", "--hopping-mode" -> {
                    boolean hoppingEnabled = getNextArgRequiredTrueOrFalse("enabled", "disabled");
                    builder.setHoppingMode(hoppingEnabled ? 1 : 0);
                }
                case "-p", "--preamble-code-index" -> {
                    int preambleCodeIndex = Integer.parseInt(getNextArgRequired());
                    builder.setPreambleCodeIndex(preambleCodeIndex);
                }
                case "-o", "--sts-config-type" -> {
                    String stsConfigType = getNextArgRequired();
                    switch (stsConfigType) {
                        case "static" -> builder.setStsConfig(STS_CONFIG_STATIC);
                        case "provisioned" -> builder.setStsConfig(STS_CONFIG_PROVISIONED);
                        default -> throw new IllegalArgumentException("unknown sts config type");
                    }
                }
                case "-n", "--session-key" -> {
                    String sessionKey = getNextArgRequired();
                    if (sessionKey.length() == 32 || sessionKey.length() == 64) {
                        builder.setSessionKey(BaseEncoding.base16().decode(sessionKey));
                    } else {
                        throw new IllegalArgumentException("sessionKey expecting 16 or 32 bytes");
                    }
                }
                case "-k", "--sub-session-key" -> {
                    String subSessionKey = getNextArgRequired();
                    if (subSessionKey.length() == 32 || subSessionKey.length() == 64) {
                        builder.setSubsessionKey(BaseEncoding.base16().decode(subSessionKey));
                    } else {
                        throw new IllegalArgumentException(
                                ("subSessionKey expecting 16 or 32 bytes"));
                    }
                }
                case "-j", "--error-streak-timeout-ms" -> {
                    int errorStreakTimeoutMs = Integer.parseInt(getNextArgRequired());
                    builder.setRangingErrorStreakTimeoutMs(errorStreakTimeoutMs);
                }
                case "-q", "--session-priority" -> {
                    int sessionPriority = Integer.parseInt(getNextArgRequired());
                    if (sessionPriority < 1 || sessionPriority > 100 || sessionPriority == 50) {
                        throw new IllegalArgumentException(
                                "sessionPriority expecting value between 1-49 or 51-100. 50 is "
                                        + "reserved for default and has no effect.");
                    }
                    builder.setSessionPriority(sessionPriority);
                }
                case "-P", "--prf-mode" -> {
                    String prfMode = getNextArgRequired();
                    switch (prfMode) {
                        case "bprf" -> builder.setPrfMode(PRF_MODE_BPRF);
                        case "hprf" -> builder.setPrfMode(PRF_MODE_HPRF);
                        default ->
                                throw new IllegalArgumentException("Wrong arguments for prmMode");
                    }
                }
                case "-D", "--psdu-data-rate" -> {
                    String psduDataRate = getNextArgRequired();
                    switch (psduDataRate) {
                        case "6m81" -> builder.setPsduDataRate(PSDU_DATA_RATE_6M81);
                        case "7m80" -> builder.setPsduDataRate(PSDU_DATA_RATE_7M80);
                        case "27m2" -> builder.setPsduDataRate(PSDU_DATA_RATE_27M2);
                        case "31m2" -> builder.setPsduDataRate(PSDU_DATA_RATE_31M2);
                        default ->
                                throw new IllegalArgumentException(
                                        "Wrong arguments for psduDataRate");
                    }
                }
                case "-B", "--bprf-phr-data-rate" -> {
                    String bprfPhrDataRate = getNextArgRequired();
                    switch (bprfPhrDataRate) {
                        case "850k" -> builder.setBprfPhrDataRate(BPRF_PHR_DATA_RATE_850K);
                        case "6m81" -> builder.setBprfPhrDataRate(BPRF_PHR_DATA_RATE_6M81);
                        default ->
                                throw new IllegalArgumentException(
                                        "Wrong arguments for bprfPhrDataRate");
                    }
                }
                case "-A", "--tx-adaptive-power" ->
                        builder.setIsTxAdaptivePayloadPowerEnabled(
                                getNextArgRequiredTrueOrFalse("enabled", "disabled"));
                case "-S", "--sfd-id" -> {
                    int sfd_id = Integer.parseInt(getNextArgRequired());
                    if (sfd_id < 0 || sfd_id > 4) {
                        throw new IllegalArgumentException("SFD_ID should be in range 0-4");
                    }
                    builder.setSfdId(sfd_id);
                }
                case "--is-key-rotation-enabled" -> {
                    boolean isKeyRotationEnabled =
                            getNextArgRequiredTrueOrFalse("enabled", "disabled");
                    builder.setIsKeyRotationEnabled(isKeyRotationEnabled);
                }
                case "--key-rotation-rate" -> {
                    int keyRotationRate = Integer.parseInt(getNextArgRequired());
                    builder.setKeyRotationRate(keyRotationRate);
                }
                case "--max-ranging-round-retries" -> {
                    int maxRangingRoundRetries = Integer.parseInt(getNextArgRequired());
                    builder.setMaxRangingRoundRetries(maxRangingRoundRetries);
                }
                case "--max-number-of-measurements" -> {
                    int maxNumberOfMeasurements = Integer.parseInt(getNextArgRequired());
                    builder.setMaxNumberOfMeasurements(maxNumberOfMeasurements);
                }
                case "--in-band-termination-attempt-count" -> {
                    int inBandTerminationAttemptCount = Integer.parseInt(getNextArgRequired());
                    builder.setInBandTerminationAttemptCount(inBandTerminationAttemptCount);
                }
                case "--antenna-mode" -> {
                    String antennaMode = getNextArgRequired();
                    switch (antennaMode) {
                        case "omni" -> builder.setAntennaMode((byte) ANTENNA_MODE_OMNI);
                        case "directional" ->
                                builder.setAntennaMode((byte) ANTENNA_MODE_DIRECTIONAL);
                        case "unset" -> builder.setAntennaMode((byte) ANTENNA_MODE_UNSET);
                        default -> builder.setAntennaMode((byte) Integer.parseInt(antennaMode));
                    }
                }
                case "--4ab-nb-mms-num-fragments" ->
                        builder.set4abNbMmsNumFragments(Integer.parseInt(getNextArgRequired()));
                case "--4ab-nb-mms-nb-channel" ->
                        builder.set4abNbMmsNbChannel(Integer.parseInt(getNextArgRequired()));
                case "--4ab-nb-mms-cca-mode" ->
                        builder.set4abNbMmsCcaMode(
                                getNextArgRequiredTrueOrFalse("enabled", "disabled"));
                case "--4ab-nb-mms-cca-duration" ->
                        builder.set4abNbMmsCcaDuration(Integer.parseInt(getNextArgRequired()));
                case "--4ab-nb-mms-ranging-mode" ->
                        builder.set4abNbMmsRangingMode(Integer.parseInt(getNextArgRequired()));
                case "--4ab-nb-mms-phy-parameter-set" ->
                        builder.set4abNbMmsPhyParameterSet(Integer.parseInt(getNextArgRequired()));
                case "--4ab-nb-mms-rp-slot-nb" ->
                        builder.set4abNbMmsRpSlotNb(Integer.parseInt(getNextArgRequired()));
                case "--4ab-nb-mms-rsf-code-idx" ->
                        builder.set4abNbMmsRsfCodeIdx(Integer.parseInt(getNextArgRequired()));
                case "--4ab-nb-mms-rsf-zeros" ->
                        builder.set4abNbMmsRsfZeros(Integer.parseInt(getNextArgRequired()));
                case "--4ab-nb-mms-msr" ->
                        builder.set4abNbMmsMsr(Integer.parseInt(getNextArgRequired()));
                case "--4ab-nb-mms-rif-length" ->
                        builder.set4abNbMmsRifLength(Integer.parseInt(getNextArgRequired()));
                case "--4ab-nb-mms-report-mode" ->
                        builder.set4abNbMmsReportMode(Integer.parseInt(getNextArgRequired()));
                case "--4ab-nb-mms-device-irk" ->
                        builder.set4abNbMmsDeviceIrk(
                                BaseEncoding.base16().decode(getNextArgRequired().toUpperCase()));
                case "--4ab-nb-mms-dst-irk" ->
                        builder.set4abNbMmsDstIrk(
                                BaseEncoding.base16().decode(getNextArgRequired().toUpperCase()));
                case "--4ab-nb-mms-dst-rpa-prand" ->
                        builder.set4abNbMmsDstRpaPrand(
                                BaseEncoding.base16().decode(getNextArgRequired().toUpperCase()));
                default -> throw new IllegalArgumentException("Unsupported option: " + option);
            }
        }
        if (aoaResultReqEnabled && interleavingEnabled) {
            throw new IllegalArgumentException(
                    "Both interleaving (-z) and aoa result req (-e) cannot be specified");
        }
        // Enable rssi reporting if device supports it.
        if (specificationParams.getFiraSpecificationParams().hasRssiReportingSupport()) {
            builder.setIsRssiReportingEnabled(true);
        }
        // TODO: Add remaining params if needed.
        return Pair.create(builder.build(), shouldBlockCall);
    }

    private void startFiraRangingSession(PrintWriter pw) throws Exception {
        GenericSpecificationParams specificationParams =
                mUwbServiceCore.getCachedSpecificationParams(mUwbService.getDefaultChipId());
        Pair<FiraOpenSessionParams, Boolean> firaOpenSessionParams =
                buildFiraOpenSessionParams(specificationParams);
        startRangingSession(
                firaOpenSessionParams.first, null, firaOpenSessionParams.first.getSessionId(),
                firaOpenSessionParams.second, pw);
    }

    private Pair<FiraOpenSessionParams, Boolean> buildContentionRangingOpenSessionParams() {
        boolean shouldBlockCall = false;
        FiraOpenSessionParams.Builder builder = DEFAULT_CONTENTION_OPEN_RANGING_PARAMS;
        Boolean hasMeasurementReportPhase = null;
        for (String option = getNextOption(); option != null; option = getNextOption()) {
            switch (option) {
                case "-b", "--blocking" -> shouldBlockCall = true;
                case "-i", "--session-id" ->
                        builder.setSessionId(Integer.parseInt(getNextArgRequired()));
                case "-c", "--channel-number" ->
                        builder.setChannelNumber(Integer.parseInt(getNextArgRequired()));
                case "-t", "--device-type" -> {
                    String type = getNextArgRequired();
                    // The Controller shall always assume the role of the Initiator and the
                    // Controlees shall always assume the role of the Responders.
                    switch (type) {
                        case "controller" -> {
                            builder.setDeviceType(RANGING_DEVICE_TYPE_CONTROLLER);
                            builder.setDeviceRole(RANGING_DEVICE_ROLE_INITIATOR);
                        }
                        case "controlee" -> {
                            builder.setDeviceType(RANGING_DEVICE_TYPE_CONTROLEE);
                            builder.setDeviceRole(RANGING_DEVICE_ROLE_RESPONDER);
                        }
                        default ->
                                throw new IllegalArgumentException("Unknown device type: " + type);
                    }
                }
                case "-u", "--round-usage" -> {
                    String usage = getNextArgRequired();
                    // default value for Measurement Report Phase:
                    // - MEASUREMENT_REPORT_PHASE_NOTSET for SS-TWR and eSS-TWR
                    // - MEASUREMENT_REPORT_PHASE_SET for DS-TWR and aDS-TWR
                    int defaultMeasurementReportPhase = MEASUREMENT_REPORT_PHASE_NOTSET;
                    switch (usage) {
                        case "ss-twr-non-deferred" -> {
                            builder.setRangingRoundUsage(
                                    RANGING_ROUND_USAGE_SS_TWR_NON_DEFERRED_MODE);
                            defaultMeasurementReportPhase = MEASUREMENT_REPORT_PHASE_NOTSET;
                        }
                        case "ds-twr-non-deferred" -> {
                            builder.setRangingRoundUsage(
                                    RANGING_ROUND_USAGE_DS_TWR_NON_DEFERRED_MODE);
                            defaultMeasurementReportPhase = MEASUREMENT_REPORT_PHASE_SET;
                        }
                        case "ess-twr-non-deferred" -> {
                            builder.setRangingRoundUsage(
                                    RANGING_ROUND_USAGE_ESS_TWR_NON_DEFERRED_MODE_CONTENTION_BASED);
                            defaultMeasurementReportPhase = MEASUREMENT_REPORT_PHASE_NOTSET;
                        }
                        case "ads-twr-non-deferred" -> {
                            builder.setRangingRoundUsage(
                                    RANGING_ROUND_USAGE_ADS_TWR_NON_DEFERRED_MODE_CONTENTION_BASED);
                            defaultMeasurementReportPhase = MEASUREMENT_REPORT_PHASE_SET;
                        }
                        default ->
                                throw new IllegalArgumentException("Unknown round usage: " + usage);
                    }
                    // set default value for Measurement Report Phase if
                    // "--has-measurement-report-phase" is not configured yet.
                    if (hasMeasurementReportPhase == null) {
                        builder.setMeasurementReportPhase(defaultMeasurementReportPhase);
                    }
                }
                case "-s", "--slots-per-ranging-round" -> {
                    int slotsPerRangingRound = Integer.parseInt(getNextArgRequired());
                    builder.setSlotsPerRangingRound(slotsPerRangingRound);
                    // Update CAP_SIZE_RANGE to be (slotsPerRangingRound - 1, MIN_CAP_SIZE)
                    builder.setCapSize(new byte[]{(byte) (slotsPerRangingRound - 1), MIN_CAP_SIZE});
                }
                case "-h", "--slot-duration-rstu" ->
                        builder.setSlotDurationRstu(Integer.parseInt(getNextArgRequired()));
                case "-l", "--ranging-interval-ms" ->
                        builder.setRangingIntervalMs(Integer.parseInt(getNextArgRequired()));
                case "-d", "--preamble-code-index" ->
                        builder.setPreambleCodeIndex(Integer.parseInt(getNextArgRequired()));
                case "-g", "--sts-iv" -> {
                    String staticSTSIV = getNextArgRequired();
                    if (staticSTSIV.length() == 12) {
                        builder.setStaticStsIV(
                                BaseEncoding.base16().decode(Ascii.toUpperCase(staticSTSIV)));
                    } else {
                        throw new IllegalArgumentException("staticSTSIV expecting 6 bytes");
                    }
                }
                case "-v", "--vendor-id" -> {
                    String vendorId = getNextArgRequired();
                    if (vendorId.length() == 4) {
                        builder.setVendorId(
                                BaseEncoding.base16().decode(Ascii.toUpperCase(vendorId)));
                    } else {
                        throw new IllegalArgumentException("vendorId expecting 2 bytes");
                    }
                }
                case "-a", "--device-address" ->
                        builder.setDeviceAddress(
                                UwbAddress.fromBytes(
                                        ByteBuffer.allocate(SHORT_ADDRESS_BYTE_LENGTH)
                                                .putShort(Short.parseShort(getNextArgRequired()))
                                                .array()));
                case "--has-measurement-report-phase" -> {
                    hasMeasurementReportPhase =
                            getNextArgRequiredTrueOrFalse("enabled", "disabled");
                    builder.setMeasurementReportPhase(hasMeasurementReportPhase
                            ? MEASUREMENT_REPORT_PHASE_SET : MEASUREMENT_REPORT_PHASE_NOTSET);
                }
                default -> throw new IllegalArgumentException("Unsupported option: " + option);
            }
        }
        return Pair.create(builder.build(), shouldBlockCall);
    }

    private void startContentionRangingSession(PrintWriter pw) throws Exception {
        Pair<FiraOpenSessionParams, Boolean> openSessionParams =
                buildContentionRangingOpenSessionParams();
        startRangingSession(
                openSessionParams.first, null, openSessionParams.first.getSessionId(),
                openSessionParams.second, pw);
    }

    private static class ShellDlTdoaOpenSessionParams {
        private boolean shouldBlockCall;
        private FiraOpenSessionParams openSessionParams;
        private DlTDoARangingRoundsUpdate updateRangingParams;
    }

    private ShellDlTdoaOpenSessionParams buildDlTdoaOpenSessionParams() {
        boolean shouldBlockCall = false;
        FiraOpenSessionParams.Builder openSessionBuilder = DEFAULT_DL_TDOA_OPEN_SESSION_PARAMS;
        DlTDoARangingRoundsUpdate.Builder updateRangingBuilder =
                DEFAULT_DL_TDOA_RANGING_ROUNDS_UPDATE;
        for (String option = getNextOption(); option != null; option = getNextOption()) {
            switch (option) {
                case "-b", "--blocking" -> shouldBlockCall = true;
                // Common parameters for FiraOpenSessionParams and DlTDoARangingRoundsUpdate
                case "-i", "--session-id" -> {
                    int sessionId = Integer.parseInt(getNextArgRequired());
                    openSessionBuilder.setSessionId(sessionId);
                    updateRangingBuilder.setSessionId(sessionId);
                }
                // FiraOpenSessionParams specific parameters
                case "-c", "--channel-number" ->
                        openSessionBuilder.setChannelNumber(Integer.parseInt(getNextArgRequired()));
                case "-s", "--slots-per-ranging-round" ->
                        openSessionBuilder.setSlotsPerRangingRound(
                                Integer.parseInt(getNextArgRequired()));
                case "-h", "--slot-duration-rstu" -> {
                    int slotDurationRstu = Integer.parseInt(getNextArgRequired());
                    openSessionBuilder.setSlotDurationRstu(slotDurationRstu);
                }
                case "-l", "--ranging-interval-ms" ->
                        openSessionBuilder.setRangingIntervalMs(
                                Integer.parseInt(getNextArgRequired()));
                case "-d", "--preamble-code-index" ->
                        openSessionBuilder.setPreambleCodeIndex(
                            Integer.parseInt(getNextArgRequired()));
                case "-g", "--sts-iv" -> {
                    String staticSTSIV = getNextArgRequired();
                    if (staticSTSIV.length() == 12) {
                        openSessionBuilder.setStaticStsIV(
                                BaseEncoding.base16().decode(Ascii.toUpperCase(staticSTSIV)));
                    } else {
                        throw new IllegalArgumentException("staticSTSIV expecting 6 bytes");
                    }
                }
                case "-v", "--vendor-id" -> {
                    String vendorId = getNextArgRequired();
                    if (vendorId.length() == 4) {
                        openSessionBuilder.setVendorId(
                                BaseEncoding.base16().decode(Ascii.toUpperCase(vendorId)));
                    } else {
                        throw new IllegalArgumentException("vendorId expecting 2 bytes");
                    }
                }
                case "-a", "--device-address" ->
                        openSessionBuilder.setDeviceAddress(
                                UwbAddress.fromBytes(
                                        ByteBuffer.allocate(SHORT_ADDRESS_BYTE_LENGTH)
                                                .putShort(Short.parseShort(getNextArgRequired()))
                                                .array()));
                case "--max-number-of-measurements" -> {
                    int maxNumberOfMeasurements = Integer.parseInt(getNextArgRequired());
                    openSessionBuilder.setMaxNumberOfMeasurements(maxNumberOfMeasurements);
                }
                case "--max-ranging-round-retries" -> {
                    int maxRangingRoundRetries = Integer.parseInt(getNextArgRequired());
                    openSessionBuilder.setMaxRangingRoundRetries(maxRangingRoundRetries);
                }
                case "-j", "--error-streak-timeout-ms" -> {
                    int errorStreakTimeoutMs = Integer.parseInt(getNextArgRequired());
                    openSessionBuilder.setRangingErrorStreakTimeoutMs(errorStreakTimeoutMs);
                }
                // DlTDoARangingRoundsUpdate specific parameters
                case "--number-of-ranging-rounds" -> {
                    int noOfRangingRounds = Integer.parseInt(getNextArgRequired());
                    updateRangingBuilder.setNoOfRangingRounds(noOfRangingRounds);
                }
                case "--ranging-round-indexes" -> {
                    int[] rangingRoundIndexesInts = Arrays.stream(getNextArgRequired().split(","))
                            .mapToInt(Integer::parseInt).toArray();
                    byte[] rangingRoundIndexes = new byte[rangingRoundIndexesInts.length];
                    for (int i = 0; i < rangingRoundIndexesInts.length; i++) {
                        rangingRoundIndexes[i] = (byte) rangingRoundIndexesInts[i];
                    }
                    updateRangingBuilder.setRangingRoundIndexes(rangingRoundIndexes);
                }
                default -> throw new IllegalArgumentException("Unsupported option: " + option);
            }
        }
        // TODO: Add remaining params if needed.

        ShellDlTdoaOpenSessionParams shellDlTdoaParams = new ShellDlTdoaOpenSessionParams();
        shellDlTdoaParams.shouldBlockCall = shouldBlockCall;
        shellDlTdoaParams.openSessionParams = openSessionBuilder.build();
        shellDlTdoaParams.updateRangingParams = updateRangingBuilder.build();
        return shellDlTdoaParams;
    }

    private void startDlTdoaRangingSession(PrintWriter pw) throws Exception {
        ShellDlTdoaOpenSessionParams shellDlTdoaParams = buildDlTdoaOpenSessionParams();
        startRangingSession(
                shellDlTdoaParams.openSessionParams, null,
                shellDlTdoaParams.openSessionParams.getSessionId(),
                shellDlTdoaParams.shouldBlockCall, pw);
        updateDlTdoaRangingRounds(shellDlTdoaParams.updateRangingParams, pw);
    }

    private Pair<CccOpenRangingParams, Boolean> buildCccOpenRangingParams() {
        CccOpenRangingParams.Builder builder =
                new CccOpenRangingParams.Builder(DEFAULT_CCC_OPEN_RANGING_PARAMS);
        boolean shouldBlockCall = false;
        for (String option = getNextOption(); option != null; option = getNextOption()) {
            switch (option) {
                case "-b", "--blocking" -> shouldBlockCall = true;
                case "-u", "--uwb-config" ->
                        builder.setUwbConfig(Integer.parseInt(getNextArgRequired()));
                case "-p", "--pulse-shape-combo" -> {
                    String[] pulseComboString = getNextArgRequired().split(",");
                    if (pulseComboString.length != 2) {
                        throw new IllegalArgumentException(
                                "Erroneous pulse combo: " + Arrays.toString(pulseComboString));
                    }
                    builder.setPulseShapeCombo(
                            new CccPulseShapeCombo(
                                    Integer.parseInt(pulseComboString[0]),
                                    Integer.parseInt(pulseComboString[1])));
                }
                case "-i", "--session-id" ->
                        builder.setSessionId(Integer.parseInt(getNextArgRequired()));
                case "-r", "--ran-multiplier" ->
                        builder.setRanMultiplier(Integer.parseInt(getNextArgRequired()));
                case "-c", "--channel" ->
                        builder.setChannel(Integer.parseInt(getNextArgRequired()));
                case "-m", "--num-chaps-per-slot" ->
                        builder.setNumChapsPerSlot(Integer.parseInt(getNextArgRequired()));
                case "-n", "--num-responder-nodes" ->
                        builder.setNumResponderNodes(Integer.parseInt(getNextArgRequired()));
                case "-o", "--num-slots-per-round" ->
                        builder.setNumSlotsPerRound(Integer.parseInt(getNextArgRequired()));
                case "-s", "--sync-code-index" ->
                        builder.setSyncCodeIndex(Integer.parseInt(getNextArgRequired()));
                case "-h", "--hopping-config-mode" -> {
                    String hoppingConfigMode = getNextArgRequired();
                    switch (hoppingConfigMode) {
                        case "none" -> builder.setHoppingConfigMode(HOPPING_MODE_DISABLE);
                        case "continuous" ->
                                builder.setHoppingConfigMode(HOPPING_CONFIG_MODE_CONTINUOUS);
                        case "adaptive" ->
                                builder.setHoppingConfigMode(HOPPING_CONFIG_MODE_ADAPTIVE);
                        default ->
                                throw new IllegalArgumentException(
                                        "Unknown hopping config mode: " + hoppingConfigMode);
                    }
                }
                case "-a", "--hopping-sequence" -> {
                    String hoppingSequence = getNextArgRequired();
                    switch (hoppingSequence) {
                        case "default" -> builder.setHoppingSequence(HOPPING_SEQUENCE_DEFAULT);
                        case "aes" -> builder.setHoppingSequence(HOPPING_SEQUENCE_AES);
                        default ->
                                throw new IllegalArgumentException(
                                        "Unknown hopping sequence: " + hoppingSequence);
                    }
                }
                case "-S", "--sts-index" -> {
                    Integer sts_index = Integer.parseInt(getNextArgRequired());
                    builder.setStsIndex(sts_index);
                }
                default -> throw new IllegalArgumentException("Unsupported option: " + option);
            }
        }
        // TODO: Add remaining params if needed.
        return Pair.create(builder.build(), shouldBlockCall);
    }

    private Pair<AliroOpenRangingParams, Boolean> buildAliroOpenRangingParams() {
        AliroOpenRangingParams.Builder builder =
                new AliroOpenRangingParams.Builder(DEFAULT_ALIRO_OPEN_RANGING_PARAMS);
        boolean shouldBlockCall = false;
        for (String option = getNextOption(); option != null; option = getNextOption()) {
            switch (option) {
                case "-b", "--blocking" -> shouldBlockCall = true;
                case "-u", "--uwb-config" ->
                        builder.setUwbConfig(Integer.parseInt(getNextArgRequired()));
                case "-p", "--pulse-shape-combo" -> {
                    String[] pulseComboString = getNextArgRequired().split(",");
                    if (pulseComboString.length != 2) {
                        throw new IllegalArgumentException(
                                "Erroneous pulse combo: " + Arrays.toString(pulseComboString));
                    }
                    builder.setPulseShapeCombo(
                            new AliroPulseShapeCombo(
                                    Integer.parseInt(pulseComboString[0]),
                                    Integer.parseInt(pulseComboString[1])));
                }
                case "-i", "--session-id" ->
                        builder.setSessionId(Integer.parseInt(getNextArgRequired()));
                case "-r", "--ran-multiplier" ->
                        builder.setRanMultiplier(Integer.parseInt(getNextArgRequired()));
                case "-c", "--channel" ->
                        builder.setChannel(Integer.parseInt(getNextArgRequired()));
                case "-m", "--num-chaps-per-slot" ->
                        builder.setNumChapsPerSlot(Integer.parseInt(getNextArgRequired()));
                case "-n", "--num-responder-nodes" ->
                        builder.setNumResponderNodes(Integer.parseInt(getNextArgRequired()));
                case "-o", "--num-slots-per-round" ->
                        builder.setNumSlotsPerRound(Integer.parseInt(getNextArgRequired()));
                case "-s", "--sync-code-index" ->
                        builder.setSyncCodeIndex(Integer.parseInt(getNextArgRequired()));
                case "-h", "--hopping-config-mode" -> {
                    String hoppingConfigMode = getNextArgRequired();
                    switch (hoppingConfigMode) {
                        case "none" -> builder.setHoppingConfigMode(HOPPING_MODE_DISABLE);
                        case "continuous" ->
                                builder.setHoppingConfigMode(HOPPING_CONFIG_MODE_CONTINUOUS);
                        case "adaptive" ->
                                builder.setHoppingConfigMode(HOPPING_CONFIG_MODE_ADAPTIVE);
                        default ->
                                throw new IllegalArgumentException(
                                        "Unknown hopping config mode: " + hoppingConfigMode);
                    }
                }
                case "-a", "--hopping-sequence" -> {
                    String hoppingSequence = getNextArgRequired();
                    switch (hoppingSequence) {
                        case "default" -> builder.setHoppingSequence(HOPPING_SEQUENCE_DEFAULT);
                        case "aes" -> builder.setHoppingSequence(HOPPING_SEQUENCE_AES);
                        default ->
                                throw new IllegalArgumentException(
                                        "Unknown hopping sequence: " + hoppingSequence);
                    }
                }
                case "-S", "--sts-index" -> {
                    Integer sts_index = Integer.parseInt(getNextArgRequired());
                    builder.setStsIndex(sts_index);
                }
                case "-k", "--session-key" -> {
                    String sessionKey = getNextArgRequired();
                    if (sessionKey.length() == 32 || sessionKey.length() == 64) {
                        builder.setSessionKey(BaseEncoding.base16().decode(sessionKey));
                    } else {
                        throw new IllegalArgumentException("sessionKey expecting 16 or 32 bytes");
                    }
                }

                default -> throw new IllegalArgumentException("Unsupported option: " + option);
            }
        }
        // TODO: Add remaining params if needed.
        return Pair.create(builder.build(), shouldBlockCall);
    }

    private void startCccRangingSession(PrintWriter pw) throws Exception {
        Pair<CccOpenRangingParams, Boolean> cccOpenRangingParamsAndBlocking =
                buildCccOpenRangingParams();
        CccOpenRangingParams cccOpenRangingParams = cccOpenRangingParamsAndBlocking.first;
        CccStartRangingParams cccStartRangingParams = new CccStartRangingParams.Builder()
                .setSessionId(cccOpenRangingParams.getSessionId())
                .setRanMultiplier(cccOpenRangingParams.getRanMultiplier())
                .setInitiationTimeMs(cccOpenRangingParams.getInitiationTimeMs())
                .build();
        startRangingSession(
                cccOpenRangingParams, cccStartRangingParams, cccOpenRangingParams.getSessionId(),
                cccOpenRangingParamsAndBlocking.second, pw);
    }

    private void startAliroRangingSession(PrintWriter pw) throws Exception {
        Pair<AliroOpenRangingParams, Boolean> aliroOpenRangingParamsAndBlocking =
                buildAliroOpenRangingParams();
        AliroOpenRangingParams aliroOpenRangingParams = aliroOpenRangingParamsAndBlocking.first;
        AliroStartRangingParams aliroStartRangingParams = new AliroStartRangingParams.Builder()
                .setSessionId(aliroOpenRangingParams.getSessionId())
                .setRanMultiplier(aliroOpenRangingParams.getRanMultiplier())
                .setInitiationTimeMs(aliroOpenRangingParams.getInitiationTimeMs())
                .build();
        startRangingSession(
                aliroOpenRangingParams,
                aliroStartRangingParams,
                aliroOpenRangingParams.getSessionId(),
                aliroOpenRangingParamsAndBlocking.second, pw);
    }

    private boolean openRanging(
            @NonNull Params openRangingSessionParams, int sessionId, PrintWriter pw)
                    throws RemoteException {
        if (sSessionIdToInfo.containsKey(sessionId)) {
            pw.println("Session with session ID: " + sessionId + " already exists."
                    + " Close that session before you open a new session");
            return false;
        }
        AttributionSource attributionSource = new AttributionSource.Builder(Process.SHELL_UID)
                .setPackageName(SHELL_PACKAGE_NAME)
                .build();
        SessionHandle sessionHandle =
                new SessionHandle(sSessionHandleIdNext++, attributionSource, Process.myPid());
        SessionInfo sessionInfo =
                new SessionInfo(sessionId, sessionHandle, openRangingSessionParams, pw, false);
        pw.println("UWBS timestamp : " + mUwbService.queryUwbsTimestampMicros());
        mUwbService.openRanging(
                attributionSource,
                sessionInfo.sessionHandle,
                sessionInfo.uwbRangingCbs,
                openRangingSessionParams.toBundle(),
                null);
        boolean openCompleted = false;
        try {
            openCompleted = sessionInfo.rangingOpenedFuture.get(
                    RANGE_CTL_TIMEOUT_MILLIS, MILLISECONDS);
        } catch (InterruptedException | CancellationException | TimeoutException
                | ExecutionException e) {
        }
        if (!openCompleted) {
            pw.println("Failed to open ranging session. Aborting!");
            return false;
        }
        pw.println("Ranging session opened with params: "
                + bundleToString(openRangingSessionParams.toBundle()));
        sSessionIdToInfo.put(sessionId, sessionInfo);
        return true;
    }

    private boolean startRanging(
            @NonNull Params startRangingSessionParams, int sessionId, PrintWriter pw)
            throws RemoteException {
        SessionInfo sessionInfo = sSessionIdToInfo.get(sessionId);
        if (sessionInfo == null) {
            pw.println("No existing session with session ID: " + sessionId + " found.");
            return false;
        }
        mUwbService.startRanging(
                sessionInfo.sessionHandle,
                startRangingSessionParams != null
                        ? startRangingSessionParams.toBundle()
                        : new PersistableBundle());
        boolean startCompleted = false;
        try {
            startCompleted = sessionInfo.rangingStartedFuture.get(
                    RANGE_CTL_TIMEOUT_MILLIS, MILLISECONDS);
        } catch (InterruptedException | CancellationException | TimeoutException
                | ExecutionException e) {
        }
        if (!startCompleted) {
            pw.println("Failed to start ranging session. Aborting!");
            return false;
        }
        pw.println("Ranging session started for sessionId: " + sessionId);
        return true;
    }

    private boolean stopRanging(int sessionId, PrintWriter pw) throws RemoteException {
        SessionInfo sessionInfo = sSessionIdToInfo.get(sessionId);
        if (sessionInfo == null) {
            pw.println("No existing session with session ID: " + sessionId + " found.");
            return false;
        }
        mUwbService.stopRanging(sessionInfo.sessionHandle);
        boolean stopCompleted = false;
        try {
            stopCompleted = sessionInfo.rangingStoppedFuture.get(
                    RANGE_CTL_TIMEOUT_MILLIS, MILLISECONDS);
        } catch (InterruptedException | CancellationException | TimeoutException
                | ExecutionException e) {
        }
        if (!stopCompleted) {
            pw.println("Failed to stop ranging session. Aborting!");
            return false;
        }
        pw.println("Ranging session stopped for sessionId: " + sessionId);
        return true;
    }

    private boolean closeRanging(int sessionId, PrintWriter pw) throws RemoteException {
        SessionInfo sessionInfo = sSessionIdToInfo.get(sessionId);
        if (sessionInfo == null) {
            pw.println("No existing session with session ID: " + sessionId + " found.");
            return false;
        }
        mUwbService.closeRanging(sessionInfo.sessionHandle);
        boolean closeCompleted = false;
        try {
            closeCompleted = sessionInfo.rangingClosedFuture.get(
                    RANGE_CTL_TIMEOUT_MILLIS, MILLISECONDS);
        } catch (InterruptedException | CancellationException | TimeoutException
                | ExecutionException e) {
        }
        if (!closeCompleted) {
            pw.println("Failed to close ranging session. Aborting!");
            return false;
        }
        pw.println("Ranging session closed for sessionId: " + sessionId);
        return true;
    }

    private void startRangingSession(@NonNull Params openRangingSessionParams,
            @Nullable Params startRangingSessionParams, int sessionId,
            boolean shouldBlockCall, @NonNull PrintWriter pw) throws Exception {
        if (!openRanging(openRangingSessionParams, sessionId, pw)) {
            return;
        }

        if (openRangingSessionParams instanceof FiraOpenSessionParams
                && ((FiraOpenSessionParams) openRangingSessionParams).getDeviceRole()
                == RANGING_DEVICE_DT_TAG) {
            DlTDoARangingRoundsUpdate rangingRounds = DEFAULT_DL_TDOA_RANGING_ROUNDS_UPDATE
                    .setSessionId(sessionId)
                    .build();
            boolean setRangingRounds = false;
            try {
                setRangingRounds = updateDlTdoaRangingRounds(rangingRounds, pw);
            } catch (CancellationException e) {
                Log.e(TAG, "Failed to set ranging rounds for DT tag", e);
            }
            if (!setRangingRounds) {
                pw.println("Failed to set ranging rounds for DT tag");
                return;
            }
        }

        if (!startRanging(startRangingSessionParams, sessionId, pw)) {
            return;
        }

        while (shouldBlockCall) {
            Thread.sleep(RANGE_CTL_TIMEOUT_MILLIS);
        }
    }

    private void stopRangingSession(PrintWriter pw) throws RemoteException {
        int sessionId = Integer.parseInt(getNextArgRequired());
        stopRangingSession(pw, sessionId);
    }

    private void stopRangingSession(PrintWriter pw, int sessionId) throws RemoteException {
        if (!stopRanging(sessionId, pw)) {
            return;
        }
        if (!closeRanging(sessionId, pw)) {
            return;
        }
    }

    private FiraRangingReconfigureParams buildFiraReconfigureParams() {
        FiraRangingReconfigureParams.Builder builder =
                new FiraRangingReconfigureParams.Builder();
        for (String option = getNextOption(); option != null; option = getNextOption()) {
            switch (option) {
                case "-a", "--action" -> {
                    String action = getNextArgRequired();
                    switch (action) {
                        case "add" -> builder.setAction(MULTICAST_LIST_UPDATE_ACTION_ADD);
                        case "delete" -> builder.setAction(MULTICAST_LIST_UPDATE_ACTION_DELETE);
                        default ->
                                throw new IllegalArgumentException("Unexpected action " + action);
                    }
                }
                case "-d", "--dest-addresses" -> {
                    String[] destAddressesString = getNextArgRequired().split(",");
                    List<UwbAddress> destAddresses = new ArrayList<>();
                    for (String destAddressString : destAddressesString) {
                        destAddresses.add(
                                UwbAddress.fromBytes(
                                        ByteBuffer.allocate(SHORT_ADDRESS_BYTE_LENGTH)
                                                .putShort(Short.parseShort(destAddressString))
                                                .array()));
                    }
                    builder.setAddressList(destAddresses.toArray(new UwbAddress[0]));
                }
                case "-s", "--sub-session-ids" -> {
                    String[] subSessionIdsString = getNextArgRequired().split(",");
                    List<Integer> subSessionIds = new ArrayList<>();
                    for (String subSessionIdString : subSessionIdsString) {
                        subSessionIds.add(Integer.parseInt(subSessionIdString));
                    }
                    builder.setSubSessionIdList(subSessionIds.stream().mapToInt(s -> s).toArray());
                }
                case "-b", "--block-stride-length" -> {
                    int blockStrideLength = Integer.parseInt(getNextArgRequired());
                    builder.setBlockStrideLength(blockStrideLength);
                }
                case "-c", "--range-data-ntf-config" -> {
                    int rangeDataNtfConfig = Integer.parseInt(getNextArgRequired());
                    builder.setRangeDataNtfConfig(rangeDataNtfConfig);
                }
                case "-n", "--range-data-proximity-near" -> {
                    int proximityNear = Integer.parseInt(getNextArgRequired());
                    builder.setRangeDataProximityNear(proximityNear);
                }
                case "-f", "--range-data-proximity-far" -> {
                    int proximityFar = Integer.parseInt(getNextArgRequired());
                    builder.setRangeDataProximityFar(proximityFar);
                }
                default -> throw new IllegalArgumentException("Unsupported option: " + option);
            }
        }
        // TODO: Add remaining params if needed.
        return builder.build();
    }

    private void reconfigureFiraRangingSession(PrintWriter pw) throws RemoteException {
        int sessionId = Integer.parseInt(getNextArgRequired());
        SessionInfo sessionInfo = sSessionIdToInfo.get(sessionId);
        if (sessionInfo == null) {
            pw.println("No active session with session ID: " + sessionId + " found");
            return;
        }
        FiraRangingReconfigureParams params = buildFiraReconfigureParams();

        mUwbService.reconfigureRanging(sessionInfo.sessionHandle, params.toBundle());
        boolean reconfigureCompleted = false;
        try {
            reconfigureCompleted = sessionInfo.rangingReconfiguredFuture.get(
                    RANGE_CTL_TIMEOUT_MILLIS, MILLISECONDS);
        } catch (InterruptedException | CancellationException | TimeoutException
                | ExecutionException e) {
        }
        if (!reconfigureCompleted) {
            pw.println("Failed to reconfigure ranging session. Aborting!");
            return;
        }
        pw.println("Ranging session reconfigured");
    }

    private DlTDoARangingRoundsUpdate buildDlTdoaRangingRoundsUpdate(int sessionId) {
        DlTDoARangingRoundsUpdate.Builder builder = DEFAULT_DL_TDOA_RANGING_ROUNDS_UPDATE;
        builder.setSessionId(sessionId);

        for (String option = getNextOption(); option != null; option = getNextOption()) {
            switch (option) {
                case "--number-of-ranging-rounds" -> {
                    int noOfRangingRounds = Integer.parseInt(getNextArgRequired());
                    builder.setNoOfRangingRounds(noOfRangingRounds);
                }
                case "--ranging-round-indexes" -> {
                    int[] rangingRoundIndexesInts = Arrays.stream(getNextArgRequired().split(","))
                            .mapToInt(Integer::parseInt).toArray();
                    byte[] rangingRoundIndexes = new byte[rangingRoundIndexesInts.length];
                    for (int i = 0; i < rangingRoundIndexesInts.length; i++) {
                        rangingRoundIndexes[i] = (byte) rangingRoundIndexesInts[i];
                    }
                    builder.setRangingRoundIndexes(rangingRoundIndexes);
                }
                default -> throw new IllegalArgumentException("Unsupported option: " + option);
            }
        }
        // TODO: Add remaining params if needed.

        return builder.build();
    }

    private boolean updateDlTdoaRangingRounds(DlTDoARangingRoundsUpdate rangingRounds,
            PrintWriter pw) throws RemoteException {
        int sessionId = (int) rangingRounds.getSessionId();
        SessionInfo sessionInfo = sSessionIdToInfo.get(sessionId);
        if (sessionInfo == null) {
            pw.println("No active session with session ID: " + sessionId + " found");
            return false;
        }

        mUwbService.updateRangingRoundsDtTag(sessionInfo.sessionHandle,
                rangingRounds.toBundle());
        boolean setRangingRounds = false;
        try {
            setRangingRounds = sessionInfo.rangingOpenedFuture.get(
                    RANGE_CTL_TIMEOUT_MILLIS, MILLISECONDS);
        } catch (InterruptedException | CancellationException | TimeoutException
                | ExecutionException e) {
            Log.e(TAG, "Failed to set ranging rounds for DT tag", e);
        }
        if (!setRangingRounds) {
            pw.println("Failed to set ranging rounds for DT tag");
            return false;
        }
        pw.println("Ranging rounds updated with params: "
                + bundleToString(rangingRounds.toBundle()));
        return true;
    }

    private void onCmdUpdateDlTdoaRangingRounds(PrintWriter pw) throws RemoteException {
        int sessionId = Integer.parseInt(getNextArgRequired());
        SessionInfo sessionInfo = sSessionIdToInfo.get(sessionId);
        if (sessionInfo == null) {
            pw.println("No active session with session ID: " + sessionId + " found");
            return;
        }
        DlTDoARangingRoundsUpdate rangingRounds = buildDlTdoaRangingRoundsUpdate(sessionId);
        updateDlTdoaRangingRounds(rangingRounds, pw);
    }

    private FiraOpenSessionParams buildHusPrimaryOpenSessionParams() {
        FiraOpenSessionParams.Builder builder = DEFAULT_HUS_PRIMARY_OPEN_SESSION_PARAMS;

        for (String option = getNextOption(); option != null; option = getNextOption()) {
            switch (option) {
                case "-i", "--session-id" ->
                        builder.setSessionId(Integer.parseInt(getNextArgRequired()));
                case "-c", "--channel-number" ->
                        builder.setChannelNumber(Integer.parseInt(getNextArgRequired()));
                case "-t", "--device-type" -> {
                    String type = getNextArgRequired();
                    // The Controller is the Initiator and the Controlee is the Responder.
                    switch (type) {
                        case "controller" -> {
                            builder.setDeviceType(RANGING_DEVICE_TYPE_CONTROLLER);
                            builder.setDeviceRole(RANGING_DEVICE_ROLE_INITIATOR);
                        }
                        case "controlee" -> {
                            builder.setDeviceType(RANGING_DEVICE_TYPE_CONTROLEE);
                            builder.setDeviceRole(RANGING_DEVICE_ROLE_RESPONDER);
                        }
                        default ->
                                throw new IllegalArgumentException("Unknown device type: " + type);
                    }
                }
                case "-s", "--slots-per-ranging-round" ->
                    builder.setSlotsPerRangingRound(Integer.parseInt(getNextArgRequired()));
                case "-h", "--slot-duration-rstu" ->
                        builder.setSlotDurationRstu(Integer.parseInt(getNextArgRequired()));
                case "-l", "--ranging-interval-ms" ->
                        builder.setRangingIntervalMs(Integer.parseInt(getNextArgRequired()));
                case "-p", "--preamble-code-index" ->
                        builder.setPreambleCodeIndex(Integer.parseInt(getNextArgRequired()));
                case "-a", "--device-address" ->
                        builder.setDeviceAddress(
                                UwbAddress.fromBytes(
                                        ByteBuffer.allocate(SHORT_ADDRESS_BYTE_LENGTH)
                                                .putShort(Short.parseShort(getNextArgRequired()))
                                                .array()));
                default -> throw new IllegalArgumentException("Unsupported option: " + option);
            }
        }
        return builder.build();
    }

    private void createHusPrimarySession(PrintWriter pw) throws RemoteException {
        FiraOpenSessionParams params = buildHusPrimaryOpenSessionParams();
        openRanging(params, params.getSessionId(), pw);
    }

    private static class HusSessionControllerPhaseParams {
        int sessionId;
        short startSlotIndex;
        short endSlotIndex;
        UwbAddress macAddress;
    }

    private static class HusSessionControllerConfigParams {
        FiraHybridSessionControllerConfig config =
                new FiraHybridSessionControllerConfig.Builder().build();
        List<Integer> secondarySessionIds = new ArrayList<>();
    }

    private HusSessionControllerConfigParams buildHusSessionControllerConfigParams(
            int numberOfPhases, List<HusSessionControllerPhaseParams> phaseParamsList) {
        FiraHybridSessionControllerConfig.Builder builder =
                new FiraHybridSessionControllerConfig.Builder();
        List<Integer> secondarySessionIds = new ArrayList<>();

        builder.setNumberOfPhases(numberOfPhases);
        for (HusSessionControllerPhaseParams phaseParams : phaseParamsList) {
            SessionInfo sessionInfo = sSessionIdToInfo.get(phaseParams.sessionId);
            if (sessionInfo == null) {
                throw new IllegalArgumentException("Session not found for session ID: "
                        + phaseParams.sessionId);
            }
            if (sessionInfo.openRangingParams == null ||
                    !(sessionInfo.openRangingParams instanceof FiraOpenSessionParams)) {
                throw new IllegalArgumentException("Open ranging params not found for session ID: "
                        + phaseParams.sessionId);
            }
            FiraOpenSessionParams openRangingParams =
                    (FiraOpenSessionParams) sessionInfo.openRangingParams;
            boolean isCap =
                    openRangingParams.getScheduledMode() == FiraParams.CONTENTION_BASED_RANGING;

            builder.addPhaseList(new FiraHybridSessionControllerConfig.FiraHybridSessionPhaseList(
                    phaseParams.sessionId,
                    phaseParams.startSlotIndex,
                    phaseParams.endSlotIndex,
                    isCap ? (byte) 0x02 : (byte) 0x00,
                    phaseParams.macAddress));
            secondarySessionIds.add(phaseParams.sessionId);
        }

        HusSessionControllerConfigParams params = new HusSessionControllerConfigParams();
        params.config = builder.build();
        params.secondarySessionIds = secondarySessionIds;
        return params;
    }

    private boolean reconfigureHusControllerSessionWithParams(
            int sessionId, HusSessionControllerConfigParams params, PrintWriter pw)
            throws RemoteException {
        SessionInfo sessionInfo = sSessionIdToInfo.get(sessionId);
        if (sessionInfo == null) {
            pw.println("No existing session with session ID: " + sessionId + " found."
                    + " Open a new session first.");
            return false;
        }

        mUwbService.setHybridSessionControllerConfiguration(
                sessionInfo.sessionHandle, params.config.toBundle());
        boolean setConfigCompleted = false;
        try {
            setConfigCompleted = sessionInfo.husControllerReconfiguredFuture.get(
                    RANGE_CTL_TIMEOUT_MILLIS, MILLISECONDS);
        } catch (InterruptedException | CancellationException | TimeoutException
                | ExecutionException e) {
        }
        if (!setConfigCompleted) {
            pw.println("Failed to reconfigure HUS controller ranging session. Aborting!");
            return false;
        }

        synchronized (sSessionIdPrimaryToSecondary) {
            sSessionIdPrimaryToSecondary.put(sessionId,
                    new LinkedHashSet<>(params.secondarySessionIds));
        }

        pw.println("HUS controller session reconfigured successfully for session ID: " + sessionId);
        return true;
    }

    private void reconfigureHusControllerSession(PrintWriter pw) throws RemoteException {
        int sessionId = Integer.parseInt(getNextArgRequired());
        SessionInfo sessionInfo = sSessionIdToInfo.get(sessionId);
        if (sessionInfo == null) {
            pw.println("No existing session with session ID: " + sessionId + " found");
            return;
        }

        int numberOfPhases = 0;
        List<HusSessionControllerPhaseParams> phaseParamsList = new ArrayList<>();

        for (String option = getNextOption(); option != null; option = getNextOption()) {
            switch (option) {
                case "--number-of-phases" -> {
                    numberOfPhases = Integer.parseInt(getNextArgRequired());
                }
                case "--phase-list" -> {
                    String phaseListStr = getNextArgRequired();
                    for (String phaseStr : phaseListStr.split(",")) {
                        String[] paramsListStr = phaseStr.split(":");
                        if (paramsListStr.length != 4) {
                            throw new IllegalArgumentException("Invalid phase configuration: "
                                    + phaseStr);
                        }
                        HusSessionControllerPhaseParams phaseParams =
                                new HusSessionControllerPhaseParams();
                        phaseParams.sessionId = Integer.parseInt(paramsListStr[0]);
                        phaseParams.startSlotIndex = (short) Integer.parseInt(paramsListStr[1]);
                        phaseParams.endSlotIndex = (short) Integer.parseInt(paramsListStr[2]);
                        phaseParams.macAddress = UwbAddress.fromBytes(
                                ByteBuffer.allocate(SHORT_ADDRESS_BYTE_LENGTH)
                                        .putShort(Short.parseShort(paramsListStr[3]))
                                        .array());
                        phaseParamsList.add(phaseParams);
                    }
                }
                default -> throw new IllegalArgumentException("Unsupported option: " + option);
            }
        }

        HusSessionControllerConfigParams params =
                buildHusSessionControllerConfigParams(numberOfPhases, phaseParamsList);
        reconfigureHusControllerSessionWithParams(sessionId, params, pw);
        pw.println("Reconfigured HUS controller session: " + sessionId);
    }

    private static class HusSessionControleeConfigParams {
        FiraHybridSessionControleeConfig config =
                new FiraHybridSessionControleeConfig.Builder().build();
        List<Integer> secondarySessionIds = new ArrayList<>();
    }

    private HusSessionControleeConfigParams buildHusSessionControleeConfigParams(
            int numberOfPhases, List<Integer> secondarySessionIds) {
        FiraHybridSessionControleeConfig.Builder builder =
                new FiraHybridSessionControleeConfig.Builder();
        builder.setNumberOfPhases(numberOfPhases);
        for (int sessionId : secondarySessionIds) {
            SessionInfo sessionInfo = sSessionIdToInfo.get(sessionId);
            if (sessionInfo == null) {
                throw new IllegalArgumentException("Session not found for session ID: "
                        + sessionId);
            }
            if (sessionInfo.openRangingParams == null ||
                    !(sessionInfo.openRangingParams instanceof FiraOpenSessionParams)) {
                throw new IllegalArgumentException("Open ranging params not found for session ID: "
                        + sessionId);
            }
            builder.addPhaseList(
                    new FiraHybridSessionControleeConfig.FiraHybridSessionPhaseList(sessionId));
        }

        HusSessionControleeConfigParams params = new HusSessionControleeConfigParams();
        params.config = builder.build();
        params.secondarySessionIds = secondarySessionIds;
        return params;
    }

    private boolean reconfigureHusControleeSessionWithParams(
            int sessionId, HusSessionControleeConfigParams params, PrintWriter pw)
            throws RemoteException {
        SessionInfo sessionInfo = sSessionIdToInfo.get(sessionId);
        if (sessionInfo == null) {
            pw.println("No existing session with session ID: " + sessionId + " found."
                    + " Open a new session first.");
            return false;
        }

        mUwbService.setHybridSessionControleeConfiguration(
                sessionInfo.sessionHandle, params.config.toBundle());
        boolean setConfigCompleted = false;
        try {
            setConfigCompleted = sessionInfo.husControleeReconfiguredFuture.get(
                    RANGE_CTL_TIMEOUT_MILLIS, MILLISECONDS);
        } catch (InterruptedException | CancellationException | TimeoutException
                | ExecutionException e) {
        }
        if (!setConfigCompleted) {
            pw.println("Failed to reconfigure HUS controlee ranging session. Aborting!");
            return false;
        }

        synchronized (sSessionIdPrimaryToSecondary) {
            sSessionIdPrimaryToSecondary.put(sessionId,
                    new LinkedHashSet<>(params.secondarySessionIds));
        }

        pw.println("HUS controlee session reconfigured successfully for session ID: " + sessionId);
        return true;
    }

    private void reconfigureHusControleeSession(PrintWriter pw) throws RemoteException {
        int sessionId = Integer.parseInt(getNextArgRequired());
        SessionInfo sessionInfo = sSessionIdToInfo.get(sessionId);
        if (sessionInfo == null) {
            pw.println("No existing session with session ID: " + sessionId + " found");
            return;
        }

        int numberOfPhases = 0;
        List<Integer> secondarySessionIds = new ArrayList<>();

        for (String option = getNextOption(); option != null; option = getNextOption()) {
            switch (option) {
                case "--number-of-phases" -> {
                    numberOfPhases = Integer.parseInt(getNextArgRequired());
                }
                case "--phase-list" -> {
                    String phaseListStr = getNextArgRequired();
                    for (String phaseStr : phaseListStr.split(",")) {
                        secondarySessionIds.add(Integer.parseInt(phaseStr));
                    }
                }
                default -> throw new IllegalArgumentException("Unsupported option: " + option);
            }
        }

        HusSessionControleeConfigParams params = buildHusSessionControleeConfigParams(
                numberOfPhases, secondarySessionIds);
        reconfigureHusControleeSessionWithParams(sessionId, params, pw);
        pw.println("Reconfigured HUS controlee session: " + sessionId);
    }

    private FiraOpenSessionParams buildHusTimeScheduledOpenSessionParams() {
        FiraOpenSessionParams.Builder builder = DEFAULT_HUS_SCHEDULED_OPEN_SESSION_PARAMS;
        for (String option = getNextOption(); option != null; option = getNextOption()) {
            switch (option) {
                case "-i", "--session-id" ->
                        builder.setSessionId(Integer.parseInt(getNextArgRequired()));
                case "-c", "--channel-number" ->
                        builder.setChannelNumber(Integer.parseInt(getNextArgRequired()));
                case "-t", "--device-type" -> {
                    String type = getNextArgRequired();
                    switch (type) {
                        case "controller" -> builder.setDeviceType(RANGING_DEVICE_TYPE_CONTROLLER);
                        case "controlee" -> builder.setDeviceType(RANGING_DEVICE_TYPE_CONTROLEE);
                        default ->
                                throw new IllegalArgumentException("Unknown device type: " + type);
                    }
                }
                case "-r", "--device-role" -> {
                    String role = getNextArgRequired();
                    switch (role) {
                        case "initiator" -> builder.setDeviceRole(RANGING_DEVICE_ROLE_INITIATOR);
                        case "responder" -> builder.setDeviceRole(RANGING_DEVICE_ROLE_RESPONDER);
                        default ->
                                throw new IllegalArgumentException("Unknown device role: " + role);
                    }
                }
                case "-u", "--round-usage" -> {
                    String usage = getNextArgRequired();
                    switch (usage) {
                        case "ds-twr" ->
                                builder.setRangingRoundUsage(
                                        RANGING_ROUND_USAGE_DS_TWR_DEFERRED_MODE);
                        case "ss-twr" ->
                                builder.setRangingRoundUsage(
                                        RANGING_ROUND_USAGE_SS_TWR_DEFERRED_MODE);
                        case "ds-twr-non-deferred" ->
                                builder.setRangingRoundUsage(
                                        RANGING_ROUND_USAGE_DS_TWR_NON_DEFERRED_MODE);
                        case "ss-twr-non-deferred" ->
                                builder.setRangingRoundUsage(
                                        RANGING_ROUND_USAGE_SS_TWR_NON_DEFERRED_MODE);
                        default ->
                                throw new IllegalArgumentException("Unknown round usage: " + usage);
                    }
                }
                case "-s", "--slots-per-ranging-round" ->
                        builder.setSlotsPerRangingRound(Integer.parseInt(getNextArgRequired()));
                case "-h", "--slot-duration-rstu" ->
                        builder.setSlotDurationRstu(Integer.parseInt(getNextArgRequired()));
                case "-l", "--ranging-interval-ms" ->
                        builder.setRangingIntervalMs(Integer.parseInt(getNextArgRequired()));
                case "-p", "--preamble-code-index" ->
                        builder.setPreambleCodeIndex(Integer.parseInt(getNextArgRequired()));
                case "-g", "--sts-iv" -> {
                    String staticSTSIV = getNextArgRequired();
                    if (staticSTSIV.length() == 12) {
                        builder.setStaticStsIV(
                                BaseEncoding.base16().decode(Ascii.toUpperCase(staticSTSIV)));
                    } else {
                        throw new IllegalArgumentException("staticSTSIV expecting 6 bytes");
                    }
                }
                case "-v", "--vendor-id" -> {
                    String vendorId = getNextArgRequired();
                    if (vendorId.length() == 4) {
                        builder.setVendorId(
                                BaseEncoding.base16().decode(Ascii.toUpperCase(vendorId)));
                    } else {
                        throw new IllegalArgumentException("vendorId expecting 2 bytes");
                    }
                }
                case "-a", "--device-address" ->
                        builder.setDeviceAddress(
                                UwbAddress.fromBytes(
                                        ByteBuffer.allocate(SHORT_ADDRESS_BYTE_LENGTH)
                                                .putShort(Short.parseShort(getNextArgRequired()))
                                                .array()));
                case "-d", "--dest-addresses" -> {
                    String[] destAddressesString = getNextArgRequired().split(",");
                    List<UwbAddress> destAddresses = new ArrayList<>();
                    for (String destAddressString : destAddressesString) {
                        destAddresses.add(
                                UwbAddress.fromBytes(
                                        ByteBuffer.allocate(SHORT_ADDRESS_BYTE_LENGTH)
                                                .putShort(Short.parseShort(destAddressString))
                                                .array()));
                    }
                    builder.setDestAddressList(destAddresses);
                }
                case "-m", "--multi-node-mode" -> {
                    String mode = getNextArgRequired();
                    switch (mode) {
                        case "unicast" -> builder.setMultiNodeMode(MULTI_NODE_MODE_UNICAST);
                        case "one-to-many" -> builder.setMultiNodeMode(MULTI_NODE_MODE_ONE_TO_MANY);
                        default ->
                                throw new IllegalArgumentException("Unknown multi-node-mode: "
                                        + mode);
                    }
                }
                case "--piggyback" -> {
                    boolean isPiggybackEnabled =
                            getNextArgRequiredTrueOrFalse("enabled", "disabled");
                    if (isPiggybackEnabled) {
                        builder.setSessionType(FiraParams.SESSION_TYPE_RANGING_WITH_DATA_PHASE);
                        builder.setRframeConfig(FiraParams.RFRAME_CONFIG_SP1);
                    } else {
                        builder.setSessionType(FiraParams.SESSION_TYPE_RANGING_ONLY_PHASE);
                        builder.setRframeConfig(FiraParams.RFRAME_CONFIG_SP3);
                    }
                }
                default -> throw new IllegalArgumentException("Unsupported option: " + option);
            }
        }
        return builder.build();
    }

    private void createHusTimeScheduledSession(PrintWriter pw) throws RemoteException {
        FiraOpenSessionParams params = buildHusTimeScheduledOpenSessionParams();
        openRanging(params, params.getSessionId(), pw);
    }

    private FiraOpenSessionParams buildHusContentionBasedOpenSessionParams() {
        FiraOpenSessionParams.Builder builder = DEFAULT_HUS_CONTENTION_OPEN_RANGING_PARAMS;
        for (String option = getNextOption(); option != null; option = getNextOption()) {
            switch (option) {
                case "-i", "--session-id" ->
                        builder.setSessionId(Integer.parseInt(getNextArgRequired()));
                case "-c", "--channel-number" ->
                        builder.setChannelNumber(Integer.parseInt(getNextArgRequired()));
                case "-t", "--device-type" -> {
                    String type = getNextArgRequired();
                    // The Controller shall always assume the role of the Initiator and the
                    // Controlees shall always assume the role of the Responders.
                    switch (type) {
                        case "controller" -> {
                            builder.setDeviceType(RANGING_DEVICE_TYPE_CONTROLLER);
                            builder.setDeviceRole(RANGING_DEVICE_ROLE_INITIATOR);
                        }
                        case "controlee" -> {
                            builder.setDeviceType(RANGING_DEVICE_TYPE_CONTROLEE);
                            builder.setDeviceRole(RANGING_DEVICE_ROLE_RESPONDER);
                        }
                        default ->
                                throw new IllegalArgumentException("Unknown device type: " + type);
                    }
                }
                case "-u", "--round-usage" -> {
                    String usage = getNextArgRequired();
                    // default value for Measurement Report Phase:
                    // - MEASUREMENT_REPORT_PHASE_NOTSET for SS-TWR and eSS-TWR
                    // - MEASUREMENT_REPORT_PHASE_SET for DS-TWR and aDS-TWR
                    switch (usage) {
                        case "ss-twr-non-deferred" -> {
                            builder.setRangingRoundUsage(
                                    RANGING_ROUND_USAGE_SS_TWR_NON_DEFERRED_MODE);
                            builder.setMeasurementReportPhase(MEASUREMENT_REPORT_PHASE_NOTSET);
                        }
                        case "ds-twr-non-deferred" -> {
                            builder.setRangingRoundUsage(
                                    RANGING_ROUND_USAGE_DS_TWR_NON_DEFERRED_MODE);
                            builder.setMeasurementReportPhase(MEASUREMENT_REPORT_PHASE_SET);
                        }
                        case "ess-twr-non-deferred" -> {
                            builder.setRangingRoundUsage(
                                    RANGING_ROUND_USAGE_ESS_TWR_NON_DEFERRED_MODE_CONTENTION_BASED);
                            builder.setMeasurementReportPhase(MEASUREMENT_REPORT_PHASE_NOTSET);
                        }
                        case "ads-twr-non-deferred" -> {
                            builder.setRangingRoundUsage(
                                    RANGING_ROUND_USAGE_ADS_TWR_NON_DEFERRED_MODE_CONTENTION_BASED);
                            builder.setMeasurementReportPhase(MEASUREMENT_REPORT_PHASE_SET);
                        }
                        default ->
                                throw new IllegalArgumentException("Unknown round usage: " + usage);
                    }
                }
                case "-s", "--slots-per-ranging-round" -> {
                    int slotsPerRangingRound = Integer.parseInt(getNextArgRequired());
                    builder.setSlotsPerRangingRound(slotsPerRangingRound);
                    // Update CAP_SIZE_RANGE to be (slotsPerRangingRound - 1, MIN_CAP_SIZE)
                    builder.setCapSize(new byte[]{(byte) (slotsPerRangingRound - 1), MIN_CAP_SIZE});
                }
                case "-h", "--slot-duration-rstu" ->
                        builder.setSlotDurationRstu(Integer.parseInt(getNextArgRequired()));
                case "-l", "--ranging-interval-ms" ->
                        builder.setRangingIntervalMs(Integer.parseInt(getNextArgRequired()));
                case "-p", "--preamble-code-index" ->
                        builder.setPreambleCodeIndex(Integer.parseInt(getNextArgRequired()));
                case "-g", "--sts-iv" -> {
                    String staticSTSIV = getNextArgRequired();
                    if (staticSTSIV.length() == 12) {
                        builder.setStaticStsIV(
                                BaseEncoding.base16().decode(Ascii.toUpperCase(staticSTSIV)));
                    } else {
                        throw new IllegalArgumentException("staticSTSIV expecting 6 bytes");
                    }
                }
                case "-v", "--vendor-id" -> {
                    String vendorId = getNextArgRequired();
                    if (vendorId.length() == 4) {
                        builder.setVendorId(
                                BaseEncoding.base16().decode(Ascii.toUpperCase(vendorId)));
                    } else {
                        throw new IllegalArgumentException("vendorId expecting 2 bytes");
                    }
                }
                case "-a", "--device-address" ->
                        builder.setDeviceAddress(
                                UwbAddress.fromBytes(
                                        ByteBuffer.allocate(SHORT_ADDRESS_BYTE_LENGTH)
                                                .putShort(Short.parseShort(getNextArgRequired()))
                                                .array()));
                case "--piggyback" -> {
                    boolean isPiggybackEnabled =
                            getNextArgRequiredTrueOrFalse("enabled", "disabled");
                    builder.setSessionType(isPiggybackEnabled
                            ? FiraParams.SESSION_TYPE_RANGING_WITH_DATA_PHASE
                            : FiraParams.SESSION_TYPE_RANGING_ONLY_PHASE);
                }
                default -> throw new IllegalArgumentException("Unsupported option: " + option);
            }
        }
        return builder.build();
    }

    private void createHusContentionBasedSession(PrintWriter pw) throws RemoteException {
        FiraOpenSessionParams params = buildHusContentionBasedOpenSessionParams();
        openRanging(params, params.getSessionId(), pw);
    }

    private void startHusRangingSession(PrintWriter pw) throws RemoteException {
        int sessionId = Integer.parseInt(getNextArgRequired());
        SessionInfo sessionInfo = sSessionIdToInfo.get(sessionId);
        if (sessionInfo == null) {
            pw.println("No existing session with session ID: " + sessionId + " found");
            return;
        }

        boolean applyToSecondarySessions = true;
        for (String option = getNextOption(); option != null; option = getNextOption()) {
            switch (option) {
                case "--apply-to-secondary-sessions" -> {
                    applyToSecondarySessions = getNextArgRequiredTrueOrFalse("enabled", "disabled");
                }
                default -> throw new IllegalArgumentException("Unsupported option: " + option);
            }
        }

        if (applyToSecondarySessions) {
            ArrayList<Integer> secondarySessionIds = new ArrayList<>();
            synchronized (sSessionIdPrimaryToSecondary) {
                if (sSessionIdPrimaryToSecondary.containsKey(sessionId)) {
                    secondarySessionIds.addAll(sSessionIdPrimaryToSecondary.get(sessionId));
                }
            }
            for (int secondarySessionId : secondarySessionIds) {
                startRanging(null, secondarySessionId, pw);
            }
        }
        startRanging(null, sessionId, pw);
    }

    private void stopHusRangingSession(PrintWriter pw) throws RemoteException {
        int sessionId = Integer.parseInt(getNextArgRequired());
        SessionInfo sessionInfo = sSessionIdToInfo.get(sessionId);
        if (sessionInfo == null) {
            pw.println("No existing session with session ID: " + sessionId + " found");
            return;
        }

        boolean applyToSecondarySessions = true;
        for (String option = getNextOption(); option != null; option = getNextOption()) {
            switch (option) {
                case "--apply-to-secondary-sessions" -> {
                    applyToSecondarySessions = getNextArgRequiredTrueOrFalse("enabled", "disabled");
                }
                default -> throw new IllegalArgumentException("Unsupported option: " + option);
            }
        }

        if (applyToSecondarySessions) {
            ArrayList<Integer> secondarySessionIds = new ArrayList<>();
            synchronized (sSessionIdPrimaryToSecondary) {
                if (sSessionIdPrimaryToSecondary.containsKey(sessionId)) {
                    secondarySessionIds.addAll(sSessionIdPrimaryToSecondary.get(sessionId));
                }
            }
            for (int secondarySessionId : secondarySessionIds) {
                stopRanging(secondarySessionId, pw);
            }
        }
        stopRanging(sessionId, pw);
    }

    private void destroyHusRangingSession(PrintWriter pw) throws RemoteException {
        int sessionId = Integer.parseInt(getNextArgRequired());
        SessionInfo sessionInfo = sSessionIdToInfo.get(sessionId);
        if (sessionInfo == null) {
            pw.println("No existing session with session ID: " + sessionId + " found");
            return;
        }

        boolean applyToSecondarySessions = true;
        for (String option = getNextOption(); option != null; option = getNextOption()) {
            switch (option) {
                case "--apply-to-secondary-sessions" -> {
                    applyToSecondarySessions = getNextArgRequiredTrueOrFalse("enabled", "disabled");
                }
                default -> throw new IllegalArgumentException("Unsupported option: " + option);
            }
        }

        if (applyToSecondarySessions) {
            ArrayList<Integer> secondarySessionIds = new ArrayList<>();
            synchronized (sSessionIdPrimaryToSecondary) {
                if (sSessionIdPrimaryToSecondary.containsKey(sessionId)) {
                    secondarySessionIds.addAll(sSessionIdPrimaryToSecondary.get(sessionId));
                }
            }
            for (int secondarySessionId : secondarySessionIds) {
                closeRanging(secondarySessionId, pw);
            }
        }
        closeRanging(sessionId, pw);
    }

    private int runTaskOnSingleThreadExecutor(FutureTask<Integer> task) {
        try {
            return mUwbInjector.runTaskOnSingleThreadExecutor(task, CMD_TIMEOUT_MS);
        } catch (TimeoutException | InterruptedException | ExecutionException e) {
            Log.e(TAG, "Failed to send command", e);
        }
        return -1;
    }

    private Pair<RadarOpenSessionParams, Boolean> buildRadarOpenSessionParams() {
        RadarOpenSessionParams.Builder builder =
                new RadarOpenSessionParams.Builder(DEFAULT_RADAR_OPEN_SESSION_PARAMS);
        boolean shouldBlockCall = false;

        for (String option = getNextOption(); option != null; option = getNextOption()) {
            switch (option) {
                case "-b", "--block" -> shouldBlockCall = true;
                case "-i", "--session-id" ->
                        builder.setSessionId(Integer.parseInt(getNextArgRequired()));
                case "-c", "--channel-number" ->
                        builder.setChannelNumber(Integer.parseInt(getNextArgRequired()));
                case "-f", "--burst-period" ->
                        builder.setBurstPeriod(Integer.parseInt(getNextArgRequired()));
                case "-s", "--sweep-period" ->
                        builder.setSweepPeriod(Integer.parseInt(getNextArgRequired()));
                case "-u", "--sweeps-per-burst" ->
                        builder.setSweepsPerBurst(Integer.parseInt(getNextArgRequired()));
                case "-e", "--samples-per-sweep" ->
                        builder.setSamplesPerSweep(Integer.parseInt(getNextArgRequired()));
                case "-o", "--sweep-offset" ->
                        builder.setSweepOffset(Integer.parseInt(getNextArgRequired()));
                case "-r", "--rframe-config" ->
                        builder.setRframeConfig(Integer.parseInt(getNextArgRequired()));
                case "-t", "--preamble-duration" ->
                        builder.setPreambleDuration(Integer.parseInt(getNextArgRequired()));
                case "-d", "--preamble-code-index" ->
                        builder.setPreambleCodeIndex(Integer.parseInt(getNextArgRequired()));
                case "-x", "--session-priority" ->
                        builder.setSessionPriority(Integer.parseInt(getNextArgRequired()));
                case "-p", "--bits-per-sample" ->
                        builder.setBitsPerSample(Integer.parseInt(getNextArgRequired()));
                case "-m", "--prf-mode" ->
                        builder.setPrfMode(Integer.parseInt(getNextArgRequired()));
                case "-n", "--number-of-bursts" ->
                        builder.setNumberOfBursts(Integer.parseInt(getNextArgRequired()));
                default -> throw new IllegalArgumentException("Unsupported option: " + option);
            }
        }
        return Pair.create(builder.build(), shouldBlockCall);
    }

    private void startRadarSession(PrintWriter pw) throws Exception {
        Pair<RadarOpenSessionParams, Boolean> radarOpenSessionParamsAndBlocking =
                buildRadarOpenSessionParams();
        RadarOpenSessionParams radarOpenSessionParams = radarOpenSessionParamsAndBlocking.first;
        int sessionId = radarOpenSessionParams.getSessionId();

        if (sSessionIdToInfo.containsKey(sessionId)) {
            pw.println("Session with session ID: " + sessionId
                    + " already ongoing. Stop that session before you start a new session");
            return;
        }
        AttributionSource attributionSource = new AttributionSource.Builder(Process.SHELL_UID)
                .setPackageName(SHELL_PACKAGE_NAME)
                .build();
        SessionHandle sessionHandle =
                new SessionHandle(sSessionHandleIdNext++, attributionSource, Process.myPid());
        SessionInfo sessionInfo =
                new SessionInfo(sessionId, sessionHandle, radarOpenSessionParams, pw, true);
        mUwbService.openRanging(
                attributionSource,
                sessionInfo.sessionHandle,
                sessionInfo.uwbRangingCbs,
                radarOpenSessionParams.toBundle(),
                null);
        boolean openCompleted = false;
        try {
            openCompleted = sessionInfo.rangingOpenedFuture.get(
                    RANGE_CTL_TIMEOUT_MILLIS, MILLISECONDS);
        } catch (InterruptedException | CancellationException | TimeoutException
                | ExecutionException e) {
        }
        if (!openCompleted) {
            pw.println("Failed to open radar session. Aborting!");
            return;
        }
        pw.println("Radar session opened with params: "
                + bundleToString(radarOpenSessionParams.toBundle()));

        mUwbService.startRanging(sessionInfo.sessionHandle, new PersistableBundle());
        boolean startCompleted = false;
        try {
            startCompleted = sessionInfo.rangingStartedFuture.get(
                    RANGE_CTL_TIMEOUT_MILLIS, MILLISECONDS);
        } catch (InterruptedException | CancellationException | TimeoutException
                | ExecutionException e) {
        }
        if (!startCompleted) {
            pw.println("Failed to start radar session. Aborting!");
            return;
        }
        pw.println("Radar session started for sessionId: " + sessionId);
        sSessionIdToInfo.put(sessionId, sessionInfo);
        while (radarOpenSessionParamsAndBlocking.second) {
            Thread.sleep(RANGE_CTL_TIMEOUT_MILLIS);
        }
    }

    @Override
    public int onCommand(String cmd) {
        // Treat no command as help command.
        if (cmd == null || cmd.equals("")) {
            cmd = "help";
        }
        // Explicit exclusion from root permission
        if (ArrayUtils.indexOf(NON_PRIVILEGED_COMMANDS, cmd) == -1) {
            final int uid = Binder.getCallingUid();
            if (uid != Process.ROOT_UID) {
                throw new SecurityException(
                        "Uid " + uid + " does not have access to " + cmd + " uwb command "
                                + "(or such command doesn't exist)");
            }
        }

        final PrintWriter pw = getOutPrintWriter();
        try {
            switch (cmd) {
                case "set-uci-passthrough-mode":
                    return runSetUciPassthroughMode(pw);
                case "send-raw-uci":
                    return runSendRawUci(pw);
                case "force-country-code": {
                    boolean enabled = getNextArgRequiredTrueOrFalse("enabled", "disabled");
                    FutureTask<Integer> task;
                    if (enabled) {
                        String countryCode = getNextArgRequired();
                        if (!UwbCountryCode.isValid(countryCode)) {
                            pw.println("Invalid argument: Country code must be a 2-Character"
                                    + " alphanumeric code. But got countryCode " + countryCode
                                    + " instead");
                            return -1;
                        }
                        task = new FutureTask<>(() -> {
                            mUwbCountryCode.setOverrideCountryCode(countryCode);
                            return 0;
                        });
                    } else {
                        task = new FutureTask<>(() -> {
                            mUwbCountryCode.clearOverrideCountryCode();
                            return 0;
                        });
                    }
                    return runTaskOnSingleThreadExecutor(task);
                }
                case "get-country-code":
                    pw.println("Uwb Country Code = " + mUwbCountryCode.getCountryCode());
                    return 0;
                case "simulate-app-state-change": {
                    String appPackageName = getNextArgRequired();
                    String nextArg = getNextArg();
                    if (nextArg != null) {
                        boolean isFg = argTrueOrFalse(nextArg, "foreground", "background");
                        int importance = isFg ? IMPORTANCE_FOREGROUND : IMPORTANCE_BACKGROUND;
                        int uid = 0;
                        try {
                            uid = mContext.getPackageManager().getApplicationInfo(
                                    appPackageName, 0).uid;
                        } catch (PackageManager.NameNotFoundException e) {
                            pw.println("Unable to find package name: " + appPackageName);
                            return -1;
                        }
                        mUwbInjector.setOverridePackageImportance(appPackageName, importance);
                        mUwbInjector.getUwbSessionManager().onUidImportance(uid, importance);
                    } else {
                        mUwbInjector.resetOverridePackageImportance(appPackageName);
                    }
                    return 0;
                }
                case "set-log-mode": {
                    String logMode = getNextArgRequired();
                    if (!UciLogModeStore.isValid(logMode)) {
                        pw.println("Invalid argument: Log mode must be one of the following:"
                                + " Disabled, Filtered, or Unfiltered. But got log mode " + logMode
                                + " instead");
                        return -1;
                    }
                    mUciLogModeStore.storeMode(logMode);
                    if (!mNativeUwbManager.setLogMode(logMode)) {
                        pw.println("Failed to set log mode. " + logMode
                                + " log mode will be set on next UWB restart");
                        return -1;
                    }
                    return 0;
                }
                case "get-log-mode":
                    pw.println("UWB Log Mode = " + mUciLogModeStore.getMode());
                    return 0;
                case "status":
                    printStatus(pw);
                    return 0;
                case "enable-uwb":
                    mUwbService.setEnabled(true);
                    return 0;
                case "disable-uwb":
                    mUwbService.setEnabled(false);
                    return 0;
                case "enable-uwb-hw": {
                    AttributionSource attributionSource = new AttributionSource.Builder(
                            Process.SHELL_UID)
                            .setPackageName(SHELL_PACKAGE_NAME)
                            .build();
                    mUwbService.requestHwEnabled(true, attributionSource, new Binder());
                    return 0;
                }
                case "disable-uwb-hw": {
                    AttributionSource attributionSource = new AttributionSource.Builder(
                            Process.SHELL_UID)
                            .setPackageName(SHELL_PACKAGE_NAME)
                            .build();
                    mUwbService.requestHwEnabled(false, attributionSource, new Binder());
                    return 0;
                }
                case "start-dl-tdoa-ranging-session":
                    startDlTdoaRangingSession(pw);
                    return 0;
                case "start-fira-ranging-session":
                    startFiraRangingSession(pw);
                    return 0;
                case "start-contention-ranging-session":
                    startContentionRangingSession(pw);
                    return 0;
                case "start-ccc-ranging-session":
                    startCccRangingSession(pw);
                    return 0;
                case "start-aliro-ranging-session":
                    startAliroRangingSession(pw);
                    return 0;
                case "start-radar-session":
                    startRadarSession(pw);
                    return 0;
                case "reconfigure-fira-ranging-session":
                    reconfigureFiraRangingSession(pw);
                    return 0;
                case "update-dl-tdoa-ranging-rounds":
                    onCmdUpdateDlTdoaRangingRounds(pw);
                    return 0;
                case "create-hus-primary-session":
                    createHusPrimarySession(pw);
                    return 0;
                case "reconfigure-hus-controller-session":
                    reconfigureHusControllerSession(pw);
                    return 0;
                case "reconfigure-hus-controlee-session":
                    reconfigureHusControleeSession(pw);
                    return 0;
                case "create-hus-time-scheduled-session":
                    createHusTimeScheduledSession(pw);
                    return 0;
                case "create-hus-contention-based-session":
                    createHusContentionBasedSession(pw);
                    return 0;
                case "start-hus-ranging-session":
                    startHusRangingSession(pw);
                    return 0;
                case "stop-hus-ranging-session":
                    stopHusRangingSession(pw);
                    return 0;
                case "destroy-hus-ranging-session":
                    destroyHusRangingSession(pw);
                    return 0;
                case "get-ranging-session-reports": {
                    int sessionId = Integer.parseInt(getNextArgRequired());
                    SessionInfo sessionInfo = sSessionIdToInfo.get(sessionId);
                    if (sessionInfo == null) {
                        pw.println("No active session with session ID: " + sessionId + " found");
                        return -1;
                    }
                    pw.println("Last Ranging results:");
                    for (RangingReport rangingReport : sessionInfo.lastRangingReports) {
                        pw.println(rangingReport);
                    }
                    return 0;
                }
                case "get-all-ranging-session-reports": {
                    for (SessionInfo sessionInfo: sSessionIdToInfo.values()) {
                        pw.println("Last Ranging results for sessionId " + sessionInfo.sessionId
                                + ":");
                        for (RangingReport rangingReport : sessionInfo.lastRangingReports) {
                            pw.println(rangingReport);
                        }
                    }
                    return 0;
                }
                case "stop-ranging-session":
                    // fall through
                case "stop-radar-session":
                    stopRangingSession(pw);
                    return 0;
                case "stop-all-ranging-sessions": {
                    for (int sessionId : new ArrayList<>(sSessionIdToInfo.keySet())) {
                        if (!sSessionIdToInfo.get(sessionId).isRadarSession) {
                            stopRangingSession(pw, sessionId);
                        }
                    }
                    return 0;
                }
                case "stop-all-radar-sessions": {
                    for (int sessionId : new ArrayList<>(sSessionIdToInfo.keySet())) {
                        if (sSessionIdToInfo.get(sessionId).isRadarSession) {
                            stopRangingSession(pw, sessionId);
                        }
                    }
                    return 0;
                }
                case "get-specification-info": {
                    PersistableBundle bundle = mUwbService.getSpecificationInfo(null);
                    pw.println("Specification info: " + bundleToString(bundle));
                    return 0;
                }
                case "get-uwbs-timestamp": {
                    long timestamp = mUwbService.queryUwbsTimestampMicros();
                    pw.println("UWBS timestamp: " + timestamp);
                    if (timestamp == 0) {
                        return -1; // failure
                    } else {
                        return 0; // success
                    }
                }
                case "get-power-stats": {
                    PersistableBundle bundle = mUwbService.getSpecificationInfo(null);
                    GenericSpecificationParams params =
                            GenericSpecificationParams.fromBundle(bundle);
                    if (params == null) {
                        pw.println("Spec info is empty");
                        return -1;
                    }
                    if (params.hasPowerStatsSupport()) {
                        pw.println(mNativeUwbManager.getPowerStats(mUwbService.getDefaultChipId()));
                    } else {
                        pw.println("power stats query is not supported");
                    }
                    return 0;
                }
                case "enable-diagnostics-notification": {
                    byte diagramFrameReportsFlags = 0;
                    for (String option = getNextOption();
                            option != null;
                            option = getNextOption()) {
                        switch (option) {
                            case "-r", "--rssi" -> diagramFrameReportsFlags |= RSSI_FLAG;
                            case "-a", "--aoa" -> diagramFrameReportsFlags |= AOA_FLAG;
                            case "-c", "--cir" -> diagramFrameReportsFlags |= CIR_FLAG;
                            case "-s", "--segment-metrics" ->
                                    diagramFrameReportsFlags |= SEGMENT_METRICS_FLAG;
                            default ->
                                    throw new IllegalArgumentException(
                                            "Unsupported option: " + option);
                        }
                    }
                    mUwbServiceCore.enableDiagnostics(true, diagramFrameReportsFlags);
                }
                return 0;
                case "disable-diagnostics-notification": {
                    mUwbServiceCore.enableDiagnostics(false, (byte) 0);
                    return 0;
                }
                case "take-bugreport": {
                    new Handler(mLooper).post(() -> {
                        if (mDeviceConfig.isDeviceErrorBugreportEnabled()) {
                            mUwbDiagnostics.takeBugReport("Uwb bugreport test");
                        }
                    });
                    return 0;
                }
                case "get-device-config": {
                    pw.println("UWB Device Config:");
                    pw.println(mDeviceConfig.toString());
                    return 0;
                }
                default:
                    return handleDefaultCommands(cmd);
            }
        } catch (IllegalArgumentException e) {
            pw.println("Invalid args for " + cmd + ": ");
            e.printStackTrace(pw);
            return -1;
        } catch (Exception e) {
            pw.println("Exception while executing UwbShellCommand" + cmd + ": ");
            e.printStackTrace(pw);
            return -1;
        }
    }

    private static boolean argTrueOrFalse(String arg, String trueString, String falseString) {
        if (trueString.equals(arg)) {
            return true;
        } else if (falseString.equals(arg)) {
            return false;
        } else {
            throw new IllegalArgumentException("Expected '" + trueString + "' or '" + falseString
                    + "' as next arg but got '" + arg + "'");
        }

    }

    private boolean getNextArgRequiredTrueOrFalse(String trueString, String falseString)
            throws IllegalArgumentException {
        String nextArg = getNextArgRequired();
        return argTrueOrFalse(nextArg, trueString, falseString);
    }

    private void printStatus(PrintWriter pw) throws RemoteException {
        int adapterState = mUwbService.getAdapterState();
        boolean uwbEnabled = adapterState != UwbManager.AdapterStateCallback.STATE_DISABLED;
        boolean uwbHwIdle = adapterState == UwbManager.AdapterStateCallback.STATE_ENABLED_HW_IDLE;
        String status;
        if (uwbHwIdle) {
            status = "enabled by user, but no clients have voted to enable hw";
        } else if (uwbEnabled) {
            status = "enabled";
        } else {
            status = "disabled";
        }
        pw.println("Uwb is " + status);
    }

    private void onHelpNonPrivileged(PrintWriter pw) {
        pw.println("  status");
        pw.println("    Gets status of UWB stack");
        pw.println("  get-country-code");
        pw.println("    Gets country code as a two-letter string");
        pw.println("  get-log-mode");
        pw.println("    Get the log mode for UCI packet capturing");
        pw.println("  enable-uwb");
        pw.println("    Toggle UWB on");
        pw.println("  disable-uwb");
        pw.println("    Toggle UWB off");
        pw.println("  enable-uwb-hw");
        pw.println("    If 'hw_idle_turn_off_enabled' feature is enabled, vote for UWB on");
        pw.println("  disable-uwb-hw");
        pw.println("    If 'hw_idle_turn_off_enabled' feature is enabled, vote for UWB off");
        pw.println(
                "  start-fira-ranging-session\n"
                    + "    [-b blocking call](block)\n"
                    + "    [-i <sessionId>](session-id)\n"
                    + "    [-c <channel>](channel-number)\n"
                    + "    [-t controller|controlee](device-type)\n"
                    + "    [-r initiator|responder](device-role)\n"
                    + "    [-a <deviceAddress>](device-address)\n"
                    + "    [-d <destAddress-1, destAddress-2,...>](dest-addresses)\n"
                    + "    [-m <unicast|one-to-many|many-to-many>](multi-node-mode)\n"
                    + "    [-u"
                    + " ds-twr|ss-twr|ds-twr-non-deferred|ss-twr-non-deferred](round-usage)\n"
                    + "    [-l <ranging-interval-ms>](ranging-interval-ms)\n"
                    + "    [-s <slots-per-ranging-round>](slots-per-ranging-round)\n"
                    + "    [-x <proximity-near-cm, proximity-far-cm>](range-data-ntf-proximity)\n"
                    + "    [-R enabled|disabled](range-data-notification)\n"
                    + "    [-z <numRangeMrmts, numAoaAzimuthMrmts,"
                    + " numAoaElevationMrmts>(interleaving-ratio)\n"
                    + "    [-e none|enabled|azimuth-only|elevation-only](aoa-result-request)\n"
                    + "    [-f <tof,azimuth,elevation,aoa-fom>(result-report-config)\n"
                    + "    [-g <staticStsIV>(sts-iv: staticStsIV 6-bytes)\n"
                    + "    [-v <staticStsVendorId>(vendor-id: staticStsVendorId 2-bytes)\n"
                    + "    [-h <slot-duration-rstu>(slot-duration-rstu, default=2400)\n"
                    + "    [-w enabled|disabled](has-result-report-phase)\n"
                    + "    [-y enabled|disabled](hopping-mode, default = disabled)\n"
                    + "    [-p <preamble-code-index>](preamble-code-index, default = 10)\n"
                    + "    [-o static|provisioned](sts-config-type)\n"
                    + "    [-n <sessionKey>](session-key 16 or 32 bytes)\n"
                    + "    [-k <subSessionKey>](sub-session-key 16 or 32 bytes)\n"
                    + "    [-j <errorStreakTimeoutMs>](error-streak-timeout-ms in millis,"
                    + " default=30000)\n"
                    + "    [-q <sessionPriority>](session-priority 1-49 or 51-100)\n"
                    + "    [-P bprf|hprf](prf-mode)\n"
                    + "    [-D 6m81|7m80|27m2|31m2](psdu-data-rate)\n"
                    + "    [-B 850k|6m81](bprf-phr-data-rate)\n"
                    + "    [-A enabled|disabled](tx-adaptive-power, default = disabled)\n"
                    + "    [-S <sfd_id>](sfd-id 0-4, default = 2)\n"
                    + "    [--is-key-rotation-enabled enabled|disabled]\n"
                    + "    [--key-rotation-rate <int>]\n"
                    + "    [--max-ranging-round-retries <int>]\n"
                    + "    [--max-number-of-measurements <int>]\n"
                    + "    [--in-band-termination-attempt-count <int>]\n"
                    + "    [--antenna-mode omni|directional|unset](antenna-mode, default = unset)\n"
                    + "    [--4ab-nb-mms-num-fragments <int>]\n"
                    + "    [--4ab-nb-mms-nb-channel <int>]\n"
                    + "    [--4ab-nb-mms-cca-mode enabled|disabled]\n"
                    + "    [--4ab-nb-mms-cca-duration <int>]\n"
                    + "    [--4ab-nb-mms-ranging-mode <int>]\n"
                    + "    [--4ab-nb-mms-phy-parameter-set <int>]\n"
                    + "    [--4ab-nb-mms-rp-slot-nb <int>]\n"
                    + "    [--4ab-nb-mms-rsf-code-idx <int>]\n"
                    + "    [--4ab-nb-mms-rsf-zeros <int>]\n"
                    + "    [--4ab-nb-mms-msr <int>]\n"
                    + "    [--4ab-nb-mms-rif-length <int>]\n"
                    + "    [--4ab-nb-mms-report-mode <int>]\n"
                    + "    [--4ab-nb-mms-device-irk <hex>](16-bytes)\n"
                    + "    [--4ab-nb-mms-dst-irk <hex>](16-bytes)\n"
                    + "    [--4ab-nb-mms-dst-rpa-prand <hex>](16-bytes)\n"
                    + "    Starts a FiRa ranging session with the provided params. Note: default"
                    + " behavior is to cache the latest ranging reports which can be retrieved"
                    + " using |get-ranging-session-reports|");
        pw.print(
                """
                  start-contention-ranging-session
                    [-b blocking call](block)
                    [-i <sessionId>](session-id)
                    [-c <channel>](channel-number)
                    [-t controller|controlee](device-type)
                    [-u ss-twr-non-deferred|ds-twr-non-deferred|ess-twr-non-deferred|\
                ads-twr-non-deferred](round-usage)
                    [-s <slots-per-ranging-round>](slots-per-ranging-round)
                    [-h <slot-duration-rstu>(slot-duration-rstu, default=2400)
                    [-l <ranging-interval-ms>](ranging-interval-ms)
                    [-d <preambleCodeIndex>](preamble-code-index)
                    [-g <staticStsIV>(sts-iv: staticStsIV 6-bytes)
                    [-v <staticStsVendorId>(vendor-id: staticStsVendorId 2-bytes)
                    [-a <deviceAddress>](device-address)
                    [--has-measurement-report-phase enabled|disabled]\
                (default=disabled for SS-TWR and eSS-TWR, default=enabled for DS-TWR and aDS-TWR)
                    Starts a FiRa contention-based ranging session.
                """);
        pw.print(
                """
                  start-dl-tdoa-ranging-session
                    [-b blocking call](block)
                    [-i <sessionId>](session-id)
                    [-c <channel>](channel-number)
                    [-s <slots-per-ranging-round>](slots-per-ranging-round)
                    [-h <slot-duration-rstu>(slot-duration-rstu, default=2400)
                    [-l <ranging-interval-ms>](ranging-interval-ms)
                    [-d <preambleCodeIndex>](preamble-code-index)
                    [-g <staticStsIV>(sts-iv: staticStsIV 6-bytes)
                    [-v <staticStsVendorId>(vendor-id: staticStsVendorId 2-bytes)
                    [-a <deviceAddress>](device-address)
                    [--max-number-of-measurements <int>]
                    [--max-ranging-round-retries <int>]
                    [-j <errorStreakTimeoutMs>](error-streak-timeout-ms in millis, default=30000)
                    [--number-of-ranging-rounds <int>](number-of-ranging-rounds)
                    [--ranging-round-indexes <int>,<int>,...,<int>]
                    Starts a FiRa DL-TDoA ranging session for DT-Tag.
                """);
        pw.println("  start-ccc-ranging-session\n"
                + "    [-b](blocking call)"
                + " Ranging reports will be displayed on screen)\n"
                + "    [-u 0|1](uwb-config)\n"
                + "    [-p <tx>,<rx>](pulse-shape-combo)\n"
                + "    [-i <sessionId>](session-id)\n"
                + "    [-r <ran_multiplier>](ran-multiplier)\n"
                + "    [-c <channel>](channel)\n"
                + "    [-m <num-chaps-per-slot>](num-chaps-per-slot)\n"
                + "    [-n <num-responder-nodes>](num-responder-nodes)\n"
                + "    [-o <num-slots-per-round>](num-slots-per-round)\n"
                + "    [-s <sync-code-index>](sync-code-index)\n"
                + "    [-h none|continuous|adaptive](hopping-config-mode)\n"
                + "    [-a default|aes](hopping-sequence)\n"
                + "    [-S <stsIndex>](sts-index)");
        pw.println("    Starts a CCC ranging session with the provided params."
                + " Note: default behavior is to cache the latest ranging reports which can be"
                + " retrieved using |get-ranging-session-reports|");
        pw.println("  start-aliro-ranging-session\n"
                + "    [-b](blocking call)"
                + " Ranging reports will be displayed on screen)\n"
                + "    [-u 0|1](uwb-config)\n"
                + "    [-p <tx>,<rx>](pulse-shape-combo)\n"
                + "    [-i <sessionId>](session-id)\n"
                + "    [-r <ran_multiplier>](ran-multiplier)\n"
                + "    [-c <channel>](channel)\n"
                + "    [-m <num-chaps-per-slot>](num-chaps-per-slot)\n"
                + "    [-n <num-responder-nodes>](num-responder-nodes)\n"
                + "    [-o <num-slots-per-round>](num-slots-per-round)\n"
                + "    [-s <sync-code-index>](sync-code-index)\n"
                + "    [-h none|continuous|adaptive](hopping-config-mode)\n"
                + "    [-a default|aes](hopping-sequence)\n"
                + "    [-S <stsIndex>](sts-index)\n"
                + "    [-k <session-key>](URSK)");
        pw.println("    Starts a Aliro ranging session with the provided params."
                + " Note: default behavior is to cache the latest ranging reports which can be"
                + " retrieved using |get-ranging-session-reports|");
        pw.println("  start-radar-session\n"
                + "    [-b](blocking call)"
                + " Radar data will be displayed on screen)\n"
                + "    [-i <sessionId>](session-id)\n"
                + "    [-c <channel>](channel-number)\n"
                + "    [-f <burstPeriod>](burst-period)\n"
                + "    [-s <sweepPeriod>](sweep-period)\n"
                + "    [-u <sweepsPerBurst>](sweeps-per-burst)\n"
                + "    [-e <samplesPerSweep>](samples-per-sweep)\n"
                + "    [-o <sweepOffset>](sweep-offset)\n"
                + "    [-r <rframeConfig>](rframe-config)\n"
                + "    [-t <preambleDuration>](preamble-duration)\n"
                + "    [-d <preambleCodeIndex>](preamble-code-index)\n"
                + "    [-x <sessionPriority>](session-priority)\n"
                + "    [-p <bitsPerSample>](bits-per-sample)\n"
                + "    [-m <prfMode>](prf-mode)\n"
                + "    [-n <numberOfBursts>](number-of-bursts)");
        pw.println("    Starts a Radar session with the provided params defined in the radar UCI"
                + "    spec.");
        pw.println("  reconfigure-fira-ranging-session"
                + " <sessionId>\n"
                + "    [-a add|delete](action)\n"
                + "    [-d <destAddress-1, destAddress-2,...>](dest-addresses)\n"
                + "    [-s <subSessionId-1, subSessionId-2,...>](sub-session-ids)\n"
                + "    [-b <block-striding>](block-stride-length)\n"
                + "    [-c <range-data-ntf-cfg>](range-data-ntf-cfg)\n"
                + "    [-n <proximity-near>(range-data-proximity-near)\n"
                + "    [-f <proximity-far>](range-data-proximity-far)");
        pw.print(
                """
                  update-dl-tdoa-ranging-rounds <sessionId>
                    [--number-of-ranging-rounds <int>](number-of-ranging-rounds)
                    [--ranging-round-indexes <int>,<int>,...,<int>]
                    Updates the number of ranging rounds and the ranging round indexes for a \
                FiRa DL-TDoA ranging session.
                """);
        pw.print(
                """
                  create-hus-primary-session
                    [-i <sessionId>](session-id)
                    [-c <channel>](channel-number)
                    [-t controller|controlee](device-type)
                    [-s <slots-per-ranging-round>](slots-per-ranging-round)
                    [-h <slot-duration-rstu>(slot-duration-rstu)
                    [-l <ranging-interval-ms>](ranging-interval-ms)
                    [-p <preambleCodeIndex>](preamble-code-index)
                    [-a <deviceAddress>](device-address)
                    Creates a new HUS primary session.
                """);
        pw.print(
                """
                  reconfigure-hus-controller-session <sessionId>
                    [--number-of-phases <int>]
                    [--phase-list sessionId-1:startSlotIndex-1:endSlotIndex-1:controllerAddress-1,\
                sessionId-2:startSlotIndex-2:endSlotIndex-2:controllerAddress-2,...]
                    Reconfigures an existing HUS primary controller session.
                """);
        pw.print(
                """
                  reconfigure-hus-controlee-session <sessionId>
                    [--number-of-phases <int>]
                    [--phase-list sessionId-1,sessionId-2,...]
                    Reconfigures an existing HUS primary controlee session.
                """);
        pw.print(
                """
                  create-hus-time-scheduled-session
                    [-i <sessionId>](session-id)
                    [-c <channel>](channel-number)
                    [-t controller|controlee](device-type)
                    [-r initiator|responder](device-role)
                    [-u ss-twr|ds-twr|ss-twr-non-deferred|ds-twr-non-deferred](round-usage)
                    [-s <slots-per-ranging-round>](slots-per-ranging-round)
                    [-h <slot-duration-rstu>(slot-duration-rstu)
                    [-l <ranging-interval-ms>](ranging-interval-ms)
                    [-p <preambleCodeIndex>](preamble-code-index)
                    [-g <staticStsIV>(sts-iv: staticStsIV 6-bytes)
                    [-v <staticStsVendorId>(vendor-id: staticStsVendorId 2-bytes)
                    [-a <deviceAddress>](device-address)
                    [-d <destAddress-1, destAddress-2,...>](dest-addresses)
                    [-m unicast|one-to-many](multi-node-mode)
                    [--piggyback enabled|disabled](default=disabled)
                    Creates a new HUS secondary time scheduled session.
                """);
        pw.print(
                """
                  create-hus-contention-based-session
                    [-i <sessionId>](session-id)
                    [-c <channel>](channel-number)
                    [-t controller|controlee](device-type)
                    [-u ss-twr-non-deferred|ds-twr-non-deferred|ess-twr-non-deferred|\
                ads-twr-non-deferred](round-usage)
                    [-s <slots-per-ranging-round>](slots-per-ranging-round)
                    [-h <slot-duration-rstu>(slot-duration-rstu)
                    [-l <ranging-interval-ms>](ranging-interval-ms)
                    [-p <preambleCodeIndex>](preamble-code-index)
                    [-g <staticStsIV>(sts-iv: staticStsIV 6-bytes)
                    [-v <staticStsVendorId>(vendor-id: staticStsVendorId 2-bytes)
                    [-a <deviceAddress>](device-address)
                    [--piggyback enabled|disabled](default=disabled)
                    Creates a new HUS secondary contention-based session.
                """);
        pw.print(
                """
                  start-hus-ranging-session <sessionId>
                    [--apply-to-secondary-sessions enabled|disabled](default=enabled)
                    Starts an existing HUS ranging session.
                """);
        pw.print(
                """
                  stop-hus-ranging-session <sessionId>
                    [--apply-to-secondary-sessions enabled|disabled](default=enabled)
                    Stops an existing HUS ranging session.
                """);
        pw.print(
                """
                  destroy-hus-ranging-session <sessionId>
                    [--apply-to-secondary-sessions enabled|disabled](default=enabled)
                    Destroys an existing HUS session.
                """);
        pw.println("  get-ranging-session-reports <sessionId>");
        pw.println("    Displays latest cached ranging reports for an ongoing ranging session");
        pw.println("  get-all-ranging-session-reports");
        pw.println("    Displays latest cached ranging reports for all ongoing ranging session");
        pw.println("  stop-ranging-session <sessionId>");
        pw.println("    Stops an ongoing ranging session");
        pw.println("  stop-radar-session <sessionId>");
        pw.println("    Stops an ongoing radar session");
        pw.println("  stop-all-ranging-sessions");
        pw.println("    Stops all ongoing ranging sessions");
        pw.println("  stop-all-radar-sessions");
        pw.println("    Stops all ongoing radar sessions");
        pw.println("  get-specification-info");
        pw.println("    Gets specification info from uwb chip");
        pw.println("  get-uwbs-timestamp");
        pw.println("    Get UWBS Timestamp");
        pw.println("  enable-diagnostics-notification\n"
                + "    [-r](enable rssi)\n"
                + "    [-a](enable aoa)\n"
                + "    [-c](enable cir)\n"
                + "    [-s](enable segment-metrics)");
        pw.println("    Enable vendor diagnostics notification");
        pw.println("  disable-diagnostics-notification");
        pw.println("    Disable vendor diagnostics notification");
        pw.println("  take-bugreport");
        pw.println("    take bugreport through betterBug or alternatively bugreport manager");
        pw.println("  get-device-config");
        pw.println("    Displays all device config variables");
        pw.println("  simulate-app-state-change <package-name> foreground|background");
        pw.println("    Simulate app moving to foreground/background to test stack handling");
    }

    private void onHelpPrivileged(PrintWriter pw) {
        pw.println("  force-country-code enabled <two-letter code> | disabled ");
        pw.println("    Sets country code to <two-letter code> or left for normal value");
        pw.println("  get-power-stats");
        pw.println("    Get power stats");
        pw.println("  set-log-mode disabled|filtered|unfiltered");
        pw.println("    Sets the log mode for UCI packet capturing");
        pw.println("  set-uci-passthrough-mode enable|disable [--chip-id <chip-id>]"
                + " [--monitor] [--timeout-sec <timeout>]");
        pw.println("    Sets UCI passthrough mode and optionally monitors raw UCI notifications");
        pw.println("  send-raw-uci [--mt <msg-type>] --gid <gid> --oid <oid> [--payload <hex-payload>]"
                + " [--chip-id <chip-id>]");
        pw.println("    Sends a raw UCI command and prints the response");
    }

    private int runSetUciPassthroughMode(PrintWriter pw) {
        if (!Flags.uciPassthroughMode()) {
            pw.println("UCI passthrough mode is disabled by feature flag");
            return -1;
        }
        String enableArg = getNextArgRequired();
        boolean enable;
        if (enableArg.equalsIgnoreCase("enable") || enableArg.equalsIgnoreCase("true")
                || enableArg.equals("1")) {
            enable = true;
        } else if (enableArg.equalsIgnoreCase("disable") || enableArg.equalsIgnoreCase("false")
                || enableArg.equals("0")) {
            enable = false;
        } else {
            pw.println("Invalid argument: Expected enable|disable, but got " + enableArg);
            return -1;
        }

        String chipId = mUwbInjector.getMultichipData().getDefaultChipId();
        boolean monitor = false;
        int timeoutSec = 0;

        String opt;
        while ((opt = getNextOption()) != null) {
            switch (opt) {
                case "--chip-id":
                    chipId = getNextArgRequired();
                    break;
                case "--monitor":
                    monitor = true;
                    break;
                case "--timeout-sec":
                    timeoutSec = Integer.parseInt(getNextArgRequired());
                    break;
                default:
                    pw.println("Unrecognized option: " + opt);
                    return -1;
            }
        }

        boolean success = mUwbServiceCore.setUciPassthroughMode(enable, chipId);
        if (!success) {
            pw.println("Failed to set UCI passthrough mode to " + (enable ? "enable" : "disable")
                    + " for chip " + chipId);
            return -1;
        }
        pw.println("UCI passthrough mode successfully " + (enable ? "enabled" : "disabled")
                + " for chip " + chipId);

        if (enable && monitor) {
            return runMonitorRawUciNotifications(pw, chipId, timeoutSec);
        }
        return 0;
    }

    private int runMonitorRawUciNotifications(PrintWriter pw, String chipId, int timeoutSec) {
        pw.println("Monitoring raw UCI notifications on chip " + chipId
                + (timeoutSec > 0 ? " (timeout: " + timeoutSec + "s)" : "") + "...");
        pw.flush();

        CountDownLatch latch = new CountDownLatch(1);
        IUwbVendorUciCallback callback = new IUwbVendorUciCallback.Stub() {
            @Override
            public void onVendorResponseReceived(int gid, int oid, byte[] payload) {
                // Not used for notifications
            }

            @Override
            public void onVendorNotificationReceived(int gid, int oid, byte[] payload) {
                pw.println("Raw UCI Notification: GID=0x" + Integer.toHexString(gid)
                        + ", OID=0x" + Integer.toHexString(oid)
                        + ", Payload=" + (payload != null ? BaseEncoding.base16().encode(payload) : "[]"));
                pw.flush();
            }
        };

        try {
            mUwbService.registerVendorExtensionCallback(callback);
            if (timeoutSec > 0) {
                latch.await(timeoutSec, TimeUnit.SECONDS);
            } else {
                latch.await();
            }
        } catch (RemoteException | InterruptedException e) {
            pw.println("Monitoring interrupted");
        } finally {
            try {
                mUwbService.unregisterVendorExtensionCallback(callback);
            } catch (RemoteException e) {
            }
        }
        return 0;
    }

    private int runSendRawUci(PrintWriter pw) {
        if (!Flags.uciPassthroughMode()) {
            pw.println("UCI passthrough mode is disabled by feature flag");
            return -1;
        }

        int mt = 1; // Default to COMMAND (0x1)
        int gid = -1;
        int oid = -1;
        byte[] payload = new byte[0];
        String chipId = mUwbInjector.getMultichipData().getDefaultChipId();

        String opt;
        while ((opt = getNextOption()) != null) {
            switch (opt) {
                case "--mt":
                    mt = parseHexOrDec(getNextArgRequired());
                    break;
                case "--gid":
                    gid = parseHexOrDec(getNextArgRequired());
                    break;
                case "--oid":
                    oid = parseHexOrDec(getNextArgRequired());
                    break;
                case "--payload":
                    payload = BaseEncoding.base16().decode(getNextArgRequired().toUpperCase());
                    break;
                case "--chip-id":
                    chipId = getNextArgRequired();
                    break;
                default:
                    pw.println("Unrecognized option: " + opt);
                    return -1;
            }
        }

        if (gid == -1 || oid == -1) {
            pw.println("Missing required --gid and/or --oid parameters");
            return -1;
        }

        UwbVendorUciResponse response =
                mNativeUwbManager.sendRawVendorCmd(mt, gid, oid, payload, chipId);
        if (response == null) {
            pw.println("Failed to send raw UCI command or null response received");
            return -1;
        }

        pw.println("Raw UCI Response: Status=0x" + Integer.toHexString(response.status & 0xFF)
                + ", GID=0x" + Integer.toHexString(response.gid)
                + ", OID=0x" + Integer.toHexString(response.oid)
                + ", Payload=" + (response.payload != null
                        ? BaseEncoding.base16().encode(response.payload) : "[]"));
        return response.status == 0 ? 0 : -1;
    }

    private static int parseHexOrDec(String val) {
        if (val.startsWith("0x") || val.startsWith("0X")) {
            return Integer.parseInt(val.substring(2), 16);
        }
        return Integer.parseInt(val);
    }

    @Override
    public void onHelp() {
        final PrintWriter pw = getOutPrintWriter();
        pw.println("UWB (ultra wide-band) commands:");
        pw.println("  help or -h");
        pw.println("    Print this help text.");
        onHelpNonPrivileged(pw);
        if (Binder.getCallingUid() == Process.ROOT_UID) {
            onHelpPrivileged(pw);
        }
        pw.println();
    }

    @VisibleForTesting
    public void reset() {
        sSessionHandleIdNext = 0;
        sSessionIdToInfo.clear();
        synchronized (sSessionIdPrimaryToSecondary) {
            sSessionIdPrimaryToSecondary.clear();
        }
    }
}
