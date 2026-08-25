# pylint: skip-file
# Copyright (C) 2026 The Android Open Source Project
#  Licensed under the Apache License, Version 2.0 (the "License");
#  you may not use this file except in compliance with the License.
#  You may obtain a copy of the License at
#
#       http://www.apache.org/licenses/LICENSE-2.0
#
#  Unless required by applicable law or agreed to in writing, software
#  distributed under the License is distributed on an "AS IS" BASIS,
#  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
#  See the License for the specific language governing permissions and
#  limitations under the License.

import logging
import sys
import time
from uuid import uuid4

from lib import cs
from lib import ranging_base_test
from lib import utils
from lib.params import *
from lib.ranging_decorator import *
from lib.session import RangingSession
from mobly import asserts
from mobly import config_parser
from mobly import suite_runner
from mobly import utils as mobly_utils
from mobly.controllers import android_device

from android.platform.test.annotations import CddTest

_TEST_CASES = [
    "test_stress_ble_cs_ranging_bonded_not_connected_with_oob_10_iterations",
    "test_stress_ble_cs_ranging_not_bonded_connected_with_oob_10_iterations",
    "test_stress_ble_cs_ranging_not_bonded_not_connected_with_oob_10_iterations",
]

SERVICE_UUID = "0000fffb-0000-1000-8000-00805f9b34fc"


class RangingStressTest(ranging_base_test.RangingBaseTest):
  """Stress tests for Ranging APIs.

  Attributes:
    android_devices: list of android device objects.
  """

  def __init__(self, configs: config_parser.TestRunConfig):
    """Init method for the test class.

    Args:
      configs: A config_parser.TestRunConfig object.
    """
    super().__init__(configs)
    self.tests = _TEST_CASES

  def _is_watch(self, ad1: android_device.AndroidDevice, ad2: android_device.AndroidDevice) -> bool:
    return ("watch" in ad1.adb.getprop("ro.build.characteristics")) or \
           ("watch" in ad2.adb.getprop("ro.build.characteristics"))

  def setup_class(self):
    super().setup_class()
    self.devices = [RangingDecorator(ad) for ad in self.android_devices]
    self.initiator, self.responder = self.devices

    for device in self.devices:
      utils.set_location_service(device.ad, True)
      utils.set_airplane_mode(device.ad, state=False)
      time.sleep(1)

  def teardown_class(self):
    super().teardown_class()
    for device in self.devices:
      if device.is_ranging_technology_supported(RangingTechnology.BLE_CS) or \
          device.is_ranging_technology_supported(RangingTechnology.BLE_RSSI):
        utils.set_bt_state_and_verify(device.ad, True)

  def setup_test(self):
    super().setup_test()
    for device in self.devices:
      utils.set_screen_state(device.ad, on=True)
    self.initiator.bt_addr = None
    self.responder.bt_addr = None
    self._disable_bt()
    self._enable_bt()

  def teardown_test(self):
    super().teardown_test()
    mobly_utils.concurrent_exec(
        lambda d: d.clear_ranging_sessions(),
        param_list=[[device] for device in self.devices],
        raise_on_exception=True,
    )
    mobly_utils.concurrent_exec(
        lambda d: d.services.create_output_excerpts_all(self.current_test_info),
        param_list=[[decorator.ad] for decorator in self.devices],
        raise_on_exception=True,
    )

  ### Helpers ###

  def _enable_bt(self):
    utils.set_bt_state_and_verify(self.initiator.ad, True)
    utils.set_bt_state_and_verify(self.responder.ad, True)

  def _disable_bt(self):
    utils.set_bt_state_and_verify(self.initiator.ad, False)
    utils.set_bt_state_and_verify(self.responder.ad, False)

  def _ble_connect(self):
    """Create BLE GATT connection between initiator and responder."""
    self.responder.ad.bluetooth.createAndAdvertiseServer(SERVICE_UUID)
    for _ in range(3):
      self.responder.bt_addr = self.initiator.ad.bluetooth.connectGatt(SERVICE_UUID)
      if self.responder.bt_addr:
        break
      time.sleep(1)
    asserts.assert_true(self.responder.bt_addr, "Server not connected")
    connected_devices = self.responder.ad.bluetooth.getConnectedDevices()
    asserts.assert_true(connected_devices, "No clients found connected to server")
    self.initiator.bt_addr = connected_devices[0]

  def _ble_disconnect(self):
    if self.responder.bt_addr:
      self.initiator.ad.bluetooth.disconnectGatt(SERVICE_UUID)
    self.initiator.ad.bluetooth.reset()
    self.responder.ad.bluetooth.reset()

  def _ble_bond(self):
    """Create BLE GATT connection and bonding between initiator and responder."""
    self.responder.ad.bluetooth.createAndAdvertiseServer(SERVICE_UUID)
    oob_data = self.responder.ad.bluetooth.generateServerLocalOobData()
    asserts.assert_true(oob_data, "OOB data not generated")
    device_json = self.initiator.ad.bluetooth.createBondOob(SERVICE_UUID, oob_data)
    asserts.assert_true(device_json, "createBondOob failed")
    responder_bt_addr = self.responder.ad.bluetooth.getBluetoothAddress()
    bonded = False
    for _ in range(20):
      if self.initiator.ad.bluetooth.isDeviceBonded(responder_bt_addr) or self.initiator.ad.bluetooth.isRemoteDeviceBonded():
        bonded = True
        break
      time.sleep(0.5)
    asserts.assert_true(bonded, "Server not bonded")

  @CddTest(requirements = ['7.4.3/C-11-1,C-11-2'])
  def test_stress_ble_cs_ranging_bonded_not_connected_with_oob_10_iterations(self):
    """Stress test: verifies BLE CS ranging with OOB when bonded but not connected back-to-back 10 times."""
    asserts.skip_if(self.initiator.ad.is_emulator,
                      "Skipping BLE CS test on emulator")
    asserts.skip_if(self._is_watch(self.initiator.ad, self.responder.ad),
                          "Skipping the test on wearables")
    asserts.skip_if(
        not self.initiator.is_sdk_at_least("37.1"),
        "Dynamic Ble Gatt is not supported on this device",
    )
    asserts.skip_if(
        not self.initiator.is_flag_enabled("rangingBleCsTakBugFixUpdates26Q4"),
        "ranging_ble_cs_tak_bug_fix_updates_26_q_4 flag is disabled on initiator",
    )
    asserts.skip_if(
        not self.responder.is_flag_enabled("rangingBleCsTakBugFixUpdates26Q4"),
        "ranging_ble_cs_tak_bug_fix_updates_26_q_4 flag is disabled on responder",
    )

    technology = RangingTechnology.BLE_CS
    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(technology),
        f"{technology.name} not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(technology),
        f"{technology.name} not supported by initiator",
    )

    self._enable_bt()
    responder_bt_addr = self.responder.ad.bluetooth.getBluetoothAddress()
    if not self.initiator.ad.bluetooth.isDeviceBonded(responder_bt_addr):
      try:
        self._ble_bond()
      except Exception as e:
        asserts.skip(f"Failed to bond devices: {e}")
    self._ble_disconnect()

    oob_initiator_param_args = {
      "peer_ids": [self.responder.id],
      "ranging_mode": RangingMode.HIGH_ACCURACY_PREFERRED,
      "ranging_technology_filter": [technology],
      "peer_bluetooth_addresses": [None],
    }
    oob_responder_param_args = {
      "peer_id": self.initiator.id,
      "peer_bluetooth_address": None,
    }

    NUM_ITERATIONS = 10
    for i in range(1, NUM_ITERATIONS + 1):
      logging.info(f"--- [Stress Bonded Not Connected] Starting Iteration {i}/{NUM_ITERATIONS} ---")
      initiator_preference = RangingPreference(
          device_role=DeviceRole.INITIATOR,
          ranging_params=OobInitiatorRangingParams(**oob_initiator_param_args),
          enable_range_data_notifications=True,
      )
      responder_preference = RangingPreference(
          device_role=DeviceRole.RESPONDER,
          ranging_params=OobResponderRangingParams(**oob_responder_param_args),
          enable_range_data_notifications=True,
      )

      session = RangingSession()
      session.set_initiator(self.initiator, initiator_preference)
      session.add_responder(self.responder, responder_preference)

      try:
        session.start_and_assert_opened(check_responders=False)
        session.assert_received_data(
            technologies=[technology], check_responders=False
        )
      finally:
        session.stop_and_assert_closed(check_responders=False)
        self._ble_disconnect()
      time.sleep(2)

  @CddTest(requirements = ['7.4.3/C-11-1,C-11-2'])
  def test_stress_ble_cs_ranging_not_bonded_connected_with_oob_10_iterations(self):
    """Stress test: verifies TAK with BLE CS ranging with OOB when not bonded but connected back-to-back 10 times."""
    asserts.skip_if(self.initiator.ad.is_emulator,
                      "Skipping BLE CS test on emulator")
    asserts.skip_if(self._is_watch(self.initiator.ad, self.responder.ad),
                          "Skipping the test on wearables")
    asserts.skip_if(
        not self.initiator.is_sdk_at_least("37.2"),
        "TAK is not supported on this device",
    )
    asserts.skip_if(
        not self.responder.is_sdk_at_least("37.2"),
        "TAK is not supported on this device",
    )
    asserts.skip_if(
        not self.initiator.is_flag_enabled("rangingBleCsTakBugFixUpdates26Q4"),
        "ranging_ble_cs_tak_bug_fix_updates_26_q_4 flag is disabled on initiator",
    )
    asserts.skip_if(
        not self.responder.is_flag_enabled("rangingBleCsTakBugFixUpdates26Q4"),
        "ranging_ble_cs_tak_bug_fix_updates_26_q_4 flag is disabled on responder",
    )

    technology = RangingTechnology.BLE_CS
    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(technology),
        f"{technology.name} not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(technology),
        f"{technology.name} not supported by initiator",
    )

    self._enable_bt()
    initiator_bt_addr = self.initiator.ad.bluetooth.getBluetoothAddress()
    responder_bt_addr = self.responder.ad.bluetooth.getBluetoothAddress()
    if self.initiator.ad.bluetooth.isDeviceBonded(responder_bt_addr):
      self.initiator.ad.bluetooth.removeBond(responder_bt_addr)
    if self.responder.ad.bluetooth.isDeviceBonded(initiator_bt_addr):
      self.responder.ad.bluetooth.removeBond(initiator_bt_addr)

    NUM_ITERATIONS = 10
    for i in range(1, NUM_ITERATIONS + 1):
      logging.info(f"--- [Stress Not Bonded Connected] Starting Iteration {i}/{NUM_ITERATIONS} ---")
      try:
        self._ble_connect()
      except Exception as e:
        asserts.skip("Failed to create ble connection", str(e))

      time.sleep(3)
      initiator_bt_addr = self.initiator.bt_addr
      responder_bt_addr = self.responder.bt_addr

      oob_initiator_param_args = {
        "peer_ids": [self.responder.id],
        "ranging_mode": RangingMode.HIGH_ACCURACY_PREFERRED,
        "ranging_technology_filter": [technology],
        "peer_bluetooth_addresses": [responder_bt_addr],
      }
      oob_responder_param_args = {
        "peer_id": self.initiator.id,
        "peer_bluetooth_address": initiator_bt_addr,
      }

      initiator_preference = RangingPreference(
          device_role=DeviceRole.INITIATOR,
          ranging_params=OobInitiatorRangingParams(**oob_initiator_param_args),
          enable_range_data_notifications=True,
      )
      responder_preference = RangingPreference(
          device_role=DeviceRole.RESPONDER,
          ranging_params=OobResponderRangingParams(**oob_responder_param_args),
          enable_range_data_notifications=True,
      )

      session = RangingSession()
      session.set_initiator(self.initiator, initiator_preference)
      session.add_responder(self.responder, responder_preference)

      try:
        session.start_and_assert_opened(check_responders=False)
        session.assert_received_data(
            technologies=[technology], check_responders=False
        )
      finally:
        session.stop_and_assert_closed(check_responders=False)
        self._ble_disconnect()
      time.sleep(2)

  @CddTest(requirements = ['7.4.3/C-11-1,C-11-2'])
  def test_stress_ble_cs_ranging_not_bonded_not_connected_with_oob_10_iterations(self):
    """Stress test: verifies TAK feature with BLE CS ranging with OOB when not bonded and not connected back-to-back 10 times."""
    asserts.skip_if(self.initiator.ad.is_emulator,
                      "Skipping BLE CS test on emulator")
    asserts.skip_if(self._is_watch(self.initiator.ad, self.responder.ad),
                          "Skipping the test on wearables")
    asserts.skip_if(
        not self.initiator.is_sdk_at_least("37.2"),
        "TAK is not supported on this device",
    )
    asserts.skip_if(
        not self.responder.is_sdk_at_least("37.2"),
        "TAK is not supported on this device",
    )
    asserts.skip_if(
        not self.initiator.is_flag_enabled("rangingBleCsTakBugFixUpdates26Q4"),
        "ranging_ble_cs_tak_bug_fix_updates_26_q_4 flag is disabled on initiator",
    )
    asserts.skip_if(
        not self.responder.is_flag_enabled("rangingBleCsTakBugFixUpdates26Q4"),
        "ranging_ble_cs_tak_bug_fix_updates_26_q_4 flag is disabled on responder",
    )

    technology = RangingTechnology.BLE_CS
    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(technology),
        f"{technology.name} not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(technology),
        f"{technology.name} not supported by initiator",
    )

    self._enable_bt()
    initiator_bt_addr = self.initiator.ad.bluetooth.getBluetoothAddress()
    responder_bt_addr = self.responder.ad.bluetooth.getBluetoothAddress()
    if self.initiator.ad.bluetooth.isDeviceBonded(responder_bt_addr):
      self.initiator.ad.bluetooth.removeBond(responder_bt_addr)
    if self.responder.ad.bluetooth.isDeviceBonded(initiator_bt_addr):
      self.responder.ad.bluetooth.removeBond(initiator_bt_addr)

    try:
      self._ble_disconnect()
    except Exception as e:
      pass

    oob_initiator_param_args = {
      "peer_ids": [self.responder.id],
      "ranging_mode": RangingMode.HIGH_ACCURACY_PREFERRED,
      "ranging_technology_filter": [technology],
      "peer_bluetooth_addresses": [None],
    }
    oob_responder_param_args = {
      "peer_id": self.initiator.id,
      "peer_bluetooth_address": None,
    }

    NUM_ITERATIONS = 10
    for i in range(1, NUM_ITERATIONS + 1):
      logging.info(f"--- [Stress Not Bonded Not Connected] Starting Iteration {i}/{NUM_ITERATIONS} ---")
      initiator_preference = RangingPreference(
          device_role=DeviceRole.INITIATOR,
          ranging_params=OobInitiatorRangingParams(**oob_initiator_param_args),
          enable_range_data_notifications=True,
      )
      responder_preference = RangingPreference(
          device_role=DeviceRole.RESPONDER,
          ranging_params=OobResponderRangingParams(**oob_responder_param_args),
          enable_range_data_notifications=True,
      )

      session = RangingSession()
      session.set_initiator(self.initiator, initiator_preference)
      session.add_responder(self.responder, responder_preference)

      try:
        session.start_and_assert_opened(check_responders=False)
        session.assert_received_data(
            technologies=[technology], check_responders=False
        )
      finally:
        session.stop_and_assert_closed(check_responders=False)
      time.sleep(2)


if __name__ == "__main__":
  if "--" in sys.argv:
    index = sys.argv.index("--")
    sys.argv = sys.argv[:1] + sys.argv[index + 1 :]
  suite_runner.run_suite([RangingStressTest])
