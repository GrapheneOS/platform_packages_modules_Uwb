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

import android.app.Activity;
import android.bluetooth.BluetoothDevice;
import android.ranging.oob.TransportHandle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import java.util.List;

/** ViewModel for the Initiator/Responder. */
public class DistanceMeasurementViewModel extends AndroidViewModel {

    public static class DistanceResult {
        public final int technology;
        public final double distanceMeters;
        public DistanceResult(int technology, double distanceMeters) {
            this.technology = technology;
            this.distanceMeters = distanceMeters;
        }
    }

    private final MutableLiveData<Constants.RangeSessionState> mSessionState =
            new MutableLiveData<>(Constants.RangeSessionState.STOPPED);

    private final MutableLiveData<DistanceResult> mDistanceResult = new MutableLiveData<>();

    private final DistanceMeasurementManager
            mDistanceMeasurementManager;

    private final MutableLiveData<List<String>> mSupportedTechnologies = new MutableLiveData<>();

    LiveData<List<String>> getSupportedTechnologiesLiveData() {
        return mSupportedTechnologies;
    }

    public static class Factory implements ViewModelProvider.Factory {
        private Activity mActivity;
        private BleConnection mBleConnection;
        private LoggingListener mLoggingListener;
        private boolean mIsResponder;

        public Factory(Activity activity,
                       BleConnection bleConnection,
                       LoggingListener loggingListener,
                       boolean isResponder) {
            mActivity = activity;
            mBleConnection = bleConnection;
            mLoggingListener = loggingListener;
            mIsResponder = isResponder;
        }

        @Override
        public <T extends ViewModel> T create(Class<T> modelClass) {
            return (T) new DistanceMeasurementViewModel(
                    mActivity, mBleConnection, mLoggingListener, mIsResponder);
        }
    }

    public DistanceMeasurementViewModel(@NonNull Activity activity,
                                        BleConnection bleConnection,
                                        LoggingListener loggingListener,
                                        boolean isResponder) {
        super(activity.getApplication());
        mDistanceMeasurementManager =
                new DistanceMeasurementManager(
                        activity,
                        bleConnection,
                        mCallback,
                        loggingListener,
                        isResponder);
    }

    void setTargetDevice(@Nullable BluetoothDevice targetDevice) {
        mDistanceMeasurementManager.setTargetDevice(targetDevice);
    }

    void setTransportType(Constants.TransportType transportType) {
        mDistanceMeasurementManager.setTransportType(transportType);
        mSupportedTechnologies.postValue(
                mDistanceMeasurementManager.getSupportedTechnologies());
    }

    void setWifiMdnsPeer(String ip, int port) {
        mDistanceMeasurementManager.setWifiMdnsPeer(ip, port);
    }

    void setWifiMdnsTransportHandle(@Nullable TransportHandle handle) {
        mDistanceMeasurementManager.setWifiMdnsTransportHandle(handle);
    }

    LiveData<Constants.RangeSessionState> getSessionState() {
        return mSessionState;
    }

    LiveData<DistanceResult> getDistanceResult() {
        return mDistanceResult;
    }

    List<String> getSupportedTechnologies() {
        return mDistanceMeasurementManager.getSupportedTechnologies();
    }

    List<String> getMeasurementFreqs() {
        return mDistanceMeasurementManager.getMeasurementFreqs();
    }

    List<String> getMeasurementDurations() {
        return mDistanceMeasurementManager.getMeasureDurationsInIntervalRounds();
    }

    void toggleStartStop(String technology, String freq, int duration) {
        if (mSessionState.getValue() == Constants.RangeSessionState.STOPPED) {
            boolean success =
                    mDistanceMeasurementManager.start(
                            technology, freq, duration);
            if (success) {
                mSessionState.postValue(Constants.RangeSessionState.STARTING);
            } else {
                mSessionState.postValue(Constants.RangeSessionState.STOPPED);
            }
        } else {
            mDistanceMeasurementManager.stop();
            mSessionState.postValue(Constants.RangeSessionState.STOPPING);
        }
    }

    private DistanceMeasurementManager.Callback mCallback =
            new DistanceMeasurementManager.Callback() {
                @Override
                public void onStartSuccess() {
                    mSessionState.postValue(Constants.RangeSessionState.STARTED);
                }

                @Override
                public void onStartFail() {
                    mSessionState.postValue(Constants.RangeSessionState.STOPPED);
                }

                @Override
                public void onStop() {
                    mSessionState.postValue(Constants.RangeSessionState.STOPPED);
                }

                @Override
                public void onDistanceResult(int technology, double distanceMeters) {
                    mDistanceResult.postValue(new DistanceResult(technology, distanceMeters));
                }

                @Override
                public void onCapabilitiesChanged(List<String> technologies) {
                    mSupportedTechnologies.postValue(technologies);
                }
            };
}
