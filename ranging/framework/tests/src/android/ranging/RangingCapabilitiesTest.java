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

package android.ranging;

import static com.google.common.truth.Truth.assertThat;

import android.net.MacAddress;
import android.os.Parcel;
import android.os.Parcelable;
import android.ranging.ble.cs.BleCsRangingCapabilities;
import android.ranging.uwb.Uwb4abCapabilities;
import android.ranging.uwb.UwbRangingCapabilities;
import android.ranging.wifi.pd.WifiPdRangingCapabilities;
import android.ranging.wifi.rtt.RttRangingCapabilities;
import android.ranging.wifi.rtt.RttStationRangingCapabilities;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.Duration;
import java.util.List;
import java.util.Set;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class RangingCapabilitiesTest {
    private <T extends Parcelable> T parcelRoundTrip(
            T original, Parcelable.Creator<T> creator) {
        Parcel parcel = Parcel.obtain();
        try {
            original.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            return creator.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testBleCsRangingCapabilities_equalsHashCodeAndParceling() {
        BleCsRangingCapabilities cap1 = new BleCsRangingCapabilities.Builder()
                .setSupportedSecurityLevels(List.of(1, 2, 3))
                .build();
        BleCsRangingCapabilities cap2 = new BleCsRangingCapabilities.Builder()
                .setSupportedSecurityLevels(List.of(1, 2, 3))
                .build();

        assertThat(cap1).isEqualTo(cap2);
        assertThat(cap1.hashCode()).isEqualTo(cap2.hashCode());

        BleCsRangingCapabilities capWithDuplicates =
                new BleCsRangingCapabilities.Builder()
                        .setSupportedSecurityLevels(List.of(1, 1, 2, 3, 2))
                        .build();
        assertThat(capWithDuplicates).isEqualTo(cap1);
        assertThat(capWithDuplicates.hashCode()).isEqualTo(cap1.hashCode());

        BleCsRangingCapabilities emptyCap1 =
                new BleCsRangingCapabilities.Builder().build();
        BleCsRangingCapabilities emptyCap2 =
                new BleCsRangingCapabilities.Builder().build();
        assertThat(emptyCap1).isEqualTo(emptyCap2);
        assertThat(emptyCap1.hashCode()).isEqualTo(emptyCap2.hashCode());

        BleCsRangingCapabilities unparceled =
                parcelRoundTrip(cap1, BleCsRangingCapabilities.CREATOR);
        assertThat(unparceled).isEqualTo(cap1);
        assertThat(unparceled.hashCode()).isEqualTo(cap1.hashCode());
    }

    @Test
    public void testUwb4abCapabilities_equalsHashCodeAndParceling() {
        Uwb4abCapabilities cap1 = new Uwb4abCapabilities.Builder()
                .setSupported4abNbMmsRangingModes(List.of(1, 2))
                .setSupported4abNbMmsPhyParameterSets(List.of(10, 20))
                .build();
        Uwb4abCapabilities cap2 = new Uwb4abCapabilities.Builder()
                .setSupported4abNbMmsRangingModes(List.of(1, 2))
                .setSupported4abNbMmsPhyParameterSets(List.of(10, 20))
                .build();

        assertThat(cap1).isEqualTo(cap2);
        assertThat(cap1.hashCode()).isEqualTo(cap2.hashCode());

        Uwb4abCapabilities capWithDuplicates =
                new Uwb4abCapabilities.Builder()
                        .setSupported4abNbMmsRangingModes(List.of(1, 1, 2))
                        .setSupported4abNbMmsPhyParameterSets(List.of(10, 20, 10))
                        .build();
        assertThat(capWithDuplicates).isEqualTo(cap1);
        assertThat(capWithDuplicates.hashCode()).isEqualTo(cap1.hashCode());

        Uwb4abCapabilities emptyCap1 = new Uwb4abCapabilities.Builder().build();
        Uwb4abCapabilities emptyCap2 = new Uwb4abCapabilities.Builder().build();
        assertThat(emptyCap1).isEqualTo(emptyCap2);
        assertThat(emptyCap1.hashCode()).isEqualTo(emptyCap2.hashCode());

        Uwb4abCapabilities unparceled =
                parcelRoundTrip(cap1, Uwb4abCapabilities.CREATOR);
        assertThat(unparceled).isEqualTo(cap1);
        assertThat(unparceled.hashCode()).isEqualTo(cap1.hashCode());
    }

    @Test
    public void testUwbRangingCapabilities_equalsHashCodeAndParceling() {
        UwbRangingCapabilities cap1 = new UwbRangingCapabilities.Builder()
                .setSupportedChannels(List.of(9, 5))
                .setSupportedNtfConfigs(List.of(2, 1))
                .setSupportedConfigIds(List.of(4, 3))
                .setSupportedSlotDurations(List.of(2400, 1200))
                .setSupportedRangingUpdateRates(List.of(3, 1))
                .setSupportedPreambleIndexes(List.of(10, 9))
                .setSupportedAntennaModes(List.of(2, 1))
                .setMinRangingInterval(Duration.ofMillis(200))
                .build();
        UwbRangingCapabilities cap2 = new UwbRangingCapabilities.Builder()
                .setSupportedChannels(List.of(9, 5))
                .setSupportedNtfConfigs(List.of(2, 1))
                .setSupportedConfigIds(List.of(4, 3))
                .setSupportedSlotDurations(List.of(2400, 1200))
                .setSupportedRangingUpdateRates(List.of(3, 1))
                .setSupportedPreambleIndexes(List.of(10, 9))
                .setSupportedAntennaModes(List.of(2, 1))
                .setMinRangingInterval(Duration.ofMillis(200))
                .build();

        assertThat(cap1).isEqualTo(cap2);
        assertThat(cap1.hashCode()).isEqualTo(cap2.hashCode());

        UwbRangingCapabilities capWithDuplicates =
                new UwbRangingCapabilities.Builder()
                        .setSupportedChannels(List.of(9, 9, 5))
                        .setSupportedNtfConfigs(List.of(2, 1, 1))
                        .setSupportedConfigIds(List.of(4, 3, 4))
                        .setSupportedSlotDurations(List.of(2400, 1200, 1200))
                        .setSupportedRangingUpdateRates(List.of(3, 1, 3))
                        .setSupportedPreambleIndexes(List.of(10, 9, 9))
                        .setSupportedAntennaModes(List.of(2, 1, 2))
                        .setMinRangingInterval(Duration.ofMillis(200))
                        .build();
        assertThat(capWithDuplicates).isEqualTo(cap1);
        assertThat(capWithDuplicates.hashCode()).isEqualTo(cap1.hashCode());

        UwbRangingCapabilities emptyCap1 =
                new UwbRangingCapabilities.Builder().build();
        UwbRangingCapabilities emptyCap2 =
                new UwbRangingCapabilities.Builder().build();
        assertThat(emptyCap1).isEqualTo(emptyCap2);
        assertThat(emptyCap1.hashCode()).isEqualTo(emptyCap2.hashCode());

        UwbRangingCapabilities unparceled =
                parcelRoundTrip(cap1, UwbRangingCapabilities.CREATOR);
        assertThat(unparceled).isEqualTo(cap1);
        assertThat(unparceled.hashCode()).isEqualTo(cap1.hashCode());
    }

    @Test
    public void testWifiPdRangingCapabilities_equalsHashCodeAndParceling() {
        WifiPdRangingCapabilities cap1 =
                new WifiPdRangingCapabilities.Builder()
                        .setSupportedPasnModes(Set.of(1, 2))
                        .setSupportedDiscoveryChannelFrequenciesMhz(
                                Set.of(2412, 5180))
                        .setProximityDetectionMacAddress(
                                MacAddress.BROADCAST_ADDRESS)
                        .build();
        WifiPdRangingCapabilities cap2 =
                new WifiPdRangingCapabilities.Builder()
                        .setSupportedPasnModes(Set.of(1, 2))
                        .setSupportedDiscoveryChannelFrequenciesMhz(
                                Set.of(2412, 5180))
                        .setProximityDetectionMacAddress(
                                MacAddress.BROADCAST_ADDRESS)
                        .build();

        assertThat(cap1).isEqualTo(cap2);
        assertThat(cap1.hashCode()).isEqualTo(cap2.hashCode());

        WifiPdRangingCapabilities emptyCap1 =
                new WifiPdRangingCapabilities.Builder()
                        .setProximityDetectionMacAddress(
                                MacAddress.BROADCAST_ADDRESS)
                        .build();
        WifiPdRangingCapabilities emptyCap2 =
                new WifiPdRangingCapabilities.Builder()
                        .setProximityDetectionMacAddress(
                                MacAddress.BROADCAST_ADDRESS)
                        .build();
        assertThat(emptyCap1).isEqualTo(emptyCap2);
        assertThat(emptyCap1.hashCode()).isEqualTo(emptyCap2.hashCode());

        WifiPdRangingCapabilities unparceled =
                parcelRoundTrip(cap1, WifiPdRangingCapabilities.CREATOR);
        assertThat(unparceled).isEqualTo(cap1);
        assertThat(unparceled.hashCode()).isEqualTo(cap1.hashCode());
    }

    @Test
    public void testRttRangingCapabilities_equalsHashCodeAndParceling() {
        RttRangingCapabilities cap1 = new RttRangingCapabilities.Builder()
                .setPeriodicRangingHardwareFeature(true)
                .setMaxSupportedBandwidth(4)
                .setMaxSupportedRxChain(2)
                .build();
        RttRangingCapabilities cap2 = new RttRangingCapabilities.Builder()
                .setPeriodicRangingHardwareFeature(true)
                .setMaxSupportedBandwidth(4)
                .setMaxSupportedRxChain(2)
                .build();

        assertThat(cap1).isEqualTo(cap2);
        assertThat(cap1.hashCode()).isEqualTo(cap2.hashCode());

        RttRangingCapabilities emptyCap1 =
                new RttRangingCapabilities.Builder().build();
        RttRangingCapabilities emptyCap2 =
                new RttRangingCapabilities.Builder().build();
        assertThat(emptyCap1).isEqualTo(emptyCap2);
        assertThat(emptyCap1.hashCode()).isEqualTo(emptyCap2.hashCode());

        RttRangingCapabilities unparceled =
                parcelRoundTrip(cap1, RttRangingCapabilities.CREATOR);
        assertThat(unparceled).isEqualTo(cap1);
        assertThat(unparceled.hashCode()).isEqualTo(cap1.hashCode());
    }

    @Test
    public void testRttStationRangingCapabilities_equalsHashCodeAndParceling() {
        RttStationRangingCapabilities cap1 =
                new RttStationRangingCapabilities.Builder()
                        .setNumSupportedBands(3)
                        .setSupportedSecurity(1)
                        .build();
        RttStationRangingCapabilities cap2 =
                new RttStationRangingCapabilities.Builder()
                        .setNumSupportedBands(3)
                        .setSupportedSecurity(1)
                        .build();

        assertThat(cap1).isEqualTo(cap2);
        assertThat(cap1.hashCode()).isEqualTo(cap2.hashCode());

        RttStationRangingCapabilities emptyCap1 =
                new RttStationRangingCapabilities.Builder().build();
        RttStationRangingCapabilities emptyCap2 =
                new RttStationRangingCapabilities.Builder().build();
        assertThat(emptyCap1).isEqualTo(emptyCap2);
        assertThat(emptyCap1.hashCode()).isEqualTo(emptyCap2.hashCode());

        RttStationRangingCapabilities unparceled =
                parcelRoundTrip(cap1, RttStationRangingCapabilities.CREATOR);
        assertThat(unparceled).isEqualTo(cap1);
        assertThat(unparceled.hashCode()).isEqualTo(cap1.hashCode());
    }

    @Test
    public void testRangingCapabilities_equalsHashCodeAndParceling() {
        BleCsRangingCapabilities bleCap = new BleCsRangingCapabilities.Builder()
                .setSupportedSecurityLevels(List.of(1, 2))
                .build();
        RangingCapabilities cap1 = new RangingCapabilities.Builder()
                .addCapabilities(bleCap)
                .addAvailability(RangingManager.BLE_CS, RangingCapabilities.ENABLED)
                .build();
        RangingCapabilities cap2 = new RangingCapabilities.Builder()
                .addCapabilities(bleCap)
                .addAvailability(RangingManager.BLE_CS, RangingCapabilities.ENABLED)
                .build();

        assertThat(cap1).isEqualTo(cap2);
        assertThat(cap1.hashCode()).isEqualTo(cap2.hashCode());

        RangingCapabilities emptyCap1 =
                new RangingCapabilities.Builder().build();
        RangingCapabilities emptyCap2 =
                new RangingCapabilities.Builder().build();
        assertThat(emptyCap1).isEqualTo(emptyCap2);
        assertThat(emptyCap1.hashCode()).isEqualTo(emptyCap2.hashCode());

        RangingCapabilities unparceled =
                parcelRoundTrip(cap1, RangingCapabilities.CREATOR);
        assertThat(unparceled).isEqualTo(cap1);
        assertThat(unparceled.hashCode()).isEqualTo(cap1.hashCode());
    }
}
