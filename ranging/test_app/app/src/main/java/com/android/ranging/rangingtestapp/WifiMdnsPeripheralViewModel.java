/*
 * Copyright 2026 The Android Open Source Project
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

import android.app.Application;
import android.ranging.oob.TransportHandle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.android.ranging.rangingtestapp.Constants.SocketState;

public class WifiMdnsPeripheralViewModel extends AndroidViewModel {
    private final LoggingListener mLoggingListener;
    private final MutableLiveData<SocketState> mSocketState =
            new MutableLiveData<>(SocketState.DISCONNECTED);
    private final MutableLiveData<String> mConnectedPeer = new MutableLiveData<>("None");
    private final int mPort = 8888;
    @Nullable private OobWifiMdnsServer mServer = null;

    public static class Factory implements ViewModelProvider.Factory {
        private final Application mApplication;
        private final LoggingListener mLoggingListener;

        public Factory(Application application, LoggingListener loggingListener) {
            mApplication = application;
            mLoggingListener = loggingListener;
        }

        @Override
        @NonNull
        public <T extends ViewModel> T create(@NonNull Class<T> modelClass) {
            return (T) new WifiMdnsPeripheralViewModel(mApplication, mLoggingListener);
        }
    }

    public WifiMdnsPeripheralViewModel(
            @NonNull Application application, LoggingListener loggingListener) {
        super(application);
        mLoggingListener = loggingListener;
    }

    public LiveData<SocketState> getSocketState() {
        return mSocketState;
    }

    public LiveData<String> getConnectedPeer() {
        return mConnectedPeer;
    }

    public int getPort() {
        return mPort;
    }

    @Nullable
    public TransportHandle getTransportHandle() {
        return mServer;
    }

    public void startListening() {
        if (mServer != null) {
            mServer.shutdown();
            mServer = null;
        }
        printLog("Starting Wi-Fi MDNS server listening on port: " + mPort);
        mConnectedPeer.postValue("Waiting for connection...");
        mSocketState.postValue(SocketState.LISTENING);
        mServer =
                new OobWifiMdnsServer(
                        mPort,
                        mLoggingListener,
                        new OobWifiMdnsServer.ConnectionListener() {
                            @Override
                            public void onConnected(String peerAddress) {
                                printLog("Wi-Fi MDNS client connected from: " + peerAddress);
                                mConnectedPeer.postValue(peerAddress);
                                mSocketState.postValue(SocketState.CONNECTED);
                            }

                            @Override
                            public void onClosed() {
                                printLog("Wi-Fi MDNS connection lost/closed");
                                mConnectedPeer.postValue("None");
                                mSocketState.postValue(SocketState.DISCONNECTED);
                                if (mServer != null) {
                                    mServer.shutdown();
                                    mServer = null;
                                }
                            }
                        });
    }

    public void stopListening() {
        printLog("Stopping Wi-Fi MDNS socket listening");
        if (mServer != null) {
            mServer.shutdown();
            mServer = null;
        }
        mConnectedPeer.postValue("None");
        mSocketState.postValue(SocketState.DISCONNECTED);
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        if (mServer != null) {
            mServer.shutdown();
            mServer = null;
        }
    }

    private void printLog(String log) {
        if (mLoggingListener != null) {
            mLoggingListener.log(log);
        }
    }
}
