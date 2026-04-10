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
import android.util.Log;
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
import java.util.UUID;
import java.util.concurrent.Executors;

@SuppressLint({"MissingPermission", "NewApi"})
public class DlTdoaFragment extends Fragment {

    private static final String TAG = "DlTdoaFragment";

    private ConfigurationParameters mConfigParams;
    private Button mStartBtn;
    private TextView mScanStatus;
    private LinearLayout mAnchorsView;

    private WifiManager mWifiManager;
    private BluetoothLeScanner mBleScanner;
    private RangingManager mRangingManager;
    private RangingSession mSessionHandle;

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
            Log.e(TAG, "Failed to parse rangingRoundIndexes", e);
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
            List<ScanFilter> filters = new ArrayList<>();
            // We just scan everything and filter by name/UUID in the callback, or add filter if
            // UUID is valid.
            mBleScanner.startScan(filters, settings, mBleScanCallback);
            mIsScanning = true;
        }
    }

    private final BroadcastReceiver mWifiScanReceiver =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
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
                                            Log.d(
                                                    TAG,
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
                                                Log.e(TAG, "Failed to parse WiFi OOB ", e);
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
                    ScanRecord record = result.getScanRecord();
                    if (record != null) {
                        String deviceAddress = result.getDevice().getAddress();
                        if (!mBleOobRecords.containsKey(deviceAddress)) {
                            mBleOobRecords.put(deviceAddress, new LinkedHashSet<>());
                        }
                        byte[] recordBytes = record.getBytes();
                        if (recordBytes != null) {
                            mBleOobRecords
                                    .get(deviceAddress)
                                    .add(Base64.getEncoder().encodeToString(recordBytes));
                        }

                        if (!mMatchedBleDevices.contains(deviceAddress)) {
                            boolean isMatch = false;
                            try {
                                UUID expectedUuid = UUID.fromString(mConfigParams.dlTdoa.bleUuid);
                                ParcelUuid pUuid = new ParcelUuid(expectedUuid);
                                if (record.getServiceUuids() != null
                                        && record.getServiceUuids().contains(pUuid)) {
                                    isMatch = true;
                                }
                            } catch (Exception e) {
                                // Invalid UUID string, maybe we check device name?
                                if (result.getDevice().getName() != null
                                        && result.getDevice()
                                                .getName()
                                                .equals(mConfigParams.dlTdoa.bleUuid)) {
                                    isMatch = true;
                                }
                            }

                            if (isMatch) {
                                updateStatus("Found BLE Device: " + deviceAddress);
                                mMatchedBleDevices.add(deviceAddress);
                            }
                        }

                        if (mMatchedBleDevices.contains(deviceAddress)) {
                            try {
                                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                                for (String base64Bytes : mBleOobRecords.get(deviceAddress)) {
                                    baos.write(Base64.getDecoder().decode(base64Bytes));
                                }
                                byte[] configPacket = baos.toByteArray();
                                DlTdoaRangingParams params =
                                        DlTdoaRangingParams.createFromFiraConfigPacket(
                                                configPacket, getRangingRoundIndexes());
                                startDlTdoaSession(params);
                            } catch (Exception e) {
                                // Ignore and wait for more fragments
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
        Log.i(TAG, "startDlTdoaSession: Building RawRangingDevice with params: " + params);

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

            Log.i(TAG, "startDlTdoaSession: Calling createRangingSession");
            mSessionHandle =
                    mRangingManager.createRangingSession(
                            Executors.newSingleThreadExecutor(),
                            new RangingSession.Callback() {
                                @Override
                                public void onOpened() {
                                    Log.i(TAG, "onOpened: Session Opened");
                                    updateStatus("Session Opened");
                                }

                                @Override
                                public void onOpenFailed(int reason) {
                                    Log.e(
                                            TAG,
                                            "onOpenFailed: Session Open Failed with reason: "
                                                    + reason);
                                    updateStatus("Session Open Failed: " + reason);
                                    mIsRanging = false;
                                }

                                @Override
                                public void onStarted(RangingDevice peer, int technology) {
                                    Log.i(
                                            TAG,
                                            "onStarted: Session Started for peer: "
                                                    + getPeerStr(peer)
                                                    + ", technology: "
                                                    + technology);
                                    updateStatus("Session Started");
                                }

                                @Override
                                public void onResults(RangingDevice peer, RangingData data) {
                                    Log.d(TAG, "onResults: received RangingData");
                                }

                                @Override
                                public void onDlTdoaResults(
                                        RangingDevice peer, DlTdoaMeasurement measurement) {
                                    Log.d(
                                            TAG,
                                            "onDlTdoaResults: received DlTdoaMeasurement: "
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
                                    Log.i(TAG, "onStopped: Session Stopped for peer: " + peer);
                                    updateStatus("Session Stopped");
                                    mIsRanging = false;
                                }

                                @Override
                                public void onClosed(int reason) {
                                    Log.i(TAG, "onClosed: Session Closed with reason: " + reason);
                                    updateStatus("Session Closed");
                                    mIsRanging = false;
                                }
                            });
            if (mSessionHandle == null) {
                Log.e(TAG, "startDlTdoaSession: createRangingSession returned null");
                updateStatus("Failed to create session (null)");
            } else {
                Log.i(TAG, "startDlTdoaSession: createRangingSession returned a handle");
                try {
                    Log.i(TAG, "startDlTdoaSession: Starting session");
                    mSessionHandle.start(preference);
                } catch (Exception e) {
                    Log.e(TAG, "startDlTdoaSession: start failed", e);
                    updateStatus("Failed to start session");
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "startDlTdoaSession: Exception thrown during session creation", e);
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

    private String getPeerStr(RangingDevice peer) {
        if (peer.getDlTdoaUwbAddress() != null) {
            return peer.getDlTdoaUwbAddress().toString();
        }
        return peer.getUuid().toString();
    }
}
