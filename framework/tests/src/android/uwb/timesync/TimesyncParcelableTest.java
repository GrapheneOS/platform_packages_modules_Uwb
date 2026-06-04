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

package android.uwb.timesync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Parcel;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SmallTest
@Presubmit
public class TimesyncParcelableTest {

    @Test
    public void testTimesyncConfigParcel() {
        TimesyncConfig config = new TimesyncConfig(true, false);

        Parcel parcel = Parcel.obtain();
        config.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        TimesyncConfig fromParcel = TimesyncConfig.CREATOR.createFromParcel(parcel);
        assertTrue(fromParcel.isTimesyncSupported());
        assertFalse(fromParcel.isTimesyncAccuracyVerified());
        parcel.recycle();
    }

    @Test
    public void testTimesyncEventParcel() {
        TimesyncEvent event = new TimesyncEvent.Builder(
                "00:11:22:AA:BB:CC",
                1, // AddressType
                TimesyncEvent.BLE_LMP_EVENT_CONNECT_IND,
                TimesyncEvent.DIRECTION_TX,
                987654321L, // UwbTimestamp
                100L, // DeviceTimeUncertainty
                50, // MaxClockSkewPpm
                10) // EventCounter
                .setEventStatus(TimesyncEvent.STATUS_UWB_DISABLED)
                .setClockSkewMeasurementAvailable(true)
                .build();

        Parcel parcel = Parcel.obtain();
        event.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        TimesyncEvent fromParcel = TimesyncEvent.CREATOR.createFromParcel(parcel);
        assertEquals("00:11:22:AA:BB:CC", fromParcel.getMacAddress());
        assertEquals(1, fromParcel.getAddressType());
        assertEquals(TimesyncEvent.BLE_LMP_EVENT_CONNECT_IND, fromParcel.getEvent());
        assertEquals(TimesyncEvent.DIRECTION_TX, fromParcel.getDirection());
        assertEquals(987654321L, fromParcel.getUwbTimestampUs());
        assertEquals(100L, fromParcel.getDeviceTimeUncertaintyUs());
        assertEquals(50, fromParcel.getMaxClockSkewPpm());
        assertEquals(10, fromParcel.getEventCounter());
        assertEquals(TimesyncEvent.STATUS_UWB_DISABLED, fromParcel.getEventStatus());
        assertTrue(fromParcel.isClockSkewMeasurementAvailable());
        parcel.recycle();
    }
}
