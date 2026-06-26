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

package android.ranging.sensorfusion;

import android.os.ParcelUuid;
import android.ranging.RangingData;
import android.ranging.sensorfusion.ISensorFusionCallbacks;
import android.ranging.sensorfusion.Odometry;
import android.ranging.sensorfusion.OdometryConfig;
import android.ranging.sensorfusion.SensorFusionCapabilities;

/**
 * @hide
 */
interface ISensorFusionService {
    @JavaPassthrough(
            annotation = "@android.annotation.RequiresPermission(android.ranging.sensorfusion."
                    + "SensorFusionService.PERMISSION_BIND_SENSOR_FUSION_SERVICE)")
    OdometryConfig
    getOdometryConfig();

    @JavaPassthrough(
            annotation = "@android.annotation.RequiresPermission(android.ranging.sensorfusion."
                    + "SensorFusionService.PERMISSION_BIND_SENSOR_FUSION_SERVICE)")
    SensorFusionCapabilities
    getCapabilities();

    @JavaPassthrough(
            annotation = "@android.annotation.RequiresPermission(android.ranging.sensorfusion."
                    + "SensorFusionService.PERMISSION_BIND_SENSOR_FUSION_SERVICE)")
    ParcelUuid
    createSession(in ISensorFusionCallbacks callbacks, in String clientPackageName);

    @JavaPassthrough(
            annotation = "@android.annotation.RequiresPermission(android.ranging.sensorfusion."
                    + "SensorFusionService.PERMISSION_BIND_SENSOR_FUSION_SERVICE)")
    void
    start(in ParcelUuid id);

    @JavaPassthrough(
            annotation = "@android.annotation.RequiresPermission(android.ranging.sensorfusion."
                    + "SensorFusionService.PERMISSION_BIND_SENSOR_FUSION_SERVICE)")
    void
    onOdometry(in ParcelUuid id, in Odometry odometry);

    @JavaPassthrough(
            annotation = "@android.annotation.RequiresPermission(android.ranging.sensorfusion."
                    + "SensorFusionService.PERMISSION_BIND_SENSOR_FUSION_SERVICE)")
    void
    onRangingData(in ParcelUuid id, in RangingData data);

    @JavaPassthrough(
            annotation = "@android.annotation.RequiresPermission(android.ranging.sensorfusion."
                    + "SensorFusionService.PERMISSION_BIND_SENSOR_FUSION_SERVICE)")
    void
    onPeerMotionStateChanged(in ParcelUuid id, in int motion);

    @JavaPassthrough(
            annotation = "@android.annotation.RequiresPermission(android.ranging.sensorfusion."
                    + "SensorFusionService.PERMISSION_BIND_SENSOR_FUSION_SERVICE)")
    void
    stop(in ParcelUuid id);
}
