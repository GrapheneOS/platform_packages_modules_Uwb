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

import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;
import androidx.lifecycle.ViewModelProvider;

import java.text.DecimalFormat;
import java.util.ArrayList;

/** The fragment holds the initiator of channel sounding. */
@SuppressWarnings("SetTextI18n")
public class ResponderFragment extends Fragment {

    private static final DecimalFormat DISTANCE_DECIMAL_FMT = new DecimalFormat("0.00");

    private ArrayAdapter<String> mTechnologyArrayAdapter;
    private ArrayAdapter<String> mFreqArrayAdapter;
    private ArrayAdapter<String> mDurationArrayAdapter;
    private TextView mDistanceText;
    private CanvasView mDistanceCanvasView;
    private Spinner mSpinnerTechnology;
    private Spinner mSpinnerFreq;
    private Spinner mSpinnerDuration;
    private Button mButton;
    private LinearLayout mDistanceViewLayout;

    private BleConnectionPeripheralViewModel mBleConnectionViewModel;
    private WifiMdnsPeripheralViewModel mWifiMdnsPeripheralViewModel;
    private DistanceMeasurementViewModel mDistanceMeasurementViewModel;
    private LoggingListener mLoggingListener;

    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View root = inflater.inflate(R.layout.fragment_responder, container, false);
        Fragment bleConnectionFragment = new BleConnectionPeripheralFragment();
        FragmentTransaction transaction = getChildFragmentManager().beginTransaction();
        transaction.replace(R.id.init_ble_connection_container, bleConnectionFragment).commit();

        mButton = (Button) root.findViewById(R.id.btn_measure);
        mSpinnerTechnology = (Spinner) root.findViewById(R.id.spinner_dm_tech);
        mSpinnerFreq = (Spinner) root.findViewById(R.id.spinner_freq);
        mSpinnerDuration = (Spinner) root.findViewById(R.id.spinner_duration);
        mDistanceViewLayout = (LinearLayout) root.findViewById(R.id.layout_distance_view);
        mDistanceText = new TextView(getContext());
        mDistanceViewLayout.addView(mDistanceText);
        mDistanceText.setText("0.00 m");
        mDistanceText.setTextSize(96);
        mDistanceText.setGravity(Gravity.END);
        mDistanceCanvasView = new CanvasView(getContext(), "Distance");
        mDistanceCanvasView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1200));
        mDistanceViewLayout.addView(mDistanceCanvasView);
        mLoggingListener = new LoggingListener(requireContext().getApplicationContext(), true);
        return root;
    }

    public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mButton.setEnabled(false);
        mTechnologyArrayAdapter =
                new ArrayAdapter<String>(
                        getContext(), android.R.layout.simple_spinner_item, new ArrayList<>());
        mTechnologyArrayAdapter.setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item);
        mSpinnerTechnology.setAdapter(mTechnologyArrayAdapter);
        mFreqArrayAdapter =
                new ArrayAdapter<String>(
                        getContext(), android.R.layout.simple_spinner_item, new ArrayList<>());
        mFreqArrayAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        mSpinnerFreq.setAdapter(mFreqArrayAdapter);
        mDurationArrayAdapter =
                new ArrayAdapter<String>(
                        getContext(), android.R.layout.simple_spinner_item, new ArrayList<>());
        mDurationArrayAdapter.setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item);
        mSpinnerDuration.setAdapter(mDurationArrayAdapter);
        mBleConnectionViewModel =
                new ViewModelProvider(this,
                        new BleConnectionPeripheralViewModel.Factory(
                                requireActivity().getApplication(), mLoggingListener))
                        .get(BleConnectionPeripheralViewModel.class);
        mWifiMdnsPeripheralViewModel =
                new ViewModelProvider(this,
                        new WifiMdnsPeripheralViewModel.Factory(
                                requireActivity().getApplication(), mLoggingListener))
                        .get(WifiMdnsPeripheralViewModel.class);
        mDistanceMeasurementViewModel = new ViewModelProvider(
                this,
                new DistanceMeasurementViewModel.Factory(
                        requireActivity(), mBleConnectionViewModel,
                        mLoggingListener, true))
                .get(DistanceMeasurementViewModel.class);

        Button btnInfoOob = view.findViewById(R.id.btn_info_oob);
        if (btnInfoOob != null) {
            btnInfoOob.setOnClickListener(
                    v -> Constants.showOobHelpDialog(requireContext()));
        }

        RadioGroup radioGroupTransport = view.findViewById(R.id.radio_group_transport);
        radioGroupTransport.setOnCheckedChangeListener((group, checkedId) -> {
            FragmentTransaction tx = getChildFragmentManager().beginTransaction();
            if (checkedId == R.id.radio_wifi) {
                tx.replace(R.id.init_ble_connection_container,
                        new WifiMdnsPeripheralFragment()).commit();
                mDistanceMeasurementViewModel.setTransportType(
                        Constants.TransportType.WIFI_MDNS);
                mButton.setEnabled(mWifiMdnsPeripheralViewModel.getSocketState().getValue()
                        == Constants.SocketState.CONNECTED);
            } else {
                tx.replace(R.id.init_ble_connection_container,
                        new BleConnectionPeripheralFragment()).commit();
                mDistanceMeasurementViewModel.setTransportType(
                        Constants.TransportType.BLE);
                mButton.setEnabled(
                        mBleConnectionViewModel.getTargetDevice().getValue() != null);
            }
        });
        int savedTransport = SessionStatePersistence.getResponderTransport(
                requireContext(), R.id.radio_ble);
        radioGroupTransport.check(savedTransport);

        mWifiMdnsPeripheralViewModel.getSocketState().observe(
                getViewLifecycleOwner(), state -> {
                    if (radioGroupTransport.getCheckedRadioButtonId() == R.id.radio_wifi) {
                        if (state == Constants.SocketState.CONNECTED) {
                            mDistanceMeasurementViewModel.setWifiMdnsPeer(
                                    "127.0.0.1", mWifiMdnsPeripheralViewModel.getPort());
                            mDistanceMeasurementViewModel.setWifiMdnsTransportHandle(
                                    mWifiMdnsPeripheralViewModel.getTransportHandle());
                            mButton.setEnabled(true);
                        } else {
                            mDistanceMeasurementViewModel.setWifiMdnsTransportHandle(null);
                            mButton.setEnabled(false);
                        }
                    }
                });

        mBleConnectionViewModel
                .getTargetDevice()
                .observe(
                        getViewLifecycleOwner(),
                        targetDevice -> {
                            mDistanceMeasurementViewModel.setTargetDevice(targetDevice);
                            if (radioGroupTransport.getCheckedRadioButtonId()
                                    != R.id.radio_wifi) {
                                mButton.setEnabled(true);
                            }
                        });
        mDistanceMeasurementViewModel
                .getSessionState()
                .observe(
                        getViewLifecycleOwner(),
                        state-> {
                            switch (state) {
                                case STARTED:
                                    mButton.setText(R.string.stop_measurement);
                                    mDistanceCanvasView.cleanUp();
                                    mButton.setClickable(true);
                                    break;
                                case STOPPED:
                                    mButton.setText(R.string.start_measurement);
                                    mButton.setClickable(true);
                                    break;
                                case STARTING:
                                    mButton.setText(R.string.starting_measurement);
                                    mButton.setClickable(false);
                                    break;
                                case STOPPING:
                                    mButton.setText(R.string.stopping_measurement);
                                    mButton.setClickable(false);
                                    break;
                            }
                        });
        mDistanceMeasurementViewModel
                .getDistanceResult()
                .observe(
                        getViewLifecycleOwner(),
                        distanceResult -> {
                            mDistanceCanvasView.addNode(
                                    distanceResult.technology,
                                    distanceResult.distanceMeters,
                                    /* abort= */ false);
                            mDistanceText.setText(
                                    DISTANCE_DECIMAL_FMT.format(distanceResult.distanceMeters)
                                            + " m");
                        });

        mDistanceMeasurementViewModel
                .getSupportedTechnologiesLiveData()
                .observe(
                        getViewLifecycleOwner(),
                        technologies -> {
                            String currentSelection =
                                    mSpinnerTechnology.getSelectedItem() != null
                                            ? mSpinnerTechnology.getSelectedItem().toString()
                                            : null;

                            if (currentSelection == null) {
                                currentSelection = SessionStatePersistence
                                        .getResponderTech(requireContext(), "UWB");
                            }

                            mTechnologyArrayAdapter.clear();
                            mTechnologyArrayAdapter.addAll(technologies);

                            if (currentSelection != null) {
                                int index = mTechnologyArrayAdapter.getPosition(currentSelection);
                                if (index >= 0) {
                                    mSpinnerTechnology.setSelection(index);
                                }
                            }
                        });
        mFreqArrayAdapter.addAll(mDistanceMeasurementViewModel.getMeasurementFreqs());
        String savedFreq = SessionStatePersistence.getResponderFreq(requireContext(), "HIGH");
        int freqPos = mFreqArrayAdapter.getPosition(savedFreq);
        if (freqPos >= 0) {
            mSpinnerFreq.setSelection(freqPos);
        }

        mDurationArrayAdapter.addAll(mDistanceMeasurementViewModel.getMeasurementDurations());
        int savedDuration = SessionStatePersistence.getResponderDuration(requireContext(), 1000);
        int durationPos = mDurationArrayAdapter.getPosition(String.valueOf(savedDuration));
        if (durationPos >= 0) {
            mSpinnerDuration.setSelection(durationPos);
        }

        mButton.setOnClickListener(
                v -> {
                    String methodName = mSpinnerTechnology.getSelectedItem().toString();
                    String freq = mSpinnerFreq.getSelectedItem().toString();
                    int duration = Integer.parseInt(mSpinnerDuration.getSelectedItem().toString());

                    if (TextUtils.isEmpty(methodName)) {
                        printLog("the device doesn't support any distance measurement methods.");
                    }
                    SessionStatePersistence.saveResponderState(
                            requireContext(),
                            methodName,
                            freq,
                            duration,
                            radioGroupTransport.getCheckedRadioButtonId());

                    mDistanceMeasurementViewModel.toggleStartStop(methodName, freq, duration);
                });
    }

    private void printLog(String logMessage) {
        mLoggingListener.log(logMessage);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
    }
}
