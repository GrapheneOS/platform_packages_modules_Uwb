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

import sys
import time
import typing
import uuid

from mobly import asserts
from mobly import config_parser
from mobly import suite_runner
from mobly import utils as mobly_utils

from android.platform.test.annotations import ApiTest
from android.platform.test.annotations import CddTest

from lib import utils
from lib.dltdoa import CoordinateType
from lib.dltdoa import DlTdoaRangingParams
from lib.dltdoa import MovementExpectation
from lib.dltdoa import MeasurementVersion
from lib.dltdoa import MessageType
from lib.params import DeviceParams
from lib.params import DeviceRole
from lib.params import RangingPreference
from lib.params import RawDtTagRangingParams
from lib.params import RangingTechnology
from lib.ranging_base_test import RangingBaseTest
from lib.ranging_decorator import RangingDecorator
from lib.uwb import LineOfSight
from lib.uwb import SlotDuration

_TEST_CASES = [
    "test_dl_tdoa_measurement",
]


class DlTdoaMeasurementTests(RangingBaseTest):
  """Tests for UWB DL-TDoA measurement."""

# adb shell cmd uwb start-dl-tdoa-ranging-session \
#     --session-id 305419896 \
#     --channel-number 9 \
#     --slots-per-ranging-round 6 \
#     --slot-duration-rstu 2400 \
#     --ranging-interval-ms 1680 \
#     --preamble-code-index 12 \
#     --sts-iv 334455667788 \
#     --vendor-id 2211 \
#     --device-address 1 \
#     --number-of-ranging-rounds 1 \
#     --ranging-round-indexes 0

  CTS_DLTDOA_PARAMS = DlTdoaRangingParams(
      session_id=0x12345678,
      device_address=[0x00, 0x01],
      session_key_info=[0x22, 0x11, 0x33, 0x44, 0x55, 0x66, 0x77, 0x88],
      channel_number=9,
      preamble_code_index=12,
      ranging_interval_ms=1680,
      slot_duration=SlotDuration.MILLIS_2,
      slot_per_ranging_round=6,
      ranging_round_indexes=[0],
      measurement_version=MeasurementVersion.VERSION_1,
  )

  CTS_DLTDOA_PREFERENCE = RangingPreference(
      device_role=DeviceRole.DT_TAG,
      ranging_params=RawDtTagRangingParams(
          peer_params=DeviceParams(
              dltdoa_params=CTS_DLTDOA_PARAMS,
          )
      ),
      enable_range_data_notifications=True,
  )

  CTS_ANCHOR_ADDRESS_01 = [0x11, 0x11]
  CTS_ANCHOR_ADDRESS_02 = [0x22, 0x22]

  def __init__(self, configs: config_parser.TestRunConfig):
    """Init method for the test class.

    Args:

    configs: A config_parser.TestRunConfig object.
    """
    super().__init__(configs)
    self.tests = _TEST_CASES

  def _min_number_of_devices(self) -> int:
    return 1

  def setup_class(self):
    super().setup_class()
    self.tag = RangingDecorator(self.android_devices[0])

    utils.set_airplane_mode(self.tag.ad, state=False)
    time.sleep(1)
    if self.tag.is_ranging_technology_supported(RangingTechnology.UWB):
      utils.initialize_uwb_country_code(self.tag.ad)
      utils.request_hw_idle_vote(self.tag.ad, True)

    self.tag.uwb_address = [1, 2]

  def teardown_class(self):
    super().teardown_class()
    if self.tag.is_ranging_technology_supported(RangingTechnology.UWB):
      utils.request_hw_idle_vote(self.tag.ad, False)

  def setup_test(self):
    super().setup_test()
    if self.tag.is_ranging_technology_supported(RangingTechnology.UWB):
      utils.set_uwb_state_and_verify(self.tag.ad, state=True)
      utils.set_snippet_foreground_state(self.tag.ad, isForeground=True)
    utils.set_screen_state(self.tag.ad, on=True)

    # ACCESS_FINE_LOCATION permission and location service are required for
    # DL-TDoA ranging to work.
    utils.set_location_service(self.tag.ad, new_state=True)

  def teardown_test(self):
    super().teardown_test()
    mobly_utils.concurrent_exec(
        lambda d: d.clear_ranging_sessions(),
        param_list=[[self.tag]],
        raise_on_exception=True,
    )
    mobly_utils.concurrent_exec(
        lambda d: d.services.create_output_excerpts_all(self.current_test_info),
        param_list=[[self.tag.ad]],
        raise_on_exception=True,
    )

    utils.set_location_service(self.tag.ad, new_state=False)

  def _validate_dl_tdoa_event_data(self, event_data: dict[str, typing.Any]):
    """Validates the DL-TDoA event data."""

    asserts.assert_true("measurement_version" in event_data,
        f"measurement_version not found in event_data: {event_data}")
    asserts.assert_true("message_type" in event_data,
        f"message_type not found in event_data: {event_data}")
    asserts.assert_true("message_control" in event_data,
        f"message_control not found in event_data: {event_data}")
    asserts.assert_true("is_tx_timestamp_in_common_time_base" in event_data,
        f"is_tx_timestamp_in_common_time_base not found in event_data: "
            + f"{event_data}")
    asserts.assert_true("block_index" in event_data,
        f"block_index not found in event_data: {event_data}")
    asserts.assert_true("round_index" in event_data,
        f"round_index not found in event_data: {event_data}")
    asserts.assert_true("nlos" in event_data,
        f"nlos not found in event_data: {event_data}")
    asserts.assert_true("aoa_azimuth" in event_data,
        f"aoa_azimuth not found in event_data: {event_data}")
    asserts.assert_true("aoa_azimuth_fom" in event_data,
        f"aoa_azimuth_fom not found in event_data: {event_data}")
    asserts.assert_true("aoa_elevation" in event_data,
        f"aoa_elevation not found in event_data: {event_data}")
    asserts.assert_true("aoa_elevation_fom" in event_data,
        f"aoa_elevation_fom not found in event_data: {event_data}")
    asserts.assert_true("rssi" in event_data,
        f"rssi not found in event_data: {event_data}")
    asserts.assert_true("tx_timestamp" in event_data,
        f"tx_timestamp not found in event_data: {event_data}")
    asserts.assert_true("rx_timestamp" in event_data,
        f"rx_timestamp not found in event_data: {event_data}")
    asserts.assert_true("anchor_cfo" in event_data,
        f"anchor_cfo not found in event_data: {event_data}")
    asserts.assert_true("cfo" in event_data,
        f"cfo not found in event_data: {event_data}")
    asserts.assert_true("initiator_reply_time" in event_data,
        f"initiator_reply_time not found in event_data: {event_data}")
    asserts.assert_true("responder_reply_time" in event_data,
        f"responder_reply_time not found in event_data: {event_data}")
    asserts.assert_true("initiator_responder_tof" in event_data,
        f"initiator_responder_tof not found in event_data: {event_data}")
    asserts.assert_true("has_anchor_location" in event_data,
        f"has_anchor_location not found in event_data: {event_data}")
    asserts.assert_true("active_ranging_rounds" in event_data,
        f"active_ranging_rounds not found in event_data: {event_data}")
    asserts.assert_true("has_supercluster_id" in event_data,
        f"has_supercluster_id not found in event_data: {event_data}")
    asserts.assert_true("supercluster_id" in event_data,
        f"supercluster_id not found in event_data: {event_data}")

    asserts.assert_true(
        event_data["measurement_version"] in list(map(int, MeasurementVersion)),
        f"Invalid measurement version: {event_data['measurement_version']}")

    asserts.assert_true(
        event_data["message_type"] in list(map(int, MessageType)),
        f"Invalid message type: {event_data['message_type']}")

    asserts.assert_true(
        event_data["nlos"] in list(map(int, LineOfSight)),
        f"Invalid nlos: {event_data['nlos']}")

    if event_data["has_anchor_location"]:
      asserts.assert_true("anchor_location" in event_data,
          f"anchor_location not found in event_data: {event_data}")
      anchor_location_data = event_data["anchor_location"]

      asserts.assert_true("coordinate_type" in anchor_location_data,
          f"coordinate_type not found in anchor_location_data: "
              + f"{anchor_location_data}")
      asserts.assert_true("raw_bytes" in anchor_location_data,
          f"raw_bytes not found in anchor_location_data: "
              + f"{anchor_location_data}")
      asserts.assert_true("has_wgs84_location" in anchor_location_data,
          f"has_wgs84_location not found in anchor_location_data: "
              + f"{anchor_location_data}")
      asserts.assert_true("has_relative_location" in anchor_location_data,
          f"has_relative_location not found in anchor_location_data: "
              + f"{anchor_location_data}")
      asserts.assert_true("has_z_element_extension" in anchor_location_data,
          f"has_z_element_extension not found in anchor_location_data: "
              + f"{anchor_location_data}")
      asserts.assert_true("has_floor_elevation" in anchor_location_data,
          f"has_floor_elevation not found in anchor_location_data: "
              + f"{anchor_location_data}")

      asserts.assert_true(
          anchor_location_data["coordinate_type"]
              in list(map(int, CoordinateType)),
          f"Invalid anchor location coordinate type: "
              + f"{anchor_location_data['coordinate_type']}"
      )

      if anchor_location_data["coordinate_type"] in [
          CoordinateType.WGS84,
          CoordinateType.WGS84_PLUS_Z_ELEMENT,
          CoordinateType.WGS84_WITH_FLOOR_ELEVATION,
      ]:
        asserts.assert_true(anchor_location_data["has_wgs84_location"],
            f"has_wgs84_location is not set in anchor_location_data: "
                + f"{anchor_location_data}"
        )

      if anchor_location_data["coordinate_type"] in [
          CoordinateType.RELATIVE,
          CoordinateType.RELATIVE_PLUS_Z_ELEMENT,
          CoordinateType.RELATIVE_WITH_Z_GRAVITY_ALIGNED,
          CoordinateType.RELATIVE_WITH_Z_GRAVITY_ALIGNED_PLUS_Z_ELEMENT,
          CoordinateType.RELATIVE_WITH_FLOOR_ELEVATION,
      ]:
        asserts.assert_true(anchor_location_data["has_relative_location"],
            f"has_relative_location is not set in anchor_location_data: "
                + f"{anchor_location_data}")

      if anchor_location_data["coordinate_type"] in [
          CoordinateType.WGS84_PLUS_Z_ELEMENT,
          CoordinateType.RELATIVE_PLUS_Z_ELEMENT,
          CoordinateType.RELATIVE_WITH_Z_GRAVITY_ALIGNED_PLUS_Z_ELEMENT,
      ]:
        asserts.assert_true(anchor_location_data["has_z_element_extension"],
            f"has_z_element_extension is not set in anchor_location_data: "
                + f"{anchor_location_data}")

      if anchor_location_data["coordinate_type"] in [
          CoordinateType.WGS84_WITH_FLOOR_ELEVATION,
          CoordinateType.RELATIVE_WITH_FLOOR_ELEVATION,
      ]:
        asserts.assert_true(anchor_location_data["has_floor_elevation"],
            f"has_floor_elevation is not set in anchor_location_data: "
                + f"{anchor_location_data}")

      if anchor_location_data["has_wgs84_location"]:
        asserts.assert_true("wgs84_location" in anchor_location_data,
            f"wgs84_location not found in anchor_location_data: "
                + f"{anchor_location_data}")
        wgs84_location_data = anchor_location_data["wgs84_location"]

        asserts.assert_true("latitude" in wgs84_location_data,
            f"latitude not found in wgs84_location_data: {wgs84_location_data}")
        asserts.assert_true("longitude" in wgs84_location_data,
            f"longitude not found in wgs84_location_data: "
                + f"{wgs84_location_data}")
        asserts.assert_true("has_altitude" in wgs84_location_data,
            f"has_altitude not found in wgs84_location_data: "
                + f"{wgs84_location_data}")
        if wgs84_location_data["has_altitude"]:
          asserts.assert_true("altitude" in wgs84_location_data,
              f"altitude not found in wgs84_location_data: "
                  + f"{wgs84_location_data}")

      if anchor_location_data["has_relative_location"]:
        asserts.assert_true("relative_location" in anchor_location_data,
            f"relative_location not found in anchor_location_data: "
                + f"{anchor_location_data}")
        relative_location_data = anchor_location_data["relative_location"]

        asserts.assert_true("x" in relative_location_data,
            f"x not found in relative_location_data: {relative_location_data}")
        asserts.assert_true("y" in relative_location_data,
            f"y not found in relative_location_data: {relative_location_data}")
        asserts.assert_true("has_z" in relative_location_data,
            f"has_z not found in relative_location_data: "
                + f"{relative_location_data}")
        if relative_location_data["has_z"]:
          asserts.assert_true("z" in relative_location_data,
              f"z not found in relative_location_data: "
                  + f"{relative_location_data}")

      if anchor_location_data["has_z_element_extension"]:
        asserts.assert_true("z_element_extension" in anchor_location_data,
            f"z_element_extension not found in anchor_location_data: "
                + f"{anchor_location_data}")
        z_element_extension_data = anchor_location_data["z_element_extension"]

        asserts.assert_true("anchor_floor_number" in z_element_extension_data,
            f"anchor_floor_number not found in z_element_extension_data: "
                + f"{z_element_extension_data}")
        asserts.assert_true(
            "is_anchor_floor_number_out_of_range" in z_element_extension_data,
            f"is_anchor_floor_number_out_of_range not found in "
                + f"z_element_extension_data: {z_element_extension_data}")
        asserts.assert_true("expected_to_move" in z_element_extension_data,
            f"expected_to_move not found in z_element_extension_data: "
                + f"{z_element_extension_data}")
        asserts.assert_true(
            "anchor_height_above_floor" in z_element_extension_data,
            f"anchor_height_above_floor not found in z_element_extension_data: "
                + f"{z_element_extension_data}")
        asserts.assert_true(
            "is_anchor_height_above_floor_out_of_range"
                in z_element_extension_data,
            f"is_anchor_height_above_floor_out_of_range not found in "
                + f"z_element_extension_data: {z_element_extension_data}")
        asserts.assert_true(
            "anchor_height_above_floor_uncertainty" in z_element_extension_data,
            f"anchor_height_above_floor_uncertainty not found in "
                + f"z_element_extension_data: {z_element_extension_data}")
        asserts.assert_true(
            "has_anchor_height_above_floor_range" in z_element_extension_data,
            f"has_anchor_height_above_floor_range not found in "
                + f"z_element_extension_data: {z_element_extension_data}"
        )

        asserts.assert_true(
            z_element_extension_data["expected_to_move"]
                in list(map(int, MovementExpectation)),
            f"Invalid movement expectation: "
                + f"{z_element_extension_data['expected_to_move']}"
        )

        if z_element_extension_data["has_anchor_height_above_floor_range"]:
          asserts.assert_true(
              "anchor_height_above_floor_range" in z_element_extension_data,
              f"anchor_height_above_floor_range not found in "
                  + f"z_element_extension_data: {z_element_extension_data}"
          )
          anchor_height_above_floor_range_data = z_element_extension_data[
              "anchor_height_above_floor_range"
          ]

          asserts.assert_true("lower" in anchor_height_above_floor_range_data,
              f"lower not found in anchor_height_above_floor_range_data: "
                  + f"{anchor_height_above_floor_range_data}")
          asserts.assert_true("upper" in anchor_height_above_floor_range_data,
              f"upper not found in anchor_height_above_floor_range_data: "
                  + f"{anchor_height_above_floor_range_data}")

      if anchor_location_data["has_floor_elevation"]:
        asserts.assert_true("floor_elevation" in anchor_location_data,
            f"floor_elevation not found in anchor_location_data: "
                + f"{anchor_location_data}")
        floor_elevation_data = anchor_location_data["floor_elevation"]

        asserts.assert_true("floor_number" in floor_elevation_data,
            f"floor_number not found in floor_elevation_data: "
                + f"{floor_elevation_data}")
        asserts.assert_true("height_above_floor_cm" in floor_elevation_data,
            f"height_above_floor_cm not found in floor_elevation_data: "
                + f"{floor_elevation_data}")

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
    'android.ranging.DlTdoaMeasurement.Wgs84Location#hasAltitude',
    'android.ranging.DlTdoaMeasurement.Wgs84Location#getAltitude',
    'android.ranging.DlTdoaMeasurement.Wgs84Location#writeToParcel',
    'android.ranging.DlTdoaMeasurement.RelativeLocation#getX',
    'android.ranging.DlTdoaMeasurement.RelativeLocation#getY',
    'android.ranging.DlTdoaMeasurement.RelativeLocation#hasZ',
    'android.ranging.DlTdoaMeasurement.RelativeLocation#getZ',
    'android.ranging.DlTdoaMeasurement.ZElementExtension#getAnchorFloorNumber',
    'android.ranging.DlTdoaMeasurement.ZElementExtension#isAnchorFloorNumberOutOfRange',
    'android.ranging.DlTdoaMeasurement.ZElementExtension#getExpectedToMove',
    'android.ranging.DlTdoaMeasurement.ZElementExtension#getAnchorHeightAboveFloor',
    'android.ranging.DlTdoaMeasurement.ZElementExtension#isAnchorHeightAboveFloorOutOfRange',
    'android.ranging.DlTdoaMeasurement.ZElementExtension#getAnchorHeightAboveFloorUncertainty',
    'android.ranging.DlTdoaMeasurement.ZElementExtension#getAnchorHeightAboveFloorRange',
    'android.ranging.DlTdoaMeasurement.FloorElevation#getFloorNumber',
    'android.ranging.DlTdoaMeasurement.FloorElevation#getHeightAboveFloorCm',
    'android.ranging.DlTdoaMeasurement.AnchorLocation#getCoordinateType',
    'android.ranging.DlTdoaMeasurement.AnchorLocation#getRawBytes',
    'android.ranging.DlTdoaMeasurement.AnchorLocation#getWgs84Location(',
    'android.ranging.DlTdoaMeasurement.AnchorLocation#getRelativeLocation',
    'android.ranging.DlTdoaMeasurement.AnchorLocation#getZElementExtension',
    'android.ranging.DlTdoaMeasurement.AnchorLocation#getFloorElevation',
  ])
  @CddTest(requirements = ['7.3.13/C-1-1,C-1-2'])
  def test_dl_tdoa_measurement(self):
    """Test UWB DL-TDoA measurements with DTMs from DT-Anchors.

    Test Preconditions:
      * Two DT-Anchors with pre-configured DL-TDoA parameters.
      * One Android devices that support UWB DL-TDoA as a DT-Tag.
      * The device is placed under UWB coverage of two DT-Anchors.

    Test Steps:
      1. Set up UWB DT-Tag preferences for a DL-TDoA session.
      2. Start the ranging session on the DT-Tag.
      3. Collect DL-TDoA measurements for 10 seconds.
      4. Verify Poll DTM is received from the DT-Anchor 1.
      5. Verify Response DTM is received from the DT-Anchor 2.
      6. Verify Final DTM is received from the DT-Anchor 1.
      7. Stop the ranging session.

    Expected Results:
      * The ranging session starts successfully.
      * The Poll DTM, Response DTM, and Final DTM are received with the correct
        message types and ranging rounds.
      * The Tx and Rx timestamps are 8 bytes.
      * The Relative Anchor Location data is present.
      * The ranging session is closed successfully.
    """

    asserts.skip_if(
        self.tag.ad.is_emulator,
        "Skipping DL-TDoA test on emulator",
    )
    asserts.skip_if(
        not self.tag.is_ranging_technology_supported(RangingTechnology.UWB),
        f"Skipping DL-TDoA test, UWB not supported by tag",
    )
    asserts.skip_if(
        not self.tag.ad.ranging.getUwbCapabilities()["is_dl_tdoa_supported"],
        f"Skipping DL-TDoA test, DL-TDoA not supported by tag",
    )

    SESSION_HANDLE = str(uuid.uuid4())
    INITIATOR_ADDRESS = self.CTS_ANCHOR_ADDRESS_01
    RESPONDER_ADDRESSES = [self.CTS_ANCHOR_ADDRESS_02]

    self.tag.start_ranging_and_assert_opened(
        SESSION_HANDLE, self.CTS_DLTDOA_PREFERENCE
    )

    time.sleep(10)

    def validate_measurement(event_data: dict[str, typing.Any]):
      """Validates the DL-TDoA measurement content used in this CTS test."""

      ranging_rounds = [0, 1, 2, 3]
      asserts.assert_true(event_data["round_index"] in ranging_rounds,
          f"Invalid ranging round index: {event_data['round_index']}"
      )
      if event_data["message_type"] in [
          MessageType.POLL_DTM,
          MessageType.RESPONSE_DTM,
      ]:
        reported_ranging_rounds = [event_data["round_index"]]
        reported_ranging_rounds.extend(event_data["active_ranging_rounds"])
        asserts.assert_true(ranging_rounds == sorted(reported_ranging_rounds),
            f"Invalid reported ranging rounds: {reported_ranging_rounds}"
        )

      asserts.assert_true(len(event_data["tx_timestamp"]) == 8,
          f"Invalid tx_timestamp length: {len(event_data['tx_timestamp'])}")
      asserts.assert_true(len(event_data["rx_timestamp"]) == 8,
          f"Invalid rx_timestamp length: {len(event_data['rx_timestamp'])}")

      if event_data["message_type"] in [
          MessageType.POLL_DTM,
          MessageType.RESPONSE_DTM,
      ]:
        asserts.assert_true("anchor_location" in event_data,
            f"Anchor location not found in event data: {event_data}"
        )
        asserts.assert_true(
            event_data["anchor_location"]["coordinate_type"]
                == CoordinateType.RELATIVE,
            "Anchor location coordinate type is not RELATIVE: "
                + f"{event_data['anchor_location']['coordinate_type']}",
        )

    event = self.tag.assert_received_dltdoa_message_type(
        SESSION_HANDLE, INITIATOR_ADDRESS, MessageType.POLL_DTM)
    self.tag.log.info("Poll DTM event data: %s", event.data)
    self._validate_dl_tdoa_event_data(event.data)
    validate_measurement(event.data)

    for responder_address in RESPONDER_ADDRESSES:
      event = self.tag.assert_received_dltdoa_message_type(
          SESSION_HANDLE, responder_address, MessageType.RESPONSE_DTM)
      self.tag.log.info("Response DTM event data: %s", event.data)
      self._validate_dl_tdoa_event_data(event.data)
      validate_measurement(event.data)

    event = self.tag.assert_received_dltdoa_message_type(
        SESSION_HANDLE, INITIATOR_ADDRESS, MessageType.FINAL_DTM)
    self.tag.log.info("Final DTM event data: %s", event.data)
    self._validate_dl_tdoa_event_data(event.data)
    validate_measurement(event.data)

    self.tag.stop_ranging_and_assert_closed(SESSION_HANDLE)


if __name__ == "__main__":
  if "--" in sys.argv:
    index = sys.argv.index("--")
    sys.argv = sys.argv[:1] + sys.argv[index + 1 :]
  suite_runner.run_suite([DlTdoaMeasurementTests])
