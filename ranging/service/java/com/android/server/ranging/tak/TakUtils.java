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

package com.android.server.ranging.tak;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.os.Build;
import android.ranging.RangingDevice;
import android.ranging.oob.DeviceHandle;
import android.ranging.oob.OobInitiatorRangingConfig;

import com.android.server.ranging.RangingInjector;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;
import java.util.Set;
import java.util.UUID;

/** Utilities for TAK. */
public class TakUtils {
    private static final String TAG = TakUtils.class.getSimpleName();

    /**
     * Checks if there is a bond with the user provided Bluetooth address or the peripheral provided
     * Bluetooth address.
     *
     * @param userProvidedAddress the address provided by the user, can be null.
     * @param peripheralProvidedAddress the address provided by the peripheral, can be null.
     * @param injector the ranging injector used to retrieve bonded devices.
     * @return the matched bonded BluetoothDevice, or null if no bond is found.
     */
    public static @Nullable BluetoothDevice getBondedBluetoothDevice(
            @Nullable String userProvidedAddress,
            @Nullable String peripheralProvidedAddress,
            @NonNull RangingInjector injector) {

        if (injector == null) {
            return null;
        }
        BluetoothManager bluetoothManager =
                injector.getContext().getSystemService(BluetoothManager.class);
        android.bluetooth.BluetoothAdapter bluetoothAdapter =
                bluetoothManager != null ? bluetoothManager.getAdapter() : null;
        if (bluetoothAdapter == null) {
            return null;
        }
        Set<BluetoothDevice> bondedDevices = bluetoothAdapter.getBondedDevices();
        if (bondedDevices == null || bondedDevices.isEmpty()) {
            return null;
        }

        // 1. Prioritize user provided address
        if (userProvidedAddress != null) {
            for (BluetoothDevice device : bondedDevices) {
                String address = device.getAddress();
                String identityAddress = device.getIdentityAddress();
                if (address.equalsIgnoreCase(userProvidedAddress)
                        || (identityAddress != null
                                && identityAddress.equalsIgnoreCase(userProvidedAddress))) {
                    return device;
                }
            }
        }

        // 2. Check peripheral provided address
        if (peripheralProvidedAddress != null) {
            for (BluetoothDevice device : bondedDevices) {
                String address = device.getAddress();
                String identityAddress = device.getIdentityAddress();
                if (address.equalsIgnoreCase(peripheralProvidedAddress)
                        || (identityAddress != null
                                && identityAddress.equalsIgnoreCase(peripheralProvidedAddress))) {
                    return device;
                }
            }
        }

        return null;
    }

    /** Converts a {@link UUID} to a 16-byte array. */
    public static byte[] uuidToBytes(UUID uuid) {
        if (uuid == null) {
            return new byte[16];
        }
        ByteBuffer bb = ByteBuffer.wrap(new byte[16]);
        bb.putLong(uuid.getMostSignificantBits());
        bb.putLong(uuid.getLeastSignificantBits());
        return bb.array();
    }

    /** Converts a 16-byte array to a {@link UUID}. */
    public static UUID bytesToUuid(byte[] bytes) {
        if (bytes == null || bytes.length != 16) {
            return new UUID(0, 0);
        }
        ByteBuffer byteBuffer = ByteBuffer.wrap(bytes);
        long high = byteBuffer.getLong();
        long low = byteBuffer.getLong();
        return new UUID(high, low);
    }

    /** Bluetooth TAK is supported if API level >= 37.2 (26Q4 release) */
    public static boolean isTakSupported() {
        if (Build.VERSION.SDK_INT >= 37) {
            int fullSdk = Build.VERSION.SDK_INT_FULL;
            int major = Build.getMajorSdkVersion(fullSdk);
            int minor = Build.getMinorSdkVersion(fullSdk);

            // Returns true if it's API 38+, OR if it's exactly API 37 and minor is 2+
            return (major > 37) || (minor >= 2);
        }

        return false;
    }

    /** Extracts the user-provided BluetoothDevice from the session config. */
    public static BluetoothDevice getUserProvidedBluetoothDevice(
            OobInitiatorRangingConfig config, RangingDevice device) {
        return config.getDeviceHandles().stream()
                .filter(dh -> dh.getRangingDevice().equals(device))
                .findFirst()
                .map(DeviceHandle::getBluetoothDevice)
                .orElse(null);
    }

    /**
     * Returns true if BLE CS TAK feature is enabled via aconfig flag and DeviceConfig / overlay.
     */
    public static boolean isBleCsTakEnabled(@Nullable RangingInjector injector) {
        if (!RangingInjector.isFlagEnabled("rangingBleCsTakBugFixUpdates26Q4")) {
            return false;
        }
        if (injector != null
                && injector.getDeviceConfigFacade() != null
                && !injector.getDeviceConfigFacade().isBleCsTakEnabled()) {
            return false;
        }
        return true;
    }
}
