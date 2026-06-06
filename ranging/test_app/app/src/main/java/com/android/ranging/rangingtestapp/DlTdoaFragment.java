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

package com.android.ranging.rangingtestapp;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelUuid;
import android.ranging.DlTdoaMeasurement;
import android.ranging.RangingData;
import android.ranging.RangingDevice;
import android.ranging.RangingManager;
import android.ranging.RangingPreference;
import android.ranging.RangingSession;
import android.ranging.raw.RawDtTagRangingConfig;
import android.ranging.raw.RawRangingDevice;
import android.ranging.uwb.DlTdoaRangingParams;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.fragment.app.Fragment;

import java.io.ByteArrayOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;

@SuppressLint({"MissingPermission", "NewApi"})
public class DlTdoaFragment extends Fragment {

    private static final String TAG = "DlTdoaFragment";
    private static final ParcelUuid UUID_FFF3 =
            ParcelUuid.fromString("0000FFF3-0000-1000-8000-00805F9B34FB");
    private static final ParcelUuid UUID_FFF4 =
            ParcelUuid.fromString("0000FFF4-0000-1000-8000-00805F9B34FB");

    private ConfigurationParameters mConfigParams;
    private Button mStartBtn;
    private TextView mScanStatus;
    private LinearLayout mAnchorsView;

    private WifiManager mWifiManager;
    private BluetoothLeScanner mBleScanner;
    private RangingManager mRangingManager;
    private RangingSession mSessionHandle;
    private LoggingListener mLoggingListener;

    private boolean mIsScanning = false;
    private boolean mIsRanging = false;

    private static class AnchorResult {
        String mTimestamp;
        DlTdoaMeasurement mMeasurement;
    }

    private Map<String, AnchorResult> mAnchorResults = new HashMap<>();
    private Map<byte[], Double> mLatestTdoaMeasurements = new HashMap<>();
    private Map<String, Set<String>> mBleOobRecords = new HashMap<>();
    private Set<String> mMatchedBleDevices = new HashSet<>();

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_dl_tdoa, container, false);
        mConfigParams = ConfigurationParameters.restoreInstance(requireContext(), false);

        mStartBtn = view.findViewById(R.id.btn_scan_and_start);
        mScanStatus = view.findViewById(R.id.scan_status);
        mAnchorsView = view.findViewById(R.id.layout_anchors_view);

        mWifiManager =
                (WifiManager)
                        requireContext()
                                .getApplicationContext()
                                .getSystemService(Context.WIFI_SERVICE);
        BluetoothManager bluetoothManager =
                requireContext().getSystemService(BluetoothManager.class);
        if (bluetoothManager != null && bluetoothManager.getAdapter() != null) {
            mBleScanner = bluetoothManager.getAdapter().getBluetoothLeScanner();
        }
        mRangingManager = requireContext().getSystemService(RangingManager.class);
        mLoggingListener =
                new LoggingListener(requireContext().getApplicationContext(), false, true);

        mStartBtn.setOnClickListener(
                v -> {
                    if (mIsScanning || mIsRanging) {
                        stopAll();
                    } else {
                        startScan();
                    }
                });

        return view;
    }

    private void updateStatus(String status) {
        requireActivity().runOnUiThread(() -> mScanStatus.setText(status));
    }

    private byte[] getRangingRoundIndexes() {
        try {
            String str = mConfigParams.dlTdoa.rangingRoundIndexes;
            if (str == null) {
                return new byte[] {0, 1};
            }
            // Remove brackets and spaces
            str = str.replace("[", "").replace("]", "").replace(" ", "");
            if (str.isEmpty()) {
                return new byte[] {0, 1}; // Default
            }
            String[] parts = str.split(",");
            byte[] bytes = new byte[parts.length];
            for (int i = 0; i < parts.length; i++) {
                bytes[i] = Byte.parseByte(parts[i]);
            }
            return bytes;
        } catch (NumberFormatException e) {
            mLoggingListener.log("Failed to parse rangingRoundIndexes" + ", " + e);
            return new byte[] {0, 1}; // Default on error
        }
    }

    private void stopAll() {
        if (mIsScanning) {
            if (mConfigParams.dlTdoa.scanType == ConfigurationParameters.DlTdoa.SCAN_TYPE_WIFI) {
                requireContext().unregisterReceiver(mWifiScanReceiver);
            } else if (mConfigParams.dlTdoa.scanType
                    == ConfigurationParameters.DlTdoa.SCAN_TYPE_BLE) {
                if (ActivityCompat.checkSelfPermission(
                                requireContext(), Manifest.permission.BLUETOOTH_SCAN)
                        == PackageManager.PERMISSION_GRANTED) {
                    if (mBleScanner != null) {
                        mBleScanner.stopScan(mBleScanCallback);
                    }
                }
            }
            mIsScanning = false;
        }
        if (mIsRanging && mSessionHandle != null) {
            mSessionHandle.stop();
            mSessionHandle.close();
            mIsRanging = false;
            mSessionHandle = null;
        }
        requireActivity()
                .runOnUiThread(
                        () -> {
                            mStartBtn.setText("Start OOB scan and DL-TDOA");
                            mAnchorsView.removeAllViews();
                        });
        updateStatus("Idle");
    }

    @SuppressLint("MissingPermission")
    private void startScan() {
        mConfigParams = ConfigurationParameters.restoreInstance(requireContext(), false);
        mLatestTdoaMeasurements.clear();
        mBleOobRecords.clear();
        mMatchedBleDevices.clear();
        if (isAdded() && getActivity() != null) {
            requireActivity()
                    .runOnUiThread(
                            () -> {
                                mStartBtn.setText("Stop");
                                mAnchorsView.removeAllViews();
                            });
        }

        if (mConfigParams.dlTdoa.scanType == ConfigurationParameters.DlTdoa.SCAN_TYPE_WIFI) {
            updateStatus("Starting WiFi Scan...");
            IntentFilter intentFilter = new IntentFilter();
            intentFilter.addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
            requireContext()
                    .registerReceiver(mWifiScanReceiver, intentFilter, Context.RECEIVER_EXPORTED);
            boolean success = mWifiManager.startScan();
            if (!success) {
                updateStatus("WiFi Scan failed to start");
                stopAll();
            } else {
                mIsScanning = true;
            }
        } else if (mConfigParams.dlTdoa.scanType == ConfigurationParameters.DlTdoa.SCAN_TYPE_BLE) {
            if (mBleScanner == null) {
                updateStatus("BLE Scanner not available");
                return;
            }
            updateStatus("Starting BLE Scan...");
            ScanSettings settings =
                    new ScanSettings.Builder()
                            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                            .build();
            List<ScanFilter> filters =
                    Arrays.asList(
                            new ScanFilter.Builder().setServiceData(UUID_FFF3, new byte[0]).build(),
                            new ScanFilter.Builder()
                                    .setServiceData(UUID_FFF4, new byte[0])
                                    .build());
            mBleScanner.startScan(filters, settings, mBleScanCallback);
            mIsScanning = true;
        }
    }

    private final BroadcastReceiver mWifiScanReceiver =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (mIsRanging) return; // Already ranging skip processing OOB.
                    boolean success =
                            intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false);
                    if (success) {
                        if (ActivityCompat.checkSelfPermission(
                                        context, Manifest.permission.ACCESS_FINE_LOCATION)
                                != PackageManager.PERMISSION_GRANTED) {
                            return;
                        }
                        List<android.net.wifi.ScanResult> results = mWifiManager.getScanResults();
                        for (android.net.wifi.ScanResult result : results) {
                            mLoggingListener.log(
                                    "Wifi Scan result: " + result.SSID + "[" + result.BSSID + "]");
                            if (result.SSID != null
                                    && result.SSID.equals(mConfigParams.dlTdoa.wifiSsid)) {
                                updateStatus("Found WiFi AP: " + result.SSID);
                                if (result.getInformationElements() != null) {
                                    for (android.net.wifi.ScanResult.InformationElement ie :
                                            result.getInformationElements()) {
                                        if (ie.getId() == 221) { // VSE ID
                                            byte[] payload = new byte[ie.getBytes().remaining()];
                                            ie.getBytes().get(payload);
                                            if (payload.length < 3
                                                    || payload[0] != (byte) 0x5A
                                                    || payload[1] != (byte) 0x18
                                                    || payload[2] != (byte) 0xFF) {
                                                continue;
                                            }
                                            byte[] configPacket = new byte[payload.length + 2];
                                            configPacket[0] = (byte) 221;
                                            configPacket[1] = (byte) payload.length;
                                            System.arraycopy(
                                                    payload, 0, configPacket, 2, payload.length);
                                            mLoggingListener.log(
                                                    "WiFi OOB payload: "
                                                            + Arrays.toString(configPacket));
                                            try {
                                                DlTdoaRangingParams params =
                                                        DlTdoaRangingParams
                                                                .createFromFiraConfigPacket(
                                                                        configPacket,
                                                                        getRangingRoundIndexes());
                                                startDlTdoaSession(params);
                                                return;
                                            } catch (Exception e) {
                                                mLoggingListener.log(
                                                        "Failed to parse WiFi OOB " + ", " + e);
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            };

    private final ScanCallback mBleScanCallback =
            new ScanCallback() {
                @Override
                public void onScanResult(int callbackType, ScanResult result) {
                    if (mIsRanging) return; // Already ranging skip processing OOB.
                    ScanRecord record = result.getScanRecord();
                    if (record != null) {
                        String deviceAddress = result.getDevice().getAddress();
                        String uwbMacStr = deviceAddress;
                        if (deviceAddress != null) {
                            uwbMacStr = deviceAddress.substring(0, 5);
                        }
                        if (!mBleOobRecords.containsKey(uwbMacStr)) {
                            mBleOobRecords.put(uwbMacStr, new LinkedHashSet<>());
                        }
                        byte[] rawBytes = record.getBytes();
                        int validLength = 0;
                        while (validLength < rawBytes.length) {
                            int len = rawBytes[validLength] & 0xFF;
                            if (len == 0 || validLength + len + 1 > rawBytes.length) break;
                            validLength += len + 1;
                        }
                        byte[] recordBytes = Arrays.copyOf(rawBytes, validLength);
                        mLoggingListener.log(
                                "BLE Scan result: "
                                        + deviceAddress
                                        + " (Name: "
                                        + result.getDevice().getName()
                                        + ")"
                                        + " (UWB MAC: "
                                        + uwbMacStr
                                        + ")"
                                        + " (Service UUIDs: "
                                        + record.getServiceUuids()
                                        + ")"
                                        + " (Service Data UUIDs: "
                                        + (record.getServiceData() != null
                                                ? record.getServiceData().keySet()
                                                : "null")
                                        + ")"
                                        + " = "
                                        + Arrays.toString(recordBytes));
                        if (recordBytes != null) {
                            mBleOobRecords
                                    .get(uwbMacStr)
                                    .add(Base64.getEncoder().encodeToString(recordBytes));
                        }
                        boolean isMatch = false;
                        try {
                            if ((record.getServiceData() != null
                                            && (record.getServiceData().containsKey(UUID_FFF3)
                                                    || record.getServiceData()
                                                            .containsKey(UUID_FFF4)))
                                    || (record.getServiceUuids() != null
                                            && (record.getServiceUuids().contains(UUID_FFF3)
                                                    || record.getServiceUuids()
                                                            .contains(UUID_FFF4)))) {
                                isMatch = true;
                                mLoggingListener.log(
                                        "BLE Scan result: isMatch: "
                                                + isMatch
                                                + ", "
                                                + deviceAddress);
                            }
                        } catch (Exception e) {
                        }

                        if (!mMatchedBleDevices.contains(uwbMacStr)) {
                            if (isMatch) {
                                updateStatus("Found BLE Device: " + deviceAddress);
                                mLoggingListener.log(
                                        "Matched BLE Scan result: "
                                                + deviceAddress
                                                + " (Name: "
                                                + result.getDevice().getName()
                                                + ")"
                                                + " (UWB MAC: "
                                                + uwbMacStr
                                                + ")"
                                                + " (Service UUIDs: "
                                                + record.getServiceUuids()
                                                + ")"
                                                + " (Service Data UUIDs: "
                                                + (record.getServiceData() != null
                                                        ? record.getServiceData().keySet()
                                                        : "null")
                                                + ")"
                                                + " = "
                                                + Arrays.toString(recordBytes));
                                mMatchedBleDevices.add(uwbMacStr);
                            }
                        }

                        if (mMatchedBleDevices.contains(uwbMacStr)) {
                            try {
                                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                                List<byte[]> fragments = new ArrayList<>();
                                for (String base64Bytes : mBleOobRecords.get(uwbMacStr)) {
                                    fragments.add(Base64.getDecoder().decode(base64Bytes));
                                }
                                fragments.sort(
                                        (f1, f2) ->
                                                Integer.compare(getFragByte(f1), getFragByte(f2)));
                                for (byte[] f : fragments) {
                                    baos.write(f);
                                }
                                byte[] configPacket = baos.toByteArray();
                                mLoggingListener.log(
                                        "BLE OOB payload: " + Arrays.toString(configPacket));
                                DlTdoaRangingParams params =
                                        DlTdoaRangingParams.createFromFiraConfigPacket(
                                                configPacket, getRangingRoundIndexes());
                                startDlTdoaSession(params);
                            } catch (Exception e) {
                                // Ignore and wait for more fragments
                                mLoggingListener.log("Failed to parse BLE OOB " + ", " + e);
                            }
                        }
                    }
                }
            };

    private void startDlTdoaSession(DlTdoaRangingParams params) {
        if (mIsRanging) return;
        mIsRanging = true;
        // Stop scanning
        if (mIsScanning) {
            if (mConfigParams.dlTdoa.scanType == ConfigurationParameters.DlTdoa.SCAN_TYPE_WIFI) {
                requireContext().unregisterReceiver(mWifiScanReceiver);
            } else if (mConfigParams.dlTdoa.scanType
                    == ConfigurationParameters.DlTdoa.SCAN_TYPE_BLE) {
                if (ActivityCompat.checkSelfPermission(
                                requireContext(), Manifest.permission.BLUETOOTH_SCAN)
                        == PackageManager.PERMISSION_GRANTED) {
                    mBleScanner.stopScan(mBleScanCallback);
                }
            }
            mIsScanning = false;
        }

        updateStatus("Starting DL-TDOA Session...");
        mLoggingListener.log(
                "startDlTdoaSession: Building RawRangingDevice with params: " + params);

        try {
            RawRangingDevice rawDevice =
                    new RawRangingDevice.Builder()
                            .setRangingDevice(new RangingDevice.Builder().build())
                            .setDlTdoaRangingParams(params)
                            .build();
            RawDtTagRangingConfig dtTagConfig =
                    new RawDtTagRangingConfig.Builder(rawDevice).build();
            RangingPreference preference =
                    new RangingPreference.Builder(
                                    RangingPreference.DEVICE_ROLE_RESPONDER, dtTagConfig)
                            .build();

            mLoggingListener.log("startDlTdoaSession: Calling createRangingSession");
            mSessionHandle =
                    mRangingManager.createRangingSession(
                            Executors.newSingleThreadExecutor(),
                            new RangingSession.Callback() {
                                @Override
                                public void onOpened() {
                                    mLoggingListener.log("onOpened: Session Opened");
                                    updateStatus("Session Opened");
                                }

                                @Override
                                public void onOpenFailed(int reason) {
                                    mLoggingListener.log(
                                            "onOpenFailed: Session Open "
                                                    + "Failed with reason: "
                                                    + reason);
                                    updateStatus("Session Open Failed: " + reason);
                                    mIsRanging = false;
                                }

                                @Override
                                public void onStarted(RangingDevice peer, int technology) {
                                    mLoggingListener.log(
                                            "onStarted: Session Started for peer: "
                                                    + getPeerStr(peer)
                                                    + ", technology: "
                                                    + technology);
                                    updateStatus("Session Started");
                                }

                                @Override
                                public void onResults(RangingDevice peer, RangingData data) {
                                    mLoggingListener.log("onResults: received RangingData");
                                }

                                @Override
                                public void onDlTdoaResults(
                                        RangingDevice peer, DlTdoaMeasurement measurement) {
                                    mLoggingListener.log(
                                            "onDlTdoaResults: received "
                                                    + "DlTdoaMeasurement: "
                                                    + measurement);
                                    if (isAdded() && getActivity() != null) {
                                        requireActivity()
                                                .runOnUiThread(
                                                        () -> {
                                                            String peerStr = getPeerStr(peer);
                                                            updateMap(peerStr, measurement);
                                                        });
                                    }
                                }

                                @Override
                                public void onStopped(RangingDevice peer, int technology) {
                                    mLoggingListener.log(
                                            "onStopped: Session Stopped for peer: " + peer);
                                    updateStatus("Session Stopped");
                                    mIsRanging = false;
                                }

                                @Override
                                public void onClosed(int reason) {
                                    mLoggingListener.log(
                                            "onClosed: Session Closed with reason: " + reason);
                                    updateStatus("Session Closed");
                                    mIsRanging = false;
                                }
                            });
            if (mSessionHandle == null) {
                mLoggingListener.log("startDlTdoaSession: createRangingSession returned null");
                updateStatus("Failed to create session (null)");
            } else {
                mLoggingListener.log("startDlTdoaSession: createRangingSession returned a handle");
                try {
                    mLoggingListener.log("startDlTdoaSession: Starting session");
                    mSessionHandle.start(preference);
                } catch (Exception e) {
                    mLoggingListener.log("startDlTdoaSession: start failed" + ", " + e);
                    updateStatus("Failed to start session");
                }
            }
        } catch (Exception e) {
            mLoggingListener.log(
                    "startDlTdoaSession: Exception thrown during session creation" + ", " + e);
            updateStatus("Exception during session creation");
            mIsRanging = false;
        }
    }

    private void updateMap(String anchor, DlTdoaMeasurement result) {
        String timestamp =
                new SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(new Date());
        AnchorResult ar = new AnchorResult();
        ar.mTimestamp = timestamp;
        ar.mMeasurement = result;
        mAnchorResults.put(anchor, ar);

        mAnchorsView.removeAllViews();

        for (Map.Entry<String, AnchorResult> entry : mAnchorResults.entrySet()) {
            View anchorView =
                    LayoutInflater.from(requireContext())
                            .inflate(R.layout.item_dl_tdoa_anchor, mAnchorsView, false);

            TextView tvAnchor = anchorView.findViewById(R.id.tv_anchor_mac);
            tvAnchor.setText("Anchor: " + entry.getKey());

            TextView tvTime = anchorView.findViewById(R.id.tv_time);
            tvTime.setText(entry.getValue().mTimestamp);

            TableLayout tableResult = anchorView.findViewById(R.id.table_result);
            DlTdoaMeasurement measurement = entry.getValue().mMeasurement;

            addTableRow(tableResult, "Message Type", String.valueOf(measurement.getMessageType()));
            addTableRow(
                    tableResult,
                    "Message Control",
                    String.valueOf(measurement.getMessageControl()));
            addTableRow(tableResult, "Block Index", String.valueOf(measurement.getBlockIndex()));
            addTableRow(tableResult, "Round Index", String.valueOf(measurement.getRoundIndex()));
            addTableRow(tableResult, "Nlos", String.valueOf(measurement.getNlos()));
            addTableRow(tableResult, "AoA Azimuth", String.valueOf(measurement.getAoaAzimuth()));
            addTableRow(
                    tableResult, "AoA Azimuth FOM", String.valueOf(measurement.getAoaAzimuthFom()));
            addTableRow(
                    tableResult, "AoA Elevation", String.valueOf(measurement.getAoaElevation()));
            addTableRow(
                    tableResult,
                    "AoA Elevation FOM",
                    String.valueOf(measurement.getAoaElevationFom()));
            addTableRow(tableResult, "RSSI", String.valueOf(measurement.getRssi()));
            addTableRow(tableResult, "Tx Timestamp", Arrays.toString(measurement.getTxTimestamp()));
            addTableRow(tableResult, "Rx Timestamp", Arrays.toString(measurement.getRxTimestamp()));
            addTableRow(tableResult, "Anchor CFO", String.valueOf(measurement.getAnchorCfo()));
            addTableRow(tableResult, "CFO", String.valueOf(measurement.getCfo()));
            addTableRow(
                    tableResult,
                    "Initiator Reply Time",
                    String.valueOf(measurement.getInitiatorReplyTime()));
            addTableRow(
                    tableResult,
                    "Responder Reply Time",
                    String.valueOf(measurement.getResponderReplyTime()));
            addTableRow(
                    tableResult,
                    "Initiator Responder ToF",
                    String.valueOf(measurement.getInitiatorResponderTof()));

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                DlTdoaMeasurement.AnchorLocation anchorLocation = measurement.getAnchorLocation();
                if (anchorLocation != null) {
                    String locationStr;
                    switch (anchorLocation.getCoordinateType()) {
                        case DlTdoaMeasurement.AnchorLocation.COORDINATE_WGS84:
                            locationStr = String.valueOf(anchorLocation.getWgs84Location());
                            break;
                        case DlTdoaMeasurement.AnchorLocation.COORDINATE_RELATIVE:
                            locationStr = String.valueOf(anchorLocation.getRelativeLocation());
                            break;
                        case DlTdoaMeasurement.AnchorLocation.COORDINATE_WGS84_PLUS_Z_ELEMENT:
                            locationStr =
                                    anchorLocation.getWgs84Location()
                                            + ", "
                                            + anchorLocation.getZElementExtension();
                            break;
                        case DlTdoaMeasurement.AnchorLocation.COORDINATE_RELATIVE_PLUS_Z_ELEMENT:
                        case DlTdoaMeasurement.AnchorLocation
                                .COORDINATE_RELATIVE_WITH_Z_GRAVITY_ALIGNED:
                        case DlTdoaMeasurement.AnchorLocation
                                .COORDINATE_RELATIVE_WITH_Z_GRAVITY_ALIGNED_PLUS_Z_ELEMENT:
                            locationStr =
                                    anchorLocation.getRelativeLocation()
                                            + ", "
                                            + anchorLocation.getZElementExtension();
                            break;
                        case DlTdoaMeasurement.AnchorLocation.COORDINATE_UNKNOWN:
                        default:
                            locationStr = Arrays.toString(anchorLocation.getRawBytes());
                            break;
                    }
                    addTableRow(tableResult, "Anchor Location", locationStr);
                }
            }

            mAnchorsView.addView(anchorView);
        }
    }

    private void addTableRow(TableLayout table, String key, String value) {
        TableRow row = new TableRow(requireContext());
        TextView tvKey = new TextView(requireContext());
        tvKey.setText(key);
        tvKey.setPadding(8, 8, 8, 8);
        tvKey.setBackgroundResource(R.drawable.table_cell_border);
        TextView tvValue = new TextView(requireContext());
        tvValue.setText(value);
        tvValue.setPadding(8, 8, 8, 8);
        tvValue.setBackgroundResource(R.drawable.table_cell_border);
        row.addView(tvKey);
        row.addView(tvValue);
        table.addView(row);
    }

    private int getFragByte(byte[] config) {
        int adOffset = 0;
        while (adOffset + 3 < config.length) {
            int adLength = config[adOffset] & 0xFF;
            if (adLength < 3 || adOffset + 1 + adLength > config.length) break;
            int adType = config[adOffset + 1] & 0xFF;
            if (adType == 0x16) {
                int u0 = config[adOffset + 2] & 0xFF;
                int u1 = config[adOffset + 3] & 0xFF;
                if ((u0 == 0xF3 && u1 == 0xFF) || (u0 == 0xF4 && u1 == 0xFF)) {
                    if (adLength >= 4) {
                        return config[adOffset + 4] & 0xFF;
                    }
                }
            }
            adOffset += 1 + adLength;
        }
        return 0xFF; // Default to a high value so unknown fragments go to the end
    }

    private String getPeerStr(RangingDevice peer) {
        if (peer.getDlTdoaUwbAddress() != null) {
            return peer.getDlTdoaUwbAddress().toString();
        }
        return peer.getUuid().toString();
    }
}
