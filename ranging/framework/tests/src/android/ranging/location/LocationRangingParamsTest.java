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

package android.ranging.location;

import static android.ranging.location.LocationRangingParams.LOCATION_QUALITY_BALANCED;
import static android.ranging.location.LocationRangingParams.LOCATION_QUALITY_HIGH_ACCURACY;
import static android.ranging.location.LocationRangingParams.LOCATION_QUALITY_LOW_POWER;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;

import android.os.Parcel;
import android.ranging.oob.TransportHandle;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import java.time.Duration;

/** Unit tests for {@link LocationRangingParams}. */
@RunWith(MockitoJUnitRunner.class)
public class LocationRangingParamsTest {

    @Mock
    private TransportHandle mMockTransportHandle;

    @Test
    public void testDefaultBuilderValues() {
        LocationRangingParams params =
                new LocationRangingParams.Builder(mMockTransportHandle).build();

        assertEquals(mMockTransportHandle, params.getTransportHandle());
        assertEquals(Duration.ofSeconds(1), params.getUpdateInterval());
        assertEquals(LOCATION_QUALITY_BALANCED, params.getLocationQuality());
    }

    @Test
    public void testValidBuilderSetterInputs() {
        Duration interval = Duration.ofSeconds(5);
        LocationRangingParams params = new LocationRangingParams.Builder(mMockTransportHandle)
                .setUpdateInterval(interval)
                .setLocationQuality(LOCATION_QUALITY_HIGH_ACCURACY)
                .build();

        assertEquals(mMockTransportHandle, params.getTransportHandle());
        assertEquals(interval, params.getUpdateInterval());
        assertEquals(LOCATION_QUALITY_HIGH_ACCURACY, params.getLocationQuality());
    }

    @Test(expected = NullPointerException.class)
    public void testBuilderNullTransportHandle_throwsNpe() {
        new LocationRangingParams.Builder(null);
    }

    @Test(expected = NullPointerException.class)
    public void testBuilderNullUpdateInterval_throwsNpe() {
        new LocationRangingParams.Builder(mMockTransportHandle)
                .setUpdateInterval(null);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testBuilderInvalidLocationQuality_throwsIae() {
        new LocationRangingParams.Builder(mMockTransportHandle)
                .setLocationQuality(100); // Invalid quality
    }

    @Test
    public void testParcelableSerialization() {
        Duration interval = Duration.ofSeconds(5);
        LocationRangingParams params = new LocationRangingParams.Builder(mMockTransportHandle)
                .setUpdateInterval(interval)
                .setLocationQuality(LOCATION_QUALITY_LOW_POWER)
                .build();

        Parcel parcel = Parcel.obtain();
        params.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        LocationRangingParams parcelledParams =
                LocationRangingParams.CREATOR.createFromParcel(parcel);

        assertEquals(params.getUpdateInterval(), parcelledParams.getUpdateInterval());
        assertEquals(params.getLocationQuality(), parcelledParams.getLocationQuality());
        // TransportHandle is not parcelled, should be null
        assertNull(parcelledParams.getTransportHandle());
        parcel.recycle();
    }

    @Test
    public void testEqualsAndHashCode() {
        LocationRangingParams params1 = new LocationRangingParams.Builder(mMockTransportHandle)
                .setUpdateInterval(Duration.ofSeconds(5))
                .setLocationQuality(LOCATION_QUALITY_HIGH_ACCURACY)
                .build();

        LocationRangingParams params2 = new LocationRangingParams.Builder(mMockTransportHandle)
                .setUpdateInterval(Duration.ofSeconds(5))
                .setLocationQuality(LOCATION_QUALITY_HIGH_ACCURACY)
                .build();

        LocationRangingParams params3 = new LocationRangingParams.Builder(mMockTransportHandle)
                .setUpdateInterval(Duration.ofSeconds(2))
                .setLocationQuality(LOCATION_QUALITY_HIGH_ACCURACY)
                .build();

        assertEquals(params1, params2);
        assertEquals(params1.hashCode(), params2.hashCode());

        assertNotEquals(params1, params3);
        assertNotEquals(params1.hashCode(), params3.hashCode());
    }
}
