/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.ranging.uwb;

import static android.ranging.RangingPreference.DEVICE_ROLE_INITIATOR;
import static android.ranging.RangingPreference.DEVICE_ROLE_RESPONDER;
import static android.ranging.oob.OobInitiatorRangingConfig.SECURITY_LEVEL_BASIC;
import static android.ranging.oob.OobInitiatorRangingConfig.SECURITY_LEVEL_SECURE;
import static android.ranging.raw.RawRangingDevice.UPDATE_RATE_FREQUENT;
import static android.ranging.raw.RawRangingDevice.UPDATE_RATE_INFREQUENT;
import static android.ranging.raw.RawRangingDevice.UPDATE_RATE_NORMAL;
import static android.ranging.uwb.UwbComplexChannel.UWB_CHANNEL_5;
import static android.ranging.uwb.UwbComplexChannel.UWB_CHANNEL_9;
import static android.ranging.uwb.UwbComplexChannel.UWB_PREAMBLE_CODE_INDEX_25;
import static android.ranging.uwb.UwbComplexChannel.UWB_PREAMBLE_CODE_INDEX_32;
import static android.ranging.uwb.UwbRangingParams.CONFIG_MULTICAST_DS_TWR;
import static android.ranging.uwb.UwbRangingParams.CONFIG_PROVISIONED_MULTICAST_DS_TWR;
import static android.ranging.uwb.UwbRangingParams.CONFIG_PROVISIONED_UNICAST_DS_TWR;
import static android.ranging.uwb.UwbRangingParams.CONFIG_PROVISIONED_UNICAST_DS_TWR_VERY_FAST;
import static android.ranging.uwb.UwbRangingParams.CONFIG_UNICAST_DS_TWR;

import static com.android.server.ranging.common.RangingUtils.bitset;

import android.ranging.RangingDevice;
import android.ranging.SessionConfig;
import android.ranging.SessionHandle;
import android.ranging.oob.OobInitiatorRangingConfig;
import android.ranging.raw.RawRangingDevice;
import android.ranging.uwb.UwbAddress;
import android.ranging.uwb.UwbComplexChannel;
import android.ranging.uwb.UwbRangingCapabilities;
import android.ranging.uwb.UwbRangingParams;
import android.util.Log;
import android.util.Range;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.ranging.uwb.backend.internal.RangingTimingParams;
import com.android.ranging.uwb.backend.internal.Utils;
import com.android.server.ranging.RangingInjector;
import com.android.server.ranging.RangingTechnology;
import com.android.server.ranging.common.RangingUtils.InternalReason;
import com.android.server.ranging.oob.packets.Capabilities;
import com.android.server.ranging.oob.packets.Configuration;
import com.android.server.ranging.oob.packets.DeviceType;
import com.android.server.ranging.oob.packets.Uwb4abNbMmsCapabilities;
import com.android.server.ranging.oob.packets.Uwb4abNbMmsConfiguration;
import com.android.server.ranging.oob.packets.UwbCapabilities;
import com.android.server.ranging.oob.packets.UwbConfiguration;
import com.android.server.ranging.oob.packets.UwbDeviceMode;
import com.android.server.ranging.oob.packets.UwbDeviceRole;
import com.android.server.ranging.session.ConfigurationManager;
import com.android.server.ranging.session.ConfigurationManager.ConfigSelectionException;
import com.android.server.ranging.session.ConfigurationManager.TechnologyConfig;

import com.google.common.collect.BiMap;
import com.google.common.collect.HashBiMap;
import com.google.common.collect.ImmutableBiMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Sets;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Selects a {@link UwbConfig} from local and peer device capabilities */
public class UwbConfigSelector extends ConfigurationManager.ConfigSelector {
    private static final String TAG = UwbConfigSelector.class.getSimpleName();

    private static final Set<@UwbComplexChannel.UwbPreambleCodeIndex Integer> HPRF_INDEXES =
            IntStream.rangeClosed(UWB_PREAMBLE_CODE_INDEX_25, UWB_PREAMBLE_CODE_INDEX_32)
                        .boxed()
                        .collect(Collectors.toSet());

    private final RangingTechnology mTechnology;
    private final SessionConfig mSessionConfig;
    private final OobInitiatorRangingConfig mOobConfig;
    private final BiMap<RangingDevice, UwbAddress> mPeerAddresses;
    private final DeviceType mLocalDeviceType;
    private final Map<RangingDevice, DeviceType> mPeerDeviceTypes;

    private final Set<@UwbRangingParams.ConfigId Integer> mConfigIds;
    private final Set<@UwbComplexChannel.UwbChannel Integer> mChannels;
    private final Set<@UwbComplexChannel.UwbPreambleCodeIndex Integer> mPreambleIndexes;
    private @UwbRangingParams.SlotDuration int mMinSlotDurationMs;
    private long mMinRangingIntervalMs;
    private final String mCountryCode;
    private final RangingInjector mInjector;

    private final Set<Integer> m4abNbMmsRangingModes = new HashSet<>();
    private final Set<Integer> m4abNbMmsPhyParameterSets = new HashSet<>();
    private final Set<Integer> m4abNbMmsNbChannels = new HashSet<>();

    private @Nullable SelectedUwbConfig mSelectedConfig = null;

    public static boolean isCapableOfConfig(
            @NonNull SessionConfig sessionConfig, @NonNull OobInitiatorRangingConfig oobConfig,
            @Nullable UwbRangingCapabilities capabilities
    ) {
        if (capabilities == null) {
            Log.v(TAG, "Not capable of UWB");
            return false;
        }

        boolean isMulticast = oobConfig.getDeviceHandles().size() > 1;

        if (oobConfig.getSecurityLevel() == SECURITY_LEVEL_BASIC
                && isMulticast
                && !capabilities.getSupportedConfigIds().contains(CONFIG_MULTICAST_DS_TWR)
        ) {
            Log.v(TAG, "Does not support CONFIG_ID necessary for multicast with basic security");
            return false;
        }

        if (oobConfig.getSecurityLevel() == SECURITY_LEVEL_BASIC
                && !isMulticast
                && !capabilities.getSupportedConfigIds().contains(CONFIG_UNICAST_DS_TWR)
        ) {
            Log.v(TAG, "Does not support CONFIG_ID necessary for unicast with basic security");
            return false;
        }

        if (oobConfig.getSecurityLevel() == SECURITY_LEVEL_SECURE
                && isMulticast
                && !capabilities
                        .getSupportedConfigIds().contains(CONFIG_PROVISIONED_MULTICAST_DS_TWR)
        ) {
            Log.v(TAG, "Does not support CONFIG_ID necessary for multicast with secure security");
            return false;
        }

        if (oobConfig.getSecurityLevel() == SECURITY_LEVEL_SECURE
                && !isMulticast
                && !capabilities
                        .getSupportedConfigIds().contains(CONFIG_PROVISIONED_UNICAST_DS_TWR)
        ) {
            Log.v(TAG, "Does not support CONFIG_ID necessary for unicast with secure security");
            return false;
        }

        return true;
    }

    public UwbConfigSelector(
            @NonNull RangingTechnology technology,
            @NonNull SessionConfig sessionConfig,
            @NonNull OobInitiatorRangingConfig oobConfig,
            @NonNull SessionHandle sessionHandle,
            @Nullable UwbRangingCapabilities capabilities,
            @NonNull DeviceType localDeviceType,
            @NonNull RangingInjector injector) {
        mTechnology = technology;
        mSessionConfig = sessionConfig;
        mOobConfig = oobConfig;
        mLocalDeviceType = localDeviceType;
        mPeerDeviceTypes = new HashMap<>();
        mPeerAddresses = HashBiMap.create();
        mConfigIds = new HashSet<>(capabilities.getSupportedConfigIds());
        mChannels = new HashSet<>(capabilities.getSupportedChannels());
        mPreambleIndexes = new HashSet<>(capabilities.getSupportedPreambleIndexes());
        mMinSlotDurationMs = Collections.min(capabilities.getSupportedSlotDurations());
        mMinRangingIntervalMs = capabilities.getMinimumRangingInterval().toMillis();
        mCountryCode = capabilities.getCountryCode();
        mInjector = injector;

        if (mTechnology == RangingTechnology.UWB_4AB_NB_MMS && capabilities != null) {
            if (capabilities.getUwb4abCapabilities() != null) {
                m4abNbMmsRangingModes.addAll(
                        capabilities.getUwb4abCapabilities().getSupported4abNbMmsRangingModes());
                m4abNbMmsPhyParameterSets.addAll(
                        capabilities
                                .getUwb4abCapabilities()
                                .getSupported4abNbMmsPhyParameterSets());
            }
            for (int i = 2; i <= 249; i++) {
                m4abNbMmsNbChannels.add(i);
            }
        }
    }

    /**
     * @throws ConfigSelectionException if the provided capabilities are incompatible with the
     *                                  configuration
     */
    @Override
    public void addPeerCapabilities(
            @NonNull RangingDevice peer, @NonNull Capabilities baseCapabilities,
            @NonNull DeviceType deviceType
    ) throws ConfigSelectionException {
        if (mTechnology == RangingTechnology.UWB_4AB_NB_MMS) {
            addUwb4abPeerCapabilities(peer, baseCapabilities, deviceType);
        } else {
            addUwbPeerCapabilities(peer, baseCapabilities, deviceType);
        }
    }

    private void addUwb4abPeerCapabilities(
            @NonNull RangingDevice peer,
            @NonNull Capabilities baseCapabilities,
            @NonNull DeviceType deviceType)
            throws ConfigSelectionException {
        if (!(baseCapabilities instanceof Uwb4abNbMmsCapabilities caps)) {
            throw new ConfigSelectionException(
                    "Peer "
                            + peer
                            + " expected UWB 4abNbMms capabilities but got "
                            + baseCapabilities,
                    InternalReason.PEER_CAPABILITIES_MISMATCH);
        }

        m4abNbMmsRangingModes.retainAll(
                bitset(Byte.toUnsignedInt(caps.getSupported4abNbMmsRangingModes())));
        m4abNbMmsPhyParameterSets.retainAll(
                bitset(Byte.toUnsignedInt(caps.getSupported4abNbMmsPhyParameterSets())));
        int nbChannelsMask = caps.getSupported4abNbMmsNbChannelsMask();
        if (nbChannelsMask != 0) {
            m4abNbMmsNbChannels.retainAll(bitset(nbChannelsMask));
        }

        updateCommonPeerCapabilities(
                peer,
                caps.getAddress(),
                caps.getConfigIds(),
                caps.getChannels(),
                caps.getPreambleIndexes(),
                Byte.toUnsignedInt(caps.getMinSlotDuration()),
                Short.toUnsignedLong(caps.getMinInterval()),
                caps.getRoles(),
                deviceType);
    }

    private void addUwbPeerCapabilities(
            @NonNull RangingDevice peer,
            @NonNull Capabilities baseCapabilities,
            @NonNull DeviceType deviceType)
            throws ConfigSelectionException {
        if (!(baseCapabilities instanceof UwbCapabilities caps)) {
            throw new ConfigSelectionException(
                    "Peer " + peer + " expected UWB capabilities but got " + baseCapabilities,
                    InternalReason.PEER_CAPABILITIES_MISMATCH);
        }

        updateCommonPeerCapabilities(
                peer,
                caps.getAddress(),
                caps.getConfigIds(),
                caps.getChannels(),
                caps.getPreambleIndexes(),
                Byte.toUnsignedInt(caps.getMinSlotDuration()),
                Short.toUnsignedLong(caps.getMinInterval()),
                caps.getRoles(),
                deviceType);
    }

    private void updateCommonPeerCapabilities(
            RangingDevice peer,
            byte[] address,
            int configIds,
            int channels,
            int preambleIndexes,
            int minSlotDuration,
            long minInterval,
            byte roles,
            DeviceType deviceType)
            throws ConfigSelectionException {
        if ((roles & UwbDeviceRole.Initiator.toByte()) != 1) {
            throw new ConfigSelectionException(
                    "Peer does not support initiator role",
                    InternalReason.PEER_CAPABILITIES_MISMATCH);
        }

        mPeerAddresses.put(peer, UwbAddress.fromBytes(address));
        mConfigIds.retainAll(bitset(configIds));
        mChannels.retainAll(bitset(channels));
        mPreambleIndexes.retainAll(bitset(preambleIndexes, i -> i + 1));
        mMinSlotDurationMs = Math.max(mMinSlotDurationMs, minSlotDuration);
        mMinRangingIntervalMs = Math.max(mMinRangingIntervalMs, minInterval);
        mPeerDeviceTypes.put(peer, deviceType);
    }

    @Override
    public void selectCommonConfig() throws ConfigSelectionException {
        mSelectedConfig = new SelectedUwbConfig(mPeerAddresses.keySet());
    }

    @Override
    public @NonNull Set<TechnologyConfig> selectLocalConfigs(
            @NonNull Set<RangingDevice> peers
    ) throws ConfigSelectionException {
        if (mSelectedConfig == null) selectCommonConfig();
        return mSelectedConfig.getLocalConfigs(peers);
    }

    @Override
    public @NonNull Configuration selectRemoteConfig(
            @NonNull RangingDevice peer
    ) throws ConfigSelectionException {
        if (mSelectedConfig == null) selectCommonConfig();
        return mSelectedConfig.getPeerConfig(peer);
    }

    private class SelectedUwbConfig {
        private final int mSessionId;
        private final byte[] mSessionKeyInfo;
        private final UwbAddress mLocalAddress;
        private final @UwbRangingParams.ConfigId int mConfigId;
        private final @UwbComplexChannel.UwbChannel int mChannel;
        private final @UwbComplexChannel.UwbPreambleCodeIndex int mPreambleIndex;
        private final @RawRangingDevice.RangingUpdateRate int mRangingUpdateRate;
        private final Map<RangingDevice, UwbDeviceRole> mPeerRoles;

        private final @Nullable SelectedUwb4abParameters mSelectedUwb4abParameters;

        SelectedUwbConfig(Set<RangingDevice> peers) throws ConfigSelectionException {
            mSessionId = ThreadLocalRandom.current().nextInt();
            mSessionKeyInfo = selectSessionKeyInfo();
            mLocalAddress = UwbAddress.createRandomShortAddress();
            mConfigId = selectConfigId();
            mChannel = selectChannel();
            mPreambleIndex = selectPreambleIndex();
            mRangingUpdateRate = selectRangingUpdateRate();
            mPeerRoles = selectPeerRole(peers);

            if (mTechnology == RangingTechnology.UWB_4AB_NB_MMS) {
                mSelectedUwb4abParameters = new SelectedUwb4abParameters();
            } else {
                mSelectedUwb4abParameters = null;
            }
        }

        private class SelectedUwb4abParameters {
            private final int mRangingMode;
            private final int mPhyParameterSet;
            private final int mNbChannel;

            SelectedUwb4abParameters() throws ConfigSelectionException {
                mRangingMode = select4abNbMmsRangingMode();
                mPhyParameterSet = select4abNbMmsPhyParameterSet();
                mNbChannel = select4abNbMmsNbChannel();
            }

            private int select4abNbMmsRangingMode() throws ConfigSelectionException {
                if (m4abNbMmsRangingModes.isEmpty()) {
                    throw new ConfigSelectionException(
                            "No common 4abNbMms ranging mode",
                            InternalReason.PEER_CAPABILITIES_MISMATCH);
                }
                if (m4abNbMmsRangingModes.contains(0)) {
                    return 0;
                }
                return m4abNbMmsRangingModes.iterator().next();
            }

            private int select4abNbMmsPhyParameterSet() throws ConfigSelectionException {
                if (m4abNbMmsPhyParameterSets.isEmpty()) {
                    throw new ConfigSelectionException(
                            "No common 4abNbMms PHY parameter set",
                            InternalReason.PEER_CAPABILITIES_MISMATCH);
                }
                return m4abNbMmsPhyParameterSets.iterator().next();
            }

            private int select4abNbMmsNbChannel() throws ConfigSelectionException {
                if (m4abNbMmsNbChannels.isEmpty()) {
                    throw new ConfigSelectionException(
                            "No common 4abNbMms narrow-band channel",
                            InternalReason.PEER_CAPABILITIES_MISMATCH);
                }
                return m4abNbMmsNbChannels.iterator().next();
            }
        }

        // In the future we can look into combining these into a single multicast session somehow.

        public @NonNull ImmutableSet<TechnologyConfig> getLocalConfigs(Set<RangingDevice> peers) {
            return peers.stream()
                    .map(
                            peer -> {
                                UwbComplexChannel complexChannel =
                                        new UwbComplexChannel.Builder()
                                                .setChannel(mChannel)
                                                .setPreambleIndex(mPreambleIndex)
                                                .build();
                                UwbRangingParams rangingParams =
                                        new UwbRangingParams.Builder(
                                                        mSessionId,
                                                        mConfigId,
                                                        mLocalAddress,
                                                        mPeerAddresses.get(peer))
                                                .setSessionKeyInfo(mSessionKeyInfo)
                                                .setComplexChannel(complexChannel)
                                                .setRangingUpdateRate(mRangingUpdateRate)
                                                .setSlotDuration(mMinSlotDurationMs)
                                                .build();
                                int deviceRole =
                                        mPeerRoles.get(peer) == UwbDeviceRole.Initiator
                                                ? DEVICE_ROLE_RESPONDER
                                                : DEVICE_ROLE_INITIATOR;
                                UwbConfig.Builder builder =
                                        new UwbConfig.Builder(rangingParams)
                                                .setSessionConfig(mSessionConfig)
                                                .setDeviceRole(deviceRole)
                                                .setPeerAddresses(
                                                        ImmutableBiMap.of(
                                                                peer, mPeerAddresses.get(peer)));
                                if (mTechnology == RangingTechnology.UWB_4AB_NB_MMS) {
                                    builder.set4abParameters(
                                            new com.android.server.ranging.uwb.Uwb4abParameters
                                                            .Builder()
                                                    .setNbChannel(
                                                            mSelectedUwb4abParameters.mNbChannel)
                                                    .setRangingMode(
                                                            mSelectedUwb4abParameters.mRangingMode)
                                                    .setPhyParameterSet(
                                                            mSelectedUwb4abParameters
                                                                    .mPhyParameterSet)
                                                    .build());
                                }
                                return builder.build();
                            })
                    .collect(ImmutableSet.toImmutableSet());
        }

        public @NonNull Configuration getPeerConfig(RangingDevice peer) {
            if (mTechnology == RangingTechnology.UWB_4AB_NB_MMS) {
                return getUwb4abPeerConfig(peer);
            } else {
                return getUwbPeerConfig(peer);
            }
        }

        private @NonNull Configuration getUwb4abPeerConfig(RangingDevice peer) {
            byte[] dummyIrk = new byte[16];
            return new Uwb4abNbMmsConfiguration.Builder()
                    .setAddress(mLocalAddress.getAddressBytes())
                    .setSessionId(mSessionId)
                    .setConfigId((byte) mConfigId)
                    .setChannel((byte) mChannel)
                    .setPreambleIndex((byte) mPreambleIndex)
                    .setInterval(
                            (short)
                                    Utils.getRangingTimingParams((int) mConfigId)
                                            .getRangingInterval((int) mRangingUpdateRate))
                    .setSlotDuration((byte) mMinSlotDurationMs)
                    .setSessionKey(mSessionKeyInfo)
                    .setCountryCode(mCountryCode.getBytes(StandardCharsets.US_ASCII))
                    .setDeviceRole(mPeerRoles.get(peer))
                    .setDeviceMode(UwbDeviceMode.Controller)

                    // 4abNbMms fields
                    .setNumFragmentsRsf((byte) 10)
                    .setNumFragmentsRif((byte) 10)
                    .setSelectedNbChannel((byte) mSelectedUwb4abParameters.mNbChannel)
                    .setCcaMode((byte) 1)
                    .setCcaDuration((byte) 32)
                    .setRangingMode((byte) mSelectedUwb4abParameters.mRangingMode)
                    .setPhyParameterSet((byte) mSelectedUwb4abParameters.mPhyParameterSet)
                    .setRpSlotNb((byte) 20)
                    .setRsfCodeIndex((byte) 35)
                    .setRsfZeros((byte) 16)
                    .setMsr((byte) 64)
                    .setRifLength((byte) 128)
                    .setReportMode((byte) 1)
                    .setDeviceIrk(dummyIrk)
                    .setDstIrks(new byte[0])
                    .setDstRpaPrands(new byte[0])
                    .build();
        }

        private @NonNull Configuration getUwbPeerConfig(RangingDevice peer) {
            return new UwbConfiguration.Builder()
                    .setAddress(mLocalAddress.getAddressBytes())
                    .setSessionId(mSessionId)
                    .setConfigId((byte) mConfigId)
                    .setChannel((byte) mChannel)
                    .setPreambleIndex((byte) mPreambleIndex)
                    .setInterval(
                            (short)
                                    Utils.getRangingTimingParams((int) mConfigId)
                                            .getRangingInterval((int) mRangingUpdateRate))
                    .setSlotDuration((byte) mMinSlotDurationMs)
                    .setSessionKey(mSessionKeyInfo)
                    .setCountryCode(mCountryCode.getBytes(StandardCharsets.US_ASCII))
                    .setDeviceRole(mPeerRoles.get(peer))
                    .setDeviceMode(UwbDeviceMode.Controller)
                    .build();
        }
    }

    private @UwbRangingParams.ConfigId int selectConfigId() throws ConfigSelectionException {
        if (mOobConfig.getSecurityLevel() == SECURITY_LEVEL_BASIC) {
            if (mConfigIds.contains(CONFIG_UNICAST_DS_TWR)) {
                return CONFIG_UNICAST_DS_TWR;
            }
        } else if (mOobConfig.getSecurityLevel() == SECURITY_LEVEL_SECURE) {
            if (mConfigIds.contains(CONFIG_PROVISIONED_UNICAST_DS_TWR_VERY_FAST)) {
                return CONFIG_PROVISIONED_UNICAST_DS_TWR_VERY_FAST;
            } else if (mConfigIds.contains(CONFIG_PROVISIONED_UNICAST_DS_TWR)) {
                return CONFIG_PROVISIONED_UNICAST_DS_TWR;
            }
        }

        throw new ConfigSelectionException("Failed to find agreeable config id",
                InternalReason.PEER_CAPABILITIES_MISMATCH);
    }

    private byte[] selectSessionKeyInfo() {
        byte[] sessionKeyInfo;
        if (mOobConfig.getSecurityLevel() == SECURITY_LEVEL_BASIC) {
            sessionKeyInfo = new byte[8];
        } else {
            sessionKeyInfo = new byte[16];
        }
        ThreadLocalRandom.current().nextBytes(sessionKeyInfo);
        return sessionKeyInfo;
    }

    private @UwbComplexChannel.UwbChannel int selectChannel() throws ConfigSelectionException {
        if (mChannels.contains(UWB_CHANNEL_9)) {
            return UWB_CHANNEL_9;
        } else if (mChannels.contains(UWB_CHANNEL_5)) {
            return UWB_CHANNEL_5;
        } else {
            throw new ConfigSelectionException("Not all peers support uwb channel 9 or 5",
                    InternalReason.PEER_CAPABILITIES_MISMATCH);
        }
    }

    private @UwbComplexChannel.UwbPreambleCodeIndex int selectPreambleIndex()
            throws ConfigSelectionException {

        if (mPreambleIndexes.isEmpty()) {
            throw new ConfigSelectionException(
                    "Peers do not share support for any uwb preamble indexes",
                    InternalReason.PEER_CAPABILITIES_MISMATCH);
        }
        Set<@UwbComplexChannel.UwbPreambleCodeIndex Integer> supportedHprfIndexes =
                Sets.intersection(mPreambleIndexes, HPRF_INDEXES);

        // Prioritize HPRF indexes
        if (!supportedHprfIndexes.isEmpty()) {
            return List.copyOf(supportedHprfIndexes).get(
                    new Random().nextInt(supportedHprfIndexes.size()));
        } else {
            return List.copyOf(mPreambleIndexes).get(
                    new Random().nextInt(mPreambleIndexes.size()));
        }
    }

    private @RawRangingDevice.RangingUpdateRate int selectRangingUpdateRate()
            throws ConfigSelectionException {

        @UwbRangingParams.ConfigId int configId = selectConfigId();
        RangingTimingParams timings = Utils.getRangingTimingParams((int) configId);

        Range<Long> intervalsMs;
        try {
            intervalsMs = Range.create(
                    Math.max(mMinRangingIntervalMs, timings.getRangingIntervalFast()),
                    (long) timings.getRangingIntervalInfrequent());
        } catch (IllegalArgumentException unused) {
            throw new ConfigSelectionException("Timings supported by selected config id " + configId
                    + " are incompatible with local or peer ranging interval capabilities",
                    InternalReason.PEER_CAPABILITIES_MISMATCH);
        }

        // The code below is a little hard to read, but there are 3 cases:
        //   1. If configured range overlaps with the intervals that devices are capable of, select
        //      fastest supported.
        //   2. If configured range lies entirely above the intervals that devices are capable of,
        //      select UPDATE_RATE_INFREQUENT.
        //   3. If configured range lies entirely below the intervals that devices are capable of,
        //      select fastest supported.
        try {
            intervalsMs = intervalsMs.intersect(
                    mOobConfig.getFastestRangingInterval().toMillis(),
                    mOobConfig.getSlowestRangingInterval().toMillis());
        } catch (IllegalArgumentException ignored) {
            if (mOobConfig.getFastestRangingInterval().toMillis() > intervalsMs.getUpper()) {
                return UPDATE_RATE_INFREQUENT;
            }
        }

        return getFastestUpdateRateInRange(intervalsMs, timings);
    }

    private Map<RangingDevice, UwbDeviceRole> selectPeerRole(Set<RangingDevice> peers)
            throws ConfigSelectionException {

        Map<RangingDevice, UwbDeviceRole> peerRoles = new HashMap<>();
        boolean isOneToMany = mOobConfig.getDeviceHandles().size() > 1;

        for (RangingDevice peer : peers) {
            if (isOneToMany) {
                peerRoles.put(peer, UwbDeviceRole.Responder);
            } else {
                int localRank = mInjector.getDeviceTypePowerRank(mLocalDeviceType);
                int remoteRank = mInjector.getDeviceTypePowerRank(mPeerDeviceTypes.get(peer));
                peerRoles.put(
                        peer,
                        localRank > remoteRank
                                ? UwbDeviceRole.Responder : UwbDeviceRole.Initiator);
            }
        }

        return peerRoles;
    }

    private @RawRangingDevice.RangingUpdateRate int getFastestUpdateRateInRange(
            Range<Long> rangeMs, RangingTimingParams timings
    ) throws ConfigSelectionException {
        if (rangeMs.contains((long) timings.getRangingIntervalFast())) {
            return UPDATE_RATE_FREQUENT;
        } else if (rangeMs.contains((long) timings.getRangingIntervalNormal())) {
            return UPDATE_RATE_NORMAL;
        } else if (rangeMs.contains((long) timings.getRangingIntervalInfrequent())) {
            return UPDATE_RATE_INFREQUENT;
        } else {
            throw new ConfigSelectionException(
                    "Could not find update rate within the "
                            + "requested range that satisfies all peer capabilities",
                    InternalReason.PEER_CAPABILITIES_MISMATCH);
        }
    }
}
