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

import static android.os.Build.VERSION.CODENAME;
import static android.os.Build.VERSION.SDK_INT;

import androidx.annotation.NonNull;

import java.util.UUID;

abstract class Constants {
    static final UUID RANGING_TEST_SERVICE_UUID =
            UUID.fromString("f81d4fae-7ccc-eeee-a765-00aaaaaaaaaa");

    enum TransportType {
        BLE,
        WIFI_MDNS
    }

    enum SocketState {
        DISCONNECTED,
        LISTENING,
        SCANNING,
        CONNECTED
    }

    enum GattState {
        DISCONNECTED,
        SCANNING,
        CONNECTED,
    }

    static final UUID OOB_SERVICE =
            UUID.fromString("f81d4fae-7ccc-eeee-a765-aaaaaaaaaaaa");
    static final UUID OOB_PSM_CHARACTERISTICS =
            UUID.fromString("f81d4fae-7ccc-eeee-a765-0aaaaaaaaaaa");

    enum RangeSessionState {
        STARTING,
        STARTED,
        STOPPING,
        STOPPED
    }

    /** Checks if the device is running on a release version of Android CinnamonBun or newer */
    public static boolean isAtLeastC() {
        return SDK_INT >= 37
            || (SDK_INT == 36 && isAtLeastPreReleaseCodename("CinnamonBun"));
    }

    private static boolean isAtLeastPreReleaseCodename(@NonNull String codename) {
        // Special case "REL", which means the build is not a pre-release build.
        if ("REL".equals(CODENAME)) {
            return false;
        }
        // Otherwise lexically compare them. Return true if the build codename is equal to or
        // greater than the requested codename.
        return CODENAME.compareTo(codename) >= 0;
    }

    static void showOobHelpDialog(@NonNull android.content.Context context) {
        String msg = "<b>Default BLE Link</b><br>"
                + "For standard ranging evaluations, please retain the default "
                + "BLE Link. All pre-existing connection protocols, capability "
                + "exchanges, and ranging execution behaviors remain fully "
                + "preserved.<br><br>"
                + "<font color=\"#999999\">──────────────────────────────</font>"
                + "<br><br>"
                + "<b>Wi-Fi MDNS Link</b><br>"
                + "Designed specifically for validating the new Transient Access "
                + "Key (TAK) workflow for Channel Sounding over an Out-of-Band "
                + "channel. When selected, distance measurement execution is "
                + "automatically limited to OOB-capable technologies.<br><br>"
                + "&#8226; <b>Connection Guidelines:</b> First, ensure both the "
                + "Initiator and Responder devices are actively connected to the "
                + "identical local Wi-Fi network (or a shared personal mobile "
                + "hotspot). You can directly input the active IP address "
                + "auto-discovered and displayed on the Responder device's "
                + "screen. To verify or locate it manually, navigate to the "
                + "Responder's system settings via <i>Settings > About Phone > "
                + "Status > IP address</i>. Enter this exact IP string into the "
                + "Initiator's input box. <i>(Note: If multiple addresses are "
                + "available, prioritize standard IPv4 literals. If an IPv6 "
                + "address must be used, we strongly recommend selecting a "
                + "globally routable address starting with a <b>2001:</b> or "
                + "<b>2600:</b> prefix over Link-Local addresses starting with "
                + "<b>fe80::</b>. If a Link-Local address is used, explicitly "
                + "append the local interface suffix like <b>%wlan0</b>)</i>."
                + "<br><br>"
                + "&#8226; <b>Network Environment:</b> Many corporate or public "
                + "Wi-Fi access points enforce strict <b>Client Isolation (AP "
                + "Isolation)</b>, blocking direct peer-to-peer TCP handshake "
                + "routing. To ensure reliable socket connections, we strongly "
                + "recommend testing over a personal mobile hotspot or a "
                + "dedicated local Wi-Fi network with client isolation disabled.";

        new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle("Out-of-Band (OOB) Handshake Channels")
                .setMessage(android.text.Html.fromHtml(
                        msg, android.text.Html.FROM_HTML_MODE_COMPACT))
                .setPositiveButton("Got it", null)
                .show();
    }
}
