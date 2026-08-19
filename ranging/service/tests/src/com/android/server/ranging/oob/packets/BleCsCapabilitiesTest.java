/*
 * Copyright 2025 The Android Open Source Project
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

package com.android.server.ranging.oob.packets;

import static com.android.server.ranging.common.RangingUtils.bitset;
import static com.android.server.ranging.common.RangingUtils.macAddressToBytes;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import com.google.common.primitives.Bytes;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.List;

@RunWith(JUnit4.class)
public final class BleCsCapabilitiesTest {

    private static final String FAKE_MAC_ADDRESS = "AC:37:43:BC:A9:28";

    private static final byte[]FAKE_GATT_SERVICE_UUID =
            new byte[]{
                    0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07,
                    0x08, 0x09, 0x0a, 0x0b, 0x0c, 0x0d, 0x0e, 0x0f,
            };

    private static final short FAKE_L2CAP_PSM = 255;

    private static final BleCsCapabilitiesV1 CS_CAPABILITIES_V1 =
            new BleCsCapabilitiesV1.Builder()
                    .setSecurityLevels((byte) bitset(List.of(2, 4)))
                    .setAddress(macAddressToBytes(FAKE_MAC_ADDRESS))
                    .build();

    private static final BleCsCapabilitiesV4 CS_CAPABILITIES_V4 =
            new BleCsCapabilitiesV4.Builder()
                    .setSecurityLevels((byte) bitset(List.of(2, 4)))
                    .setAddress(macAddressToBytes(FAKE_MAC_ADDRESS))
                    .setGattServiceUuid(FAKE_GATT_SERVICE_UUID)
                    .setL2capPsm(FAKE_L2CAP_PSM)
                    .setTakInitiatorAuthToken(new byte[16])
                    .setTakKey(new byte[16])
                    .setTakSupported(true)
                    .build();

    private static final byte[] csTechHeaderV1Bytes =
            new byte[]{
                    // Technology Id
                    0x01,
                    // Size
                    0x09,
            };

    private static final byte[] csTechHeaderV4Bytes =
            new byte[] {
                // Technology Id
                0x01,
                // Size = 1 (security_levels) + 6 (address) + 16 (gatt_service_uuid)
                // + 2 (l2cap_psm) + 16 (tak_initiator_auth_token)
                // + 16 (tak_key) + 1 (tak_supported)
                // + 2 (offset) = 60 (0x3C)
                0x3C,
            };

    private static final byte[] unknownTechHeaderBytes =
            new byte[]{
                    // Technology Id
                    0x09,
                    // Size
                    0x09,
            };

    private static final byte[] csCapabilityV1Bytes =
            new byte[]{
                    // Supported Security Types
                    0x14,
                    // Bluetooth Address
                    (byte) 0xAC,
                    0x37,
                    0x43,
                    (byte) 0xBC,
                    (byte) 0xA9,
                    0x28,
            };

    private static final byte[] csCapabilityV4Bytes =
            Bytes.concat(
                    csCapabilityV1Bytes,
                    FAKE_GATT_SERVICE_UUID,
                    // l2cap_psm (2) [255 -> 0x00FF in little endian -> 0xFF, 0x00]
                    new byte[] {(byte) 0xFF, 0x00},
                    // tak_initiator_auth_token (16), tak_key (16)
                    new byte[32],
                    new byte[] {0x01} // tak_supported (true)
                    );

    private static final byte[] csCapabilityV1WithHeaderBytes =
            Bytes.concat(csTechHeaderV1Bytes, csCapabilityV1Bytes);

    private static final byte[] csCapabilityV4WithHeaderBytes =
            Bytes.concat(csTechHeaderV4Bytes, csCapabilityV4Bytes);

    @Test
    public void toBytes_v1_convertsCorrectly() throws Exception {
        assertThat(CS_CAPABILITIES_V1.toBytes()).isEqualTo(csCapabilityV1WithHeaderBytes);
    }

    @Test
    public void parseBytes_v1_parsesCorrectly() throws Exception {
        assertThat(BleCsCapabilitiesV1.fromBytes(csCapabilityV1WithHeaderBytes))
                .isEqualTo(CS_CAPABILITIES_V1);
    }

    @Test
    public void parseBytes_v1_invalidSize_throws() throws Exception {
        byte[] shortMessage = new byte[]{0x0A};
        assertThrows(Exception.class,
                () -> BleCsCapabilitiesV1.fromBytes(shortMessage));
    }

    @Test
    public void parseBytes_v1_mismatchedHeaderSize_throws() throws Exception {
        byte[] mismatchedHeaderSizeBytes =
                Bytes.concat(csTechHeaderV1Bytes, new byte[]{0x00, 0x05});
        assertThrows(
                Exception.class,
                () -> BleCsCapabilitiesV1.fromBytes(mismatchedHeaderSizeBytes));
    }

    @Test
    public void parseBytes_v1_invalidTechnologyId_throws() throws Exception {
        assertThrows(
                Exception.class,
                () -> BleCsCapabilitiesV1.fromBytes(unknownTechHeaderBytes));
    }

    @Test
    public void toBytes_v4_convertsCorrectly() throws Exception {
        assertThat(CS_CAPABILITIES_V4.toBytes()).isEqualTo(csCapabilityV4WithHeaderBytes);
    }

    @Test
    public void parseBytes_v4_parsesCorrectly() throws Exception {
        assertThat(BleCsCapabilitiesV4.fromBytes(csCapabilityV4WithHeaderBytes))
                .isEqualTo(CS_CAPABILITIES_V4);
    }

    @Test
    public void parseBytes_v4_invalidSize_throws() throws Exception {
        byte[] shortMessage = new byte[]{0x0A};
        assertThrows(Exception.class,
                () -> BleCsCapabilitiesV4.fromBytes(shortMessage));
    }

    @Test
    public void parseBytes_v4_mismatchedHeaderSize_throws() throws Exception {
        byte[] mismatchedHeaderSizeBytes =
                Bytes.concat(csTechHeaderV4Bytes, new byte[]{0x00, 0x05});
        assertThrows(
                Exception.class,
                () -> BleCsCapabilitiesV4.fromBytes(mismatchedHeaderSizeBytes));
    }

    @Test
    public void parseBytes_v4_invalidTechnologyId_throws() throws Exception {
        assertThrows(
                Exception.class,
                () -> BleCsCapabilitiesV4.fromBytes(unknownTechHeaderBytes));
    }

    @Test
    public void builder_invalidGattServiceUuidLength_throws() {
        byte[] invalidUuid = new byte[15];
        assertThrows(
                IllegalArgumentException.class,
                () -> new BleCsCapabilitiesV4.Builder()
                        .setSecurityLevels((byte) bitset(List.of(2, 4)))
                        .setAddress(macAddressToBytes(FAKE_MAC_ADDRESS))
                        .setGattServiceUuid(invalidUuid)
                        .build());
    }
}
