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

package android.ranging.ble;

import static org.junit.Assert.assertEquals;

import android.os.Parcel;
import android.platform.test.annotations.RequiresFlagsEnabled;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.ranging.flags.Flags;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class BleSpecificDataTest {

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public void testBuilderAndGetters() {
        BleSpecificData data =
                new BleSpecificData.Builder()
                        .setDelaySpreadMeters(1.5)
                        .setRemoteTxPowerDbm(-50)
                        .setRawConfidence(0.8)
                        .build();

        assertEquals(1.5, data.getDelaySpreadMeters(), 0.0001);
        assertEquals(-50, data.getRemoteTxPowerDbm());
        assertEquals(0.8, data.getRawConfidence(), 0.0001);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_RANGING_STACK_UPDATES_26_Q_4)
    public void testParcelability() {
        BleSpecificData data =
                new BleSpecificData.Builder()
                        .setDelaySpreadMeters(1.5)
                        .setRemoteTxPowerDbm(-50)
                        .setRawConfidence(0.8)
                        .build();

        Parcel parcel = Parcel.obtain();
        data.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        BleSpecificData parcellatedData = BleSpecificData.CREATOR.createFromParcel(parcel);

        assertEquals(data, parcellatedData);
        parcel.recycle();
    }
}
