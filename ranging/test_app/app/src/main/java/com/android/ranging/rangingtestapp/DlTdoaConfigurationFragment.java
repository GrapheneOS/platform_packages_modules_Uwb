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

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Spinner;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;

@SuppressLint("NewApi")
public class DlTdoaConfigurationFragment extends Fragment {

    private ConfigurationParameters mConfigParams;
    private Spinner mScanTypeSpinner;
    private TextInputEditText mRangingRoundIndexesEditText;
    private TextInputEditText mWifiSsidEditText;
    private TextInputEditText mBleUuidEditText;
    private MaterialButton mSaveBtn;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_dl_tdoa_configuration, container, false);
        mConfigParams = ConfigurationParameters.restoreInstance(requireContext(), false);

        mScanTypeSpinner = view.findViewById(R.id.dl_tdoa_scan_type_spinner);
        mRangingRoundIndexesEditText = view.findViewById(R.id.dl_tdoa_ranging_round_indexes);
        mWifiSsidEditText = view.findViewById(R.id.dl_tdoa_wifi_ssid);
        mBleUuidEditText = view.findViewById(R.id.dl_tdoa_ble_uuid);
        mSaveBtn = view.findViewById(R.id.btn_save);

        mScanTypeSpinner.setSelection(mConfigParams.dlTdoa.scanType);
        mRangingRoundIndexesEditText.setText(mConfigParams.dlTdoa.rangingRoundIndexes);
        mWifiSsidEditText.setText(mConfigParams.dlTdoa.wifiSsid);
        mBleUuidEditText.setText(mConfigParams.dlTdoa.bleUuid);

        mSaveBtn.setOnClickListener(v -> saveConfiguration());

        return view;
    }

    private void saveConfiguration() {
        mConfigParams.dlTdoa.scanType = mScanTypeSpinner.getSelectedItemPosition();
        if (mRangingRoundIndexesEditText.getText() != null) {
            mConfigParams.dlTdoa.rangingRoundIndexes =
                    mRangingRoundIndexesEditText.getText().toString();
        }
        if (mWifiSsidEditText.getText() != null) {
            mConfigParams.dlTdoa.wifiSsid = mWifiSsidEditText.getText().toString();
        }
        if (mBleUuidEditText.getText() != null) {
            mConfigParams.dlTdoa.bleUuid = mBleUuidEditText.getText().toString();
        }
        mConfigParams.saveInstance(requireContext());
        Toast.makeText(requireContext(), "Configuration saved", Toast.LENGTH_SHORT).show();
    }
}
