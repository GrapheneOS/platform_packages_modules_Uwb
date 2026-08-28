# pylint: skip-file
# Copyright (C) 2024 The Android Open Source Project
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

import random
import sys
import time
import uuid
from lib import cs
from lib import ranging_base_test
from lib import rssi
from lib import rtt
from lib import utils
from lib import uwb
from lib import wifipd
from lib.location import LocationQuality, LocationRangingParams
from lib.params import *
from lib.ranging_decorator import *
from lib.session import RangingSession
from mobly import asserts
from mobly import config_parser
from mobly import suite_runner
from mobly import utils as mobly_utils
from mobly.controllers import android_device
from typing import Set

import logging
from android.platform.test.annotations import ApiTest
from android.platform.test.annotations import CddTest

_TEST_CASES = [
    "test_one_to_one_uwb_ranging_unicast_static_sts",
    "test_one_to_one_uwb_ranging_multicast_provisioned_sts",
    "test_one_to_one_uwb_ranging_unicast_provisioned_sts",
    "test_one_to_one_uwb_ranging_disable_range_data_ntf",
    "test_one_to_one_wifi_rtt_ranging",
    "test_one_to_one_wifi_periodic_rtt_ranging",
    "test_one_to_one_ble_rssi_ranging",
    "test_one_to_one_ble_cs_ranging",
    "test_one_to_one_uwb_ranging_with_oob",
    "test_one_to_one_uwb_ranging_4ab_with_oob",
    "test_ble_cs_ranging_bonded_connected_no_bt_permission_allowed",
    "test_one_to_one_ble_cs_ranging_with_oob_from_user",
    "test_one_to_one_ble_cs_ranging_with_oob_from_peripheral",
    "test_ble_cs_ranging_bonded_not_connected_no_bt_permission_denied",
    "test_one_to_one_ble_cs_ranging_bonded_not_connected_with_oob",
    "test_uwb_ranging_measurement_limit",
    "test_ble_rssi_ranging_measurement_limit",
    "test_ble_cs_ranging_measurement_limit",
    "test_one_to_one_wifi_rtt_ranging_with_oob",
    "test_one_to_one_ble_rssi_ranging_with_oob",
    "test_oob_responder_persists_until_explicitly_stopped",
    "test_dynamic_peer_uwb_ranging",
    "test_uwb_ranging_app_switch_to_bg_and_fg",
    "test_ble_rssi_ranging_app_switch_to_bg_and_fg",
    "test_ble_cs_ranging_app_switch_to_bg_and_fg",
    "test_on_motion_received",
    "test_one_to_one_wifi_pd_ranging",
    "test_one_to_one_wifi_pd_ranging_with_oob",
    "test_one_to_one_wifi_pd_ranging_with_auth",
    "test_dltdoa_start_stop",
    "test_make_before_break_uwb_to_ble_rssi",
    "test_make_before_break_ble_rssi_to_uwb",
    "test_one_to_one_location_ranging_with_oob",
    "test_one_to_one_location_ranging_raw",
    "test_location_ranging_permission_denied",
    "test_location_ranging_location_disabled",
    "test_multi_technology_fused_oob_ranging",
    "test_one_to_one_uwb_ranging_4ab",
    "test_ble_cs_ranging_not_bonded_connected_no_bt_permission_denied",
    "test_one_to_one_ble_cs_ranging_not_bonded_connected_with_oob",
    "test_one_to_one_ble_cs_ranging_not_bonded_not_connected_with_oob",
]

SERVICE_UUID = "0000fffb-0000-1000-8000-00805f9b34fc"

class RangingManagerTest(ranging_base_test.RangingBaseTest):
  """Tests for UWB Ranging APIs.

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

  def _is_pc(self, ad1: android_device.AndroidDevice, ad2: android_device.AndroidDevice) -> bool:
        return ('feature:android.hardware.type.pc' in ad1.adb.shell('pm list features').decode('utf-8')) or \
          ('feature:android.hardware.type.pc' in ad2.adb.shell('pm list features').decode('utf-8'))

  def setup_class(self):
    super().setup_class()
    self.devices = [RangingDecorator(ad) for ad in self.android_devices]
    self.initiator, self.responder = self.devices

    for device in self.devices:
      utils.set_location_service(device.ad, True)
      utils.set_airplane_mode(device.ad, state=False)
      time.sleep(1)
      if device.is_ranging_technology_supported(RangingTechnology.UWB):
        utils.initialize_uwb_country_code(device.ad)
        utils.request_hw_idle_vote(device.ad, True)

    self.initiator.uwb_address = [1, 2]
    self.responder.uwb_address = [3, 4]

  def teardown_class(self):
      super().teardown_class()
      for device in self.devices:
        if device.is_ranging_technology_supported(RangingTechnology.UWB):
            utils.request_hw_idle_vote(device.ad, False)
        if device.is_ranging_technology_supported(RangingTechnology.WIFI_RTT):
            utils.set_wifi_state_and_verify(device.ad, True)
        if device.is_ranging_technology_supported(RangingTechnology.BLE_CS) or \
            device.is_ranging_technology_supported(RangingTechnology.BLE_RSSI):
            utils.set_bt_state_and_verify(device.ad, True)

  def setup_test(self):
    super().setup_test()
    for device in self.devices:
      if device.is_ranging_technology_supported(RangingTechnology.UWB):
        utils.set_uwb_state_and_verify(device.ad, state=True)
        utils.set_snippet_foreground_state(device.ad, isForeground=True)
      utils.set_screen_state(device.ad, on=True)
    self.initiator.bt_addr = None
    self.responder.bt_addr = None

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

  def _start_mutual_ranging_and_assert_started(
      self,
      session_handle: str,
      initiator_preference: RangingPreference,
      responder_preference: RangingPreference,
      technologies: Set[RangingTechnology],
  ):
    """Starts one-to-one ranging session between initiator and responder.

    Args:
        session_id: id to use for the ranging session.
    """
    self.initiator.start_ranging_and_assert_opened(
        session_handle, initiator_preference
    )
    if responder_preference is not None:
        self.responder.start_ranging_and_assert_opened(
            session_handle, responder_preference
        )

    asserts.assert_true(
        self.initiator.verify_received_data_from_peer_using_technologies(
            session_handle,
            self.responder.id,
            technologies,
        ),
        f"Initiator did not find responder",
    )
    if responder_preference is not None:
        asserts.assert_true(
            self.responder.verify_received_data_from_peer_using_technologies(
                session_handle,
                self.initiator.id,
                technologies,
            ),
            f"Responder did not find initiator",
        )

  def _enable_bt(self):
    utils.set_bt_state_and_verify(self.initiator.ad, True)
    utils.set_bt_state_and_verify(self.responder.ad, True)

  def _disable_bt(self):
    utils.set_bt_state_and_verify(self.initiator.ad, False)
    utils.set_bt_state_and_verify(self.responder.ad, False)

  def _reset_wifi_state(self):
    utils.reset_wifi_state(self.initiator.ad)
    utils.reset_wifi_state(self.responder.ad)




  def _validate_wifi_pd_event_data(self, event_data, peer_id):
    """Validates that WiFi PD event data contains all expected fields."""
    asserts.assert_equal(event_data['peer_id'], peer_id, "Peer ID mismatch in callback")
    asserts.assert_equal(event_data['technology'], RangingTechnology.WIFI_PD, "Technology mismatch in callback")
    asserts.assert_true('distance_mm' in event_data or 'distance' in event_data,
                        f"Distance missing in callback data: {event_data}")

  def _test_one_to_one_wifi_pd_ranging(self, pasn_mode=wifipd.PasnMode.UNAUTHENTICATED):
    """Verifies wifi pd ranging with peer device."""
    SESSION_HANDLE = str(uuid4())
    TECHNOLOGIES = {RangingTechnology.WIFI_PD}

    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(RangingTechnology.WIFI_PD),
        f"Wifi PD not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(RangingTechnology.WIFI_PD),
        f"Wifi PD not supported by initiator",
    )
    self._reset_wifi_state()

    initiator_caps = self.initiator.ad.ranging.getWifiPdCapabilities()
    responder_caps = self.responder.ad.ranging.getWifiPdCapabilities()

    asserts.assert_true(
        initiator_caps, "Failed to get Wifi PD capabilities from initiator"
    )
    asserts.assert_true(
        responder_caps, "Failed to get Wifi PD capabilities from responder"
    )

    if pasn_mode == wifipd.PasnMode.AUTHENTICATED:
        common_pasn_modes = set(initiator_caps['supported_pasn_modes']) & set(responder_caps['supported_pasn_modes'])
        asserts.skip_if(
            wifipd.PasnMode.AUTHENTICATED not in common_pasn_modes,
            "PASN Authenticated mode not supported by both devices"
        )

    responder_mac_address = responder_caps.get("mac_address")
    initiator_mac_address = initiator_caps.get("mac_address")

    initiator_params = wifipd.get_best_wifi_pd_params(
        initiator_caps, responder_caps, responder_mac_address, pasn_mode
    )

    responder_params = wifipd.get_best_wifi_pd_params(
        initiator_caps, responder_caps, initiator_mac_address, pasn_mode
    )

    if pasn_mode == wifipd.PasnMode.AUTHENTICATED:
        password = str(uuid4())
        device_ik = random.getrandbits(128).to_bytes(16, 'big')
        initiator_params.password = password
        initiator_params.device_ik = list(device_ik)
        responder_params.password = password
        responder_params.device_ik = list(device_ik)

    initiator_preference = RangingPreference(
        device_role=DeviceRole.INITIATOR,
        ranging_params=RawInitiatorRangingParams(
            peer_params=[
                DeviceParams(
                    peer_id=self.responder.id,
                    wifi_pd_params=initiator_params,
                )
            ],
        ),
        enable_range_data_notifications=True,
    )

    responder_preference = RangingPreference(
        device_role=DeviceRole.RESPONDER,
        ranging_params=RawResponderRangingParams(
            peer_params=DeviceParams(
                peer_id=self.initiator.id,
                wifi_pd_params=responder_params,
            ),
        ),
        enable_range_data_notifications=True,
    )

    self.responder.start_ranging_and_assert_opened(
        SESSION_HANDLE, responder_preference
    )
    self.initiator.start_ranging_and_assert_opened(
        SESSION_HANDLE, initiator_preference
    )

    time.sleep(10)
    handler = self.initiator.get_callback_handler(SESSION_HANDLE)
    event = handler.waitAndGet(Event.DATA, timeout=10)
    self._validate_wifi_pd_event_data(event.data, self.responder.id)

    responder_handler = self.responder.get_callback_handler(SESSION_HANDLE)
    responder_event = responder_handler.waitAndGet(Event.DATA, timeout=10)
    self._validate_wifi_pd_event_data(responder_event.data, self.initiator.id)

    self.initiator.stop_ranging_and_assert_closed(SESSION_HANDLE)
    self.responder.stop_ranging_and_assert_closed(SESSION_HANDLE)

    return True

  def _disable_wifi(self):
      utils.set_wifi_state_and_verify(self.initiator.ad, False)
      utils.set_wifi_state_and_verify(self.responder.ad, False)

  def _ble_connect(self):
    """Create BLE GATT connection between initiator and responder."""
    # Start and advertise regular server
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
    bonded = False
    for attempt in range(5):
      self.responder.ad.bluetooth.createAndAdvertiseServer(SERVICE_UUID)
      oob_data = self.responder.ad.bluetooth.generateServerLocalOobData()
      if not oob_data:
        self.responder.ad.bluetooth.reset()
        continue

      device_json = self.initiator.ad.bluetooth.createBondOob(SERVICE_UUID, oob_data)
      if not device_json:
        self.initiator.ad.bluetooth.reset()
        self.responder.ad.bluetooth.reset()
        continue

      responder_bt_addr = self.responder.ad.bluetooth.getBluetoothAddress()
      self.responder.bt_addr = responder_bt_addr
      for _ in range(20):
        if self.initiator.ad.bluetooth.isDeviceBonded(responder_bt_addr) or self.initiator.ad.bluetooth.isRemoteDeviceBonded():
          bonded = True
          break
        time.sleep(0.5)

      if bonded:
        break

      # If we reached here, bonding timed out or failed. Reset and retry.
      logging.info("Bonding attempt %d failed, unbonding and resetting...", attempt)
      responder_bt_addr = self.responder.ad.bluetooth.getBluetoothAddress()
      self.responder.bt_addr = responder_bt_addr
      if self.initiator.ad.bluetooth.isDeviceBonded(responder_bt_addr):
        self.initiator.ad.bluetooth.removeBond(responder_bt_addr)
      self.initiator.ad.bluetooth.reset()
      self.responder.ad.bluetooth.reset()
      time.sleep(1)

    asserts.assert_true(bonded, "Server not bonded after 5 attempts")

  def _ble_unbond(self):
    if self.responder.bt_addr and self.initiator.ad.bluetooth.removeBond(self.responder.bt_addr) is False:
        logging.error("Server not unbonded %s", self.responder.bt_addr)
    if self.initiator.bt_addr and self.responder.ad.bluetooth.removeBond(self.initiator.bt_addr) is False:
        logging.error("Client not unbonded %s", self.initiator.bt_addr)

  def _test_one_to_one_ranging_with_oob(
      self,
      technology: RangingTechnology,
      ranging_mode: RangingMode = RangingMode.AUTO,
      check_responders: bool = True,
      initiator_notif: bool = True,
      responder_notif: bool = True,
      bt_address_source: cs.PeerBtAddressSource = cs.PeerBtAddressSource.FROM_USER,
  ):
    """Common logic for OOB ranging tests."""
    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(technology),
        f"{technology.name} not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(technology),
        f"{technology.name} not supported by initiator",
    )

    initiator_bt_addr = None
    responder_bt_addr = None
    if technology in [RangingTechnology.BLE_CS, RangingTechnology.BLE_RSSI]:
      self._enable_bt()

      if technology == RangingTechnology.BLE_CS:
        responder_bt_addr = self.responder.ad.bluetooth.getBluetoothAddress()
        self.responder.bt_addr = responder_bt_addr
        if not self.initiator.ad.bluetooth.isDeviceBonded(responder_bt_addr):
          try:
            self._ble_bond()
          except Exception as e:
            asserts.skip(f"Failed to bond devices: {e} Please manually bond devices")

      if not self.initiator.ad.bluetooth.isConnected():
        try:
          self._ble_connect()
        except Exception as e:
          asserts.skip("Failed to create ble connection", str(e))

      # Defaults to use bluetooth address provided by user (DeviceHandle) for oob test
      # Provide bt_address_source = PeerBtAddressSource.FROM_PERIPHERAL in argument for peripheral
      if bt_address_source == cs.PeerBtAddressSource.FROM_USER:
        initiator_bt_addr = self.initiator.bt_addr
        responder_bt_addr = self.responder.bt_addr
    elif technology == RangingTechnology.WIFI_RTT:
      self._reset_wifi_state()
    elif technology == RangingTechnology.WIFI_PD:
      self._reset_wifi_state()

    oob_initiator_param_args = {
      "peer_ids": [self.responder.id],
      "ranging_mode": ranging_mode,
      "ranging_technology_filter": [technology],
    }
    oob_responder_param_args = {
      "peer_id": self.initiator.id,
    }

    if bt_address_source == cs.PeerBtAddressSource.FROM_USER:
      oob_initiator_param_args["peer_bluetooth_addresses"] = [responder_bt_addr]
      oob_responder_param_args["peer_bluetooth_address"] = initiator_bt_addr

    initiator_preference = RangingPreference(
        device_role=DeviceRole.INITIATOR,
        ranging_params=OobInitiatorRangingParams(**oob_initiator_param_args),
        enable_range_data_notifications=initiator_notif,
    )

    responder_preference = RangingPreference(
        device_role=DeviceRole.RESPONDER,
        ranging_params=OobResponderRangingParams(**oob_responder_param_args),
        enable_range_data_notifications=responder_notif,
    )

    session = RangingSession()
    session.set_initiator(self.initiator, initiator_preference)
    session.add_responder(self.responder, responder_preference)

    try:
      session.start_and_assert_opened(check_responders=check_responders)
      session.assert_received_data(
          technologies=[technology], check_responders=check_responders
      )
    finally:
      session.stop_and_assert_closed(check_responders=check_responders)
      if technology in [RangingTechnology.BLE_CS, RangingTechnology.BLE_RSSI]:
        self._ble_disconnect()

  ### Test Cases ###
  def _test_one_to_one_uwb_ranging(self, config_id: int):
      """Verifies uwb ranging with peer device, devices range for 10 seconds."""
      SESSION_HANDLE = str(uuid4())
      UWB_SESSION_ID = random.randint(100, 0x7FFFFFFF)
      TECHNOLOGIES = {RangingTechnology.UWB}

      asserts.skip_if(
          not self.responder.is_ranging_technology_supported(RangingTechnology.UWB),
          f"UWB not supported by responder",
      )
      asserts.skip_if(
          not self.initiator.is_ranging_technology_supported(RangingTechnology.UWB),
          f"UWB not supported by initiator",
      )

      initiator_preference = RangingPreference(
          device_role=DeviceRole.INITIATOR,
          ranging_params=RawInitiatorRangingParams(
              peer_params=[
                  DeviceParams(
                      peer_id=self.responder.id,
                      uwb_params=uwb.UwbRangingParams(
                          session_id=UWB_SESSION_ID,
                          config_id=uwb.ConfigId.UNICAST_DS_TWR,
                          device_address=self.initiator.uwb_address,
                          peer_address=self.responder.uwb_address,
                      ),
                  )
              ],
          ),
      )

      responder_preference = RangingPreference(
          device_role=DeviceRole.RESPONDER,
          ranging_params=RawResponderRangingParams(
              peer_params=DeviceParams(
                  peer_id=self.initiator.id,
                  uwb_params=uwb.UwbRangingParams(
                      session_id=UWB_SESSION_ID,
                      config_id=uwb.ConfigId.UNICAST_DS_TWR,
                      device_address=self.responder.uwb_address,
                      peer_address=self.initiator.uwb_address,
                  ),
              ),
          ),
      )

      self._start_mutual_ranging_and_assert_started(
          SESSION_HANDLE,
          initiator_preference,
          responder_preference,
          TECHNOLOGIES,
      )

      time.sleep(10)

      asserts.assert_true(
          self.initiator.verify_received_data_from_peer_using_technologies(
              SESSION_HANDLE, self.responder.id, TECHNOLOGIES
          ),
          "Initiator did not find responder",
      )
      asserts.assert_true(
          self.responder.verify_received_data_from_peer_using_technologies(
              SESSION_HANDLE,
              self.initiator.id,
              TECHNOLOGIES,
          ),
          "Responder did not find initiator",
      )

      self.initiator.stop_ranging_and_assert_closed(SESSION_HANDLE)
      self.responder.stop_ranging_and_assert_closed(SESSION_HANDLE)


  @ApiTest(apis=[
    'android.ranging.RangingData#getDistance',
    'android.ranging.RangingData#getAzimuth',
    'android.ranging.RangingData#getElevation',
    'android.ranging.RangingData#getRangingTechnology',
    'android.ranging.RangingData#getRssi',
    'android.ranging.RangingData#hasRssi',
    'android.ranging.RangingData#getTimestampMillis',
    'android.ranging.RangingData#getRangingDataExtras',
    'android.ranging.RangingDataExtras#getUwbSpecificData',
    'android.ranging.uwb.UwbSpecificData#getNonLineOfSight',
    'android.ranging.RangingMeasurement#getMeasurement',
    'android.ranging.RangingMeasurement#getConfidence',
    'android.ranging.RangingSession.Callback#onOpened()',
    'android.ranging.RangingSession.Callback#onOpenFailed(int)',
    'android.ranging.RangingSession.Callback#onClosed(int)',
    'android.ranging.RangingSession.Callback#onResults(android.ranging.RangingDevice, android.ranging.RangingData)',
    'android.ranging.RangingSession.Callback#onStarted(android.ranging.RangingDevice, int)',
    'android.ranging.RangingSession.Callback#onStopped(android.ranging.RangingDevice, int)',
    'android.os.Parcel#writeBlob(byte[])',
  ])
  @CddTest(requirements = ['7.3.13/C-1-1,C-1-2'])
  def test_one_to_one_uwb_ranging_unicast_static_sts(self):
    """Verifies uwb ranging with peer device using unicast static sts"""
    self._test_one_to_one_uwb_ranging(uwb.ConfigId.UNICAST_DS_TWR)

  @CddTest(requirements = ['7.3.13/C-1-1,C-1-2'])
  def test_one_to_one_uwb_ranging_multicast_provisioned_sts(self):
    """Verifies uwb ranging with peer device using multicast provisioned sts"""
    self._test_one_to_one_uwb_ranging(uwb.ConfigId.PROVISIONED_MULTICAST_DS_TWR)

  @CddTest(requirements = ['7.3.13/C-1-1,C-1-2'])
  def test_one_to_one_uwb_ranging_unicast_provisioned_sts(self):
      """Verifies uwb ranging with peer device using unicast provisioned sts"""
      self._test_one_to_one_uwb_ranging(uwb.ConfigId.PROVISIONED_UNICAST_DS_TWR)

  @CddTest(requirements = ['7.3.13/C-1-1,C-1-2'])
  def test_one_to_one_uwb_ranging_4ab(self):
      """Verifies uwb ranging with peer device using 15.4ab configuration"""
      self._test_one_to_one_uwb_ranging(uwb.ConfigId.UWB_4AB_NB_MMS)

  @CddTest(requirements = ['7.3.13/C-1-1,C-1-2'])
  def test_one_to_one_uwb_ranging_disable_range_data_ntf(self):
    """Verifies device does not receive range data after disabling range data notifications"""
    SESSION_HANDLE = str(uuid4())
    UWB_SESSION_ID = random.randint(100, 0x7FFFFFFF)
    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(RangingTechnology.UWB),
        f"UWB not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(RangingTechnology.UWB),
        f"UWB not supported by initiator",
    )
    initiator_preference = RangingPreference(
        device_role=DeviceRole.INITIATOR,
        ranging_params=RawInitiatorRangingParams(
            peer_params=[
                DeviceParams(
                    peer_id=self.responder.id,
                    uwb_params=uwb.UwbRangingParams(
                        session_id=UWB_SESSION_ID,
                        config_id=uwb.ConfigId.MULTICAST_DS_TWR,
                        device_address=self.initiator.uwb_address,
                        peer_address=self.responder.uwb_address,
                    ),
                )
            ],
        ),
        enable_range_data_notifications=False,
    )

    responder_preference = RangingPreference(
        device_role=DeviceRole.RESPONDER,
        ranging_params=RawResponderRangingParams(
            peer_params=DeviceParams(
                peer_id=self.initiator.id,
                uwb_params=uwb.UwbRangingParams(
                    session_id=UWB_SESSION_ID,
                    config_id=uwb.ConfigId.MULTICAST_DS_TWR,
                    device_address=self.responder.uwb_address,
                    peer_address=self.initiator.uwb_address,
                ),
            ),
        ),
        enable_range_data_notifications=True,
    )

    self.initiator.start_ranging_and_assert_opened(
        SESSION_HANDLE, initiator_preference
    )
    self.responder.start_ranging_and_assert_opened(
        SESSION_HANDLE, responder_preference
    )

    asserts.assert_false(
        self.initiator.verify_received_data_from_peer(
            SESSION_HANDLE, self.responder.id
        ),
        "Initiator found responder but initiator has range data"
        " notifications disabled",
    )
    asserts.assert_true(
        self.responder.verify_received_data_from_peer(
            SESSION_HANDLE, self.initiator.id
        ),
        "Responder did not find initiator but responder has range data"
        " notifications enabled",
    )

    self.initiator.stop_ranging_and_assert_closed(SESSION_HANDLE)
    self.responder.stop_ranging_and_assert_closed(SESSION_HANDLE)

  @CddTest(requirements = ['7.3.13/C-1-1,C-1-2'])
  def test_uwb_ranging_app_switch_to_bg_and_fg(self):
      """ verifies Uwb ranging with foreground and background"""
      SESSION_HANDLE = str(uuid4())
      UWB_SESSION_ID = random.randint(100, 0x7FFFFFFF)
      TECHNOLOGIES = {RangingTechnology.UWB}

      asserts.skip_if(
          not self.initiator.is_sdk_at_least("37.1"),
          "updateForegroundStateForTesting Test API is not supported on this device",
      )
      asserts.skip_if(
          not self.responder.is_ranging_technology_supported(RangingTechnology.UWB),
          f"UWB not supported by responder",
      )
      asserts.skip_if(
          not self.initiator.is_ranging_technology_supported(RangingTechnology.UWB),
          f"UWB not supported by initiator",
      )
      initiator_preference = RangingPreference(
          device_role=DeviceRole.INITIATOR,
          ranging_params=RawInitiatorRangingParams(
              peer_params=[
                  DeviceParams(
                      peer_id=self.responder.id,
                      uwb_params=uwb.UwbRangingParams(
                          session_id=UWB_SESSION_ID,
                          config_id=uwb.ConfigId.UNICAST_DS_TWR,
                          device_address=self.initiator.uwb_address,
                          peer_address=self.responder.uwb_address,
                      ),
                  )
              ],
          ),
      )

      responder_preference = RangingPreference(
          device_role=DeviceRole.RESPONDER,
          ranging_params=RawResponderRangingParams(
              peer_params=DeviceParams(
                  peer_id=self.initiator.id,
                  uwb_params=uwb.UwbRangingParams(
                      session_id=UWB_SESSION_ID,
                      config_id=uwb.ConfigId.UNICAST_DS_TWR,
                      device_address=self.responder.uwb_address,
                      peer_address=self.initiator.uwb_address,
                  ),
              ),
          ),
      )
      self.initiator.start_ranging_and_assert_opened(
          SESSION_HANDLE, initiator_preference
      )
      self.responder.start_ranging_and_assert_opened(
          SESSION_HANDLE, responder_preference
      )
      """Range for 2 seconds"""
      time.sleep(2)

      """Moving app to background"""
      self.initiator.update_foreground_state(SESSION_HANDLE, False)
      time.sleep(2)
      self.initiator.clear_event_cache()
      asserts.assert_false(
          self.initiator.verify_received_data_from_peer_using_technologies(
              SESSION_HANDLE, self.responder.id, TECHNOLOGIES,
          ),
          "Initiator should not receive in bg",
      )

      """Moving app to foreground"""
      self.initiator.update_foreground_state(SESSION_HANDLE, True)
      self.initiator.clear_event_cache()
      asserts.assert_true(
          self.initiator.verify_received_data_from_peer_using_technologies(
              SESSION_HANDLE, self.responder.id, TECHNOLOGIES,
          ),
          "Initiator should not receive in fg",
      )

      self.initiator.stop_ranging_and_assert_closed(SESSION_HANDLE)
      self.responder.stop_ranging_and_assert_closed(SESSION_HANDLE)

  @CddTest(requirements = ['7.4.3/C-10-1'])
  def test_ble_rssi_ranging_app_switch_to_bg_and_fg(self):
      """ verifies ble rssi ranging with foreground and background"""
      SESSION_HANDLE = str(uuid4())
      TECHNOLOGIES = {RangingTechnology.BLE_RSSI}
      asserts.skip_if(
          not self.initiator.is_sdk_at_least("37.1"),
          "updateForegroundStateForTesting Test API is not supported on this device",
      )
      asserts.skip_if(self.initiator.ad.is_emulator,
                      "Skipping BLE RSSI test on emulator")
      asserts.skip_if(self._is_watch(self.initiator.ad, self.responder.ad),
                      "Skipping the test on wearables")

      asserts.skip_if(
          not self.responder.is_ranging_technology_supported(RangingTechnology.BLE_RSSI),
          f"BLE_RSSI not supported by responder",
      )
      asserts.skip_if(
          not self.initiator.is_ranging_technology_supported(RangingTechnology.BLE_RSSI),
          f"BLE_RSSI not supported by initiator",
      )
      self._enable_bt()

      try:
          self._ble_connect()
      except Exception as e:
          asserts.skip("Failed to create ble connection", str(e))

      try:
          initiator_preference = RangingPreference(
              device_role=DeviceRole.INITIATOR,
              ranging_params=RawInitiatorRangingParams(
                  peer_params=[
                      DeviceParams(
                          peer_id=self.responder.id,
                          rssi_params=rssi.BleRssiRangingParams(
                              peer_address=self.responder.bt_addr,
                              ranging_update_rate=rssi.RangingUpdateRate.FREQUENT,
                          ),
                      )
                  ],
              ),
          )
          self.initiator.start_ranging_and_assert_opened(
              SESSION_HANDLE, initiator_preference
          )
          """Moving app to background"""
          self.initiator.update_foreground_state(SESSION_HANDLE, False)
          time.sleep(2)
          self.initiator.clear_event_cache()
          asserts.assert_false(
                  self.initiator.verify_received_data_from_peer_using_technologies(
                         SESSION_HANDLE, self.responder.id, TECHNOLOGIES,
                  ),
                  " Initiator should not receive in bg",
          )
          """Moving app to foreground"""
          self.initiator.update_foreground_state(SESSION_HANDLE, True)
          self.initiator.clear_event_cache()
          asserts.assert_true(
                  self.initiator.verify_received_data_from_peer_using_technologies(
                         SESSION_HANDLE, self.responder.id, TECHNOLOGIES,
                  ),
                  "Initiator should receive in fg",
          )

      finally:
          self.initiator.stop_ranging_and_assert_closed(SESSION_HANDLE)
          self._ble_disconnect()

  @CddTest(requirements = ['7.3.13/C-11-1,C-11-2'])
  def test_ble_cs_ranging_app_switch_to_bg_and_fg(self):
      """ verifies ble cs ranging with foreground and background"""
      SESSION_HANDLE = str(uuid4())
      TECHNOLOGIES = {RangingTechnology.BLE_CS}
      asserts.skip_if(
          not self.initiator.is_sdk_at_least("37.1"),
          "updateForegroundStateForTesting Test API is not supported on this device",
      )
      asserts.skip_if(self.initiator.ad.is_emulator,
                      "Skipping BLE RSSI test on emulator")
      asserts.skip_if(self._is_watch(self.initiator.ad, self.responder.ad),
                            "Skipping the test on wearables")

      asserts.skip_if(
          not self.responder.is_ranging_technology_supported(RangingTechnology.BLE_CS),
          f"BLE_CS not supported by responder",
      )
      asserts.skip_if(
          not self.initiator.is_ranging_technology_supported(RangingTechnology.BLE_CS),
          f"BLE_CS not supported by initiator",
      )
      self._enable_bt()
      responder_bt_addr = self.responder.ad.bluetooth.getBluetoothAddress()
      self.responder.bt_addr = responder_bt_addr
      if not self.initiator.ad.bluetooth.isDeviceBonded(responder_bt_addr):
        try:
          self._ble_bond()
        except Exception as e:
          asserts.skip(f"Failed to bond devices: {e} Please manually bond devices")

      if not self.initiator.ad.bluetooth.isConnected():
        try:
          self._ble_connect()
        except Exception as e:
          asserts.skip("Failed to create ble connection", str(e))

      try:
          initiator_preference = RangingPreference(
              device_role=DeviceRole.INITIATOR,
              ranging_params=RawInitiatorRangingParams(
                  peer_params=[
                      DeviceParams(
                          peer_id=self.responder.id,
                          cs_params=cs.CsRangingParams(
                              peer_address=self.responder.bt_addr,
                          ),
                      )
                  ],
              ),
          )
          self.initiator.start_ranging_and_assert_opened(
              SESSION_HANDLE, initiator_preference
          )
          """Moving app to background"""
          self.initiator.update_foreground_state(SESSION_HANDLE, False)
          time.sleep(2)
          self.initiator.clear_event_cache()
          asserts.assert_false(
              self.initiator.verify_received_data_from_peer_using_technologies(
                  SESSION_HANDLE, self.responder.id, TECHNOLOGIES,
              ),
              " Initiator should not receive in bg",
          )

          """Moving app to foreground"""
          self.initiator.update_foreground_state(SESSION_HANDLE, True)
          self.initiator.clear_event_cache()
          asserts.assert_true(
              self.initiator.verify_received_data_from_peer_using_technologies(
                  SESSION_HANDLE, self.responder.id, TECHNOLOGIES,
              ),
              "Initiator should receive in fg",
          )

      finally:
          self.initiator.stop_ranging_and_assert_closed(SESSION_HANDLE)
          self._ble_disconnect()

  @CddTest(requirements = ['7.3.13/C-1-1,C-1-2'])
  def test_dynamic_peer_uwb_ranging(self):
      """verifies dynamic peer with UWB"""

      SESSION_HANDLE = str(uuid4())
      UWB_SESSION_ID = random.randint(100, 0x7FFFFFFF)
      TECHNOLOGIES = {RangingTechnology.UWB}
      asserts.skip_if(
          not self.responder.is_ranging_technology_supported(RangingTechnology.UWB),
          f"UWB not supported by responder",
      )
      asserts.skip_if(
          not self.initiator.is_ranging_technology_supported(RangingTechnology.UWB),
          f"UWB not supported by initiator",
      )
      initiator_preference = RangingPreference(
          device_role=DeviceRole.INITIATOR,
          ranging_params=RawInitiatorRangingParams(
              peer_params=[
                  DeviceParams(
                      peer_id=str(uuid4()),
                      uwb_params=uwb.UwbRangingParams(
                          session_id=UWB_SESSION_ID,
                          config_id=uwb.ConfigId.MULTICAST_DS_TWR,
                          device_address=self.initiator.uwb_address,
                          peer_address=[7,8],
                      ),
                  )
              ],
          ),
      )
      self.initiator.start_ranging_and_assert_opened(
          SESSION_HANDLE, initiator_preference
      )
      ranging_params_responder=RawResponderRangingParams(
          peer_params=DeviceParams(
              peer_id=self.responder.id,
              uwb_params=uwb.UwbRangingParams(
                  session_id=UWB_SESSION_ID,
                  config_id=uwb.ConfigId.MULTICAST_DS_TWR,
                  device_address=self.initiator.uwb_address,
                  peer_address=self.responder.uwb_address,
              )
          ),
      )

      responder_preference = RangingPreference(
          device_role=DeviceRole.RESPONDER,
          ranging_params=RawResponderRangingParams(
              peer_params=DeviceParams(
                  peer_id=self.initiator.id,
                  uwb_params=uwb.UwbRangingParams(
                      session_id=UWB_SESSION_ID,
                      config_id=uwb.ConfigId.MULTICAST_DS_TWR,
                      device_address=self.responder.uwb_address,
                      peer_address=self.initiator.uwb_address,
                  )
              ),
          )
      )
      self.responder.start_ranging_and_assert_opened(
          SESSION_HANDLE, responder_preference
      )

      self.initiator.add_device_to_session(SESSION_HANDLE, ranging_params_responder)
      logging.info("add a device %s", self.initiator.uwb_address)

      #verify at least one responder replied
      asserts.assert_true(
          self.initiator.verify_received_data_from_peer_using_technologies(
              SESSION_HANDLE, self.responder.id, TECHNOLOGIES
          ),
          "Initiator did not find responder",
      )
      asserts.assert_true(
          self.responder.verify_received_data_from_peer_using_technologies(
              SESSION_HANDLE,
              self.initiator.id,
              TECHNOLOGIES,
          ),
          "Responder did not find initiator",
      )
      peer_params=DeviceParams(
          peer_id=self.responder.id,
      )

      self.initiator.remove_device_from_session(SESSION_HANDLE, peer_params)
      # Responder will stop ranging due to inband signal from controlee
      self.responder.assert_close_ranging_event_received(SESSION_HANDLE)
      logging.info("remove a device %s", self.initiator.uwb_address)
      self.initiator.clear_event_cache()

      asserts.assert_false(
          self.initiator.verify_received_data_from_peer_using_technologies(
              SESSION_HANDLE, self.responder.id, TECHNOLOGIES,
          ),
          "Initiator found responder",
      )

      self.initiator.stop_ranging_and_assert_closed(SESSION_HANDLE)
  @CddTest(requirements = ['7.4.2.5/C-1-1,C-1-2'])
  def test_uwb_ranging_measurement_limit(self):
      """Verifies device does not receive range data after measurement limit."""
      SESSION_HANDLE = str(uuid4())
      UWB_SESSION_ID = random.randint(100, 0x7FFFFFFF)
      asserts.skip_if(self.initiator.ad.is_emulator,
                      "Skipping ranging measurement limit test on emulator")
      asserts.skip_if(
          not self.responder.is_ranging_technology_supported(RangingTechnology.UWB),
          f"UWB not supported by responder",
      )
      asserts.skip_if(
          not self.initiator.is_ranging_technology_supported(RangingTechnology.UWB),
          f"UWB not supported by initiator",
      )

      asserts.skip_if(self.initiator.ad.uwb.getSpecificationInfo()["fira"]["uci_version"] < 2,
          f"Measurements limit is supported from Fira 2.0",
      )
      asserts.skip_if(self.responder.ad.uwb.getSpecificationInfo()["fira"]["uci_version"] < 2,
         f"Measurements limit in supported from Fira 2.0",
      )

      initiator_preference = RangingPreference(
          device_role=DeviceRole.INITIATOR,
          ranging_params=RawInitiatorRangingParams(
              peer_params=[
                  DeviceParams(
                      peer_id=self.responder.id,
                      uwb_params=uwb.UwbRangingParams(
                          session_id=UWB_SESSION_ID,
                          config_id=uwb.ConfigId.MULTICAST_DS_TWR,
                          device_address=self.initiator.uwb_address,
                          peer_address=self.responder.uwb_address,
                      ),
                  )
              ],
          ),
          measurement_limit=2,
      )

      responder_preference = RangingPreference(
          device_role=DeviceRole.RESPONDER,
          ranging_params=RawResponderRangingParams(
              peer_params=DeviceParams(
                  peer_id=self.initiator.id,
                  uwb_params=uwb.UwbRangingParams(
                      session_id=UWB_SESSION_ID,
                      config_id=uwb.ConfigId.MULTICAST_DS_TWR,
                      device_address=self.responder.uwb_address,
                      peer_address=self.initiator.uwb_address,
                  ),
              ),
          ),
          measurement_limit=2,
      )

      self.initiator.start_ranging_and_assert_opened(
          SESSION_HANDLE, initiator_preference
      )
      self.responder.start_ranging_and_assert_opened(
          SESSION_HANDLE, responder_preference
      )

      time.sleep(2)

      self.initiator.assert_close_ranging_event_received(SESSION_HANDLE)
      self.responder.assert_close_ranging_event_received(SESSION_HANDLE)

  @CddTest(requirements = ['7.4.3/C-10-1'])
  def test_ble_rssi_ranging_measurement_limit(self):
      """Verifies ble rssi ranging with measurement limit.
      """
      asserts.skip_if(self.initiator.ad.is_emulator,
                      "Skipping BLE RSSI test on emulator")
      asserts.skip_if(self._is_watch(self.initiator.ad, self.responder.ad),
                            "Skipping the test on wearables")
      SESSION_HANDLE = str(uuid4())

      asserts.skip_if(
          not self.responder.is_ranging_technology_supported(RangingTechnology.BLE_RSSI),
          f"BLE RSSI not supported by responder",
      )
      asserts.skip_if(
          not self.initiator.is_ranging_technology_supported(RangingTechnology.BLE_RSSI),
          f"BLE RSSI not supported by initiator",
      )
      self._enable_bt()

      try:
          self._ble_connect()
      except Exception as e:
          asserts.skip("Failed to create ble connection", str(e))

      try:
          initiator_preference = RangingPreference(
              device_role=DeviceRole.INITIATOR,
              ranging_params=RawInitiatorRangingParams(
                  peer_params=[
                      DeviceParams(
                          peer_id=self.responder.id,
                          rssi_params=rssi.BleRssiRangingParams(
                              peer_address=self.responder.bt_addr,
                              ranging_update_rate=rssi.RangingUpdateRate.FREQUENT,
                          ),
                      )
                  ],
              ),
              measurement_limit=4,
          )
          self.initiator.start_ranging_and_assert_opened(
              SESSION_HANDLE, initiator_preference
          )
          self.initiator.assert_close_ranging_event_received(SESSION_HANDLE)
      finally:
          self._ble_disconnect()

  @ApiTest(apis=[
          'android.net.wifi.rtt.WifiRttManager#cancelRanging(android.os.WorkSource)',
          'android.ranging.RangingData#getDistanceStandardDeviationMeters',
          'android.ranging.RangingData#hasDistanceStandardDeviation',
          'android.ranging.RangingData#getRangingDataExtras',
          'android.ranging.RangingDataExtras#getWifiRttSpecificData',
          'android.ranging.wifi.rtt.WifiRttSpecificData#getDistanceStandardDeviationMeters',
          'android.ranging.wifi.rtt.WifiRttSpecificData#getLci',
          'android.ranging.wifi.rtt.WifiRttSpecificData#getMeasurementBandwidth',
          'android.ranging.wifi.rtt.WifiRttSpecificData#getMeasurementChannelFrequencyMHz',
          'android.ranging.wifi.rtt.WifiRttSpecificData#getNumAttemptedMeasurements',
          'android.ranging.wifi.rtt.WifiRttSpecificData#getNumSuccessfulMeasurements',
  ])
  @CddTest(requirements = ['7.3.13/C-1-1,C-1-2'])
  def test_one_to_one_wifi_rtt_ranging(self):
    """Verifies wifi rtt ranging with peer device, devices range for 10 seconds."""
    asserts.skip_if(self.initiator.ad.is_emulator,
                    "Skipping WiFi RTT test on emulator")
    SESSION_HANDLE = str(uuid4())
    TECHNOLOGIES = {RangingTechnology.WIFI_RTT}

    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(RangingTechnology.WIFI_RTT),
        f"Wifi nan rtt not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(RangingTechnology.WIFI_RTT),
        f"Wifi nan rtt not supported by initiator",
    )
    # TODO(rpius): Remove this once the technology is stable.
    self._reset_wifi_state()
    test_service_name = "test_service_name" + str(random.randint(1,100))
    initiator_preference = RangingPreference(
        device_role=DeviceRole.INITIATOR,
        ranging_params=RawInitiatorRangingParams(
            peer_params=[
                DeviceParams(
                    peer_id=self.responder.id,
                    rtt_params=rtt.RttRangingParams(
                        service_name=test_service_name,
                    ),
                )
            ],
        ),
        enable_range_data_notifications=True,
    )

    responder_preference = RangingPreference(
        device_role=DeviceRole.RESPONDER,
        ranging_params=RawResponderRangingParams(
            peer_params=DeviceParams(
                peer_id=self.initiator.id,
                rtt_params=rtt.RttRangingParams(
                    service_name=test_service_name,
                ),
            ),
        ),
        enable_range_data_notifications=False,
    )

    # Should be able to call _start_mutual_ranging_and_assert_started once we get consistent data.
    max_retries = 8
    found = False
    for attempt in range(max_retries):
        self.initiator.start_ranging_and_assert_opened(
            SESSION_HANDLE, initiator_preference
        )
        self.responder.start_ranging_and_assert_opened(
            SESSION_HANDLE, responder_preference
        )

        found = self.initiator.verify_received_data_from_peer_using_technologies(
            SESSION_HANDLE, self.responder.id, TECHNOLOGIES, timeout_s=15.0
        )
        if found:
            if attempt > 0:
                self.initiator.ad.log.warning(f"Ranging successful on attempt {attempt + 1}. A retry was required to recover the hardware!")
            break

        self.initiator.ad.log.warning(f"Failed to find responder data in attempt {attempt + 1}, retrying...")
        self.initiator.stop_ranging_and_assert_closed(SESSION_HANDLE)
        self.responder.stop_ranging_and_assert_closed(SESSION_HANDLE)

        if attempt in (2, 5):
            self.initiator.ad.log.warning(f"Hardware appears wedged. Forcing full Wi-Fi reset at attempt {attempt + 1}")
            self._reset_wifi_state()
            time.sleep(3)
        else:
            time.sleep(1)

    asserts.assert_true(found, "Initiator did not find responder")

    # Enable when this is supported.
    # asserts.assert_true(
    #    self.responder.verify_received_data_from_peer_using_technologies(
    #        SESSION_HANDLE, self.initiator.id, TECHNOLOGIES
    #    ),
    #    "Responder did not find initiator",
    #)

    self.initiator.stop_ranging_and_assert_closed(SESSION_HANDLE)
    self.responder.stop_ranging_and_assert_closed(SESSION_HANDLE)

  @CddTest(requirements = ['7.4.2.5/C-1-1,C-1-2'])
  def test_one_to_one_wifi_periodic_rtt_ranging(self):
    """Verifies wifi periodic rtt ranging with peer device, devices range for 10 seconds."""
    asserts.skip_if(self.initiator.ad.is_emulator,
                    "Skipping WiFi periodic RTT test on emulator")
    SESSION_HANDLE = str(uuid4())
    TECHNOLOGIES = {RangingTechnology.WIFI_RTT}

    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(RangingTechnology.WIFI_RTT),
        f"Wifi nan rtt not supported by responder",
    )
    asserts.skip_if(
        not self.responder.ad.ranging.hasPeriodicRangingHwFeature(),
        f"Wifi nan periodic rtt not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(RangingTechnology.WIFI_RTT),
        f"Wifi nan rtt not supported by initiator",
    )
    asserts.skip_if(
        not self.initiator.ad.ranging.hasPeriodicRangingHwFeature(),
        f"Wifi nan periodic rtt not supported by initiator",
    )
    # TODO(rpius): Remove this once the technology is stable.
    self._reset_wifi_state()

    test_service_name = "test_periodic_service_name" + str(random.randint(1,100))
    initiator_preference = RangingPreference(
        device_role=DeviceRole.INITIATOR,
        ranging_params=RawInitiatorRangingParams(
            peer_params=[
                DeviceParams(
                    peer_id=self.responder.id,
                    rtt_params=rtt.RttRangingParams(
                        service_name=test_service_name,
                        enable_periodic_ranging_hw_feature=True,
                    ),
                )
            ],
        ),
        enable_range_data_notifications=True,
    )

    responder_preference = RangingPreference(
        device_role=DeviceRole.RESPONDER,
        ranging_params=RawResponderRangingParams(
            peer_params=DeviceParams(
                peer_id=self.initiator.id,
                rtt_params=rtt.RttRangingParams(
                    service_name=test_service_name,
                    enable_periodic_ranging_hw_feature=True,
                ),
            ),
        ),
        enable_range_data_notifications=False,
    )

    # Should be able to call _start_mutual_ranging_and_assert_started once we get consistent data.
    self.initiator.start_ranging_and_assert_opened(
        SESSION_HANDLE, initiator_preference
    )
    self.responder.start_ranging_and_assert_opened(
        SESSION_HANDLE, responder_preference
    )

    max_retries = 8
    found = False
    for attempt in range(max_retries):
        self.initiator.start_ranging_and_assert_opened(
            SESSION_HANDLE, initiator_preference
        )
        self.responder.start_ranging_and_assert_opened(
            SESSION_HANDLE, responder_preference
        )

        found = self.initiator.verify_received_data_from_peer_using_technologies(
            SESSION_HANDLE, self.responder.id, TECHNOLOGIES, timeout_s=15.0
        )
        if found:
            if attempt > 0:
                self.initiator.ad.log.warning(f"Ranging successful on attempt {attempt + 1}. A retry was required to recover the hardware!")
            break

        self.initiator.ad.log.warning(f"Failed to find responder data in attempt {attempt + 1}, retrying...")
        self.initiator.stop_ranging_and_assert_closed(SESSION_HANDLE)
        self.responder.stop_ranging_and_assert_closed(SESSION_HANDLE)

        if attempt in (2, 5):
            self.initiator.ad.log.warning(f"Hardware appears wedged. Forcing full Wi-Fi reset at attempt {attempt + 1}")
            self._reset_wifi_state()
            time.sleep(3)
        else:
            time.sleep(1)

    asserts.assert_true(found, "Initiator did not find responder")

    # Enable when this is supported
    #asserts.assert_true(
    #    self.responder.verify_received_data_from_peer_using_technologies(
    #        SESSION_HANDLE, self.initiator.id, TECHNOLOGIES
    #    ),
    #    "Responder did not find initiator",
    #)

    self.initiator.stop_ranging_and_assert_closed(SESSION_HANDLE)
    self.responder.stop_ranging_and_assert_closed(SESSION_HANDLE)

  @ApiTest(apis=[
      'android.bluetooth.le.DistanceMeasurementSession#stopSession',
      'android.content.AttributionSource#checkCallingUid',
      'java.util#copyOf(byte[], int)',
      'java.util#copyOfRange(byte[], int, int)',
  ])
  @CddTest(requirements = ['7.4.3/C-10-1'])
  def test_one_to_one_ble_rssi_ranging(self):
    """Verifies rssi ranging with peer device, devices range for 10 seconds."""
    asserts.skip_if(self.initiator.ad.is_emulator,
                    "Skipping BLE RSSI test on emulator")
    asserts.skip_if(self._is_watch(self.initiator.ad, self.responder.ad),
                          "Skipping the test on wearables")
    SESSION_HANDLE = str(uuid4())
    TECHNOLOGIES = {RangingTechnology.BLE_RSSI}

    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(RangingTechnology.BLE_RSSI),
        f"BLE RSSI not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(RangingTechnology.BLE_RSSI),
        f"BLE RSSI not supported by initiator",
    )
    self._enable_bt()

    try:
        self._ble_connect()
    except Exception as e:
        asserts.skip("Failed to create ble connection", str(e))

    try:
      initiator_preference = RangingPreference(
          device_role=DeviceRole.INITIATOR,
          ranging_params=RawInitiatorRangingParams(
              peer_params=[
                  DeviceParams(
                      peer_id=self.responder.id,
                      rssi_params=rssi.BleRssiRangingParams(
                        peer_address=self.responder.bt_addr,
                      ),
                  )
              ],
          ),
      )

      self._start_mutual_ranging_and_assert_started(
          SESSION_HANDLE,
          initiator_preference,
          None,
          TECHNOLOGIES,
      )

      time.sleep(10)

      asserts.assert_true(
          self.initiator.verify_received_data_from_peer_using_technologies(
              SESSION_HANDLE,
              self.responder.id,
              TECHNOLOGIES
          ),
          "Initiator did not find responder",
      )
    finally:
      self.initiator.stop_ranging_and_assert_closed(SESSION_HANDLE)
      self._ble_disconnect()

  @ApiTest(apis=[
      'android.bluetooth.le.DistanceMeasurementSession#stopSession',
      'android.bluetooth.le.DistanceMeasurementParams#getMaxDurationSeconds',
      'android.ranging.RangingDataExtras#getBleSpecificData',
      'android.ranging.BleSpecificData#getDelaySpreadMeters',
      'android.ranging.BleSpecificData#getRemoteTxPowerDbm',
      'android.ranging.BleSpecificData#hasRawConfidence',
      'android.ranging.BleSpecificData#getRawConfidence',
  ])
  @CddTest(requirements = ['7.4.3/C-11-1,C-11-2'])
  def test_one_to_one_ble_cs_ranging(self):
    """
    Verifies cs ranging with peer device, devices range for 10 seconds.
    This test is only one way since we don't test if responder also can simultaneously get the data.
    """
    asserts.skip_if(self.initiator.ad.is_emulator,
                    "Skipping BLE CS test on emulator")
    asserts.skip_if(self._is_watch(self.initiator.ad, self.responder.ad),
                          "Skipping the test on wearables")
    SESSION_HANDLE = str(uuid4())
    TECHNOLOGIES = {RangingTechnology.BLE_CS}

    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(RangingTechnology.BLE_CS),
        f"BLE_CS not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(RangingTechnology.BLE_CS),
        f"BLE CS not supported by initiator",
    )
    self._enable_bt()
    responder_bt_addr = self.responder.ad.bluetooth.getBluetoothAddress()
    self.responder.bt_addr = responder_bt_addr
    if not self.initiator.ad.bluetooth.isDeviceBonded(responder_bt_addr):
        try:
            self._ble_bond()
        except Exception as e:
            asserts.skip(f"Failed to bond devices: {e} Please manually bond devices")

    if not self.initiator.ad.bluetooth.isConnected():
        try:
            self._ble_connect()
        except Exception as e:
            asserts.skip("Failed to create ble connection", str(e))

    try:
      initiator_preference = RangingPreference(
          device_role=DeviceRole.INITIATOR,
          ranging_params=RawInitiatorRangingParams(
              peer_params=[
                  DeviceParams(
                      peer_id=self.responder.id,
                      cs_params=cs.CsRangingParams(
                        peer_address=self.responder.bt_addr,
                      ),
                  )
              ],
          ),
      )

      self._start_mutual_ranging_and_assert_started(
          SESSION_HANDLE,
          initiator_preference,
          None,
          TECHNOLOGIES,
      )

      time.sleep(10)

      asserts.assert_true(
          self.initiator.verify_received_data_from_peer_using_technologies(
              SESSION_HANDLE,
              self.responder.id,
              TECHNOLOGIES
          ),
          "Initiator did not find responder",
      )
    finally:
      self.initiator.stop_ranging_and_assert_closed(SESSION_HANDLE)
      self._ble_disconnect()

  @ApiTest(apis=[
    'android.ranging.oob.TransportHandle#sendData(byte[])',
    'android.ranging.oob.TransportHandle#registerReceiveCallback(java.util.concurrent.Executor, android.ranging.oob.TransportHandle.ReceiveCallback)',
    'android.ranging.oob.TransportHandle.ReceiveCallback#onSendFailed()',
  ])
  @CddTest(requirements = ['7.3.13/C-1-1,C-1-2'])
  def test_one_to_one_uwb_ranging_with_oob(self):
    """Verifies UWB ranging with OOB."""
    self._test_one_to_one_ranging_with_oob(
        technology=RangingTechnology.UWB,
        ranging_mode=RangingMode.HIGH_ACCURACY,
    )

  @CddTest(requirements = ['7.3.13/C-1-1,C-1-2'])
  def test_one_to_one_uwb_ranging_4ab_with_oob(self):
    """Verifies UWB 4ab ranging with OOB."""
    self._test_one_to_one_ranging_with_oob(
        technology=RangingTechnology.UWB_4AB_NB_MMS,
        ranging_mode=RangingMode.HIGH_ACCURACY,
    )

  def test_ble_cs_ranging_bonded_connected_no_bt_permission_allowed(self):
    """Asserts that OOB CS ranging succeeds when devices are bonded and connected, even if BT permissions are missing."""
    asserts.skip_if(self.initiator.ad.is_emulator,
                      "Skipping BLE CS test on emulator")
    asserts.skip_if(self._is_watch(self.initiator.ad, self.responder.ad),
                          "Skipping the test on wearables")

    permissions_to_test = [
        "android.permission.BLUETOOTH_CONNECT",
        "android.permission.BLUETOOTH_SCAN",
        "android.permission.BLUETOOTH_ADVERTISE",
    ]

    for permission in permissions_to_test:
      # Revoke permission cleanly by reloading snippet process
      self.initiator.ad.unload_snippet("ranging")
      self.initiator.ad.adb.shell(f"pm revoke com.google.snippet.ranging {permission}")
      self.initiator.ad.load_snippet("ranging", "com.google.snippet.ranging")

      if permission == "android.permission.BLUETOOTH_ADVERTISE":
        self.responder.ad.unload_snippet("ranging")
        self.responder.ad.adb.shell(f"pm revoke com.google.snippet.ranging {permission}")
        self.responder.ad.load_snippet("ranging", "com.google.snippet.ranging")

      try:
        self._test_one_to_one_ranging_with_oob(
            technology=RangingTechnology.BLE_CS,
            ranging_mode=RangingMode.HIGH_ACCURACY_PREFERRED,
            check_responders=False,
        )
      finally:
        # Restore permission cleanly by reloading snippet process
        self.initiator.ad.unload_snippet("ranging")
        self.initiator.ad.adb.shell(f"pm grant com.google.snippet.ranging {permission}")
        self.initiator.ad.load_snippet("ranging", "com.google.snippet.ranging")

        if permission == "android.permission.BLUETOOTH_ADVERTISE":
          self.responder.ad.unload_snippet("ranging")
          self.responder.ad.adb.shell(f"pm grant com.google.snippet.ranging {permission}")
          self.responder.ad.load_snippet("ranging", "com.google.snippet.ranging")

  @CddTest(requirements = ['7.4.3/C-11-1,C-11-2'])
  def test_one_to_one_ble_cs_ranging_with_oob_from_user(self):
    """Verifies BLE CS ranging with OOB."""
    asserts.skip_if(self.initiator.ad.is_emulator,
                      "Skipping BLE CS test on emulator")
    asserts.skip_if(self._is_watch(self.initiator.ad, self.responder.ad),
                          "Skipping the test on wearables")

    self._test_one_to_one_ranging_with_oob(
        technology=RangingTechnology.BLE_CS,
        ranging_mode=RangingMode.HIGH_ACCURACY_PREFERRED,
        check_responders=False,
    )

  @CddTest(requirements = ['7.4.3/C-11-1,C-11-2'])
  def test_one_to_one_ble_cs_ranging_with_oob_from_peripheral(self):
    """Verifies BLE CS ranging with OOB."""
    asserts.skip_if(self.initiator.ad.adb.getprop("ro.build.type") == "user",
                    "Skipping OOB CS test on user build because BLE address is masked")
    asserts.skip_if(self.initiator.ad.is_emulator,
                      "Skipping BLE CS test on emulator")
    asserts.skip_if(self._is_watch(self.initiator.ad, self.responder.ad),
                          "Skipping the test on wearables")

    self._test_one_to_one_ranging_with_oob(
        technology=RangingTechnology.BLE_CS,
        ranging_mode=RangingMode.HIGH_ACCURACY_PREFERRED,
        check_responders=False,
        bt_address_source=cs.PeerBtAddressSource.FROM_PERIPHERAL,
    )

  def test_ble_cs_ranging_bonded_not_connected_no_bt_permission_denied(self):
    """Verifies BLE CS ranging with dynamic bt connection through OOB fails when BT permissions are missing."""
    asserts.skip_if(self.initiator.ad.is_emulator,
                      "Skipping BLE CS test on emulator")
    asserts.skip_if(self._is_watch(self.initiator.ad, self.responder.ad),
                          "Skipping the test on wearables")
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

    # Testing dynamic Ble Gatt connection establishment when CS requested with OOB w/o TAK
    # Ensure bluetooth bond provided and no ble gatt connection.
    self._enable_bt()
    responder_bt_addr = self.responder.ad.bluetooth.getBluetoothAddress()
    self.responder.bt_addr = responder_bt_addr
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

    permissions_to_test = [
        "android.permission.BLUETOOTH_CONNECT",
        "android.permission.BLUETOOTH_SCAN",
        "android.permission.BLUETOOTH_ADVERTISE",
    ]

    for permission in permissions_to_test:
      # Revoke permission cleanly by reloading snippet process
      self.initiator.ad.unload_snippet("ranging")
      self.initiator.ad.adb.shell(f"pm revoke com.google.snippet.ranging {permission}")
      self.initiator.ad.load_snippet("ranging", "com.google.snippet.ranging")

      if permission == "android.permission.BLUETOOTH_ADVERTISE":
        self.responder.ad.unload_snippet("ranging")
        self.responder.ad.adb.shell(f"pm revoke com.google.snippet.ranging {permission}")
        self.responder.ad.load_snippet("ranging", "com.google.snippet.ranging")

      session = RangingSession()
      session.set_initiator(self.initiator, initiator_preference)
      session.add_responder(self.responder, responder_preference)

      try:
        # Because BT checks are runtime permission check, we need to assert open fails after
        # OOB starts up
        session.start_and_assert_open_fails_during_oob(check_responders=False)
      finally:
        # Restore permission cleanly by reloading snippet process
        self.initiator.ad.unload_snippet("ranging")
        self.initiator.ad.adb.shell(f"pm grant com.google.snippet.ranging {permission}")
        self.initiator.ad.load_snippet("ranging", "com.google.snippet.ranging")

        if permission == "android.permission.BLUETOOTH_ADVERTISE":
          self.responder.ad.unload_snippet("ranging")
          self.responder.ad.adb.shell(f"pm grant com.google.snippet.ranging {permission}")
          self.responder.ad.load_snippet("ranging", "com.google.snippet.ranging")

  @CddTest(requirements = ['7.4.3/C-11-1,C-11-2'])
  def test_one_to_one_ble_cs_ranging_bonded_not_connected_with_oob(self):
    """Verifies BLE CS ranging with OOB when bonded but not connected, and no BT address provided for OOB."""
    asserts.skip_if(self.initiator.ad.is_emulator,
                      "Skipping BLE CS test on emulator")
    asserts.skip_if(self._is_watch(self.initiator.ad, self.responder.ad),
                          "Skipping the test on wearables")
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

    # Testing dynamic Ble Gatt connection establishment when CS requested with OOB w/o TAK
    # Ensure bluetooth bond provided and no ble gatt connection.
    self._enable_bt()
    responder_bt_addr = self.responder.ad.bluetooth.getBluetoothAddress()
    self.responder.bt_addr = responder_bt_addr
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


  @CddTest(requirements = ['7.4.3/C-11-1,C-11-2'])
  def test_ble_cs_ranging_measurement_limit(self):
      """Verifies ble cs ranging with measurement limit."""
      asserts.skip_if(self.initiator.ad.is_emulator,
                      "Skipping BLE CS test on emulator")
      asserts.skip_if(self._is_watch(self.initiator.ad, self.responder.ad),
                            "Skipping the test on wearables")
      SESSION_HANDLE = str(uuid4())
      TECHNOLOGIES = {RangingTechnology.BLE_CS}

      asserts.skip_if(
          not self.responder.is_ranging_technology_supported(RangingTechnology.BLE_CS),
          f"BLE CS not supported by responder",
      )
      asserts.skip_if(
          not self.initiator.is_ranging_technology_supported(RangingTechnology.BLE_CS),
          f"BLE CS not supported by initiator",
      )
      self._enable_bt()
      responder_bt_addr = self.responder.ad.bluetooth.getBluetoothAddress()
      self.responder.bt_addr = responder_bt_addr
      if not self.initiator.ad.bluetooth.isDeviceBonded(responder_bt_addr):
        try:
            self._ble_bond()
        except Exception as e:
            asserts.skip(f"Failed to bond devices: {e}")

      if not self.initiator.ad.bluetooth.isConnected():
        try:
            self._ble_connect()
        except Exception as e:
            asserts.skip("Failed to create ble connection", str(e))

      try:
        initiator_preference = RangingPreference(
              device_role=DeviceRole.INITIATOR,
              ranging_params=RawInitiatorRangingParams(
                  peer_params=[
                      DeviceParams(
                          peer_id=self.responder.id,
                          cs_params=cs.CsRangingParams(
                              peer_address=self.responder.bt_addr,
                          ),
                      )
                  ],
              ),
              measurement_limit=4,
        )
        self.initiator.start_ranging_and_assert_opened(
            SESSION_HANDLE, initiator_preference
        )
        time.sleep(10)
        self.initiator.assert_close_ranging_event_received(SESSION_HANDLE)

      finally:
        self._ble_disconnect()

  @CddTest(requirements = ['7.4.2.5/C-1-1,C-1-2'])
  def test_one_to_one_wifi_rtt_ranging_with_oob(self):
    """Verifies WiFi RTT ranging with OOB."""
    asserts.skip_if(
        self.initiator.ad.is_emulator
        or self.responder.ad.is_emulator,
        "Skipping WiFi RTT test on emulator",
    )
    self._test_one_to_one_ranging_with_oob(
        technology=RangingTechnology.WIFI_RTT,
        ranging_mode=RangingMode.HIGH_ACCURACY_PREFERRED,
        check_responders=False,
        responder_notif=False,
    )

  @CddTest(requirements = ['7.4.3/C-10-1'])
  def test_one_to_one_ble_rssi_ranging_with_oob(self):
    """Verifies BLE RSSI ranging with OOB."""
    asserts.skip_if(self.initiator.ad.is_emulator,
                      "Skipping BLE RSSI test on emulator")
    asserts.skip_if(self._is_watch(self.initiator.ad, self.responder.ad),
                          "Skipping the test on wearables")

    self._test_one_to_one_ranging_with_oob(
        technology=RangingTechnology.BLE_RSSI,
        ranging_mode=RangingMode.AUTO,
        check_responders=False,
    )

  @CddTest(requirements = ['7.4.2.10/C-1-1,C-1-2,C-1-3,C-1-4,C-1-6,C-1-7'])
  def test_one_to_one_wifi_pd_ranging_with_oob(self):
    """Verifies WiFi PD ranging with OOB."""
    self._test_one_to_one_ranging_with_oob(
        technology=RangingTechnology.WIFI_PD,
        ranging_mode=RangingMode.AUTO,
    )

  @CddTest(requirements = ['7.3.13/C-1-1,C-1-2'])
  def test_oob_responder_persists_until_explicitly_stopped(self):
    """Verifies oob responder persists until explicitly stopped.
    """
    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(RangingTechnology.UWB),
        f"UWB not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(RangingTechnology.UWB),
        f"UWB not supported by initiator",
    )

    initiator_preference = RangingPreference(
        device_role=DeviceRole.INITIATOR,
        ranging_params=OobInitiatorRangingParams(
            peer_ids=[self.responder.id],
            ranging_mode=RangingMode.HIGH_ACCURACY,
            ranging_technology_filter=[RangingTechnology.UWB],
        ),
    )

    responder_preference = RangingPreference(
        device_role=DeviceRole.RESPONDER,
        ranging_params=OobResponderRangingParams(peer_id=self.initiator.id),
    )

    session = RangingSession()
    session.set_initiator(self.initiator, initiator_preference)
    session.add_responder(self.responder, responder_preference)

    session.start_and_assert_opened()
    session.assert_received_data()
    session.stop_and_assert_closed(stop_responders=False, check_responders=False)

    time.sleep(1)

    session.start_and_assert_opened(start_responders=False, check_responders=False)
    session.assert_received_data()
    session.stop_and_assert_closed()

  @ApiTest(apis=[
      'android.ranging.MotionState#getMotionState()',
      'android.ranging.RangingSession.Callback#onMotionReceived(android.ranging.RangingDevice, android.ranging.MotionState)',
  ])
  @CddTest(requirements = ['7.3.13/C-1-1,C-1-2'])
  def test_on_motion_received(self):
    """Verifies onMotionReceived callback is triggered."""
    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(RangingTechnology.UWB),
        "UWB not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(RangingTechnology.UWB),
        "UWB not supported by initiator",
    )

    initiator_preference = RangingPreference(
        device_role=DeviceRole.INITIATOR,
        ranging_params=OobInitiatorRangingParams(
            peer_ids=[self.responder.id],
            ranging_mode=RangingMode.HIGH_ACCURACY,
            ranging_technology_filter=[RangingTechnology.UWB],
        ),
    )

    responder_preference = RangingPreference(
        device_role=DeviceRole.RESPONDER,
        ranging_params=OobResponderRangingParams(peer_id=self.initiator.id),
    )

    session = RangingSession()
    session.set_initiator(self.initiator, initiator_preference)
    session.add_responder(self.responder, responder_preference)

    session.start_and_assert_opened()
    session.assert_received_data()

    # Verify responder can send motion event to initiator.
    session.send_motion_event_and_assert_received(self.responder.id, self.initiator.id)

    session.stop_and_assert_closed()

  @ApiTest(apis=[
      'android.net.wifi.rtt.ProximityDetectionCharacteristics#getMaxSupportedPacketWidth80211mcBased()',
      'android.net.wifi.rtt.ProximityDetectionCharacteristics#getMaxSupportedPacketWidthNtb()',
      'android.net.wifi.rtt.ProximityDetectionCharacteristics#getMaxSupportedPreamble80211mcBased()',
      'android.net.wifi.rtt.ProximityDetectionCharacteristics#getMaxSupportedPreambleNtb()',
      'android.net.wifi.rtt.ProximityDetectionCharacteristics#getMinAllowedRangingInterval80211mcMillis()',
      'android.net.wifi.rtt.ProximityDetectionCharacteristics#getMinAllowedRangingIntervalNtbMillis()',
      'android.net.wifi.rtt.ProximityDetectionCharacteristics#is80211mcBasedRangingSupported()',
      'android.net.wifi.rtt.ProximityDetectionCharacteristics#isAuthenticatedPasnModeSupported()',
      'android.net.wifi.rtt.ProximityDetectionCharacteristics#isNtbIstaRoleSupported()',
      'android.net.wifi.rtt.ProximityDetectionCharacteristics#isUnauthenticatedPasnModeSupported()',
      'android.net.wifi.rtt.ProximityDetectionConfig.Builder#setAdvertiserRequireRangeResult(boolean)',
      'android.net.wifi.rtt.ResponderConfig.Builder#setSecureRangingConfig(android.net.wifi.rtt.SecureRangingConfig)',
      'android.ranging.wifi.rtt.WifiRttSpecificData#getNtbMinMeasurementDuration',
      'android.ranging.wifi.rtt.WifiRttSpecificData#getNtbMaxMeasurementDuration',
      'android.ranging.wifi.rtt.WifiRttSpecificData#getI2rTxLtfRepetitions',
      'android.ranging.wifi.rtt.WifiRttSpecificData#getR2iTxLtfRepetitions',
      'android.ranging.wifi.rtt.WifiRttSpecificData#getNumTxSpatialStreams',
      'android.ranging.wifi.rtt.WifiRttSpecificData#getNumRxSpatialStreams',
  ])
  @CddTest(requirements = ['7.4.2.10/C-1-1,C-1-2,C-1-3,C-1-4,C-1-6,C-1-7'])
  def test_one_to_one_wifi_pd_ranging(self):
    """Verifies wifi pd ranging with peer device, devices range for 10 seconds."""
    asserts.assert_true(
        self._test_one_to_one_wifi_pd_ranging(),
        "WiFi PD ranging failed"
    )

  def test_one_to_one_wifi_pd_ranging_with_auth(self):
    """Verifies WiFi PD ranging with PASN authenticated mode."""
    asserts.assert_true(
        self._test_one_to_one_wifi_pd_ranging(wifipd.PasnMode.AUTHENTICATED),
        "WiFi PD ranging failed for PASN authenticated mode"
    )

  @ApiTest(apis=[
    'android.ranging.DlTdoaMeasurement#getMeasurementVersion',
    'android.ranging.DlTdoaMeasurement#getMessageType',
    'android.ranging.DlTdoaMeasurement#getMessageControl',
    'android.ranging.DlTdoaMeasurement#isTxTimestampInCommonTimeBase',
    'android.ranging.DlTdoaMeasurement#getBlockIndex',
    'android.ranging.DlTdoaMeasurement#getRoundIndex',
    'android.ranging.DlTdoaMeasurement#getNlos',
    'android.ranging.DlTdoaMeasurement#getAoaAzimuth',
    'android.ranging.DlTdoaMeasurement#getAoaAzimuthFom',
    'android.ranging.DlTdoaMeasurement#getAoaElevation',
    'android.ranging.DlTdoaMeasurement#getAoaElevationFom',
    'android.ranging.DlTdoaMeasurement#getRssi',
    'android.ranging.DlTdoaMeasurement#getTxTimestamp',
    'android.ranging.DlTdoaMeasurement#getRxTimestamp',
    'android.ranging.DlTdoaMeasurement#getAnchorCfo',
    'android.ranging.DlTdoaMeasurement#getCfo',
    'android.ranging.DlTdoaMeasurement#getInitiatorReplyTime',
    'android.ranging.DlTdoaMeasurement#getResponderReplyTime',
    'android.ranging.DlTdoaMeasurement#getInitiatorResponderTof',
    'android.ranging.DlTdoaMeasurement#getAnchorLocation',
    'android.ranging.DlTdoaMeasurement#getActiveRangingRoundIndexes',
    'android.ranging.DlTdoaMeasurement#hasSuperclusterId',
    'android.ranging.DlTdoaMeasurement#getSuperclusterId',
    'android.ranging.DlTdoaMeasurement.Wgs84Location#getLatitude',
    'android.ranging.DlTdoaMeasurement.Wgs84Location#getLongitude',
    'android.ranging.DlTdoaMeasurement.Wgs84Location#getAltitude',
    'android.ranging.DlTdoaMeasurement.Wgs84Location#writeToParcel',
    'android.ranging.DlTdoaMeasurement.RelativeLocation#getX',
    'android.ranging.DlTdoaMeasurement.RelativeLocation#getY',
    'android.ranging.DlTdoaMeasurement.RelativeLocation#getZ',
    'android.ranging.DlTdoaMeasurement.ZElementExtension#getAnchorFloorNumber',
    'android.ranging.DlTdoaMeasurement.ZElementExtension#isAnchorFloorNumberOutOfRange',
    'android.ranging.DlTdoaMeasurement.ZElementExtension#getExpectedToMove',
    'android.ranging.DlTdoaMeasurement.ZElementExtension#getAnchorHeightAboveFloor',
    'android.ranging.DlTdoaMeasurement.ZElementExtension#isAnchorHeightAboveFloorOutOfRange',
    'android.ranging.DlTdoaMeasurement.ZElementExtension#getAnchorHeightAboveFloorUncertainty',
    'android.ranging.DlTdoaMeasurement.ZElementExtension#getAnchorHeightAboveFloorRange',
    'android.ranging.DlTdoaMeasurement.AnchorLocation#getCoordinateType',
    'android.ranging.DlTdoaMeasurement.AnchorLocation#getRawBytes',
    'android.ranging.DlTdoaMeasurement.AnchorLocation#getWgs84Location(',
    'android.ranging.DlTdoaMeasurement.AnchorLocation#getRelativeLocation',
    'android.ranging.DlTdoaMeasurement.AnchorLocation#getZElementExtension',
  ])
  @CddTest(requirements = ['7.3.13/C-1-1,C-1-2'])
  def test_dltdoa_start_stop(self):
    """Verifies UWB DL-TDoA start and stop."""

    tags = [self.initiator, self.responder]

    for tag in tags:
      asserts.skip_if(
          tag.ad.is_emulator,
          "Skipping DL-TDoA test on emulator",
      )
      asserts.skip_if(
          not tag.is_ranging_technology_supported(RangingTechnology.UWB),
          f"Skipping DL-TDoA test, UWB not supported by tag",
      )
      asserts.skip_if(
          not tag.ad.ranging.getUwbCapabilities()["is_dl_tdoa_supported"],
          f"Skipping DL-TDoA test, DL-TDoA not supported by tag",
      )

    SESSION_HANDLE = str(uuid.uuid4())

    tag_preference = RangingPreference(
        device_role=DeviceRole.DT_TAG,
        ranging_params=RawDtTagRangingParams(
            peer_params=DeviceParams(
                dltdoa_params=DlTdoaRangingParams(),
            )
        ),
        enable_range_data_notifications=True,
    )

    for tag in tags:
      tag.start_ranging_and_assert_opened(SESSION_HANDLE, tag_preference)

    for tag in tags:
      tag.stop_ranging_and_assert_closed(SESSION_HANDLE)

  #TODO: b/512715201 Add technology transitioning tests for uwb <> ble_cs
  def test_make_before_break_uwb_to_ble_rssi(self):
    """Verifies transition from SWAPPING to UWB_ONLY, back to SWAPPING, then ALT_ONLY."""
    asserts.skip_if(
        self.initiator.ad.is_emulator or self.responder.ad.is_emulator,
        "Skipping BLE RSSI test on emulator",
    )
    asserts.skip_if(
        not self.initiator.is_sdk_at_least("37.1"),
        "injectDataForTesting Test API is not supported on this device",
    )
    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(RangingTechnology.UWB),
        f"UWB not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(RangingTechnology.UWB),
        f"UWB not supported by initiator",
    )
    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(RangingTechnology.BLE_RSSI),
        f"BLE RSSI not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(RangingTechnology.BLE_RSSI),
        f"BLE RSSI not supported by initiator",
    )

    self._enable_bt()

    try:
        self._ble_connect()
    except Exception as e:
        asserts.skip("Failed to create ble connection", str(e))

    oob_initiator_param_args = {
      "peer_ids": [self.responder.id],
      "ranging_mode": RangingMode.AUTO,
      "ranging_technology_filter": [RangingTechnology.UWB, RangingTechnology.BLE_RSSI],
    }
    oob_responder_param_args = { "peer_id": self.initiator.id }
    oob_initiator_param_args["peer_bluetooth_addresses"] = [self.responder.bt_addr]

    initiator_preference = RangingPreference(
        device_role=DeviceRole.INITIATOR,
        ranging_params=OobInitiatorRangingParams(**oob_initiator_param_args),
    )
    responder_preference = RangingPreference(
        device_role=DeviceRole.RESPONDER,
        ranging_params=OobResponderRangingParams(**oob_responder_param_args),
    )

    session = RangingSession()
    session.set_initiator(self.initiator, initiator_preference)
    session.add_responder(self.responder, responder_preference)

    try:
      logging.info("Starting OOB session with UWB and BLE active to initialize transition engine...")
      session.start_and_assert_opened()

      # Step 1: Wait for STARTED events for both UWB and BLE RSSI (SWAPPING STATE)
      started_techs = set()
      for _ in range(2):
        event = self.initiator.assert_ranging_event_received(session.handle, Event.STARTED)
        started_techs.add(event.data["technology"])

      asserts.assert_equal(
          started_techs,
          {RangingTechnology.UWB, RangingTechnology.BLE_RSSI},
          "Expected both UWB and BLE_RSSI technologies to be started",
      )

      # Step 2: Flood decreasing UWB measurements to satisfy mOkToStopAlt threshold
      # mOkToStopAlt threshold: Uwb count >= 4, Range <= 6.0m >= 2, derivative < 0 >= 2
      logging.info("Flooding stable BLE RSSI to keep it active during UWB transition...")
      ble_data_list = [{
          "ranging_technology": RangingTechnology.BLE_RSSI,
          "distance": {"measurement": 6.5, "confidence": 2},
          "timestamp_millis": int(time.time() * 1000) + i * 500,
      } for i in range(3)]
      self.initiator.inject_ranging_data(session.handle, self.responder.id, ble_data_list)

      logging.info("Flooding decreasing UWB measurements to trigger UWB_ONLY state...")
      uwb_data_list = [{
          "ranging_technology": RangingTechnology.UWB,
          "distance": {"measurement": round(6.0 - i * 0.1, 1), "confidence": 2},
          "timestamp_millis": int(time.time() * 1000) + i * 200,
      } for i in range(25)]
      self.initiator.inject_ranging_data(session.handle, self.responder.id, uwb_data_list)

      # Expect BLE RSSI to be stopped (State -> UWB_ONLY)
      asserts.assert_true(
          self.initiator.verify_received_data_from_peer_using_technologies(
              session.handle, self.responder.id, {RangingTechnology.UWB}
          ),
          "Initiator did not maintain UWB link in UWB_ONLY state",
      )
      self.initiator.assert_ranging_technology_stopped(session.handle, RangingTechnology.BLE_RSSI)

      # Step 3: Flood increasing UWB measurements to satisfy mStartAlt threshold
      # mStartAlt threshold: Uwb Range >= 6.0m >= 2, derivative > 0 >= 2
      logging.info("Flooding increasing UWB distance trend (moving away) to restart BLE RSSI (SWAPPING)...")
      uwb_data_list = [{
          "ranging_technology": RangingTechnology.UWB,
          "distance": {"measurement": round(6.0 + i * 0.1, 1), "confidence": 2},
          "timestamp_millis": int(time.time() * 1000) + i * 200,
      } for i in range(10)]
      self.initiator.inject_ranging_data(session.handle, self.responder.id, uwb_data_list)

      # Explicitly forward the pending OOB StopRequest for the old BLE session,
      # and the OOB ConfigurationRequest for the new BLE session.
      session.handle_oob_restart_ranging()

      logging.info("Waiting for BLE RSSI to restart as device moves away...")
      self.initiator.assert_ranging_technology_started(session.handle, RangingTechnology.BLE_RSSI)

      # Step 4: Flood increasing BLE RSSI measurements and stop UWB injection to trigger ALT_ONLY
      logging.info("Flooding BLE RSSI and letting UWB link time out to trigger ALT_ONLY state...")
      ble_data_list = [{
          "ranging_technology": RangingTechnology.BLE_RSSI,
          "distance": {"measurement": round(7.5 + i * 0.5, 1), "confidence": 2},
          "timestamp_millis": int(time.time() * 1000) + i * 500,
      } for i in range(6)]
      self.initiator.inject_ranging_data(session.handle, self.responder.id, ble_data_list)

      # Expect UWB to be stopped (State -> ALT_ONLY)
      asserts.assert_true(
          self.initiator.verify_received_data_from_peer_using_technologies(
              session.handle, self.responder.id, {RangingTechnology.BLE_RSSI}
          ),
          "Handover failed: Initiator did not transition to BLE RSSI tracking in ALT_ONLY",
      )
      self.initiator.assert_ranging_technology_stopped(session.handle, RangingTechnology.UWB)
      logging.info("SWAPPING -> UWB_ONLY -> SWAPPING -> ALT_ONLY handover verified successfully.")

    finally:
      session.stop_and_assert_closed()
      self._ble_disconnect()

  def test_make_before_break_ble_rssi_to_uwb(self):
    """Verifies BLE to UWB transition on approaching proximity."""
    asserts.skip_if(
        self.initiator.ad.is_emulator or self.responder.ad.is_emulator,
        "Skipping BLE RSSI test on emulator",
    )
    asserts.skip_if(
        not self.initiator.is_sdk_at_least("37.1"),
        "injectDataForTesting Test API is not supported on this device",
    )
    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(RangingTechnology.UWB),
        f"UWB not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(RangingTechnology.UWB),
        f"UWB not supported by initiator",
    )
    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(RangingTechnology.BLE_RSSI),
        f"BLE RSSI not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(RangingTechnology.BLE_RSSI),
        f"BLE RSSI not supported by initiator",
    )

    self._enable_bt()

    try:
        self._ble_connect()
    except Exception as e:
        asserts.skip("Failed to create ble connection", str(e))

    oob_initiator_param_args = {
      "peer_ids": [self.responder.id],
      "ranging_mode": RangingMode.AUTO,
      "ranging_technology_filter": [RangingTechnology.UWB, RangingTechnology.BLE_RSSI],
    }
    oob_responder_param_args = { "peer_id": self.initiator.id }
    oob_initiator_param_args["peer_bluetooth_addresses"] = [self.responder.bt_addr]
    oob_responder_param_args["peer_bluetooth_address"] = self.initiator.bt_addr

    initiator_preference = RangingPreference(
        device_role=DeviceRole.INITIATOR,
        ranging_params=OobInitiatorRangingParams(**oob_initiator_param_args),
    )
    responder_preference = RangingPreference(
        device_role=DeviceRole.RESPONDER,
        ranging_params=OobResponderRangingParams(**oob_responder_param_args),
    )

    session = RangingSession()
    session.set_initiator(self.initiator, initiator_preference)
    session.add_responder(self.responder, responder_preference)

    try:
      logging.info("Starting OOB session with UWB and BLE active to initialize transition engine...")
      session.start_and_assert_opened()

      # Step 1: Wait for STARTED events for both UWB and BLE RSSI (SWAPPING STATE)
      started_techs = set()
      for _ in range(2):
        event = self.initiator.assert_ranging_event_received(session.handle, Event.STARTED)
        started_techs.add(event.data["technology"])

      asserts.assert_equal(
          started_techs,
          {RangingTechnology.UWB, RangingTechnology.BLE_RSSI},
          "Expected both UWB and BLE_RSSI technologies to be started",
      )

      # Step 2: Flood increasing BLE RSSI measurements to satisfy mOkToStopUWB threshold
      logging.info("Flooding BLE RSSI measurements to trigger ALT_ONLY state...")
      ble_data_list = [{
          "ranging_technology": RangingTechnology.BLE_RSSI,
          "distance": {"measurement": round(6.0 + i * 0.3, 1), "confidence": 2},
          "timestamp_millis": int(time.time() * 1000) + i * 500,
      } for i in range(10)]
      self.initiator.inject_ranging_data(session.handle, self.responder.id, ble_data_list)

      logging.info("Flooding stable UWB measurements to satisfy mOkToStopUWB threshold...")
      uwb_data_list = [{
          "ranging_technology": RangingTechnology.UWB,
          "distance": {"measurement": 7.0, "confidence": 2},
          "timestamp_millis": int(time.time() * 1000) + i * 200,
      } for i in range(25)]
      self.initiator.inject_ranging_data(session.handle, self.responder.id, uwb_data_list)

      # Expect UWB to be stopped (State -> ALT_ONLY)
      asserts.assert_true(
          self.initiator.verify_received_data_from_peer_using_technologies(
              session.handle, self.responder.id, {RangingTechnology.BLE_RSSI}
          ),
          "Initiator did not maintain BLE RSSI in ALT_ONLY state",
      )
      self.initiator.assert_ranging_technology_stopped(session.handle, RangingTechnology.UWB)

      # Step 3: Simulate approaching proximity trend to trigger switch to UWB (SWAPPING state)
      logging.info("Flooding decreasing BLE inputs to restart UWB...")
      ble_data_list = [{
          "ranging_technology": RangingTechnology.BLE_RSSI,
          "distance": {"measurement": round(6.0 - i * 0.1, 1), "confidence": 2},
          "timestamp_millis": int(time.time() * 1000) + i * 500,
      } for i in range(8)]
      self.initiator.inject_ranging_data(session.handle, self.responder.id, ble_data_list)

      # Explicitly forward the pending OOB StopRequest for the old UWB session,
      # and the OOB ConfigurationRequest for the new UWB session.
      session.handle_oob_restart_ranging()

      logging.info("Waiting for UWB to restart after BLE proximity trigger...")
      self.initiator.assert_ranging_technology_started(session.handle, RangingTechnology.UWB)

      # Step 4: Flood decreasing UWB measurements to satisfy mOkToStopAlt threshold
      logging.info("Flooding decreasing UWB distance trend to trigger UWB_ONLY state...")
      uwb_data_list = [{
          "ranging_technology": RangingTechnology.UWB,
          "distance": {"measurement": round(6.0 - i * 0.1, 1), "confidence": 2},
          "timestamp_millis": int(time.time() * 1000) + i * 200,
      } for i in range(51)]
      self.initiator.inject_ranging_data(session.handle, self.responder.id, uwb_data_list)

      # Expect BLE RSSI to be stopped (State -> UWB_ONLY)
      asserts.assert_true(
          self.initiator.verify_received_data_from_peer_using_technologies(
              session.handle, self.responder.id, {RangingTechnology.UWB}
          ),
          "Handover failed: Initiator did not transition back to UWB on proximity recovery",
      )
      self.initiator.assert_ranging_technology_stopped(session.handle, RangingTechnology.BLE_RSSI)
      logging.info("SWAPPING -> ALT_ONLY -> SWAPPING -> UWB_ONLY handover verified successfully.")

    finally:
      session.stop_and_assert_closed()
      self._ble_disconnect()


  def test_one_to_one_location_ranging_with_oob(self):
    """Verifies Location ranging using Connection-based OOB channel capabilities exchange."""
    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(RangingTechnology.LOCATION),
        f"LOCATION not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(RangingTechnology.LOCATION),
        f"LOCATION not supported by initiator",
    )
    utils.set_location_service(self.initiator.ad, True)
    utils.set_location_service(self.responder.ad, True)
    self._reset_wifi_state()

    self._test_one_to_one_ranging_with_oob(
        technology=RangingTechnology.LOCATION,
        ranging_mode=RangingMode.AUTO,
        check_responders=True,
    )

  def test_one_to_one_location_ranging_raw(self):
    """Verifies Location ranging using RAW mode (bypassing OOB)."""
    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(RangingTechnology.LOCATION),
        f"LOCATION not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(RangingTechnology.LOCATION),
        f"LOCATION not supported by initiator",
    )
    utils.set_location_service(self.initiator.ad, True)
    utils.set_location_service(self.responder.ad, True)
    self._reset_wifi_state()

    import threading

    stop_forwarding = threading.Event()
    SESSION_HANDLE = str(uuid4())

    def forward_oob_data(src, dst):
      logging.info(f"Thread started for forwarding {src.id} -> {dst.id}")
      handler = None
      while handler is None and not stop_forwarding.is_set():
        handler = src.get_callback_handler(SESSION_HANDLE)
        if handler is None:
          logging.info(f"Waiting for handler for {src.id}...")
          time.sleep(0.5)

      if stop_forwarding.is_set():
        logging.info(f"Thread stopped before handler registered for {src.id}")
        return

      logging.info(f"Handler registered for {src.id}, starting poll loop")
      while not stop_forwarding.is_set():
        try:
          logging.info(f"Calling waitForEvent on {src.id}")
          event = handler.waitForEvent("OOB_SEND_UNKNOWN", lambda e: True, timeout=1.0)
          logging.info(f"Got event from {src.id}: {event}")
          oob_message = event.data["data"]
          dst.ad.ranging.handleOobDataReceived(
              SESSION_HANDLE, src.id, oob_message
          )
          logging.info(f"Forwarded LocationUpdate from {src.id} to {dst.id}")
        except Exception as e:
          if "timeout" not in str(e).lower():
            logging.error(f"Exception in forwarding thread {src.id}: {e}")
          pass
      logging.info(f"Thread finished for forwarding {src.id} -> {dst.id}")

    initiator_to_responder_thread = threading.Thread(
        target=forward_oob_data, args=(self.initiator, self.responder)
    )
    responder_to_initiator_thread = threading.Thread(
        target=forward_oob_data, args=(self.responder, self.initiator)
    )

    try:
      initiator_to_responder_thread.start()
      responder_to_initiator_thread.start()

      TECHNOLOGIES = {RangingTechnology.LOCATION}

      initiator_preference = RangingPreference(
          device_role=DeviceRole.INITIATOR,
          ranging_params=RawInitiatorRangingParams(
              peer_params=[
                  DeviceParams(
                      peer_id=self.responder.id,
                      location_params=LocationRangingParams(
                          update_interval_ms=1000,
                          location_quality=LocationQuality.HIGH_ACCURACY,
                      ),
                  )
              ],
          ),
      )

      responder_preference = RangingPreference(
          device_role=DeviceRole.RESPONDER,
          ranging_params=RawResponderRangingParams(
              peer_params=DeviceParams(
                  peer_id=self.initiator.id,
                  location_params=LocationRangingParams(
                      update_interval_ms=1000,
                      location_quality=LocationQuality.HIGH_ACCURACY,
                  ),
              ),
          ),
      )

      self._start_mutual_ranging_and_assert_started(
          SESSION_HANDLE,
          initiator_preference,
          responder_preference,
          TECHNOLOGIES,
      )

      # Wait for location ranging updates to be exchanged over the transport.
      time.sleep(10)

      asserts.assert_true(
          self.initiator.verify_received_data_from_peer_using_technologies(
              SESSION_HANDLE, self.responder.id, TECHNOLOGIES
          ),
          "Initiator did not find responder",
      )
      asserts.assert_true(
          self.responder.verify_received_data_from_peer_using_technologies(
              SESSION_HANDLE,
              self.initiator.id,
              TECHNOLOGIES,
          ),
          "Responder did not find initiator",
      )

      self.initiator.stop_ranging_and_assert_closed(SESSION_HANDLE)
      self.responder.stop_ranging_and_assert_closed(SESSION_HANDLE)

    finally:
      stop_forwarding.set()
      if initiator_to_responder_thread.is_alive():
        initiator_to_responder_thread.join()
      if responder_to_initiator_thread.is_alive():
        responder_to_initiator_thread.join()

  def test_location_ranging_permission_denied(self):
    """Asserts that starting an OOB Location ranging session fails when location permission is revoked."""
    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(RangingTechnology.LOCATION),
        f"LOCATION not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(RangingTechnology.LOCATION),
        f"LOCATION not supported by initiator",
    )
    SESSION_HANDLE = str(uuid.uuid4())

    # Revoke ACCESS_FINE_LOCATION permission cleanly by reloading snippet process
    self.initiator.ad.unload_snippet("ranging")
    self.initiator.ad.adb.shell("pm revoke com.google.snippet.ranging android.permission.ACCESS_FINE_LOCATION")
    self.initiator.ad.load_snippet("ranging", "com.google.snippet.ranging")

    self._reset_wifi_state()
    utils.set_location_service(self.responder.ad, True)
    self.responder.ad.adb.shell("pm grant com.google.snippet.ranging android.permission.ACCESS_FINE_LOCATION")

    oob_initiator_param_args = {
      "peer_ids": [self.responder.id],
      "ranging_mode": RangingMode.AUTO,
      "ranging_technology_filter": [RangingTechnology.LOCATION],
    }
    oob_responder_param_args = {
      "peer_id": self.initiator.id,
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
      # Expect session start to trigger OPEN_FAILED due to dynamic permission check failures!
      session.start_and_assert_open_failed(check_responders=False)
    finally:
      # Restore permission cleanly by reloading snippet process
      self.initiator.ad.unload_snippet("ranging")
      self.initiator.ad.adb.shell("pm grant com.google.snippet.ranging android.permission.ACCESS_FINE_LOCATION")
      self.initiator.ad.load_snippet("ranging", "com.google.snippet.ranging")

  def test_location_ranging_location_disabled(self):
    """Asserts that starting an OOB Location ranging session fails when location mode is disabled globally."""
    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(RangingTechnology.LOCATION),
        f"LOCATION not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(RangingTechnology.LOCATION),
        f"LOCATION not supported by initiator",
    )

    utils.set_location_service(self.initiator.ad, False)

    self._reset_wifi_state()
    utils.set_location_service(self.responder.ad, True)
    self.initiator.ad.adb.shell("pm grant com.google.snippet.ranging android.permission.ACCESS_FINE_LOCATION")
    self.responder.ad.adb.shell("pm grant com.google.snippet.ranging android.permission.ACCESS_FINE_LOCATION")

    oob_initiator_param_args = {
      "peer_ids": [self.responder.id],
      "ranging_mode": RangingMode.AUTO,
      "ranging_technology_filter": [RangingTechnology.LOCATION],
    }
    oob_responder_param_args = {
      "peer_id": self.initiator.id,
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
      # Expect session start to trigger OPEN_FAILED due to dynamic location mode disabled check!
      session.start_and_assert_open_failed(check_responders=False)
    finally:
      # Restore location mode globally post execution
      utils.set_location_service(self.initiator.ad, True)

  def test_multi_technology_fused_oob_ranging(self):
    """Verifies Location ranging in hybrid active session context."""
    asserts.skip_if(
        not self.responder.is_ranging_technology_supported(RangingTechnology.LOCATION),
        f"LOCATION not supported by responder",
    )
    asserts.skip_if(
        not self.initiator.is_ranging_technology_supported(RangingTechnology.LOCATION),
        f"LOCATION not supported by initiator",
    )
    utils.set_location_service(self.initiator.ad, True)
    utils.set_location_service(self.responder.ad, True)
    self._reset_wifi_state()

    self._test_one_to_one_ranging_with_oob(
        technology=RangingTechnology.LOCATION,
        ranging_mode=RangingMode.AUTO,
        check_responders=True,
    )

  # Must be placed after tests that rely on bluetooth bonding (i.e all other CS related tests)
  # This test removes bluetooth bonding between devices
  @CddTest(requirements = ['7.4.3/C-11-1,C-11-2'])
  def test_ble_cs_ranging_not_bonded_connected_no_bt_permission_denied(self):
    """Verifies BLE CS ranging with TAK through OOB fails when BT permissions are missing."""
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

    # Testing TAK connected -- not bonded case
    # Ensure no bluetooth bond and ble gatt connection is present.
    self._enable_bt()

    initiator_bt_addr = self.initiator.ad.bluetooth.getBluetoothAddress()
    responder_bt_addr = self.responder.ad.bluetooth.getBluetoothAddress()
    self.responder.bt_addr = responder_bt_addr
    if self.initiator.ad.bluetooth.isDeviceBonded(responder_bt_addr):
      self.initiator.ad.bluetooth.removeBond(responder_bt_addr)
    if self.responder.ad.bluetooth.isDeviceBonded(initiator_bt_addr):
      self.responder.ad.bluetooth.removeBond(initiator_bt_addr)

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

    permissions_to_test = [
        "android.permission.BLUETOOTH_CONNECT",
        "android.permission.BLUETOOTH_SCAN",
        "android.permission.BLUETOOTH_ADVERTISE",
    ]

    for permission in permissions_to_test:
      # Revoke permission cleanly by reloading snippet process
      self.initiator.ad.unload_snippet("ranging")
      self.initiator.ad.adb.shell(f"pm revoke com.google.snippet.ranging {permission}")
      self.initiator.ad.load_snippet("ranging", "com.google.snippet.ranging")

      if permission == "android.permission.BLUETOOTH_ADVERTISE":
        self.responder.ad.unload_snippet("ranging")
        self.responder.ad.adb.shell(f"pm revoke com.google.snippet.ranging {permission}")
        self.responder.ad.load_snippet("ranging", "com.google.snippet.ranging")

      session = RangingSession()
      session.set_initiator(self.initiator, initiator_preference)
      session.add_responder(self.responder, responder_preference)

      try:
        session.start_and_assert_open_fails_during_oob(check_responders=False)
      finally:
        # Restore permission cleanly by reloading snippet process
        self.initiator.ad.unload_snippet("ranging")
        self.initiator.ad.adb.shell(f"pm grant com.google.snippet.ranging {permission}")
        self.initiator.ad.load_snippet("ranging", "com.google.snippet.ranging")

        if permission == "android.permission.BLUETOOTH_ADVERTISE":
          self.responder.ad.unload_snippet("ranging")
          self.responder.ad.adb.shell(f"pm grant com.google.snippet.ranging {permission}")
          self.responder.ad.load_snippet("ranging", "com.google.snippet.ranging")

    self._ble_disconnect()

  # Must be placed after tests that rely on bluetooth bonding (i.e all other CS related tests)
  # This test removes bluetooth bonding between devices
  @CddTest(requirements = ['7.4.3/C-11-1,C-11-2'])
  def test_one_to_one_ble_cs_ranging_not_bonded_connected_with_oob(self):
    """Verifies TAK with BLE CS ranging with OOB when not bonded but connected"""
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

    # Testing TAK connected -- not bonded case
    # Ensure no bluetooth bond and ble gatt connection is present.
    self._enable_bt()

    initiator_bt_addr = self.initiator.ad.bluetooth.getBluetoothAddress()
    responder_bt_addr = self.responder.ad.bluetooth.getBluetoothAddress()
    self.responder.bt_addr = responder_bt_addr
    if self.initiator.ad.bluetooth.isDeviceBonded(responder_bt_addr):
      self.initiator.ad.bluetooth.removeBond(responder_bt_addr)
    if self.responder.ad.bluetooth.isDeviceBonded(initiator_bt_addr):
      self.responder.ad.bluetooth.removeBond(initiator_bt_addr)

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

  # Must be placed after tests that rely on bluetooth bonding (i.e all other CS related tests)
  # This test removes bluetooth bonding between devices
  @CddTest(requirements = ['7.4.3/C-11-1,C-11-2'])
  def test_one_to_one_ble_cs_ranging_not_bonded_not_connected_with_oob(self):
    """Verifies TAK feature with BLE CS ranging with OOB when not bonded and not connected"""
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

    # Testing TAK not connected -- not bonded case
    # Ensure no bluetooth bond and no ble gatt connection.
    self._enable_bt()

    initiator_bt_addr = self.initiator.ad.bluetooth.getBluetoothAddress()
    responder_bt_addr = self.responder.ad.bluetooth.getBluetoothAddress()
    self.responder.bt_addr = responder_bt_addr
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


if __name__ == "__main__":
  if "--" in sys.argv:
    index = sys.argv.index("--")
    sys.argv = sys.argv[:1] + sys.argv[index + 1 :]
  suite_runner.run_suite([RangingManagerTest])
