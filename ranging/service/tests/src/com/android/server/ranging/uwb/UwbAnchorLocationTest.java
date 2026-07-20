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

package com.android.server.ranging.uwb;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertTrue;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class UwbAnchorLocationTest {

    @Test
    public void testFromBytesV1_Wgs84_FiRaExample() {
        // Raw Data: [0xB1, 0xB4, 0xD2, 0x32, 0x2E, 0xE1, 0x75, 0x86, 0x1F, 0x4F, 0xC0, 0xC0]
        // FiRa Shifting rules: Lat: 50.8231, Long: 12.9209, Alt: 0.1015 km
        byte[] rawData = new byte[] {
            (byte) 0xB1, (byte) 0xB4, (byte) 0xD2, (byte) 0x32,
            (byte) 0x2E, (byte) 0xE1, (byte) 0x75, (byte) 0x86,
            (byte) 0x1F, (byte) 0x4F, (byte) 0xC0, (byte) 0xC0
        };

        // [MessageControl] b6-b5: 0b01 (WGS84) -> 0x20
        int messageControl = 0b00100000;

        UwbAnchorLocation location = UwbAnchorLocation.fromBytesV1(messageControl, rawData);

        assertThat(location.getCoordinateType()).isEqualTo(UwbAnchorLocation.COORDINATE_WGS84);
        assertThat(location.getWgs84Location()).isNotNull();
        assertThat(location.getRelativeLocation()).isNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNull();

        double tolerance = 0.0001;
        assertThat(location.getWgs84Location().getLatitude()).isWithin(tolerance).of(50.8231);
        assertThat(location.getWgs84Location().getLongitude()).isWithin(tolerance).of(12.9209);
        assertThat(location.getWgs84Location().getAltitude()).isWithin(tolerance).of(0.1015);
        assertThat(location.getWgs84Location().hasAltitude()).isTrue();
    }

    @Test
    public void testFromBytesV1_Wgs84_FiRaExample2() {
        // Raw Data: 0x22, 0xB5, 0xD2, 0x32, 0x5D, 0x62, 0x75, 0x86, 0x3C, 0x90, 0x40, 0xC0
        // Expected results based on shifting rules: Lat: ~50.8231, Long: ~12.9209, Alt: 0.1018 km
        byte[] rawData = new byte[] {
            (byte) 0x22, (byte) 0xB5, (byte) 0xD2, (byte) 0x32,
            (byte) 0x5D, (byte) 0x62, (byte) 0x75, (byte) 0x86,
            (byte) 0x3C, (byte) 0x90, (byte) 0x40, (byte) 0xC0
        };

        // [MessageControl] b6-b5: 0b01 (WGS84) -> 0x20
        int messageControl = 0b00100000;

        UwbAnchorLocation location = UwbAnchorLocation.fromBytesV1(messageControl, rawData);

        assertThat(location.getCoordinateType()).isEqualTo(UwbAnchorLocation.COORDINATE_WGS84);
        assertThat(location.getWgs84Location()).isNotNull();
        assertThat(location.getRelativeLocation()).isNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNull();

        double tolerance = 0.0001;
        assertThat(location.getWgs84Location().getLatitude()).isWithin(tolerance).of(50.8231);
        assertThat(location.getWgs84Location().getLongitude()).isWithin(tolerance).of(12.9209);
        assertThat(location.getWgs84Location().getAltitude()).isWithin(tolerance).of(0.1018);
        assertThat(location.getWgs84Location().hasAltitude()).isTrue();
    }

    @Test
    public void testFromBytesV1_Wgs84_FiRaExample3() {
        // Raw Data: 0x51, 0xC2, 0xDB, 0x30, 0x4C, 0x30, 0xA5, 0x81, 0x3F, 0xF5, 0x02, 0x00
        // Expected results: Latitude 48.85843378305, Longitude 2.29445791245, Altitude 276.0004m
        byte[] rawData = new byte[] {
            (byte) 0x51, (byte) 0xC2, (byte) 0xDB, (byte) 0x30,
            (byte) 0x4C, (byte) 0x30, (byte) 0xA5, (byte) 0x81,
            (byte) 0x3F, (byte) 0xF5, (byte) 0x02, (byte) 0x00,
        };

        // [MessageControl] b6-b5: 0b01 (WGS84) -> 0x20
        int messageControl = 0b00100000;

        UwbAnchorLocation location = UwbAnchorLocation.fromBytesV1(messageControl, rawData);

        assertThat(location.getCoordinateType()).isEqualTo(UwbAnchorLocation.COORDINATE_WGS84);
        assertThat(location.getWgs84Location()).isNotNull();
        assertThat(location.getRelativeLocation()).isNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNull();

        double tolerance = 0.0001;
        assertThat(location.getWgs84Location().getLatitude()).isWithin(tolerance).of(48.8584);
        assertThat(location.getWgs84Location().getLongitude()).isWithin(tolerance).of(2.2945);
        assertThat(location.getWgs84Location().getAltitude()).isWithin(tolerance).of(0.2760);
        assertThat(location.getWgs84Location().hasAltitude()).isTrue();
    }

    @Test
    public void testFromBytesV1_Wgs84_FiRaExample4() {
        // Raw Data: 0x8F, 0xC2, 0x55, 0x25, 0x24, 0x5F, 0xFE, 0xC2, 0xD3, 0x98, 0x80, 0x00
        // Expected results: Latitude 37.3350, Longitude -122.0088, Altitude 12.0m
        byte[] rawData = new byte[] {
            (byte) 0x8F, (byte) 0xC2, (byte) 0x55, (byte) 0x25,
            (byte) 0x24, (byte) 0x5F, (byte) 0xFE, (byte) 0xC2,
            (byte) 0xD3, (byte) 0x98, (byte) 0x80, (byte) 0x00,
        };

        // [MessageControl] b6-b5: 0b01 (WGS84) -> 0x20
        int messageControl = 0b00100000;

        UwbAnchorLocation location = UwbAnchorLocation.fromBytesV1(messageControl, rawData);

        assertThat(location.getCoordinateType()).isEqualTo(UwbAnchorLocation.COORDINATE_WGS84);
        assertThat(location.getWgs84Location()).isNotNull();
        assertThat(location.getRelativeLocation()).isNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNull();

        double tolerance = 0.0001;
        assertThat(location.getWgs84Location().getLatitude()).isWithin(tolerance).of(37.3350);
        assertThat(location.getWgs84Location().getLongitude()).isWithin(tolerance).of(-122.0088);
        assertThat(location.getWgs84Location().getAltitude()).isWithin(tolerance).of(0.0120);
        assertThat(location.getWgs84Location().hasAltitude()).isTrue();
    }

    @Test
    public void testFromBytesV1_Relative_FiRaExample() {
        // Raw Data: [108, -28, -1, -12, 96, 0, 0, -74, -2, -1]
        // True Coordinate (m): (-7.06, 0.07, -0.33) -> (-7060, 70, -330) mm
        byte[] rawData = new byte[] {108, -28, -1, -12, 96, 0, 0, -74, -2, -1};

        // [MessageControl] b6-b5: 0b10 (Relative) -> 0x40
        int messageControl = 0b01000000;

        UwbAnchorLocation location = UwbAnchorLocation.fromBytesV1(messageControl, rawData);

        assertThat(location.getCoordinateType()).isEqualTo(UwbAnchorLocation.COORDINATE_RELATIVE);
        assertThat(location.getWgs84Location()).isNull();
        assertThat(location.getRelativeLocation()).isNotNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNull();

        assertThat(location.getRelativeLocation().getX()).isEqualTo(-7060);
        assertThat(location.getRelativeLocation().getY()).isEqualTo(70);
        assertThat(location.getRelativeLocation().getZ()).isEqualTo(-330);
        assertThat(location.getRelativeLocation().hasZ()).isTrue();
    }

    @Test
    public void testFromBytesV1_Relative_FiRaExample2() {
        // Raw Data: [-62, -4, -1, -7, 33, 48, 0, 102, -2, -1]
        // True Coordinate (m): (-0.83, 5.01, -0.41) -> (-830, 5010, -410) mm
        byte[] rawData = new byte[] {-62, -4, -1, -7, 33, 48, 0, 102, -2, -1};

        // [MessageControl] b6-b5: 0b10 (Relative) -> 0x40
        int messageControl = 0b01000000;

        UwbAnchorLocation location = UwbAnchorLocation.fromBytesV1(messageControl, rawData);

        assertThat(location.getCoordinateType()).isEqualTo(UwbAnchorLocation.COORDINATE_RELATIVE);
        assertThat(location.getWgs84Location()).isNull();
        assertThat(location.getRelativeLocation()).isNotNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNull();

        assertThat(location.getRelativeLocation().getX()).isEqualTo(-830);
        assertThat(location.getRelativeLocation().getY()).isEqualTo(5010);
        assertThat(location.getRelativeLocation().getZ()).isEqualTo(-410);
        assertThat(location.getRelativeLocation().hasZ()).isTrue();
    }

    @Test
    public void testFromBytesV1_Relative_FiRaExample3() {
        // Raw Data: [0, 0, 0, 8, -127, 48, 0, 0, 0, 0]
        // Calculated: X: 0, Y: 5000, Z: 0
        byte[] rawData = new byte[] {0, 0, 0, 8, -127, 48, 0, 0, 0, 0};

        // [MessageControl] b6-b5: 0b10 (Relative) -> 0x40
        int messageControl = 0b01000000;

        UwbAnchorLocation location = UwbAnchorLocation.fromBytesV1(messageControl, rawData);

        assertThat(location.getCoordinateType()).isEqualTo(UwbAnchorLocation.COORDINATE_RELATIVE);
        assertThat(location.getWgs84Location()).isNull();
        assertThat(location.getRelativeLocation()).isNotNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNull();

        assertThat(location.getRelativeLocation().getX()).isEqualTo(0);
        assertThat(location.getRelativeLocation().getY()).isEqualTo(5000);
        assertThat(location.getRelativeLocation().getZ()).isEqualTo(0);
        assertThat(location.getRelativeLocation().hasZ()).isTrue();
    }

    @Test
    public void testFromBytesV1_Relative_FiRaExample4() {
        // Raw Data: 0xA0, 0x0F, 0x00, 0x08, 0x81, 0x30, 0x00, 0xB8, 0x0B, 0x00
        // Expected results: X=4m, Y=5m, Z=3m
        byte[] rawData = new byte[] {
            (byte) 0xA0, (byte) 0x0F, (byte) 0x00, (byte) 0x08,
            (byte) 0x81, (byte) 0x30, (byte) 0x00, (byte) 0xB8,
            (byte) 0x0B, (byte) 0x00,
        };

        // [MessageControl] b6-b5: 0b10 (Relative) -> 0x40
        int messageControl = 0b01000000;

        UwbAnchorLocation location = UwbAnchorLocation.fromBytesV1(messageControl, rawData);

        assertThat(location.getCoordinateType()).isEqualTo(UwbAnchorLocation.COORDINATE_RELATIVE);
        assertThat(location.getWgs84Location()).isNull();
        assertThat(location.getRelativeLocation()).isNotNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNull();

        assertThat(location.getRelativeLocation().getX()).isEqualTo(4000);
        assertThat(location.getRelativeLocation().getY()).isEqualTo(5000);
        assertThat(location.getRelativeLocation().getZ()).isEqualTo(3000);
        assertThat(location.getRelativeLocation().hasZ()).isTrue();
    }

    @Test
    public void testFromBytesV1_Relative_FiRaExample5() {
        // Raw Data: 0x48, 0x0D, 0x00, 0x05, 0x01, 0x40, 0x00, 0xFC, 0x08, 0x00
        // Expected results: X=3.4m, Y=5.2m, Z=2.3m
        byte[] rawData = new byte[] {
            (byte) 0x48, (byte) 0x0D, (byte) 0x00, (byte) 0x05,
            (byte) 0x01, (byte) 0x40, (byte) 0x00, (byte) 0xFC,
            (byte) 0x08, (byte) 0x00,
        };

        // [MessageControl] b6-b5: 0b10 (Relative) -> 0x40
        int messageControl = 0b01000000;

        UwbAnchorLocation location = UwbAnchorLocation.fromBytesV1(messageControl, rawData);

        assertThat(location.getCoordinateType()).isEqualTo(UwbAnchorLocation.COORDINATE_RELATIVE);
        assertThat(location.getWgs84Location()).isNull();
        assertThat(location.getRelativeLocation()).isNotNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNull();

        assertThat(location.getRelativeLocation().getX()).isEqualTo(3400);
        assertThat(location.getRelativeLocation().getY()).isEqualTo(5200);
        assertThat(location.getRelativeLocation().getZ()).isEqualTo(2300);
        assertThat(location.getRelativeLocation().hasZ()).isTrue();
    }

    @Test
    public void testFromBytesV2_Wgs84_ZElement_FiRaExample1() {
        // Raw Data: 0x51, 0xC2, 0xDB, 0x30, 0x4C, 0x30, 0xA5, 0x81, 0x3F, 0xF5, 0x02, 0x00,
        //           0x30, 0x00, 0x71, 0x25, 0x00, 0x00
        // Expected results: Latitude 48.85843378305, Longitude 2.29445791245, Altitude 276.0004m
        // Expected results: Z-Element: {3, 0, 2.34, 0} (fn = 3, em = 0, ah = 2.34m and ahu = 0)

        // 0x02 = DT-Anchor location in WGS-84 coordinate system plus Z-element
        int coordinateType = 0x02;

        // b0: Presence of DT-Anchor location -> 0b1 (present)
        // b3-b1: Type of coordinates system -> 0b010 (WGS-84 coordinates system plus Z-element)
        int locationConfiguration = 0x05;

        byte[] rawData = new byte[] {
            (byte) coordinateType,
            (byte) locationConfiguration,
            (byte) 0x51, (byte) 0xC2, (byte) 0xDB, (byte) 0x30,
            (byte) 0x4C, (byte) 0x30, (byte) 0xA5, (byte) 0x81,
            (byte) 0x3F, (byte) 0xF5, (byte) 0x02, (byte) 0x00,
            (byte) 0x30, (byte) 0x00, (byte) 0x71, (byte) 0x25,
            (byte) 0x00, (byte) 0x00,
        };

        UwbAnchorLocation location = UwbAnchorLocation.fromBytesV2(rawData);

        assertThat(location.getCoordinateType()).isEqualTo(
                UwbAnchorLocation.COORDINATE_WGS84_PLUS_Z_ELEMENT);
        assertThat(location.getWgs84Location()).isNotNull();
        assertThat(location.getRelativeLocation()).isNull();
        assertThat(location.getZElementExtension()).isNotNull();
        assertThat(location.getFloorElevation()).isNull();

        double tolerance = 0.0001;
        assertThat(location.getWgs84Location().getLatitude()).isWithin(tolerance).of(48.8584);
        assertThat(location.getWgs84Location().getLongitude()).isWithin(tolerance).of(2.2945);
        assertThat(location.getWgs84Location().getAltitude()).isWithin(tolerance).of(0.2760);
        assertThat(location.getWgs84Location().hasAltitude()).isTrue();
        assertThat(location.getZElementExtension().getAnchorFloorNumber()).isWithin(tolerance)
                .of(3.0);
        assertThat(location.getZElementExtension().isAnchorFloorNumberOutOfRange()).isFalse();
        assertThat(location.getZElementExtension().getExpectedToMove()).isEqualTo(0);
        assertThat(location.getZElementExtension().getAnchorHeightAboveFloor()).isWithin(tolerance)
                .of(2.34);
        assertThat(location.getZElementExtension().isAnchorHeightAboveFloorOutOfRange()).isFalse();
        assertThat(location.getZElementExtension().getAnchorHeightAboveFloorUncertainty())
                .isEqualTo(0);
        assertThat(location.getZElementExtension().getAnchorHeightAboveFloorRange()).isNull();
    }

    @Test
    public void testFromBytesV2_Wgs84_ZElement_FiRaExample2() {
        // Raw Data: 0x6D, 0x56, 0xED, 0x06, 0x4D, 0x3B, 0xEE, 0x27, 0xA0, 0x02, 0x00, 0x00,
        //           0x30, 0x44, 0x85, 0x1F, 0x00, 0x0C
        // Expected results: Latitude 6.9271, Longitude 79.8612, Altitude 1.0374m
        // Expected results: Z-Element: {67, 1, 1.97, 12}
        //                              (floor num = 67, em = 1, ah = 1.97m and ahu = 12)

        // 0x02 = DT-Anchor location in WGS-84 coordinate system plus Z-element
        int coordinateType = 0x02;

        // b0: Presence of DT-Anchor location -> 0b1 (present)
        // b3-b1: Type of coordinates system -> 0b010 (WGS-84 coordinates system plus Z-element)
        int locationConfiguration = 0x05;

        byte[] rawData = new byte[] {
            (byte) coordinateType,
            (byte) locationConfiguration,
            (byte) 0x6D, (byte) 0x56, (byte) 0xED, (byte) 0x06,
            (byte) 0x4D, (byte) 0x3B, (byte) 0xEE, (byte) 0x27,
            (byte) 0xA0, (byte) 0x02, (byte) 0x00, (byte) 0x00,
            (byte) 0x30, (byte) 0x44, (byte) 0x85, (byte) 0x1F,
            (byte) 0x00, (byte) 0x0C,
        };

        UwbAnchorLocation location = UwbAnchorLocation.fromBytesV2(rawData);

        assertThat(location.getCoordinateType()).isEqualTo(
                UwbAnchorLocation.COORDINATE_WGS84_PLUS_Z_ELEMENT);
        assertThat(location.getWgs84Location()).isNotNull();
        assertThat(location.getRelativeLocation()).isNull();
        assertThat(location.getZElementExtension()).isNotNull();
        assertThat(location.getFloorElevation()).isNull();

        double tolerance = 0.0001;
        double margin = Math.pow(2, 11 - 12);
        assertThat(location.getWgs84Location().getLatitude()).isWithin(tolerance).of(6.9271);
        assertThat(location.getWgs84Location().getLongitude()).isWithin(tolerance).of(79.8612);
        assertThat(location.getWgs84Location().getAltitude()).isWithin(tolerance).of(0.0010);
        assertThat(location.getWgs84Location().hasAltitude()).isTrue();
        assertThat(location.getZElementExtension().getAnchorFloorNumber()).isWithin(tolerance)
                .of(67.0);
        assertThat(location.getZElementExtension().isAnchorFloorNumberOutOfRange()).isFalse();
        assertThat(location.getZElementExtension().getExpectedToMove()).isEqualTo(1);
        assertThat(location.getZElementExtension().getAnchorHeightAboveFloor()).isWithin(tolerance)
                .of(1.97);
        assertThat(location.getZElementExtension().isAnchorHeightAboveFloorOutOfRange()).isFalse();
        assertThat(location.getZElementExtension().getAnchorHeightAboveFloorUncertainty())
                .isEqualTo(12);
        assertThat(location.getZElementExtension().getAnchorHeightAboveFloorRange()).isNotNull();
        assertThat(location.getZElementExtension().getAnchorHeightAboveFloorRange().getLower())
                .isWithin(tolerance).of(1.97 - margin);
        assertThat(location.getZElementExtension().getAnchorHeightAboveFloorRange().getUpper())
                .isWithin(tolerance).of(1.97 + margin);
    }

    @Test
    public void testFromBytesV2_Relative_ZElement_FiRaExample1() {
        // Raw Data: 0xA0, 0x0F, 0x00, 0x07, 0x8E, 0xCF, 0xFF, 0xB8, 0x0B, 0x00,
        //           0x30, 0x44, 0x85, 0x1F, 0x00, 0x0C
        // Expected results: X=4m, Y=-5m, Z=3m
        // Expected results: Z-Element: {67, 1, 1.97, 12}
        //                              (floor num = 67, em = 1, ah = 1.97m and ahu = 12)

        // 0x03 = Relative coordinates plus Z-element
        int coordinateType = 0x03;

        // b0: Presence of DT-Anchor location -> 0b1 (present)
        // b3-b1: Type of coordinates system -> 0b011 (Relative coordinates system plus Z-element)
        int locationConfiguration = 0x07;

        byte[] rawData = new byte[] {
            (byte) coordinateType,
            (byte) locationConfiguration,
            (byte) 0xA0, (byte) 0x0F, (byte) 0x00, (byte) 0x07,
            (byte) 0x8E, (byte) 0xCF, (byte) 0xFF, (byte) 0xB8,
            (byte) 0x0B, (byte) 0x00, (byte) 0x30, (byte) 0x44,
            (byte) 0x85, (byte) 0x1F, (byte) 0x00, (byte) 0x0C,
        };

        UwbAnchorLocation location = UwbAnchorLocation.fromBytesV2(rawData);

        assertThat(location.getCoordinateType()).isEqualTo(
                UwbAnchorLocation.COORDINATE_RELATIVE_PLUS_Z_ELEMENT);
        assertThat(location.getWgs84Location()).isNull();
        assertThat(location.getRelativeLocation()).isNotNull();
        assertThat(location.getZElementExtension()).isNotNull();
        assertThat(location.getFloorElevation()).isNull();

        double tolerance = 0.0001;
        double margin = Math.pow(2, 11 - 12);
        assertThat(location.getRelativeLocation().getX()).isEqualTo(4000);
        assertThat(location.getRelativeLocation().getY()).isEqualTo(-5000);
        assertThat(location.getRelativeLocation().getZ()).isEqualTo(3000);
        assertThat(location.getZElementExtension().getAnchorFloorNumber()).isWithin(tolerance)
                .of(67.0);
        assertThat(location.getZElementExtension().isAnchorFloorNumberOutOfRange()).isFalse();
        assertThat(location.getZElementExtension().getExpectedToMove()).isEqualTo(1);
        assertThat(location.getZElementExtension().getAnchorHeightAboveFloor()).isWithin(tolerance)
                .of(1.97);
        assertThat(location.getZElementExtension().isAnchorHeightAboveFloorOutOfRange()).isFalse();
        assertThat(location.getZElementExtension().getAnchorHeightAboveFloorUncertainty())
                .isEqualTo(12);
        assertThat(location.getZElementExtension().getAnchorHeightAboveFloorRange()).isNotNull();
        assertThat(location.getZElementExtension().getAnchorHeightAboveFloorRange().getLower())
                .isWithin(tolerance).of(1.97 - margin);
        assertThat(location.getZElementExtension().getAnchorHeightAboveFloorRange().getUpper())
                .isWithin(tolerance).of(1.97 + margin);
    }

    @Test
    public void testFromBytesV2_Relative_ZElement_FiRaExample2() {
        // Raw Data: 0x48, 0x0D, 0x00, 0x05, 0x01, 0x40, 0x00, 0x04, 0xF7, 0xFF,
        //           0x30, 0x00, 0x71, 0x25, 0x00, 0x00
        // Expected results: X=3.4m, Y=5.2m, Z=-2.3m
        // Expected results: Z-Element: {3, 0, 2.34, 0} (fn = 3, em = 0, ah = 2.34m and ahu = 0)

        // 0x03 = Relative coordinates plus Z-element
        int coordinateType = 0x03;

        // b0: Presence of DT-Anchor location -> 0b1 (present)
        // b3-b1: Type of coordinates system -> 0b011 (Relative coordinates system plus Z-element)
        int locationConfiguration = 0x07;

        byte[] rawData = new byte[] {
            (byte) coordinateType,
            (byte) locationConfiguration,
            (byte) 0x48, (byte) 0x0D, (byte) 0x00, (byte) 0x05,
            (byte) 0x01, (byte) 0x40, (byte) 0x00, (byte) 0x04,
            (byte) 0xF7, (byte) 0xFF, (byte) 0x30, (byte) 0x00,
            (byte) 0x71, (byte) 0x25, (byte) 0x00, (byte) 0x00,
        };

        UwbAnchorLocation location = UwbAnchorLocation.fromBytesV2(rawData);

        assertThat(location.getCoordinateType()).isEqualTo(
                UwbAnchorLocation.COORDINATE_RELATIVE_PLUS_Z_ELEMENT);
        assertThat(location.getWgs84Location()).isNull();
        assertThat(location.getRelativeLocation()).isNotNull();
        assertThat(location.getZElementExtension()).isNotNull();
        assertThat(location.getFloorElevation()).isNull();

        double tolerance = 0.0001;
        assertThat(location.getRelativeLocation().getX()).isEqualTo(3400);
        assertThat(location.getRelativeLocation().getY()).isEqualTo(5200);
        assertThat(location.getRelativeLocation().getZ()).isEqualTo(-2300);
        assertThat(location.getZElementExtension().getAnchorFloorNumber()).isWithin(tolerance)
                .of(3.0);
        assertThat(location.getZElementExtension().isAnchorFloorNumberOutOfRange()).isFalse();
        assertThat(location.getZElementExtension().getExpectedToMove()).isEqualTo(0);
        assertThat(location.getZElementExtension().getAnchorHeightAboveFloor()).isWithin(tolerance)
                .of(2.34);
        assertThat(location.getZElementExtension().isAnchorHeightAboveFloorOutOfRange()).isFalse();
        assertThat(location.getZElementExtension().getAnchorHeightAboveFloorUncertainty())
                .isEqualTo(0);
        assertThat(location.getZElementExtension().getAnchorHeightAboveFloorRange()).isNull();
    }

    @Test
    public void testFromBytesV1_Wgs84_FloorElevation_FiRaExample1() {
        // Raw Data: 0x51, 0xC2, 0xDB, 0x30, 0x4C, 0x30, 0xA5, 0x81, 0x00, 0x07, 0x92, 0x20
        // Expected results: Latitude 48.85843378305, Longitude 2.29445791245
        // Floor Elevation: under ground, floor 9, 1.2m high above floor
        byte[] rawData = new byte[] {
            (byte) 0x51, (byte) 0xC2, (byte) 0xDB, (byte) 0x30,
            (byte) 0x4C, (byte) 0x30, (byte) 0xA5, (byte) 0x81,
            (byte) 0x00, (byte) 0x07, (byte) 0x92, (byte) 0x20,
        };

        // [MessageControl] b6-b5: 0b01 (WGS84) -> 0x20, b11: 0b1 (Floor Elevation) -> 0x800
        int messageControl = 0b0100000100000;

        UwbAnchorLocation location = UwbAnchorLocation.fromBytesV1(messageControl, rawData);

        assertThat(location.getCoordinateType()).isEqualTo(
                UwbAnchorLocation.COORDINATE_WGS84_WITH_FLOOR_ELEVATION);
        assertThat(location.getWgs84Location()).isNotNull();
        assertThat(location.getRelativeLocation()).isNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNotNull();

        double tolerance = 0.0001;
        assertThat(location.getWgs84Location().getLatitude()).isWithin(tolerance).of(48.8584);
        assertThat(location.getWgs84Location().getLongitude()).isWithin(tolerance).of(2.2945);
        assertTrue(Double.isNaN(location.getWgs84Location().getAltitude()));
        assertThat(location.getWgs84Location().hasAltitude()).isFalse();
        assertThat(location.getFloorElevation().getFloorNumber()).isEqualTo(-9);
        assertThat(location.getFloorElevation().getHeightAboveFloor()).isEqualTo(120);
    }

    @Test
    public void testFromBytesV1_Wgs84_FloorElevation_FiRaExample2() {
        // Raw Data: 0x15, 0x8E, 0x68, 0x25, 0x1A, 0x52, 0x09, 0x43, 0x40, 0x0C, 0xA8, 0x00
        // Expected results: Latitude 37.40841799974, Longitude -121.92718195915
        // Floor Elevation: above ground, floor 20, 2m high above floor
        byte[] rawData = new byte[] {
            (byte) 0x15, (byte) 0x8E, (byte) 0x68, (byte) 0x25,
            (byte) 0x1A, (byte) 0x52, (byte) 0x09, (byte) 0x43,
            (byte) 0x40, (byte) 0x0C, (byte) 0xA8, (byte) 0x00,
        };

        // [MessageControl] b6-b5: 0b01 (WGS84) -> 0x20, b11: 0b1 (Floor Elevation) -> 0x800
        int messageControl = 0b0100000100000;

        UwbAnchorLocation location = UwbAnchorLocation.fromBytesV1(messageControl, rawData);

        assertThat(location.getCoordinateType()).isEqualTo(
                UwbAnchorLocation.COORDINATE_WGS84_WITH_FLOOR_ELEVATION);
        assertThat(location.getWgs84Location()).isNotNull();
        assertThat(location.getRelativeLocation()).isNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNotNull();

        double tolerance = 0.0001;
        assertThat(location.getWgs84Location().getLatitude()).isWithin(tolerance).of(37.4084);
        assertThat(location.getWgs84Location().getLongitude()).isWithin(tolerance).of(-121.9272);
        assertTrue(Double.isNaN(location.getWgs84Location().getAltitude()));
        assertThat(location.getWgs84Location().hasAltitude()).isFalse();
        assertThat(location.getFloorElevation().getFloorNumber()).isEqualTo(20);
        assertThat(location.getFloorElevation().getHeightAboveFloor()).isEqualTo(200);
    }

    @Test
    public void testFromBytesV1_Relative_FloorElevation_FiRaExample1() {
        // Raw Data: 0xD0, 0x07, 0x00, 0x0B, 0x80, 0xB0, 0x00, 0x78, 0xA0, 0x00
        // Expected results: X=2m, Y=3m
        // Floor Elevation: above ground, floor 5, 1.2m high above floor
        byte[] rawData = new byte[] {
            (byte) 0xD0, (byte) 0x07, (byte) 0x00, (byte) 0x0B,
            (byte) 0x80, (byte) 0xB0, (byte) 0x00, (byte) 0x78,
            (byte) 0xA0, (byte) 0x00,
        };

        // [MessageControl] b6-b5: 0b10 (Relative) -> 0x40, b11: 0b1 (Floor Elevation) -> 0x800
        int messageControl = 0b0100001000000;

        UwbAnchorLocation location = UwbAnchorLocation.fromBytesV1(messageControl, rawData);

        assertThat(location.getCoordinateType()).isEqualTo(
                UwbAnchorLocation.COORDINATE_RELATIVE_WITH_FLOOR_ELEVATION);
        assertThat(location.getWgs84Location()).isNull();
        assertThat(location.getRelativeLocation()).isNotNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNotNull();

        assertThat(location.getRelativeLocation().getX()).isEqualTo(2000);
        assertThat(location.getRelativeLocation().getY()).isEqualTo(3000);
        assertThat(location.getRelativeLocation().getZ()).isEqualTo(Integer.MAX_VALUE);
        assertThat(location.getRelativeLocation().hasZ()).isFalse();
        assertThat(location.getFloorElevation().getFloorNumber()).isEqualTo(5);
        assertThat(location.getFloorElevation().getHeightAboveFloor()).isEqualTo(120);
    }

    @Test
    public void testFromBytesV1_Relative_FloorElevation_FiRaExample2() {
        // Raw Data: 0x3E, 0x03, 0x00, 0x09, 0x21, 0x30, 0x00, 0x28, 0x20, 0x01
        // Expected results: X=0.83m, Y= 5.01m
        // Floor Elevation: above ground, floor 9, 0.4m high above floor
        byte[] rawData = new byte[] {
            (byte) 0x3E, (byte) 0x03, (byte) 0x00, (byte) 0x09,
            (byte) 0x21, (byte) 0x30, (byte) 0x00, (byte) 0x28,
            (byte) 0x20, (byte) 0x01,
        };

        // [MessageControl] b6-b5: 0b10 (Relative) -> 0x40, b11: 0b1 (Floor Elevation) -> 0x800
        int messageControl = 0b0100001000000;

        UwbAnchorLocation location = UwbAnchorLocation.fromBytesV1(messageControl, rawData);

        assertThat(location.getCoordinateType()).isEqualTo(
                UwbAnchorLocation.COORDINATE_RELATIVE_WITH_FLOOR_ELEVATION);
        assertThat(location.getWgs84Location()).isNull();
        assertThat(location.getRelativeLocation()).isNotNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNotNull();

        assertThat(location.getRelativeLocation().getX()).isEqualTo(830);
        assertThat(location.getRelativeLocation().getY()).isEqualTo(5010);
        assertThat(location.getRelativeLocation().getZ()).isEqualTo(Integer.MAX_VALUE);
        assertThat(location.getRelativeLocation().hasZ()).isFalse();
        assertThat(location.getFloorElevation().getFloorNumber()).isEqualTo(9);
        assertThat(location.getFloorElevation().getHeightAboveFloor()).isEqualTo(40);
    }
}
