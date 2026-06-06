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
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.android.ranging.rangingtestapp.Constants.SocketState;

public class WifiMdnsCentralFragment extends Fragment {

    private WifiMdnsCentralViewModel mViewModel;
    private EditText mEditPeerIp;
    private Button mBtnConnectWifi;
    private Button mBtnClearIp;
    private android.widget.TextView mTextConnectedPeerCentral;

    public static WifiMdnsCentralFragment newInstance() {
        return new WifiMdnsCentralFragment();
    }

    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        View root = inflater.inflate(
                R.layout.fragment_wifi_mdns_connection_central, container, false);
        mEditPeerIp = root.findViewById(R.id.edit_peer_ip);
        mBtnConnectWifi = root.findViewById(R.id.btn_connect_wifi);
        mBtnClearIp = root.findViewById(R.id.btn_clear_ip);
        mTextConnectedPeerCentral = root.findViewById(R.id.text_connected_peer_central);
        return root;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mViewModel = new ViewModelProvider(requireParentFragment())
                .get(WifiMdnsCentralViewModel.class);

        android.content.SharedPreferences prefs = requireContext().getSharedPreferences(
                "wifi_mdns_prefs", android.content.Context.MODE_PRIVATE);
        String savedIp = prefs.getString("last_peer_ip", "127.0.0.1");
        mEditPeerIp.setText(savedIp);
        mViewModel.setPeerIp(savedIp);

        if (mBtnClearIp != null) {
            mBtnClearIp.setOnClickListener(v -> mEditPeerIp.setText(""));
        }

        mEditPeerIp.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(
                    CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(
                    CharSequence s, int start, int before, int count) {
                if (s != null) {
                    String ip = s.toString().trim();
                    mViewModel.setPeerIp(ip);
                    prefs.edit().putString("last_peer_ip", ip).apply();
                }
            }
            @Override
            public void afterTextChanged(Editable s) {}
        });

        mViewModel.getSocketState().observe(getViewLifecycleOwner(), state -> {
            if (state == SocketState.CONNECTED) {
                mBtnConnectWifi.setText("Disconnect Wi-Fi MDNS");
                mBtnConnectWifi.setEnabled(true);
                if (mTextConnectedPeerCentral != null) {
                    mTextConnectedPeerCentral.setText("Connected Peer: "
                            + mViewModel.getPeerIp() + ":" + mViewModel.getPort());
                }
            } else if (state == SocketState.SCANNING) {
                mBtnConnectWifi.setText("Connecting...");
                mBtnConnectWifi.setEnabled(false);
                if (mTextConnectedPeerCentral != null) {
                    mTextConnectedPeerCentral.setText("Connected Peer: Connecting...");
                }
            } else {
                mBtnConnectWifi.setText("Connect Wi-Fi MDNS");
                mBtnConnectWifi.setEnabled(true);
                if (mTextConnectedPeerCentral != null) {
                    mTextConnectedPeerCentral.setText("Connected Peer: None");
                }
            }
        });

        mBtnConnectWifi.setOnClickListener(v -> {
            if (mViewModel.getSocketState().getValue() == SocketState.CONNECTED) {
                mViewModel.disconnect();
            } else {
                String currentIp = mEditPeerIp.getText().toString().trim();
                prefs.edit().putString("last_peer_ip", currentIp).apply();
                mViewModel.connect();
            }
        });
    }
}
