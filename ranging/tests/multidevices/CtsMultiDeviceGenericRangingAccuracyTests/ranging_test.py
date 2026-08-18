"""Mobly test for ranging.

The tests in this file are designed to be run with devices placed 1 meter apart.
"""

import json
import pathlib
import logging
import random

from android.platform.test.annotations import CddTest
from mobly import asserts
from mobly import test_runner
from mobly import utils
from mobly.snippet import callback_event

from . import bluetooth_utils
from . import ranging_accuracy_base_test
from . import ranging_utils
import lib.params as ranging_params
import lib.uwb as uwb_params
from lib import wifipd

# The count of ranging measurements for each technology.
_DISTANCE_IN_METERS = 1
_NUMBER_OF_BLE_CS_TEST_SAMPLES = 100
_NUMBER_OF_UWB_TEST_SAMPLES = 1000
_NUMBER_OF_WIFI_RTT_TEST_SAMPLES = 100
_NUMBER_OF_WIFI_PD_TEST_SAMPLES = 100
_NUMBER_OF_BLE_RSSI_TEST_SAMPLES = 1000
_TARGET_MEDIAN_DBM = -55
_MAX_BLE_RSSI_RANGE_DBM = 18
_MAX_BLE_RSSI_DBM = 10


class CtsMultiDeviceGenericRangingAccuracyTests(
    ranging_accuracy_base_test.RangingBaseTestClass
):
  """Tests ranging accuracy for different technologies between two devices."""

  def teardown_class(self) -> None:
    super().teardown_class()
    mobly_log_root = pathlib.Path(self.log_path).parent
    report_dir = mobly_log_root / "report-log-files"
    report_dir.mkdir(exist_ok=True)
    file_path = report_dir / f"{self.TAG}.reportlog.json"

    try:
      file_path.write_text(json.dumps(self.all_test_metrics, indent=2))
      logging.info("Metrics successfully written to: %s", file_path)
    except (OSError, TypeError):
      logging.exception("Failed to save collected test metrics to %s", file_path)

  @CddTest(requirements=["7.4.9/C-1-6", "7.4.9/C-1-7"])
  def test_uwb_ranging(self) -> None:
    """Test UWB ranging at 1 meter between the devices.

    Test Preconditions:
      * Two Android devices that support UWB.
      * The devices are placed 1 meter apart.

    Test Steps:
      1. Set up UWB initiator and responder preferences for a unicast session.
      2. Start the ranging session on both devices.
      3. Collect 1000 ranging measurements (_NUMBER_OF_UWB_TEST_SAMPLES).
      4. Stop the ranging session.
      5. Verify that the median and 95% inter-percentile range of the
          measured distances are within the acceptable tolerance for 1m.

    Expected Results:
      * The ranging session starts successfully.
      * The measured distance metrics (median deviation, range) pass
        the accuracy and consistency checks defined in
        ranging_utils.log_uwb_distance_within_tolerance.
    """
    technology = ranging_params.RangingTechnology.UWB
    self.initiator.mbs.utilityDropShellPermission()
    self.responder.mbs.utilityDropShellPermission()
    ranging_utils.skip_if_any_device_is_wear([self.initiator, self.responder])
    ranging_utils.skip_if_technology_not_supported(
        [self.initiator, self.responder], technology
    )

    uwb_session_id = random.randint(100, 0x7FFFFFFF)
    ranging_measure_count = _NUMBER_OF_UWB_TEST_SAMPLES
    initiator_preference = ranging_params.RangingPreference(
        device_role=ranging_params.DeviceRole.INITIATOR,
        ranging_params=ranging_params.RawInitiatorRangingParams(
            peer_params=[
                ranging_params.DeviceParams(
                    peer_id=self.responder.id,
                    uwb_params=ranging_params.UwbRangingParams(
                        session_id=uwb_session_id,
                        config_id=uwb_params.ConfigId.UNICAST_DS_TWR,
                        device_address=self.initiator.uwb_address,
                        peer_address=self.responder.uwb_address,
                    ),
                )
            ],
        ),
        sensor_fusion_params=ranging_params.SensorFusionParams(
            is_sensor_fusion_enabled=False
        ),
    )
    responder_preference = ranging_params.RangingPreference(
        device_role=ranging_params.DeviceRole.RESPONDER,
        ranging_params=ranging_params.RawResponderRangingParams(
            peer_params=ranging_params.DeviceParams(
                peer_id=self.initiator.id,
                uwb_params=ranging_params.UwbRangingParams(
                    session_id=uwb_session_id,
                    config_id=uwb_params.ConfigId.UNICAST_DS_TWR,
                    device_address=self.responder.uwb_address,
                    peer_address=self.initiator.uwb_address,
                ),
            ),
        ),
        sensor_fusion_params=ranging_params.SensorFusionParams(
            is_sensor_fusion_enabled=False
        ),
    )

    initiator_distances, responder_distances = (
        ranging_utils.start_ranging_and_get_distance_data(
            self.initiator,
            self.responder,
            technology,
            initiator_preference,
            responder_preference,
            ranging_measure_count,
        )
    )

    self.all_test_metrics["uwb_ranging_test"] = (
        ranging_utils.log_uwb_distance_within_tolerance(
            real_distance_in_meters=_DISTANCE_IN_METERS,
            measured_distance_datas=[initiator_distances, responder_distances],
            initiator_device_name=self.initiator.serial,
            responder_device_name=self.responder.serial,
        )
    )

  @CddTest(requirements="7.4.3/C-11-2")
  def test_channel_sounding_ranging(self) -> None:
    """Test Channel Sounding ranging at 1 meter between the devices.

    Test Preconditions:
      * Two Android devices that support BLE Channel Sounding (BLE_CS).
      * The devices are placed 1 meter apart.

    Test Steps:
      1. Perform BLE bonding between the two devices.
      2. Set up BLE_CS initiator and responder preferences (with sensor fusion
          enabled).
      3. Start the ranging session on both devices.
      4. Collect 100 ranging measurements (_NUMBER_OF_BLE_CS_TEST_SAMPLES)
          from the initiator. (Note: Only initiator receives BLE CS results).
      5. Stop the ranging session.
      6. Verify that at least 90% of the measurements are within the
          acceptable tolerance for 1m.
      7. Perform BLE unbond to clean up the device state.

    Expected Results:
      * The BLE bonding and ranging session starts successfully.
      * The measured distance metrics pass the accuracy checks defined in
        ranging_utils.log_ble_cs_distance_within_tolerance.
      * Devices are successfully unbonded.
    """
    asserts.skip("Skipping test for now to investigate b/406005949")
    technology = ranging_params.RangingTechnology.BLE_CS
    ranging_utils.skip_if_any_device_is_wear([self.initiator, self.responder])
    ranging_utils.skip_if_technology_not_supported(
        [self.initiator, self.responder], technology
    )
    # The bluetooth_utils.ble_bond requires shell permissions while shell permissions
    # can be delegated to only one instrumentation. So we need to drop MBS's shell permissions.
    self.initiator.mbs.utilityDropShellPermission()
    self.responder.mbs.utilityDropShellPermission()

    self.initiator.bt_address, self.responder.bt_address = bluetooth_utils.ble_bond(
        self.initiator, self.responder
    )
    try:
      ranging_measure_count = _NUMBER_OF_BLE_CS_TEST_SAMPLES
      initiator_preference = ranging_params.RangingPreference(
          device_role=ranging_params.DeviceRole.INITIATOR,
          ranging_params=ranging_params.RawInitiatorRangingParams(
              peer_params=[
                  ranging_params.DeviceParams(
                      peer_id=self.responder.id,
                      cs_params=ranging_params.CsRangingParams(
                          peer_address=self.responder.bt_address,
                      ),
                  )
              ],
          ),
          sensor_fusion_params=ranging_params.SensorFusionParams(
              is_sensor_fusion_enabled=False
          ),
      )

      initiator_distances, _ = ranging_utils.start_ranging_and_get_distance_data(
          self.initiator,
          self.responder,
          technology,
          initiator_preference,
          None,
          ranging_measure_count,
      )

      self.all_test_metrics["ble_cs_ranging_test"] = (
          ranging_utils.log_ble_cs_distance_within_tolerance(
              real_distance_in_meters=_DISTANCE_IN_METERS,
              measured_distance_data=initiator_distances,
              reference_device_name=self.responder.serial,
          )
      )

    finally:
      bluetooth_utils.ble_unbond(
          self.initiator,
          self.responder,
          self.initiator.bt_address,
          self.responder.bt_address,
      )
      # Restore permissions if needed for subsequent steps
      self.initiator.mbs.utilityAdoptShellPermission(None)
      self.responder.mbs.utilityAdoptShellPermission(None)

  @CddTest(requirements=["7.4.2.5/H-1-1"])
  def test_wifi_rtt_ranging(self) -> None:
    """Test Wi-Fi RTT ranging at 1 meter between the devices.

    Test Preconditions:
      * Two Android devices that support Wi-Fi RTT.
      * The devices are placed 1 meter apart.

    Test Steps:
      1. Enable Wi-Fi on both devices.
      2. Generate a random service name for the RTT session.
      3. Set up Wi-Fi RTT initiator and responder preferences.
      4. Start the ranging session on both devices.
      5. Collect 100 ranging measurements (_NUMBER_OF_WIFI_RTT_TEST_SAMPLES)
          from the initiator. (Note: Only initiator receives Wi-Fi RTT results).
      6. Stop the ranging session.
      7. Verify that the 68th percentile of measurements are within the
          acceptable tolerance (+/- 2m) as required by CDD.

    Expected Results:
      * The ranging session starts successfully.
      * The measured distance metrics pass the accuracy checks defined in
        ranging_utils.log_wifi_rtt_distance_within_tolerance.
    """

    technology = ranging_params.RangingTechnology.WIFI_RTT
    self.initiator.mbs.utilityDropShellPermission()
    self.responder.mbs.utilityDropShellPermission()
    ranging_utils.skip_if_any_device_is_wear([self.initiator, self.responder])
    ranging_utils.skip_if_technology_not_supported(
        [self.initiator, self.responder], technology
    )

    test_service_name = utils.rand_ascii_str(8)
    ranging_measure_count = _NUMBER_OF_WIFI_RTT_TEST_SAMPLES

    utils.concurrent_exec(
        lambda device: device.mbs.wifiEnable(),
        [[self.initiator], [self.responder]],
    )
    self.initiator.mbs.utilityDropShellPermission()
    self.responder.mbs.utilityDropShellPermission()

    initiator_preference = ranging_params.RangingPreference(
        device_role=ranging_params.DeviceRole.INITIATOR,
        ranging_params=ranging_params.RawInitiatorRangingParams(
            peer_params=[
                ranging_params.DeviceParams(
                    peer_id=self.responder.id,
                    rtt_params=ranging_params.RttRangingParams(
                        service_name=test_service_name,
                    ),
                )
            ],
        ),
        sensor_fusion_params=ranging_params.SensorFusionParams(
            is_sensor_fusion_enabled=False
        ),
    )

    responder_preference = ranging_params.RangingPreference(
        device_role=ranging_params.DeviceRole.RESPONDER,
        ranging_params=ranging_params.RawResponderRangingParams(
            peer_params=ranging_params.DeviceParams(
                peer_id=self.initiator.id,
                rtt_params=ranging_params.RttRangingParams(
                    service_name=test_service_name,
                ),
            ),
        ),
        sensor_fusion_params=ranging_params.SensorFusionParams(
            is_sensor_fusion_enabled=False
        ),
        enable_range_data_notifications=False,
    )

    initiator_distances = ranging_utils.start_wifi_ranging_and_get_distance_data(
        self.initiator,
        self.responder,
        technology,
        initiator_preference,
        responder_preference,
        ranging_measure_count,
    )

    self.all_test_metrics["nan_rtt_ranging_test"] = (
        ranging_utils.log_wifi_rtt_distance_within_tolerance(
            real_distance_in_meters=_DISTANCE_IN_METERS,
            measured_distance_datas=[initiator_distances],
            reference_device_name=self.responder.serial,
        )
    )

  @CddTest(requirements = ['7.4.2.10/C-1-6"'])
  def test_wifi_pd_ranging(self) -> None:
      """Test Wi-Fi PD ranging at 1 meter between the devices.

      Test Preconditions:
        * Two Android devices that support Wi-Fi PD.
        * The devices are placed 1 meter apart.

      Test Steps:
        1. Enable Wi-Fi on both devices.
        2. Generate a random service name for the PD session.
        3. Set up Wi-Fi PD initiator and responder preferences.
        4. Start the ranging session on both devices.
        5. Collect 100 ranging measurements (_NUMBER_OF_WIFI_PD_TEST_SAMPLES)
            from the initiator. (Note: Only initiator receives Wi-Fi PD results).
        6. Stop the ranging session.
        7. Verify that the 68th percentile of measurements are within the
            acceptable tolerance (+/- 2m) as required by CDD.

      Note: The accuracy requirements for Wi-Fi PD are the same as Wi-Fi RTT at the moment.
            This will change in the future.

      Expected Results:
        * The ranging session starts successfully.
        * The measured distance metrics pass the accuracy checks defined in
          ranging_utils.log_wifi_pd_distance_within_tolerance.
      """

      technology = ranging_params.RangingTechnology.WIFI_PD
      self.initiator.mbs.utilityDropShellPermission()
      self.responder.mbs.utilityDropShellPermission()
      ranging_utils.skip_if_any_device_is_wear([self.initiator, self.responder])
      ranging_utils.skip_if_technology_not_supported(
          [self.initiator, self.responder], technology
      )

      utils.concurrent_exec(
          lambda device: device.mbs.wifiEnable(),
          [[self.initiator], [self.responder]],
      )
      self.initiator.mbs.utilityDropShellPermission()
      self.responder.mbs.utilityDropShellPermission()

      ranging_measure_count = _NUMBER_OF_WIFI_PD_TEST_SAMPLES
      initiator_caps = self.initiator.ranging.getWifiPdCapabilities()
      responder_caps = self.responder.ranging.getWifiPdCapabilities()

      asserts.assert_true(
          initiator_caps, "Failed to get Wifi PD capabilities from initiator"
      )
      asserts.assert_true(
          responder_caps, "Failed to get Wifi PD capabilities from responder"
      )
      responder_mac_address = responder_caps.get("mac_address")
      asserts.assert_true(
          responder_mac_address,
          "Failed to get Wifi PD MAC address from responder caps",
      )
      initiator_mac_address = initiator_caps.get("mac_address")
      asserts.assert_true(
          initiator_mac_address,
          "Failed to get Wifi PD MAC address from initiator caps",
      )

      wifi_pd_params = wifipd.get_best_wifi_pd_params(
          initiator_caps, responder_caps, responder_mac_address
      )

      initiator_preference = ranging_params.RangingPreference(
          device_role=ranging_params.DeviceRole.INITIATOR,
          ranging_params=ranging_params.RawInitiatorRangingParams(
              peer_params=[
                  ranging_params.DeviceParams(
                      peer_id=self.responder.id,
                      wifi_pd_params=wifi_pd_params,
                  )
              ],
          ),
          enable_range_data_notifications=True,
      )

      responder_wifi_pd_params = wifipd.get_best_wifi_pd_params(
          initiator_caps, responder_caps, initiator_mac_address
      )

      responder_preference = ranging_params.RangingPreference(
          device_role=ranging_params.DeviceRole.RESPONDER,
          ranging_params=ranging_params.RawResponderRangingParams(
              peer_params=ranging_params.DeviceParams(
                  peer_id=self.initiator.id,
                  wifi_pd_params=responder_wifi_pd_params,
              ),
          ),
          enable_range_data_notifications=True,
      )

      initiator_distances = ranging_utils.start_wifi_ranging_and_get_distance_data(
          self.initiator,
          self.responder,
          technology,
          initiator_preference,
          responder_preference,
          ranging_measure_count,
      )

      self.all_test_metrics["pd_ranging_test"] = (
          ranging_utils.log_wifi_pd_distance_within_tolerance(
              real_distance_in_meters=_DISTANCE_IN_METERS,
              measured_distance_datas=[initiator_distances],
              reference_device_name=self.responder.serial,
          )
      )

  @CddTest(requirements=["7.4.3/C-10-1"])
  def test_ble_rssi_ranging(self) -> None:
    """Test BLE RSSI measurement precision at 1 meter.

    Test Preconditions:
      * Two Android devices supporting BLE.
      * Devices are placed 1 meter apart in Line of Sight.

    Test Steps:
      1. Set Responder to Advertise with TX_POWER_HIGH (Crucial for C-10-1).
      2. Set Initiator to Scan with LOW_LATENCY.
      3. Collect 1000 RSSI samples.
      4. Calculate the spread of the middle 95% of the data.

    Expected Results:
      * The RSSI samples can be collected successfully without any error.
    """
    technology = ranging_params.RangingTechnology.BLE_RSSI
    ranging_utils.skip_if_any_device_is_wear([self.initiator, self.responder])

    ranging_utils.skip_if_technology_not_supported(
        [self.initiator, self.responder], technology
    )

    utils.concurrent_exec(
        lambda d: d.mbs.btEnable(),
        [[self.initiator], [self.responder]],
    )

    self.initiator.bt_address = self.initiator.mbs.btGetAddress()
    self.responder.bt_address = self.responder.mbs.btGetAddress()

    rssi_data = ranging_utils.start_ble_rssi_test_and_get_data_pure_scan(
        scanner=self.initiator,
        advertiser=self.responder,
        sample_count=_NUMBER_OF_BLE_RSSI_TEST_SAMPLES,
    )

    self.all_test_metrics["ble_rssi_precision_test"] = (
        ranging_utils.log_ble_rssi_precision_within_tolerance(
            acceptable_spread_dbm=_MAX_BLE_RSSI_RANGE_DBM,
            reference_device_name=self.responder.serial,
            rssi_data=rssi_data,
        )
    )

  @CddTest(requirements=["7.4.3/C-SR-2", "7.4.3/C-SR-3"])
  def test_ble_rx_tx_offset_precision(self) -> None:
    """Tests BLE Rx and Tx offset precision (Calibration) at 1 meter.

    This test verifies that the device can measure RSSI accurately (Rx) and
    transmit at a power level that allows others to measure it accurately (Tx).

    Test Preconditions:
      * Two Android devices supporting BLE.
      * Devices are placed 1 meter apart in Line of Sight.
      * Reference device is assumed to be calibrated (e.g., Pixel).

    Test Steps:
      1. [Rx Test] DUT scans, Reference Device advertises (High Power).
      2. Verify DUT's measured RSSI median is -55dBm +/- 10dBm.
      3. [Tx Test] Reference Device scans, DUT advertises (High Power).
      4. Verify Reference Device's measured RSSI median is -55dBm +/- 10dBm.

    Expected Results:
      * The RSSI samples can be collected successfully without any error.
    """
    technology = ranging_params.RangingTechnology.BLE_RSSI
    ranging_utils.skip_if_any_device_is_wear([self.initiator, self.responder])

    ranging_utils.skip_if_technology_not_supported(
        [self.initiator, self.responder], technology
    )

    utils.concurrent_exec(
        lambda d: d.mbs.btEnable(),
        [[self.initiator], [self.responder]],
    )

    self.initiator.bt_address = self.initiator.mbs.btGetAddress()
    self.responder.bt_address = self.responder.mbs.btGetAddress()

    results = utils.concurrent_exec(
        ranging_utils.start_ble_rssi_test_and_get_data_pure_scan,
        [
            (self.initiator, self.responder, _NUMBER_OF_BLE_RSSI_TEST_SAMPLES),
            (self.responder, self.initiator, _NUMBER_OF_BLE_RSSI_TEST_SAMPLES),
        ],
        raise_on_exception=True,
    )

    dut_measured_rssi_data = results[0]
    ref_measured_rssi_data = results[1]

    self.all_test_metrics["ble_rx_tx_offset_test"] = (
        ranging_utils.log_ble_rx_tx_offset_precision(
            tx_rssi_data=ref_measured_rssi_data,
            rx_rssi_data=dut_measured_rssi_data,
            reference_device=self.responder.serial,
            target_dbm=_TARGET_MEDIAN_DBM,
            tolerance=_MAX_BLE_RSSI_DBM,
        )
    )


if __name__ == "__main__":
  # This replicates the behavior of the original test suite file,
  # which defined which test classes to run.
  test_runner.main()
