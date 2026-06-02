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

package com.android.ranging.rangingtestapp;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.os.Build;

import androidx.annotation.Nullable;
import android.ranging.oob.TransportHandle;
import android.ranging.RangingConfig;
import android.ranging.RangingDevice;
import android.ranging.RangingManager;
import android.ranging.RangingPreference;
import android.ranging.SensorFusionParams;
import android.ranging.SessionConfig;
import android.ranging.ble.cs.BleCsRangingParams;
import android.ranging.ble.rssi.BleRssiRangingParams;
import android.ranging.oob.DeviceHandle;
import android.ranging.oob.OobInitiatorRangingConfig;
import android.ranging.oob.OobResponderRangingConfig;
import android.ranging.raw.RawInitiatorRangingConfig;
import android.ranging.raw.RawRangingDevice;
import android.ranging.raw.RawResponderRangingConfig;
import android.ranging.uwb.UwbComplexChannel;
import android.ranging.location.LocationRangingParams;
import android.ranging.uwb.UwbRangingParams;
import android.ranging.wifi.pd.WifiPdRangingParams;
import android.ranging.wifi.rtt.RttRangingParams;

import java.time.Duration;
import java.util.UUID;

/** Utility class to hold ranging params shared across peer devices */
@SuppressLint("NewApi")
public class RangingParameters {
    public enum Freq {
        HIGH(RawRangingDevice.UPDATE_RATE_FREQUENT),
        MEDIUM(RawRangingDevice.UPDATE_RATE_NORMAL),
        LOW(RawRangingDevice.UPDATE_RATE_INFREQUENT);
        public final int freq;
        Freq(int freq) {
            this.freq = freq;
        }
        int getFreq() {
            return freq;
        }

        Duration getSlowestIntervalDuration() {
            switch (this) {
                case HIGH:
                    return Duration.ofMillis(1000);
                case MEDIUM:
                    return Duration.ofMillis(5000);
                case LOW:
                    return Duration.ofMillis(10000);
                default:
                    return Duration.ofMillis(100000);
            }
        }

        Duration getFastestIntervalDuration() {
            switch (this) {
                case HIGH:
                    return Duration.ofMillis(100);
                case MEDIUM:
                    return Duration.ofMillis(1000);
                case LOW:
                    return Duration.ofMillis(5000);
                default:
                    return Duration.ofMillis(10000);
            }
        }

        @Override
        public String toString() {
            return name();
        }
        public static Freq fromName(String name) {
            try {
                return Freq.valueOf(name);
            } catch (IllegalArgumentException e) {
                return MEDIUM;
            }
        }
    }

    public enum Technology {
        UWB(RangingManager.UWB),
        BLE_RSSI(RangingManager.BLE_RSSI),
        BLE_CS(RangingManager.BLE_CS),
        WIFI_NAN_RTT(RangingManager.WIFI_NAN_RTT),
        WIFI_STA_RTT(RangingManager.WIFI_STA_RTT),
        WIFI_PD(RangingManager.WIFI_PD),
        LOCATION(6),
        OOB(1000);
        public final int technology;
        Technology(int technology) {
            this.technology = technology;
        }
        int getTechnology() {
            return technology;
        }
        @Override
        public String toString() {
            return name();
        }
        public static Technology fromName(String name) {
            try {
                return Technology.valueOf(name);
            } catch (IllegalArgumentException e) {
                return BLE_RSSI;
            }
        }
    }

    private static RawInitiatorRangingConfig createRawInitiatorConfig(
            Context context, BleConnection bleConnection,
            LoggingListener loggingListener, String rangingTechnologyName,
            String freqName, ConfigurationParameters configParams,
            @Nullable BluetoothDevice targetBtDevice,
            Constants.TransportType transportType, String peerIp, int port,
            @Nullable TransportHandle preconnectedHandle) {
        UUID peerUuid;
        if (targetBtDevice != null) {
            peerUuid = UUID.nameUUIDFromBytes(targetBtDevice.getAddress().getBytes());
        } else if (transportType == Constants.TransportType.WIFI_MDNS) {
            peerUuid = UUID.nameUUIDFromBytes((peerIp + ":" + port).getBytes());
        } else {
            return null;
        }

        RawRangingDevice.Builder rawRangingDeviceBuilder = new RawRangingDevice.Builder()
                .setRangingDevice(
                        new RangingDevice.Builder()
                                .setUuid(peerUuid)
                                .build());
        if (Technology.fromName(rangingTechnologyName).equals(Technology.UWB)) {
            if (targetBtDevice == null) return null;
            rawRangingDeviceBuilder.setUwbRangingParams(
                    new UwbRangingParams.Builder(
                            configParams.uwb.sessionId,
                            configParams.uwb.configId,
                            configParams.uwb.deviceAddress,
                            configParams.uwb.peerDeviceAddress)
                            .setComplexChannel(new UwbComplexChannel.Builder()
                                    .setChannel(configParams.uwb.channel)
                                    .setPreambleIndex(configParams.uwb.preamble)
                                    .build())
                            .setRangingUpdateRate(Freq.fromName(freqName).freq)
                            .setSessionKeyInfo(configParams.uwb.sessionKey)
                            .build());
        } else if (Technology.fromName(rangingTechnologyName).equals(Technology.BLE_CS)) {
            if (targetBtDevice == null) return null;
            rawRangingDeviceBuilder.setCsRangingParams(
                    new BleCsRangingParams.Builder(targetBtDevice.getAddress())
                            .setRangingUpdateRate(Freq.fromName(freqName).freq)
                            .setSecurityLevel(configParams.bleCs.securityLevel)
                            .build());
        } else if (Technology.fromName(rangingTechnologyName).equals(Technology.BLE_RSSI)) {
            if (targetBtDevice == null) return null;
            rawRangingDeviceBuilder.setBleRssiRangingParams(
                    new BleRssiRangingParams.Builder(targetBtDevice.getAddress())
                            .setRangingUpdateRate(Freq.fromName(freqName).freq)
                            .build());
        } else if (Technology.fromName(rangingTechnologyName).equals(Technology.WIFI_NAN_RTT)) {
            rawRangingDeviceBuilder.setRttRangingParams(
                    new RttRangingParams.Builder(configParams.wifiNanRtt.serviceName)
                            .setRangingUpdateRate(Freq.fromName(freqName).freq)
                            .setPeriodicRangingHwFeatureEnabled(
                                    configParams.wifiNanRtt.isPeriodicRangingEnabled)
                            .build());
        } else if (Technology.fromName(rangingTechnologyName).equals(Technology.WIFI_PD)
                && Constants.isAtLeastC()) {
            rawRangingDeviceBuilder.setWifiPdRangingParams(
                    new WifiPdRangingParams.Builder(configParams.wifiPd.peerMacAddress)
                            .setRangingUpdateRate(Freq.fromName(freqName).freq)
                            .setDiscoveryChannelFrequencyMhz(
                                    configParams.wifiPd.discoveryChannelFrequencyMhz)
                            .setPasnMode(configParams.wifiPd.pasnMode)
                            .setDeviceIk(configParams.wifiPd.deviceIk)
                            .setPassword(configParams.wifiPd.password)
                            .setPreambleType(configParams.wifiPd.preambleType)
                            .setResponder80211azNtbSupported(
                                    configParams.wifiPd.isResponder80211azNtbSupported)
                            .setChannelWidth(configParams.wifiPd.channelWidth)
                            .build());
        } else if (Technology.fromName(rangingTechnologyName).equals(Technology.LOCATION)) {
            TransportHandle transportHandle;
            if (preconnectedHandle != null) {
                transportHandle = preconnectedHandle;
            } else if (transportType == Constants.TransportType.WIFI_MDNS) {
                OobWifiMdnsClient wifiClient = new OobWifiMdnsClient(peerIp, port, loggingListener);
                if (!wifiClient.waitForSocketCreation()) {
                    wifiClient.close();
                    return null;
                }
                transportHandle = wifiClient;
            } else {
                if (targetBtDevice == null) return null;
                OobBleClient oobBleClient =
                        new OobBleClient(context, bleConnection, targetBtDevice,
                                loggingListener);
                if (!oobBleClient.waitForSocketCreation()) {
                    oobBleClient.close();
                    return null;
                }
                transportHandle = oobBleClient;
            }

            rawRangingDeviceBuilder.setLocationRangingParams(
                    new LocationRangingParams.Builder(transportHandle)
                            .setUpdateInterval(Duration.ofMillis(1000))
                            .setLocationQuality(
                                    LocationRangingParams.LOCATION_QUALITY_HIGH_ACCURACY)
                            .build());
        }
        return new RawInitiatorRangingConfig.Builder()
            .addRawRangingDevice(rawRangingDeviceBuilder.build())
            .build();
    }

    private static OobInitiatorRangingConfig createOobInitiatorConfig(
            Context context, BleConnection bleConnection,
            LoggingListener loggingListener, String freqName,
            ConfigurationParameters configParams,
            @Nullable BluetoothDevice targetBtDevice,
            Constants.TransportType transportType,
            String peerIp, int port,
            @Nullable TransportHandle preconnectedHandle) {
        TransportHandle transportHandle;
        UUID peerUuid;
        if (preconnectedHandle != null) {
            transportHandle = preconnectedHandle;
            peerUuid = (targetBtDevice != null)
                    ? UUID.nameUUIDFromBytes(targetBtDevice.getAddress().getBytes())
                    : UUID.nameUUIDFromBytes((peerIp + ":" + port).getBytes());
        } else if (transportType == Constants.TransportType.WIFI_MDNS) {
            OobWifiMdnsClient wifiClient = new OobWifiMdnsClient(peerIp, port, loggingListener);
            if (!wifiClient.waitForSocketCreation()) {
                wifiClient.close();
                return null;
            }
            transportHandle = wifiClient;
            peerUuid = (targetBtDevice != null)
                    ? UUID.nameUUIDFromBytes(targetBtDevice.getAddress().getBytes())
                    : UUID.nameUUIDFromBytes((peerIp + ":" + port).getBytes());
        } else {
            if (targetBtDevice == null) return null;
            OobBleClient oobBleClient =
                    new OobBleClient(context, bleConnection, targetBtDevice,
                            loggingListener);
            if (!oobBleClient.waitForSocketCreation()) {
                oobBleClient.close();
                return null;
            }
            transportHandle = oobBleClient;
            peerUuid = UUID.nameUUIDFromBytes(targetBtDevice.getAddress().getBytes());
        }

        DeviceHandle.Builder deviceHandleBuilder = new DeviceHandle.Builder(
                new RangingDevice.Builder()
                        .setUuid(peerUuid).build(), transportHandle);
        if (targetBtDevice != null
                && Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.CINNAMON_BUN) {
            deviceHandleBuilder.setBluetoothDevice(targetBtDevice);
        }

        OobInitiatorRangingConfig.Builder oobInitiatorConfigBuilder =
                new OobInitiatorRangingConfig.Builder()
                        .addDeviceHandle(deviceHandleBuilder.build())
                        .setSecurityLevel(configParams.oob.securityLevel)
                        .setRangingMode(configParams.oob.mode)
                        .setSlowestRangingInterval(
                                Freq.fromName(freqName).getSlowestIntervalDuration())
                        .setFastestRangingInterval(
                                Freq.fromName(freqName).getFastestIntervalDuration());

        if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
            oobInitiatorConfigBuilder.setRangingTechnologyFilter(configParams.oob.techFilter);
        }

        return oobInitiatorConfigBuilder.build();
    }

    public static RangingPreference createInitiatorRangingPreference(
            Context context, BleConnection bleConnection,
            LoggingListener loggingListener, String rangingTechnologyName,
            String freqName, ConfigurationParameters configParams, int duration,
            @Nullable BluetoothDevice targetBtDevice,
            Constants.TransportType transportType, String peerIp, int port) {
        return createInitiatorRangingPreference(context, bleConnection,
                loggingListener, rangingTechnologyName, freqName, configParams,
                duration, targetBtDevice, transportType, peerIp, port, null);
    }

    public static RangingPreference createInitiatorRangingPreference(
            Context context, BleConnection bleConnection,
            LoggingListener loggingListener, String rangingTechnologyName,
            String freqName, ConfigurationParameters configParams, int duration,
            @Nullable BluetoothDevice targetBtDevice,
            Constants.TransportType transportType, String peerIp, int port,
            @Nullable TransportHandle preconnectedHandle) {
        RangingConfig initiatorRangingConfig = null;
        if (Technology.fromName(rangingTechnologyName).equals(Technology.OOB)) {
            initiatorRangingConfig =
                    createOobInitiatorConfig(context, bleConnection,
                            loggingListener, freqName, configParams, targetBtDevice,
                            transportType, peerIp, port, preconnectedHandle);
        } else {
            if (!Technology.fromName(rangingTechnologyName).equals(Technology.LOCATION)
                    && targetBtDevice == null) {
                return null;
            }
            initiatorRangingConfig =
                createRawInitiatorConfig(
                        context, bleConnection, loggingListener,
                        rangingTechnologyName, freqName, configParams, targetBtDevice,
                        transportType, peerIp, port, preconnectedHandle);
        }
        if (initiatorRangingConfig == null) return null;
        SessionConfig sessionConfig = new SessionConfig.Builder()
                .setSensorFusionParams(new SensorFusionParams.Builder()
                        .setSensorFusionEnabled(configParams.global.sensorFusionEnabled)
                        .build())
                .setRangingMeasurementsLimit(duration)
                .build();
        RangingPreference rangingPreference = new RangingPreference.Builder(
                RangingPreference.DEVICE_ROLE_INITIATOR, initiatorRangingConfig)
                .setSessionConfig(sessionConfig)
                .build();
        return rangingPreference;
    }

    private static RawResponderRangingConfig createRawResponderConfig(
            Context context, BleConnection bleConnection,
            LoggingListener loggingListener, String rangingTechnologyName,
            String freqName, ConfigurationParameters configParams,
            @Nullable BluetoothDevice targetBtDevice,
            Constants.TransportType transportType, int port,
            @Nullable TransportHandle preconnectedHandle) {
        UUID peerUuid;
        if (targetBtDevice != null) {
            peerUuid = UUID.nameUUIDFromBytes(targetBtDevice.getAddress().getBytes());
        } else {
            peerUuid = UUID.nameUUIDFromBytes(("server:" + port).getBytes());
        }

        RawRangingDevice.Builder rawRangingDeviceBuilder = new RawRangingDevice.Builder()
                .setRangingDevice(
                        new RangingDevice.Builder()
                                .setUuid(peerUuid)
                                .build());
        if (Technology.fromName(rangingTechnologyName).equals(Technology.UWB)) {
            if (targetBtDevice == null) return null;
            rawRangingDeviceBuilder.setUwbRangingParams(
                    new UwbRangingParams.Builder(
                            configParams.uwb.sessionId,
                            configParams.uwb.configId,
                            configParams.uwb.deviceAddress,
                            configParams.uwb.peerDeviceAddress)
                            .setComplexChannel(new UwbComplexChannel.Builder()
                                    .setChannel(configParams.uwb.channel)
                                    .setPreambleIndex(configParams.uwb.preamble)
                                    .build())
                            .setRangingUpdateRate(Freq.fromName(freqName).freq)
                            .setSessionKeyInfo(configParams.uwb.sessionKey)
                            .build());
        } else if (Technology.fromName(rangingTechnologyName).equals(Technology.BLE_CS)) {
            if (targetBtDevice == null) return null;
            rawRangingDeviceBuilder.setCsRangingParams(
                    new BleCsRangingParams.Builder(targetBtDevice.getAddress())
                            .setRangingUpdateRate(Freq.fromName(freqName).freq)
                            .setSecurityLevel(configParams.bleCs.securityLevel)
                            .build());
        } else if (Technology.fromName(rangingTechnologyName).equals(Technology.BLE_RSSI)) {
            if (targetBtDevice == null) return null;
            rawRangingDeviceBuilder.setBleRssiRangingParams(
                    new BleRssiRangingParams.Builder(targetBtDevice.getAddress())
                            .setRangingUpdateRate(Freq.fromName(freqName).freq)
                            .build());
        } else if (Technology.fromName(rangingTechnologyName).equals(Technology.WIFI_NAN_RTT)) {
            rawRangingDeviceBuilder.setRttRangingParams(
                    new RttRangingParams.Builder(configParams.wifiNanRtt.serviceName)
                            .setRangingUpdateRate(Freq.fromName(freqName).freq)
                            .setPeriodicRangingHwFeatureEnabled(
                                    configParams.wifiNanRtt.isPeriodicRangingEnabled)
                            .build());
        } else if (Technology.fromName(rangingTechnologyName).equals(Technology.WIFI_PD)
                && Constants.isAtLeastC()) {
            rawRangingDeviceBuilder.setWifiPdRangingParams(
                    new WifiPdRangingParams.Builder(configParams.wifiPd.peerMacAddress)
                            .setRangingUpdateRate(Freq.fromName(freqName).freq)
                            .setDiscoveryChannelFrequencyMhz(
                                    configParams.wifiPd.discoveryChannelFrequencyMhz)
                            .setPasnMode(configParams.wifiPd.pasnMode)
                            .setDeviceIk(configParams.wifiPd.deviceIk)
                            .setPassword(configParams.wifiPd.password)
                            .setPreambleType(configParams.wifiPd.preambleType)
                            .setResponder80211azNtbSupported(
                                    configParams.wifiPd.isResponder80211azNtbSupported)
                            .setChannelWidth(configParams.wifiPd.channelWidth)
                            .build());
        } else if (Technology.fromName(rangingTechnologyName).equals(Technology.LOCATION)) {
            TransportHandle transportHandle;
            if (preconnectedHandle != null) {
                transportHandle = preconnectedHandle;
            } else if (transportType == Constants.TransportType.WIFI_MDNS) {
                OobWifiMdnsServer wifiServer = new OobWifiMdnsServer(port, loggingListener);
                if (!wifiServer.waitForSocketCreation()) {
                    wifiServer.close();
                    return null;
                }
                transportHandle = wifiServer;
            } else {
                if (targetBtDevice == null) return null;
                OobBleServer oobBleServer =
                        new OobBleServer(context, bleConnection, targetBtDevice,
                                loggingListener);
                if (!oobBleServer.waitForSocketCreation()) {
                    oobBleServer.close();
                    return null;
                }
                transportHandle = oobBleServer;
            }

            rawRangingDeviceBuilder.setLocationRangingParams(
                    new LocationRangingParams.Builder(transportHandle)
                            .setUpdateInterval(Duration.ofMillis(1000))
                            .setLocationQuality(
                                    LocationRangingParams.LOCATION_QUALITY_HIGH_ACCURACY)
                            .build());
        }
        return new RawResponderRangingConfig.Builder()
            .setRawRangingDevice(rawRangingDeviceBuilder.build())
            .build();
    }

    private static OobResponderRangingConfig createOobResponderConfig(
            Context context, BleConnection bleConnection,
            LoggingListener loggingListener, String freqName,
            ConfigurationParameters configParams,
            @Nullable BluetoothDevice targetBtDevice,
            Constants.TransportType transportType,
            int port,
            @Nullable TransportHandle preconnectedHandle) {
        TransportHandle transportHandle;
        UUID peerUuid;
        if (preconnectedHandle != null) {
            transportHandle = preconnectedHandle;
            peerUuid = (targetBtDevice != null)
                    ? UUID.nameUUIDFromBytes(targetBtDevice.getAddress().getBytes())
                    : UUID.nameUUIDFromBytes(("server:" + port).getBytes());
        } else if (transportType == Constants.TransportType.WIFI_MDNS) {
            OobWifiMdnsServer wifiServer = new OobWifiMdnsServer(port, loggingListener);
            if (!wifiServer.waitForSocketCreation()) {
                wifiServer.close();
                return null;
            }
            transportHandle = wifiServer;
            peerUuid = (targetBtDevice != null)
                    ? UUID.nameUUIDFromBytes(targetBtDevice.getAddress().getBytes())
                    : UUID.nameUUIDFromBytes(("server:" + port).getBytes());
        } else {
            if (targetBtDevice == null) return null;
            OobBleServer oobBleServer =
                    new OobBleServer(context, bleConnection, targetBtDevice,
                            loggingListener);
            if (!oobBleServer.waitForSocketCreation()) {
                oobBleServer.close();
                return null;
            }
            transportHandle = oobBleServer;
            peerUuid = UUID.nameUUIDFromBytes(targetBtDevice.getAddress().getBytes());
        }
        return new OobResponderRangingConfig.Builder(
                new DeviceHandle.Builder(
                        new RangingDevice.Builder()
                                .setUuid(peerUuid)
                                .build(),
                        transportHandle).build())
            .build();
    }

    public static RangingPreference createResponderRangingPreference(
            Context context, BleConnection bleConnection,
            LoggingListener loggingListener, String rangingTechnologyName,
            String freqName, ConfigurationParameters configParams, int duration,
            @Nullable BluetoothDevice targetBtDevice,
            Constants.TransportType transportType, int port) {
        return createResponderRangingPreference(context, bleConnection,
                loggingListener, rangingTechnologyName, freqName, configParams,
                duration, targetBtDevice, transportType, port, null);
    }

    public static RangingPreference createResponderRangingPreference(
            Context context, BleConnection bleConnection,
            LoggingListener loggingListener, String rangingTechnologyName,
            String freqName, ConfigurationParameters configParams, int duration,
            @Nullable BluetoothDevice targetBtDevice,
            Constants.TransportType transportType, int port,
            @Nullable TransportHandle preconnectedHandle) {
        RangingConfig responderRangingConfig = null;
        if (Technology.fromName(rangingTechnologyName).equals(Technology.OOB)) {
            responderRangingConfig =
                    createOobResponderConfig(context, bleConnection,
                            loggingListener, freqName, configParams, targetBtDevice,
                            transportType, port, preconnectedHandle);
        } else {
            if (!Technology.fromName(rangingTechnologyName).equals(Technology.LOCATION)
                    && targetBtDevice == null) {
                return null;
            }
            responderRangingConfig =
                createRawResponderConfig(
                        context, bleConnection, loggingListener,
                        rangingTechnologyName, freqName, configParams, targetBtDevice,
                        transportType, port, preconnectedHandle);
        }
        if (responderRangingConfig == null) return null;
        SessionConfig sessionConfig = new SessionConfig.Builder()
                .setSensorFusionParams(new SensorFusionParams.Builder()
                        .setSensorFusionEnabled(configParams.global.sensorFusionEnabled)
                        .build())
                .setRangingMeasurementsLimit(duration)
                .build();
        RangingPreference rangingPreference = new RangingPreference.Builder(
                RangingPreference.DEVICE_ROLE_RESPONDER, responderRangingConfig)
                .setSessionConfig(sessionConfig)
                .build();
        return rangingPreference;
    }
}
