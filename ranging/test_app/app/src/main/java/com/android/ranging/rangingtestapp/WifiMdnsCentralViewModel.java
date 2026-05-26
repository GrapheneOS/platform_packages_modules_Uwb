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

public class WifiMdnsCentralViewModel extends AndroidViewModel {
    private final LoggingListener mLoggingListener;
    private final MutableLiveData<SocketState> mSocketState =
            new MutableLiveData<>(SocketState.DISCONNECTED);
    private String mPeerIp = "127.0.0.1";
    private int mPort = 8888;
    @Nullable private OobWifiMdnsClient mClient = null;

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
            return (T) new WifiMdnsCentralViewModel(mApplication, mLoggingListener);
        }
    }

    public WifiMdnsCentralViewModel(
            @NonNull Application application, LoggingListener loggingListener) {
        super(application);
        mLoggingListener = loggingListener;
    }

    public LiveData<SocketState> getSocketState() {
        return mSocketState;
    }

    public void setPeerIp(String ip) {
        mPeerIp = ip;
    }

    public String getPeerIp() {
        return mPeerIp;
    }

    public int getPort() {
        return mPort;
    }

    @Nullable
    public TransportHandle getTransportHandle() {
        return mClient;
    }

    public void connect() {
        if (mClient != null) {
            mClient.shutdown();
            mClient = null;
        }
        printLog("Connecting Wi-Fi MDNS Client to: " + mPeerIp + ":" + mPort);
        mSocketState.postValue(SocketState.SCANNING);
        mClient =
                new OobWifiMdnsClient(
                        mPeerIp,
                        mPort,
                        mLoggingListener,
                        new OobWifiMdnsClient.ConnectionListener() {
                            @Override
                            public void onConnectionResult(boolean success) {
                                if (success) {
                                    printLog("Wi-Fi MDNS connected successfully");
                                    mSocketState.postValue(SocketState.CONNECTED);
                                } else {
                                    printLog("Wi-Fi MDNS connection failed");
                                    mSocketState.postValue(SocketState.DISCONNECTED);
                                    if (mClient != null) {
                                        mClient.shutdown();
                                        mClient = null;
                                    }
                                }
                            }

                            @Override
                            public void onClosed() {
                                printLog("Wi-Fi MDNS connection lost/closed");
                                mSocketState.postValue(SocketState.DISCONNECTED);
                                mClient = null;
                            }
                        });
    }

    public void disconnect() {
        printLog("Disconnecting Wi-Fi MDNS Link");
        if (mClient != null) {
            mClient.shutdown();
            mClient = null;
        }
        mSocketState.postValue(SocketState.DISCONNECTED);
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        if (mClient != null) {
            mClient.shutdown();
            mClient = null;
        }
    }

    private void printLog(String log) {
        if (mLoggingListener != null) {
            mLoggingListener.log(log);
        }
    }
}
