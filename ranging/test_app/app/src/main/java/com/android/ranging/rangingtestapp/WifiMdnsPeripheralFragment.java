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

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.android.ranging.rangingtestapp.Constants.SocketState;
import com.google.common.base.Ascii;

public class WifiMdnsPeripheralFragment extends Fragment {

    private WifiMdnsPeripheralViewModel mViewModel;
    private Button mBtnListen;
    private TextView mTextListenStatus;
    private TextView mTextDeviceIps;
    private TextView mTextConnectedPeerPeripheral;

    public static WifiMdnsPeripheralFragment newInstance() {
        return new WifiMdnsPeripheralFragment();
    }

    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        View root = inflater.inflate(
                R.layout.fragment_wifi_mdns_connection_peripheral, container, false);
        mBtnListen = root.findViewById(R.id.btn_listen);
        mTextListenStatus = root.findViewById(R.id.text_listen_status);
        mTextDeviceIps = root.findViewById(R.id.text_device_ips);
        mTextConnectedPeerPeripheral = root.findViewById(R.id.text_connected_peer_peripheral);
        return root;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mViewModel = new ViewModelProvider(requireParentFragment())
                .get(WifiMdnsPeripheralViewModel.class);

        if (mTextDeviceIps != null) {
            mTextDeviceIps.setText(getLocalIpAddressString());
        }

        mViewModel.getSocketState().observe(getViewLifecycleOwner(), state -> {
            if (state == SocketState.LISTENING || state == SocketState.CONNECTED) {
                mBtnListen.setText("Stop Advertising");
                mTextListenStatus.setText("Listening on port: " + mViewModel.getPort());
                if (mTextDeviceIps != null) {
                    mTextDeviceIps.setText(getLocalIpAddressString());
                }
            } else {
                mBtnListen.setText("Start Advertising");
                mTextListenStatus.setText("Port: " + mViewModel.getPort());
                if (mTextConnectedPeerPeripheral != null) {
                    mTextConnectedPeerPeripheral.setText("Connected Peer: None");
                }
            }
        });

        mViewModel.getConnectedPeer().observe(getViewLifecycleOwner(), peer -> {
            if (mTextConnectedPeerPeripheral != null
                    && (mViewModel.getSocketState().getValue() == SocketState.LISTENING
                            || mViewModel.getSocketState().getValue() == SocketState.CONNECTED)) {
                mTextConnectedPeerPeripheral.setText("Connected Peer: " + peer);
            }
        });

        mBtnListen.setOnClickListener(v -> {
            if (mViewModel.getSocketState().getValue() == SocketState.LISTENING
                    || mViewModel.getSocketState().getValue() == SocketState.CONNECTED) {
                mViewModel.stopListening();
            } else {
                mViewModel.startListening();
            }
        });
    }

    private String getLocalIpAddressString() {
        android.content.Context context = getContext();
        if (context != null) {
            try {
                android.net.wifi.WifiManager wifiManager =
                        (android.net.wifi.WifiManager) context.getApplicationContext()
                                .getSystemService(android.content.Context.WIFI_SERVICE);
                if (wifiManager != null) {
                    int ipAddress = wifiManager.getConnectionInfo().getIpAddress();
                    if (ipAddress != 0) {
                        String ipv4 = String.format(java.util.Locale.US, "%d.%d.%d.%d",
                                (ipAddress & 0xff), (ipAddress >> 8 & 0xff),
                                (ipAddress >> 16 & 0xff), (ipAddress >> 24 & 0xff));
                        return "My IP: " + ipv4;
                    }
                }
            } catch (Exception e) {
                // ignore
            }
        }

        StringBuilder sb = new StringBuilder("My IP: ");
        String ipv4 = null;
        String ipv6 = null;
        try {
            java.util.Enumeration<java.net.NetworkInterface> interfaces =
                    java.net.NetworkInterface.getNetworkInterfaces();
            if (interfaces != null) {
                for (java.net.NetworkInterface intf : java.util.Collections.list(interfaces)) {
                    if (intf.isLoopback()) continue;
                    String name = intf.getName();
                    // Exclude cellular (rmnet) and virtual (dummy) adapters
                    if (name == null || (!name.startsWith("wlan")
                            && !name.startsWith("softap"))) continue;

                    java.util.Enumeration<java.net.InetAddress> addrs =
                            intf.getInetAddresses();
                    if (addrs != null) {
                        for (java.net.InetAddress addr : java.util.Collections.list(addrs)) {
                            if (addr.isLoopbackAddress()) continue;
                            String hostAddr = addr.getHostAddress();
                            if (hostAddr == null) continue;
                            if (addr instanceof java.net.Inet4Address) {
                                if (ipv4 == null) ipv4 = hostAddr;
                            } else if (addr instanceof java.net.Inet6Address) {
                                if (!Ascii.toLowerCase(hostAddr).startsWith("fe80")
                                        || ipv6 == null) {
                                    ipv6 = hostAddr;
                                }
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            // Ignore network discovery exceptions
        }
        if (ipv4 != null) {
            sb.append(ipv4);
            if (ipv6 != null) sb.append(" | ").append(ipv6);
        } else if (ipv6 != null) {
            sb.append(ipv6);
        } else {
            return "My IP: Please connect to a Wi-Fi network";
        }
        return sb.toString();
    }
}
