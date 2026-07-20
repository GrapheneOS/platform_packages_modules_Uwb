/*
 * Copyright (C) 2026 The Android Open Source Project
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

import static org.junit.Assert.assertThrows;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.AlarmManager;
import android.app.AppOpsManager;
import android.content.AttributionSource;
import android.content.Context;
import android.content.pm.PackageManager;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.ranging.DlTdoaMeasurement;
import android.ranging.DlTdoaMeasurement.AnchorLocation;
import android.ranging.RangingDevice;
import android.ranging.RangingPreference;
import android.ranging.SessionConfig;
import android.ranging.uwb.DlTdoaRangingParams;
import android.ranging.uwb.UwbAddress;
import android.ranging.uwb.UwbComplexChannel;

import androidx.test.filters.SmallTest;

import com.android.ranging.flags.Flags;
import com.android.ranging.uwb.backend.internal.RangingSessionCallback;
import com.android.ranging.uwb.backend.internal.RangingTag;
import com.android.ranging.uwb.backend.internal.UwbDevice;
import com.android.server.ranging.RangingAdapter;
import com.android.server.ranging.RangingInjector;

import com.google.common.util.concurrent.MoreExecutors;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;


@RunWith(JUnit4.class)
@SmallTest
public class UwbDlTdoaRangingResultTest {
    @Rule public final MockitoRule mMockitoRule = MockitoJUnit.rule();
    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock(answer = Answers.RETURNS_DEEP_STUBS) private Context mMockContext;
    @Mock private AlarmManager mMockAlarmManager;
    @Mock private RangingInjector mMockRangingInjector;
    @Mock private AttributionSource mMockAttributionSource;
    @Mock private RangingTag mMockRangingTag;
    private UwbAdapter mUwbAdapter;
    private ArgumentCaptor<RangingSessionCallback> mCaptorRangingSessionCallback;

    /** Class under test */
    @Mock private RangingAdapter.Callback mMockRangingAdapterCallback;

    @Before
    public void setup() {
        when(mMockContext.getPackageManager().hasSystemFeature(PackageManager.FEATURE_UWB))
                .thenReturn(true);
        when(mMockContext.getSystemService(AlarmManager.class)).thenReturn(mMockAlarmManager);
        when(mMockRangingInjector.isRangingTechnologyEnabled(any())).thenReturn(true);
        mUwbAdapter = new UwbAdapter(mMockContext, mMockRangingInjector, mMockAttributionSource,
                MoreExecutors.newDirectExecutorService(), new Object(), mMockRangingTag);

        // Setup DL-TDOA config.
        UwbAddress deviceAddress = UwbAddress.fromBytes(new byte[] {1, 2});
        UwbComplexChannel complexChannel =
                new UwbComplexChannel.Builder().setChannel(9).setPreambleIndex(10).build();
        DlTdoaRangingParams params =
                new DlTdoaRangingParams.Builder(1)
                        .setDeviceAddress(deviceAddress)
                        .setComplexChannel(complexChannel)
                        .setSessionKeyInfo(new byte[] {1, 2, 3, 4, 5, 6, 7, 8})
                        .build();
        SessionConfig sessionConfig = new SessionConfig.Builder().build();
        RangingDevice rangingDevice = new RangingDevice.Builder().build();
        DlTdoaConfig dlTdoaConfig = new DlTdoaConfig(
                params, sessionConfig, RangingPreference.DEVICE_ROLE_DT_TAG, rangingDevice,
                deviceAddress);

        // Start DL-TDOA session.
        mCaptorRangingSessionCallback = ArgumentCaptor.forClass(RangingSessionCallback.class);
        mUwbAdapter.start(dlTdoaConfig, null, mMockRangingAdapterCallback);
        verify(mMockRangingTag, timeout(2000)).startRanging(
                mCaptorRangingSessionCallback.capture());
    }

    private com.android.ranging.uwb.backend.internal.DlTdoaMeasurement createInternalMeasurement(
            int measurementVersion, int locationType, byte[] anchorLocation) {
        int messageType = 0; // Poll DTM
        int messageControl = switch (measurementVersion) {
            case 1 -> switch (locationType) {
                case 0b000 -> 0b0000010101011; // WGS-84
                case 0b001 -> 0b0000011001011; // Relative
                case 0b110 -> 0b0100010101011; // WGS-84 with floor elevation
                case 0b111 -> 0b0100011001011; // Relative with floor elevation
                default -> throw new IllegalArgumentException("Unsupported location type");
            };
            case 2 -> 0b00001111; // Anchor location present
            default -> throw new IllegalArgumentException("Unsupported measurement version");
        };
        int blockIndex = 0;
        int roundIndex = 0;
        int nLos = 0; // LOS
        float aoaAzimuth = 0.0f;
        int aoaAzimuthFom = 0;
        float aoaElevation = 0.0f;
        int aoaElevationFom = 0;
        int rssi = 0;
        long txTimestamp = 0;
        long rxTimestamp = 0;
        byte[] txTimestampV2 = new byte[] {0, 0, 0, 0, 0, 0, 0, 0};
        byte[] rxTimestampV2 = new byte[] {0, 0, 0, 0, 0, 0, 0, 0};
        float anchorCfo = 0.0f;
        float cfo = 0.0f;
        long initiatorReplyTime = 0;
        long responderReplyTime = 0;
        int initiatorResponderTof = 0;
        byte[] activeRangingRounds = new byte[] {0};
        int superclusterId = 0;

        return new com.android.ranging.uwb.backend.internal.DlTdoaMeasurement(
                measurementVersion,
                messageType,
                messageControl,
                blockIndex,
                roundIndex,
                nLos,
                aoaAzimuth,
                aoaAzimuthFom,
                aoaElevation,
                aoaElevationFom,
                rssi,
                txTimestamp,
                rxTimestamp,
                txTimestampV2,
                rxTimestampV2,
                anchorCfo,
                cfo,
                initiatorReplyTime,
                responderReplyTime,
                initiatorResponderTof,
                anchorLocation,
                activeRangingRounds,
                superclusterId);
    }

    @Test
    public void testConvertMeasurementV1_Wgs84_FiRaExample1() {
        // Arrange
        // 0x00 = DT-Anchor location in WGS-84 coordinate system
        int coordinateType = 0x00;
        // Raw Data: 0x51, 0xC2, 0xDB, 0x30, 0x4C, 0x30, 0xA5, 0x81, 0x3F, 0xF5, 0x02, 0x00
        // Expected results: Latitude 48.85843378305, Longitude 2.29445791245, Altitude 276.0004m
        byte[] anchorLocation = new byte[] {
            (byte) 0x51, (byte) 0xC2, (byte) 0xDB, (byte) 0x30,
            (byte) 0x4C, (byte) 0x30, (byte) 0xA5, (byte) 0x81,
            (byte) 0x3F, (byte) 0xF5, (byte) 0x02, (byte) 0x00,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(1, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_1);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType()).isEqualTo(AnchorLocation.COORDINATE_WGS84);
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
    public void testConvertMeasurementV2_Wgs84_FiRaExample1() {
        // Arrange
        // 0x00 = DT-Anchor location in WGS-84 coordinate system
        int coordinateType = 0x00;
        // b0: Presence of DT-Anchor location -> 0b1 (present)
        // b3-b1: Type of coordinates system -> 0b000 (WGS-84 coordinates system)
        int locationConfiguration = (coordinateType << 1) | 1;
        // Raw Data: 0x51, 0xC2, 0xDB, 0x30, 0x4C, 0x30, 0xA5, 0x81, 0x3F, 0xF5, 0x02, 0x00
        // Expected results: Latitude 48.85843378305, Longitude 2.29445791245, Altitude 276.0004m
        byte[] anchorLocation = new byte[] {
            (byte) coordinateType,
            (byte) locationConfiguration,
            (byte) 0x51, (byte) 0xC2, (byte) 0xDB, (byte) 0x30,
            (byte) 0x4C, (byte) 0x30, (byte) 0xA5, (byte) 0x81,
            (byte) 0x3F, (byte) 0xF5, (byte) 0x02, (byte) 0x00,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(2, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_2);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType()).isEqualTo(AnchorLocation.COORDINATE_WGS84);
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
    public void testConvertMeasurementV1_Wgs84_FiRaExample2() {
        // Arrange
        // 0x00 = DT-Anchor location in WGS-84 coordinate system
        int coordinateType = 0x00;
        // Raw Data: 0x8F, 0xC2, 0x55, 0x25, 0x24, 0x5F, 0xFE, 0xC2, 0xD3, 0x98, 0x80, 0x00
        // Expected results: Latitude 37.3350, Longitude -122.0088, Altitude 12.0m
        byte[] anchorLocation = new byte[] {
            (byte) 0x8F, (byte) 0xC2, (byte) 0x55, (byte) 0x25,
            (byte) 0x24, (byte) 0x5F, (byte) 0xFE, (byte) 0xC2,
            (byte) 0xD3, (byte) 0x98, (byte) 0x80, (byte) 0x00,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(1, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_1);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType()).isEqualTo(AnchorLocation.COORDINATE_WGS84);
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
    public void testConvertMeasurementV2_Wgs84_FiRaExample2() {
        // Arrange
        // 0x00 = DT-Anchor location in WGS-84 coordinate system
        int coordinateType = 0x00;
        // b0: Presence of DT-Anchor location -> 0b1 (present)
        // b3-b1: Type of coordinates system -> 0b000 (WGS-84 coordinates system)
        int locationConfiguration = (coordinateType << 1) | 1;
        // Raw Data: 0x8F, 0xC2, 0x55, 0x25, 0x24, 0x5F, 0xFE, 0xC2, 0xD3, 0x98, 0x80, 0x00
        // Expected results: Latitude 37.3350, Longitude -122.0088, Altitude 12.0m
        byte[] anchorLocation = new byte[] {
            (byte) coordinateType,
            (byte) locationConfiguration,
            (byte) 0x8F, (byte) 0xC2, (byte) 0x55, (byte) 0x25,
            (byte) 0x24, (byte) 0x5F, (byte) 0xFE, (byte) 0xC2,
            (byte) 0xD3, (byte) 0x98, (byte) 0x80, (byte) 0x00,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(2, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_2);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType()).isEqualTo(AnchorLocation.COORDINATE_WGS84);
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
    public void testConvertMeasurementV1_Relative_FiRaExample1() {
        // Arrange
        // 0x01 = DT-Anchor location in relative coordinate system
        int coordinateType = 0x01;
        // Raw Data: 0xA0, 0x0F, 0x00, 0x08, 0x81, 0x30, 0x00, 0xB8, 0x0B, 0x00
        // Expected results: X=4m, Y=5m, Z=3m
        byte[] anchorLocation = new byte[] {
            (byte) 0xA0, (byte) 0x0F, (byte) 0x00, (byte) 0x08,
            (byte) 0x81, (byte) 0x30, (byte) 0x00, (byte) 0xB8,
            (byte) 0x0B, (byte) 0x00,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(1, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_1);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType()).isEqualTo(AnchorLocation.COORDINATE_RELATIVE);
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
    public void testConvertMeasurementV2_Relative_FiRaExample1() {
        // Arrange
        // 0x01 = DT-Anchor location in relative coordinate system
        int coordinateType = 0x01;
        // b0: Presence of DT-Anchor location -> 0b1 (present)
        // b3-b1: Type of coordinates system -> 0b001 (Relative coordinates system)
        int locationConfiguration = (coordinateType << 1) | 1;
        // Raw Data: 0xA0, 0x0F, 0x00, 0x08, 0x81, 0x30, 0x00, 0xB8, 0x0B, 0x00
        // Expected results: X=4m, Y=5m, Z=3m
        byte[] anchorLocation = new byte[] {
            (byte) coordinateType,
            (byte) locationConfiguration,
            (byte) 0xA0, (byte) 0x0F, (byte) 0x00, (byte) 0x08,
            (byte) 0x81, (byte) 0x30, (byte) 0x00, (byte) 0xB8,
            (byte) 0x0B, (byte) 0x00,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(2, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_2);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType()).isEqualTo(AnchorLocation.COORDINATE_RELATIVE);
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
    public void testConvertMeasurementV1_Relative_FiRaExample2() {
        // Arrange
        // 0x01 = DT-Anchor location in relative coordinate system
        int coordinateType = 0x01;
        // Raw Data: 0x48, 0x0D, 0x00, 0x05, 0x01, 0x40, 0x00, 0xFC, 0x08, 0x00
        // Expected results: X=3.4m, Y=5.2m, Z=2.3m
        byte[] anchorLocation = new byte[] {
            (byte) 0x48, (byte) 0x0D, (byte) 0x00, (byte) 0x05,
            (byte) 0x01, (byte) 0x40, (byte) 0x00, (byte) 0xFC,
            (byte) 0x08, (byte) 0x00,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(1, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_1);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType()).isEqualTo(AnchorLocation.COORDINATE_RELATIVE);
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
    public void testConvertMeasurementV2_Relative_FiRaExample2() {
        // Arrange
        // 0x01 = DT-Anchor location in relative coordinate system
        int coordinateType = 0x01;
        // b0: Presence of DT-Anchor location -> 0b1 (present)
        // b3-b1: Type of coordinates system -> 0b001 (Relative coordinates system)
        int locationConfiguration = (coordinateType << 1) | 1;
        // Raw Data: 0x48, 0x0D, 0x00, 0x05, 0x01, 0x40, 0x00, 0xFC, 0x08, 0x00
        // Expected results: X=3.4m, Y=5.2m, Z=2.3m
        byte[] anchorLocation = new byte[] {
            (byte) coordinateType,
            (byte) locationConfiguration,
            (byte) 0x48, (byte) 0x0D, (byte) 0x00, (byte) 0x05,
            (byte) 0x01, (byte) 0x40, (byte) 0x00, (byte) 0xFC,
            (byte) 0x08, (byte) 0x00,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(2, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_2);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType()).isEqualTo(AnchorLocation.COORDINATE_RELATIVE);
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
    public void testConvertMeasurementV2_Wgs84_ZElement_FiRaExample1() {
        // Arrange
        // 0x02 = DT-Anchor location in WGS-84 coordinate system plus Z-element
        int coordinateType = 0x02;
        // b0: Presence of DT-Anchor location -> 0b1 (present)
        // b3-b1: Type of coordinates system -> 0b010 (WGS-84 coordinates system plus Z-element)
        int locationConfiguration = (coordinateType << 1) | 1;
        // Raw Data: 0x51, 0xC2, 0xDB, 0x30, 0x4C, 0x30, 0xA5, 0x81, 0x3F, 0xF5, 0x02, 0x00,
        //           0x30, 0x00, 0x71, 0x25, 0x00, 0x00
        // Expected results: Latitude 48.85843378305, Longitude 2.29445791245, Altitude 276.0004m
        // Expected results: Z-Element: {3, 0, 2.34, 0} (fn = 3, em = 0, ah = 2.34m and ahu = 0)
        byte[] anchorLocation = new byte[] {
            (byte) coordinateType,
            (byte) locationConfiguration,
            (byte) 0x51, (byte) 0xC2, (byte) 0xDB, (byte) 0x30,
            (byte) 0x4C, (byte) 0x30, (byte) 0xA5, (byte) 0x81,
            (byte) 0x3F, (byte) 0xF5, (byte) 0x02, (byte) 0x00,
            (byte) 0x30, (byte) 0x00, (byte) 0x71, (byte) 0x25,
            (byte) 0x00, (byte) 0x00,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(2, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_2);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType())
                .isEqualTo(AnchorLocation.COORDINATE_WGS84_PLUS_Z_ELEMENT);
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
    public void testConvertMeasurementV2_Wgs84_ZElement_FiRaExample2() {
        // Arrange
        // 0x02 = DT-Anchor location in WGS-84 coordinate system plus Z-element
        int coordinateType = 0x02;
        // b0: Presence of DT-Anchor location -> 0b1 (present)
        // b3-b1: Type of coordinates system -> 0b010 (WGS-84 coordinates system plus Z-element)
        int locationConfiguration = (coordinateType << 1) | 1;
        // Raw Data: 0x6D, 0x56, 0xED, 0x06, 0x4D, 0x3B, 0xEE, 0x27, 0xA0, 0x02, 0x00, 0x00,
        //           0x30, 0x44, 0x85, 0x1F, 0x00, 0x0C
        // Expected results: Latitude 6.9271, Longitude 79.8612, Altitude 1.0374m
        // Expected results: Z-Element: {67, 1, 1.97, 12}
        //                              (floor num = 67, em = 1, ah = 1.97m and ahu = 12)
        byte[] anchorLocation = new byte[] {
            (byte) coordinateType,
            (byte) locationConfiguration,
            (byte) 0x6D, (byte) 0x56, (byte) 0xED, (byte) 0x06,
            (byte) 0x4D, (byte) 0x3B, (byte) 0xEE, (byte) 0x27,
            (byte) 0xA0, (byte) 0x02, (byte) 0x00, (byte) 0x00,
            (byte) 0x30, (byte) 0x44, (byte) 0x85, (byte) 0x1F,
            (byte) 0x00, (byte) 0x0C,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(2, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_2);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType())
                .isEqualTo(AnchorLocation.COORDINATE_WGS84_PLUS_Z_ELEMENT);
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
    public void testConvertMeasurementV2_Relative_ZElement_FiRaExample1() {
        // Arrange
        // 0x03 = Relative coordinates plus Z-element
        int coordinateType = 0x03;
        // b0: Presence of DT-Anchor location -> 0b1 (present)
        // b3-b1: Type of coordinates system -> 0b011 (Relative coordinates system plus Z-element)
        int locationConfiguration = (coordinateType << 1) | 1;
        // Raw Data: 0xA0, 0x0F, 0x00, 0x07, 0x8E, 0xCF, 0xFF, 0xB8, 0x0B, 0x00,
        //           0x30, 0x44, 0x85, 0x1F, 0x00, 0x0C
        // Expected results: X=4m, Y=-5m, Z=3m
        // Expected results: Z-Element: {67, 1, 1.97, 12}
        //                              (floor num = 67, em = 1, ah = 1.97m and ahu = 12)
        byte[] anchorLocation = new byte[] {
            (byte) coordinateType,
            (byte) locationConfiguration,
            (byte) 0xA0, (byte) 0x0F, (byte) 0x00, (byte) 0x07,
            (byte) 0x8E, (byte) 0xCF, (byte) 0xFF, (byte) 0xB8,
            (byte) 0x0B, (byte) 0x00, (byte) 0x30, (byte) 0x44,
            (byte) 0x85, (byte) 0x1F, (byte) 0x00, (byte) 0x0C,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(2, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_2);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType())
                .isEqualTo(AnchorLocation.COORDINATE_RELATIVE_PLUS_Z_ELEMENT);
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
    public void testConvertMeasurementV2_Relative_ZElement_FiRaExample2() {
        // Arrange
        // 0x03 = Relative coordinates plus Z-element
        int coordinateType = 0x03;
        // b0: Presence of DT-Anchor location -> 0b1 (present)
        // b3-b1: Type of coordinates system -> 0b011 (Relative coordinates system plus Z-element)
        int locationConfiguration = (coordinateType << 1) | 1;
        // Raw Data: 0x48, 0x0D, 0x00, 0x05, 0x01, 0x40, 0x00, 0x04, 0xF7, 0xFF,
        //           0x30, 0x00, 0x71, 0x25, 0x00, 0x00
        // Expected results: X=3.4m, Y=5.2m, Z=-2.3m
        // Expected results: Z-Element: {3, 0, 2.34, 0} (fn = 3, em = 0, ah = 2.34m and ahu = 0)
        byte[] anchorLocation = new byte[] {
            (byte) coordinateType,
            (byte) locationConfiguration,
            (byte) 0x48, (byte) 0x0D, (byte) 0x00, (byte) 0x05,
            (byte) 0x01, (byte) 0x40, (byte) 0x00, (byte) 0x04,
            (byte) 0xF7, (byte) 0xFF, (byte) 0x30, (byte) 0x00,
            (byte) 0x71, (byte) 0x25, (byte) 0x00, (byte) 0x00,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(2, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_2);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType())
                .isEqualTo(AnchorLocation.COORDINATE_RELATIVE_PLUS_Z_ELEMENT);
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
    public void testConvertMeasurementV1_Wgs84_FloorElevation_FiRaExample1() {
        // Arrange
        // 0x06 = DT-Anchor location in WGS-84 with Floor Elevation
        int coordinateType = 0x06;
        // Raw Data: 0x51, 0xC2, 0xDB, 0x30, 0x4C, 0x30, 0xA5, 0x81, 0x00, 0x07, 0x92, 0x20
        // Expected results: Latitude 48.85843378305, Longitude 2.29445791245
        // Floor Elevation: under ground, floor 9, 1.2m high above floor
        byte[] anchorLocation = new byte[] {
            (byte) 0x51, (byte) 0xC2, (byte) 0xDB, (byte) 0x30,
            (byte) 0x4C, (byte) 0x30, (byte) 0xA5, (byte) 0x81,
            (byte) 0x00, (byte) 0x07, (byte) 0x92, (byte) 0x20,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(1, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_1);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType())
                .isEqualTo(AnchorLocation.COORDINATE_WGS84_WITH_FLOOR_ELEVATION);
        assertThat(location.getWgs84Location()).isNotNull();
        assertThat(location.getRelativeLocation()).isNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNotNull();

        double tolerance = 0.0001;
        assertThat(location.getWgs84Location().getLatitude()).isWithin(tolerance).of(48.8584);
        assertThat(location.getWgs84Location().getLongitude()).isWithin(tolerance).of(2.2945);
        assertThrows(IllegalStateException.class, () -> location.getWgs84Location().getAltitude());
        assertThat(location.getWgs84Location().hasAltitude()).isFalse();
        assertThat(location.getFloorElevation().getFloorNumber()).isEqualTo(-9);
        assertThat(location.getFloorElevation().getHeightAboveFloorCm()).isEqualTo(120);
    }

    @Test
    public void testConvertMeasurementV2_Wgs84_FloorElevation_FiRaExample1() {
        // Arrange
        // 0x06 = DT-Anchor location in WGS-84 with Floor Elevation
        int coordinateType = 0x06;
        // b0: Presence of DT-Anchor location -> 0b1 (present)
        // b3-b1: Type of coordinates system -> 0b110 (WGS-84 coordinate system with Floor
        // Elevation)
        int locationConfiguration = (coordinateType << 1) | 1;
        // Raw Data: 0x51, 0xC2, 0xDB, 0x30, 0x4C, 0x30, 0xA5, 0x81, 0x00, 0x07, 0x92, 0x20
        // Expected results: Latitude 48.85843378305, Longitude 2.29445791245
        // Floor Elevation: under ground, floor 9, 1.2m high above floor
        byte[] anchorLocation = new byte[] {
            (byte) coordinateType,
            (byte) locationConfiguration,
            (byte) 0x51, (byte) 0xC2, (byte) 0xDB, (byte) 0x30,
            (byte) 0x4C, (byte) 0x30, (byte) 0xA5, (byte) 0x81,
            (byte) 0x00, (byte) 0x07, (byte) 0x92, (byte) 0x20,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(2, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_2);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType())
                .isEqualTo(AnchorLocation.COORDINATE_WGS84_WITH_FLOOR_ELEVATION);
        assertThat(location.getWgs84Location()).isNotNull();
        assertThat(location.getRelativeLocation()).isNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNotNull();

        double tolerance = 0.0001;
        assertThat(location.getWgs84Location().getLatitude()).isWithin(tolerance).of(48.8584);
        assertThat(location.getWgs84Location().getLongitude()).isWithin(tolerance).of(2.2945);
        assertThrows(IllegalStateException.class, () -> location.getWgs84Location().getAltitude());
        assertThat(location.getWgs84Location().hasAltitude()).isFalse();
        assertThat(location.getFloorElevation().getFloorNumber()).isEqualTo(-9);
        assertThat(location.getFloorElevation().getHeightAboveFloorCm()).isEqualTo(120);
    }

    @Test
    public void testConvertMeasurementV1_Wgs84_FloorElevation_FiRaExample2() {
        // Arrange
        // 0x06 = DT-Anchor location in WGS-84 with Floor Elevation
        int coordinateType = 0x06;
        // Raw Data: 0x15, 0x8E, 0x68, 0x25, 0x1A, 0x52, 0x09, 0x43, 0x40, 0x0C, 0xA8, 0x00
        // Expected results: Latitude 37.40841799974, Longitude -121.92718195915
        // Floor Elevation: above ground, floor 20, 2m high above floor
        byte[] anchorLocation = new byte[] {
            (byte) 0x15, (byte) 0x8E, (byte) 0x68, (byte) 0x25,
            (byte) 0x1A, (byte) 0x52, (byte) 0x09, (byte) 0x43,
            (byte) 0x40, (byte) 0x0C, (byte) 0xA8, (byte) 0x00,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(1, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_1);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType())
                .isEqualTo(AnchorLocation.COORDINATE_WGS84_WITH_FLOOR_ELEVATION);
        assertThat(location.getWgs84Location()).isNotNull();
        assertThat(location.getRelativeLocation()).isNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNotNull();

        double tolerance = 0.0001;
        assertThat(location.getWgs84Location().getLatitude()).isWithin(tolerance).of(37.4084);
        assertThat(location.getWgs84Location().getLongitude()).isWithin(tolerance).of(-121.9272);
        assertThrows(IllegalStateException.class, () -> location.getWgs84Location().getAltitude());
        assertThat(location.getWgs84Location().hasAltitude()).isFalse();
        assertThat(location.getFloorElevation().getFloorNumber()).isEqualTo(20);
        assertThat(location.getFloorElevation().getHeightAboveFloorCm()).isEqualTo(200);
    }

    @Test
    public void testConvertMeasurementV2_Wgs84_FloorElevation_FiRaExample2() {
        // Arrange
        // 0x06 = DT-Anchor location in WGS-84 with Floor Elevation
        int coordinateType = 0x06;
        // b0: Presence of DT-Anchor location -> 0b1 (present)
        // b3-b1: Type of coordinates system -> 0b110 (WGS-84 coordinate system with Floor
        // Elevation)
        int locationConfiguration = (coordinateType << 1) | 1;
        // Raw Data: 0x15, 0x8E, 0x68, 0x25, 0x1A, 0x52, 0x09, 0x43, 0x40, 0x0C, 0xA8, 0x00
        // Expected results: Latitude 37.40841799974, Longitude -121.92718195915
        // Floor Elevation: above ground, floor 20, 2m high above floor
        byte[] anchorLocation = new byte[] {
            (byte) coordinateType,
            (byte) locationConfiguration,
            (byte) 0x15, (byte) 0x8E, (byte) 0x68, (byte) 0x25,
            (byte) 0x1A, (byte) 0x52, (byte) 0x09, (byte) 0x43,
            (byte) 0x40, (byte) 0x0C, (byte) 0xA8, (byte) 0x00,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(2, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_2);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType())
                .isEqualTo(AnchorLocation.COORDINATE_WGS84_WITH_FLOOR_ELEVATION);
        assertThat(location.getWgs84Location()).isNotNull();
        assertThat(location.getRelativeLocation()).isNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNotNull();

        double tolerance = 0.0001;
        assertThat(location.getWgs84Location().getLatitude()).isWithin(tolerance).of(37.4084);
        assertThat(location.getWgs84Location().getLongitude()).isWithin(tolerance).of(-121.9272);
        assertThrows(IllegalStateException.class, () -> location.getWgs84Location().getAltitude());
        assertThat(location.getWgs84Location().hasAltitude()).isFalse();
        assertThat(location.getFloorElevation().getFloorNumber()).isEqualTo(20);
        assertThat(location.getFloorElevation().getHeightAboveFloorCm()).isEqualTo(200);
    }

    @Test
    public void testConvertMeasurementV1_Relative_FloorElevation_FiRaExample1() {
        // Arrange
        // 0x07 = DT-Anchor location in Relative with Floor Elevation
        int coordinateType = 0x07;
        // Raw Data: 0xD0, 0x07, 0x00, 0x0B, 0x80, 0xB0, 0x00, 0x78, 0xA0, 0x00
        // Expected results: X=2m, Y=3m
        // Floor Elevation: above ground, floor 5, 1.2m high above floor
        byte[] anchorLocation = new byte[] {
            (byte) 0xD0, (byte) 0x07, (byte) 0x00, (byte) 0x0B,
            (byte) 0x80, (byte) 0xB0, (byte) 0x00, (byte) 0x78,
            (byte) 0xA0, (byte) 0x00,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(1, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_1);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType())
                .isEqualTo(AnchorLocation.COORDINATE_RELATIVE_WITH_FLOOR_ELEVATION);
        assertThat(location.getWgs84Location()).isNull();
        assertThat(location.getRelativeLocation()).isNotNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNotNull();

        assertThat(location.getRelativeLocation().getX()).isEqualTo(2000);
        assertThat(location.getRelativeLocation().getY()).isEqualTo(3000);
        assertThrows(IllegalStateException.class, () -> location.getRelativeLocation().getZ());
        assertThat(location.getRelativeLocation().hasZ()).isFalse();
        assertThat(location.getFloorElevation().getFloorNumber()).isEqualTo(5);
        assertThat(location.getFloorElevation().getHeightAboveFloorCm()).isEqualTo(120);
    }

    @Test
    public void testConvertMeasurementV2_Relative_FloorElevation_FiRaExample1() {
        // Arrange
        // 0x07 = DT-Anchor location in Relative with Floor Elevation
        int coordinateType = 0x07;
        // b0: Presence of DT-Anchor location -> 0b1 (present)
        // b3-b1: Type of coordinates system -> 0b111 (Relative coordinate system with Floor
        // Elevation)
        int locationConfiguration = (coordinateType << 1) | 1;
        // Raw Data: 0xD0, 0x07, 0x00, 0x0B, 0x80, 0xB0, 0x00, 0x78, 0xA0, 0x00
        // Expected results: X=2m, Y=3m
        // Floor Elevation: above ground, floor 5, 1.2m high above floor
        byte[] anchorLocation = new byte[] {
            (byte) coordinateType,
            (byte) locationConfiguration,
            (byte) 0xD0, (byte) 0x07, (byte) 0x00, (byte) 0x0B,
            (byte) 0x80, (byte) 0xB0, (byte) 0x00, (byte) 0x78,
            (byte) 0xA0, (byte) 0x00,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(2, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_2);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType())
                .isEqualTo(AnchorLocation.COORDINATE_RELATIVE_WITH_FLOOR_ELEVATION);
        assertThat(location.getWgs84Location()).isNull();
        assertThat(location.getRelativeLocation()).isNotNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNotNull();

        assertThat(location.getRelativeLocation().getX()).isEqualTo(2000);
        assertThat(location.getRelativeLocation().getY()).isEqualTo(3000);
        assertThrows(IllegalStateException.class, () -> location.getRelativeLocation().getZ());
        assertThat(location.getRelativeLocation().hasZ()).isFalse();
        assertThat(location.getFloorElevation().getFloorNumber()).isEqualTo(5);
        assertThat(location.getFloorElevation().getHeightAboveFloorCm()).isEqualTo(120);
    }

    @Test
    public void testConvertMeasurementV1_Relative_FloorElevation_FiRaExample2() {
        // Arrange
        // 0x07 = DT-Anchor location in Relative with Floor Elevation
        int coordinateType = 0x07;
        // Raw Data: 0x3E, 0x03, 0x00, 0x09, 0x21, 0x30, 0x00, 0x28, 0x20, 0x01
        // Expected results: X=0.83m, Y= 5.01m
        // Floor Elevation: above ground, floor 9, 0.4m high above floor
        byte[] anchorLocation = new byte[] {
            (byte) 0x3E, (byte) 0x03, (byte) 0x00, (byte) 0x09,
            (byte) 0x21, (byte) 0x30, (byte) 0x00, (byte) 0x28,
            (byte) 0x20, (byte) 0x01,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(1, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_1);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType())
                .isEqualTo(AnchorLocation.COORDINATE_RELATIVE_WITH_FLOOR_ELEVATION);
        assertThat(location.getWgs84Location()).isNull();
        assertThat(location.getRelativeLocation()).isNotNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNotNull();

        assertThat(location.getRelativeLocation().getX()).isEqualTo(830);
        assertThat(location.getRelativeLocation().getY()).isEqualTo(5010);
        assertThrows(IllegalStateException.class, () -> location.getRelativeLocation().getZ());
        assertThat(location.getRelativeLocation().hasZ()).isFalse();
        assertThat(location.getFloorElevation().getFloorNumber()).isEqualTo(9);
        assertThat(location.getFloorElevation().getHeightAboveFloorCm()).isEqualTo(40);
    }

    @Test
    public void testConvertMeasurementV2_Relative_FloorElevation_FiRaExample2() {
        // Arrange
        // 0x07 = DT-Anchor location in Relative with Floor Elevation
        int coordinateType = 0x07;
        // b0: Presence of DT-Anchor location -> 0b1 (present)
        // b3-b1: Type of coordinates system -> 0b111 (Relative coordinate system with Floor
        // Elevation)
        int locationConfiguration = (coordinateType << 1) | 1;
        // Raw Data: 0x3E, 0x03, 0x00, 0x09, 0x21, 0x30, 0x00, 0x28, 0x20, 0x01
        // Expected results: X=0.83m, Y= 5.01m
        // Floor Elevation: above ground, floor 9, 0.4m high above floor
        byte[] anchorLocation = new byte[] {
            (byte) coordinateType,
            (byte) locationConfiguration,
            (byte) 0x3E, (byte) 0x03, (byte) 0x00, (byte) 0x09,
            (byte) 0x21, (byte) 0x30, (byte) 0x00, (byte) 0x28,
            (byte) 0x20, (byte) 0x01,
        };
        com.android.ranging.uwb.backend.internal.DlTdoaMeasurement internalMeasurement =
                createInternalMeasurement(2, coordinateType, anchorLocation);
        UwbDevice anchorDevice = UwbDevice.createForAddress(new byte[] {3, 4});

        // Act: Simulate a DL-TDoA callback from the UWB stack.
        mCaptorRangingSessionCallback.getValue().onDlTdoaRangingResult(
                anchorDevice, internalMeasurement);
        ArgumentCaptor<RangingDevice> rangingDeviceCaptor =
                ArgumentCaptor.forClass(RangingDevice.class);
        ArgumentCaptor<DlTdoaMeasurement> measurementCaptor =
                ArgumentCaptor.forClass(DlTdoaMeasurement.class);
        verify(mMockRangingAdapterCallback, timeout(2000)).onDlTdoaRangingResult(
                rangingDeviceCaptor.capture(), measurementCaptor.capture());
        RangingDevice rangingDevice = rangingDeviceCaptor.getValue();
        DlTdoaMeasurement measurement = measurementCaptor.getValue();

        // Assert: Verify that the measurement is reported correctly by the RangingAdapter.
        assertThat(rangingDevice.getDlTdoaUwbAddress().getAddressBytes())
                .isEqualTo(anchorDevice.getAddress().toBytes());
        assertThat(measurement.getMeasurementVersion())
                .isEqualTo(DlTdoaRangingParams.MEASUREMENT_VERSION_2);

        AnchorLocation location = measurement.getAnchorLocation();
        assertThat(location).isNotNull();
        assertThat(location.getCoordinateType())
                .isEqualTo(AnchorLocation.COORDINATE_RELATIVE_WITH_FLOOR_ELEVATION);
        assertThat(location.getWgs84Location()).isNull();
        assertThat(location.getRelativeLocation()).isNotNull();
        assertThat(location.getZElementExtension()).isNull();
        assertThat(location.getFloorElevation()).isNotNull();

        assertThat(location.getRelativeLocation().getX()).isEqualTo(830);
        assertThat(location.getRelativeLocation().getY()).isEqualTo(5010);
        assertThrows(IllegalStateException.class, () -> location.getRelativeLocation().getZ());
        assertThat(location.getRelativeLocation().hasZ()).isFalse();
        assertThat(location.getFloorElevation().getFloorNumber()).isEqualTo(9);
        assertThat(location.getFloorElevation().getHeightAboveFloorCm()).isEqualTo(40);
    }
}
