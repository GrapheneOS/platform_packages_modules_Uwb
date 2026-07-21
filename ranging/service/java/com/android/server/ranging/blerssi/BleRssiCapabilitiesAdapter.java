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

package com.android.server.ranging.blerssi;

import static android.ranging.RangingCapabilities.DISABLED_USER;
import static android.ranging.RangingCapabilities.ENABLED;
import static android.ranging.RangingCapabilities.NOT_SUPPORTED;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.ranging.RangingCapabilities;
import android.ranging.RangingDevice;
import android.util.Log;

import com.android.server.ranging.CapabilitiesProvider;
import com.android.server.ranging.CapabilitiesProvider.TechnologyAvailabilityListener;
import com.android.server.ranging.RangingInjector;
import com.android.server.ranging.RangingTechnology;
import com.android.server.ranging.oob.packets.Capabilities;
import com.android.server.ranging.oob.packets.Technology;

import java.util.Map;

public class BleRssiCapabilitiesAdapter extends CapabilitiesProvider.CapabilitiesAdapter {
    private static final String TAG = BleRssiCapabilitiesAdapter.class.getSimpleName();

    private final Context mContext;
    private final BluetoothManager mBluetoothManager;

    private BluetoothStateChangeReceiver mReceiver = null;

    public BleRssiCapabilitiesAdapter(
            @NonNull Context context,
            @NonNull TechnologyAvailabilityListener listener,
            @NonNull RangingInjector injector
    ) {
        super(listener);
        mContext = context;
        if (isSupported(mContext, injector)) {
            mBluetoothManager = mContext.getSystemService(BluetoothManager.class);
            mReceiver = new BluetoothStateChangeReceiver();
            IntentFilter filter = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
            mContext.registerReceiver(mReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            mBluetoothManager = null;
        }
    }

    @Override
    public void shutdown() {
        if (mReceiver != null) {
            mContext.unregisterReceiver(mReceiver);
            mReceiver = null;
        }
    }

    public static boolean isSupported(Context context, RangingInjector injector) {
        return context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
                && injector.isRangingTechnologyEnabled(RangingTechnology.RSSI);
    }

    public static Map<Technology, Capabilities> filterPeerBleRssiCapabilities(
            Map<Technology, Capabilities> peerCapabilities,
            RangingDevice peer,
            BluetoothDevice userBluetoothDevice,
            BluetoothManager bluetoothManager,
            RangingInjector injector) {

        boolean isConnected = false;
        if (userBluetoothDevice != null && bluetoothManager != null) {
            isConnected =
                    bluetoothManager.getConnectionState(
                                    userBluetoothDevice, android.bluetooth.BluetoothProfile.GATT)
                            == android.bluetooth.BluetoothProfile.STATE_CONNECTED;
        }

        if (userBluetoothDevice == null) {
            Log.v(
                    TAG,
                    "Skipping "
                            + Technology.BleRssi
                            + " because no BluetoothDevice provided for peer "
                            + peer);
            peerCapabilities.remove(Technology.BleRssi);
        } else if (!isConnected) {
            Log.v(
                    TAG,
                    "Skipping "
                            + Technology.BleRssi
                            + " because peer is not GATT connected "
                            + peer);
            peerCapabilities.remove(Technology.BleRssi);
        }

        return peerCapabilities;
    }

    @Override
    public @RangingCapabilities.RangingTechnologyAvailability int getAvailability() {
        if (mBluetoothManager == null) {
            return NOT_SUPPORTED;
        } else if (isAvailable()) {
            return ENABLED;
        } else {
            return DISABLED_USER;
        }
    }

    public boolean isAvailable() {
        if (mBluetoothManager == null || mBluetoothManager.getAdapter() == null) {
            return false;
        }
        return mBluetoothManager.getAdapter().getState() == BluetoothAdapter.STATE_ON;
    }

    @Nullable
    @Override
    public RangingCapabilities.TechnologyCapabilities getCapabilities() {
        return null;
    }

    private class BluetoothStateChangeReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            TechnologyAvailabilityListener listener = getAvailabilityListener();
            if (listener != null) {
                listener.onAvailabilityChange(
                        getAvailability(),
                        CapabilitiesProvider.AvailabilityChangedReason.SYSTEM_POLICY);
            }
        }
    }
}
