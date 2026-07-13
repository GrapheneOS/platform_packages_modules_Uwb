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

package com.android.server.ranging.cs;

import static android.ranging.RangingCapabilities.DISABLED_USER;
import static android.ranging.RangingCapabilities.ENABLED;
import static android.ranging.RangingCapabilities.NOT_SUPPORTED;

import android.annotation.NonNull;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothStatusCodes;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.ranging.RangingCapabilities.RangingTechnologyAvailability;
import android.ranging.RangingDevice;
import android.ranging.ble.cs.BleCsRangingCapabilities;
import android.util.Log;

import androidx.annotation.Nullable;

import com.android.server.ranging.CapabilitiesProvider;
import com.android.server.ranging.CapabilitiesProvider.CapabilitiesAdapter;
import com.android.server.ranging.CapabilitiesProvider.TechnologyAvailabilityListener;
import com.android.server.ranging.RangingInjector;
import com.android.server.ranging.RangingTechnology;
import com.android.server.ranging.blegatt.BleGattUtils;
import com.android.server.ranging.common.RangingUtils;
import com.android.server.ranging.oob.packets.BleCsCapabilitiesV1;
import com.android.server.ranging.oob.packets.BleCsCapabilitiesV4;
import com.android.server.ranging.oob.packets.Capabilities;
import com.android.server.ranging.oob.packets.Technology;

import java.util.List;
import java.util.Map;

public class CsCapabilitiesAdapter extends CapabilitiesAdapter {

    private static final String TAG = CsCapabilitiesAdapter.class.getSimpleName();

    private final Context mContext;

    private final BluetoothManager mBluetoothManager;

    /** @return true if CS is supported in the provided context, false otherwise */
    public static boolean isSupported(Context context, RangingInjector injector) {
        return context.getPackageManager()
                .hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE_CHANNEL_SOUNDING)
                && injector.isRangingTechnologyEnabled(RangingTechnology.CS);
    }

    public static Map<Technology, Capabilities> filterPeerCsCapabilities(
            Map<Technology, Capabilities> peerCapabilities,
            RangingDevice peer,
            BluetoothDevice userBluetoothDevice,
            BluetoothDevice connectedBluetoothDevice,
            BluetoothManager bluetoothManager,
            RangingInjector injector) {

        Capabilities csCapabilities = peerCapabilities.get(Technology.BleCs);

        String peripheralAddress = null;
        if (csCapabilities instanceof BleCsCapabilitiesV4 v4) {
            peripheralAddress = RangingUtils.macAddressToString(v4.getAddress());
        } else if (csCapabilities instanceof BleCsCapabilitiesV1 v1) {
            peripheralAddress = RangingUtils.macAddressToString(v1.getAddress());
        } else {
            Log.i(TAG, "Invalid CS capabilities " + csCapabilities.getClass().getName());
            Log.i(TAG, "Skipping CS capability for peer " + peer);
            peerCapabilities.remove(Technology.BleCs);
            return peerCapabilities;
        }

        BluetoothDevice bondedBluetoothDevice =
                BleGattUtils.getBondedBluetoothDevice(
                        userBluetoothDevice != null ? userBluetoothDevice.getAddress() : null,
                        peripheralAddress,
                        injector);

        if (RangingInjector.isFlagEnabled("rangingStackUpdates26Q4")) {
            if (bondedBluetoothDevice == null
                    && connectedBluetoothDevice != null
                    && connectedBluetoothDevice.getBondState() == BluetoothDevice.BOND_BONDED) {
                bondedBluetoothDevice = connectedBluetoothDevice;
            }
        }

        boolean isConnected = false;
        if (bondedBluetoothDevice != null && bluetoothManager != null) {
            isConnected =
                    bluetoothManager.getConnectionState(
                                    bondedBluetoothDevice, android.bluetooth.BluetoothProfile.GATT)
                            == android.bluetooth.BluetoothProfile.STATE_CONNECTED;
        }

        if (bondedBluetoothDevice == null) {
            Log.v(
                    TAG,
                    "Skipping "
                            + Technology.BleCs
                            + " because no Bluetooth bond exists with peer "
                            + peer);
            peerCapabilities.remove(Technology.BleCs);
        } else if (!isConnected) {
            Log.v(
                    TAG,
                    "Skipping "
                            + Technology.BleCs
                            + ", "
                            + Technology.BleRssi
                            + " because peer is not GATT connected "
                            + peer);
            peerCapabilities.remove(Technology.BleCs);
            peerCapabilities.remove(Technology.BleRssi);
        } else {
            Log.v(TAG, "Filtered CS Capabilities for peer " + peer);
            Log.v(
                    TAG,
                    "Pseudo address: "
                            + RangingUtils.toAnonymizedMacAddress(
                                    bondedBluetoothDevice.getAddress()));
            Log.v(
                    TAG,
                    "Identity address: "
                            + RangingUtils.toAnonymizedMacAddress(
                                    bondedBluetoothDevice.getIdentityAddress()));

            String address = bondedBluetoothDevice.getAddress();
            if (csCapabilities instanceof BleCsCapabilitiesV4 v4) {
                csCapabilities =
                        new BleCsCapabilitiesV4.Builder()
                                .setSecurityLevels(v4.getSecurityLevels())
                                .setAddress(RangingUtils.macAddressToBytes(address))
                                .setGattServiceUuid(v4.getGattServiceUuid())
                                .build();
            } else if (csCapabilities instanceof BleCsCapabilitiesV1 v1) {
                csCapabilities =
                        new BleCsCapabilitiesV1.Builder()
                                .setSecurityLevels(v1.getSecurityLevels())
                                .setAddress(RangingUtils.macAddressToBytes(address))
                                .build();
            }
            peerCapabilities.put(Technology.BleCs, csCapabilities);
            // If BleCs is present, remove BleRssi
            peerCapabilities.remove(Technology.BleRssi);
        }
        return peerCapabilities;
    }

    @Override
    public @RangingTechnologyAvailability int getAvailability() {
        if (mBluetoothManager == null) {
            return NOT_SUPPORTED;
        }
        BluetoothAdapter adapter = mBluetoothManager.getAdapter();
        if (adapter == null) {
            return NOT_SUPPORTED;
        }
        if (adapter.getState() == BluetoothAdapter.STATE_ON) {
            if (adapter.isDistanceMeasurementSupported()
                    == BluetoothStatusCodes.FEATURE_SUPPORTED) {
                return ENABLED;
            } else {
                return NOT_SUPPORTED;
            }
        } else {
            return DISABLED_USER;
        }
    }

    @Override
    public @Nullable BleCsRangingCapabilities getCapabilities() {
        if (getAvailability() == ENABLED) {
            try {
                BluetoothAdapter btAdapter = mContext
                        .getSystemService(BluetoothManager.class).getAdapter();

                return new BleCsRangingCapabilities.Builder()
                        .setSupportedSecurityLevels(List.copyOf(btAdapter
                                .getDistanceMeasurementManager()
                                .getChannelSoundingSupportedSecurityLevels()))
                        .build();
            } catch (UnsupportedOperationException | NullPointerException e) {
                Log.e(TAG, "Failed to get channel sounding capabilities: " + e);
                return null;
            }
        } else {
            return null;
        }
    }

    private BluetoothStateChangeReceiver mReceiver = null;

    public CsCapabilitiesAdapter(
            @NonNull Context context, @NonNull TechnologyAvailabilityListener listener,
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
