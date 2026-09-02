"""Tests for Uwb Ranging APIs."""
# pylint: skip-file

import random
import sys
import threading
import time
from typing import Any, Callable, Dict, List, Optional, Tuple

from lib import uwb_base_test
from lib import uwb_ranging_decorator
from lib import uwb_ranging_params
from mobly import asserts
from mobly.controllers import android_device
from mobly import config_parser
from mobly import signals
from mobly import suite_runner
from test_utils import uwb_test_utils
from android.platform.test.annotations import ApiTest

RESPONDER_STOP_CALLBACK_TIMEOUT = 60

WAIT_TIME_SEC = uwb_test_utils.WAIT_TIME_SEC

_TEST_CASES = (
    "test_ranging_device_tracker_profile_default",
    "test_ranging_device_tracker_profile_p_sts_default",
    "test_ranging_nearby_share_profile_default",
    "test_ranging_nearby_share_profile_p_sts_default",
    "test_ranging_nearby_share_profile_reconfigure_controlee",
    # (TODO: ziyiw) Re-enable this test after fix b/360248188
    # "test_ranging_nearby_share_profile_p_sts_add_controlee",
    "test_ranging_nearby_share_profile_add_remove_controlee",
    "test_ranging_device_tracker_profile_reconfigure_ranging_interval",
    "test_ranging_nearby_share_profile_reconfigure_ranging_interval",
    "test_ranging_device_tracker_profile_no_aoa_report",
    "test_ranging_nearby_share_profile_hopping_mode_disabled",
    "test_ranging_rr_ss_twr_deferred_device_tracker_profile",
    "test_ranging_rr_ss_twr_deferred_nearby_share_profile",
    "test_stop_initiator_ranging_device_tracker_profile",
    "test_stop_initiator_ranging_nearby_share_profile",
    "test_stop_responder_ranging_device_tracker_profile",
    "test_stop_responder_ranging_nearby_share_profile",
    # (TODO: gmoturu) Re-enable tests after adding fix - b/339139695
    # "test_ranging_device_tracker_profile_with_airplane_mode_toggle",
    # "test_ranging_nearby_share_profile_with_airplane_mode_toggle",
    "test_ranging_nearby_share_profile_move_to_bg_and_fg",
    "test_ranging_nearby_share_profile_move_to_bg_and_fg_with_range_data_ntf_disabled",
    "test_ranging_nearby_share_profile_verify_app_in_bg_stops_session",
    "test_ranging_nearby_share_profile_bg_fails",
    "test_ranging_nearby_share_profile_no_valid_reports_stops_session",
    "test_ranging_device_tracker_profile_max_sessions_reject",
    "test_logical_link_mode_connection_less_data_transfer_session",
    "test_bypass_mode_data_transfer_session",
    "test_bypass_mode_dedicated_data_transfer_session",
    "test_logical_link_mode_dedicated_connection_less_data_transfer_session",
    "test_logical_link_mode_dedicated_connection_oriented_data_transfer_session",
    "test_timesync_event",
    "test_contention_based_ranging_ss_twr_session",
    # Enable below test to check data transfer bandwidth.
    #"test_data_bandwidth",
    "test_ranging_fira_4ab_ranging_only",
)

class RangingTest(uwb_base_test.UwbBaseTest):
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

  def _is_emulator_device(self, ad: android_device.AndroidDevice) -> bool:
    product_name = ad.adb.getprop("ro.product.name")
    product_board = ad.adb.getprop("ro.product.board")
    return ("cf_x86" in product_name) or ("goldfish" in product_board)

  def setup_class(self):
    super().setup_class()
    self.uwb_devices = [
        uwb_ranging_decorator.UwbRangingDecorator(ad)
        for ad in self.android_devices
    ]
    self.initiator, self.responder = self.uwb_devices
    self.device_addresses = self.user_params.get("device_addresses",
                                                 [[1, 2], [3, 4]])
    self.initiator_addr, self.responder_addr = self.device_addresses
    self.new_responder_addr = [4, 5]
    self.p_sts_sub_session_id = random.randint(100, 0x7FFFFFFF)
    self.p_sts_sub_session_key = [
        8, 7, 6, 5, 4, 3, 2, 1, 1, 2, 3, 4, 5, 6, 7, 8]
    self.block_stride_length = random.randint(1, 10)

  def setup_test(self):
    super().setup_test()
    for uwb_device in self.uwb_devices:
      try:
        uwb_device.close_ranging()
      except TimeoutError:
        uwb_device.log.warn("Failed to cleanup ranging sessions")
    for uwb_device in self.uwb_devices:
      uwb_test_utils.set_airplane_mode(uwb_device.ad, False)
      self._reset_snippet_fg_bg_state(uwb_device)

  def teardown_test(self):
    super().teardown_test()
    self.responder.close_all_ranging_sessions()
    self.initiator.close_all_ranging_sessions()

  ### Helper Methods ###

  def _verify_one_to_one_ranging(
      self, initiator: uwb_ranging_decorator.UwbRangingDecorator,
      responder: uwb_ranging_decorator.UwbRangingDecorator,
      initiator_params: uwb_ranging_params.UwbRangingParams,
      responder_params: uwb_ranging_params.UwbRangingParams,
      peer_addr: List[int],
      session: int = 0,
      verify_on_initiator: bool = True,
      timeout: int = WAIT_TIME_SEC):
    """Verifies ranging between two uwb devices.

    Args:
      initiator: uwb device object.
      responder: uwb device object.
      initiator_params: ranging params for initiator.
      responder_params: ranging params for responder.
      peer_addr: address of uwb device.
      session: Session key to use.
      verify_on_initiator: Whether to verify on initiator.
      timeout: timeout for peer to be found.
    """
    responder.open_fira_ranging(responder_params, session=session)
    initiator.open_fira_ranging(initiator_params, session=session)
    # Start Responder first, so that it will lock to initiator
    # fast when initiator comes.  Else the responder will have to
    # wait for the full ranging round. The Previous round will
    # definitely be missed.
    responder.start_fira_ranging(session=session)
    initiator.start_fira_ranging(session=session)
    if verify_on_initiator:
      uwb_test_utils.verify_peer_found(initiator, peer_addr, session=session, timeout=timeout)
    else:
      uwb_test_utils.verify_peer_found(responder, peer_addr, session=session, timeout=timeout)

  def _run_data_transfer_test(
      self,
      initiator_params: uwb_ranging_params.UwbRangingParams,
      responder_params: uwb_ranging_params.UwbRangingParams,
      ll_params: Optional[Dict[str, Any]],
      data_transfer_fn: Callable[[int], None],
      negotiation_delay: int = 0,
  ):
    """Helper method to run a data transfer test.

    Args:
      initiator_params: ranging params for initiator.
      responder_params: ranging params for responder.
      ll_params: optional logical link params.
      data_transfer_fn: callback function containing the actual data transfer logic.
      negotiation_delay: delay in seconds after starting ranging.
    """
    session = 0
    self.initiator.open_fira_ranging(
        initiator_params, session, expect_to_succeed=True
    )
    self.responder.open_fira_ranging(
        responder_params, session, expect_to_succeed=True
    )

    # Start ranging
    self.initiator.start_fira_ranging(session)
    self.responder.start_fira_ranging(session)

    if ll_params:
      self.initiator.fira_create_logical_link(session, ll_params)

    # Delay to allow logical link negotiation to complete over the air
    if negotiation_delay > 0:
      time.sleep(negotiation_delay)

    self.initiator.clear_ranging_session_callback_events(session)
    self.responder.clear_ranging_session_callback_events(session)

    try:
      data_transfer_fn(session)
    finally:
      # Stop and close sessions
      self.initiator.stop_ranging(session)
      self.initiator.close_ranging(session)
      self.responder.close_ranging(session)

  def _create_data_transfer_params(
      self,
      link_layer_mode: int,
      ranging_round_usage: int,
      session_type: int,
      ranging_interval_ms: int = 200,
      slots_per_rr: int = 25,
  ) -> Tuple[uwb_ranging_params.UwbRangingParams, uwb_ranging_params.UwbRangingParams]:
    """Creates standard initiator and responder params for data transfer tests.

    Args:
      link_layer_mode: Link layer mode selector.
      ranging_round_usage: Ranging round usage mode.
      session_type: Session type.
      ranging_interval_ms: Ranging interval in ms.

    Returns:
      A tuple containing (initiator_params, responder_params).
    """
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        ranging_round_usage=ranging_round_usage,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        ranging_interval_ms=ranging_interval_ms,
        slots_per_ranging_round=slots_per_rr,
        rframe_config=uwb_ranging_params.FiraParamEnums.RFRAME_CONFIG_SP1,
        link_layer_mode=link_layer_mode,
        session_type=session_type,
        in_band_termination_attempt_count=1,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        ranging_round_usage=ranging_round_usage,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        ranging_interval_ms=ranging_interval_ms,
        slots_per_ranging_round=slots_per_rr,
        rframe_config=uwb_ranging_params.FiraParamEnums.RFRAME_CONFIG_SP1,
        link_layer_mode=link_layer_mode,
        session_type=session_type,
        in_band_termination_attempt_count=1,
    )
    return initiator_params, responder_params

  def _verify_one_to_one_ranging_reconfigured_controlee_params(
      self, initiator: uwb_ranging_decorator.UwbRangingDecorator,
      responder: uwb_ranging_decorator.UwbRangingDecorator,
      initiator_params: uwb_ranging_params.UwbRangingParams,
      responder_params: uwb_ranging_params.UwbRangingParams,
      peer_addr: List[int],
      sub_session_id: Optional[int] = None,
      sub_session_key: Optional[List[int]] = None):
    """Verifies ranging between two uwb devices with reconfigured params.

    Args:
      initiator: The uwb device object.
      responder: The uwb device object.
      initiator_params: The ranging params for initiator.
      responder_params: The ranging params for responder.
      peer_addr: The new address of uwb device.
      sub_session_id: Sub session id for p-sts with individual controlee keys.
      sub_session_key: Sub session key for p-sts with individual controlee keys.
    """
    initiator.open_fira_ranging(initiator_params)
    initiator.start_fira_ranging()

    # change responder addr and verify peer cannot be found
    responder_params.update(device_address=peer_addr)
    if sub_session_id is not None:
      responder_params.update(sub_session_id=sub_session_id)
    if sub_session_key is not None:
      responder_params.update(sub_session_key=sub_session_key)
    responder.open_fira_ranging(responder_params)
    responder.start_fira_ranging()
    try:
      uwb_test_utils.verify_peer_found(initiator, peer_addr)
      asserts.fail("Peer found without reconfiguring initiator.")
    except signals.TestFailure:
      self.initiator.log.info("Peer %s not found as expected", peer_addr)

    # reconfigure initiator with new peer addr and verify peer found
    sub_session_id_list = None
    sub_session_key_list = None
    if sub_session_id is not None:
      sub_session_id_list = [sub_session_id]
    if sub_session_key is not None:
      sub_session_key_list = sub_session_key
    action = uwb_ranging_params.FiraParamEnums.MULTICAST_LIST_UPDATE_ACTION_ADD
    if sub_session_id is not None and sub_session_key is not None:
        action = uwb_ranging_params.FiraParamEnums.P_STS_MULTICAST_LIST_UPDATE_ACTION_ADD_16_BYTE
    reconfigure_params = uwb_ranging_params.UwbRangingReconfigureParams(
        action=action,
        address_list=[peer_addr], sub_session_id_list=sub_session_id_list,
        sub_session_key_list=sub_session_key_list)
    initiator.reconfigure_fira_ranging(reconfigure_params)
    uwb_test_utils.verify_peer_found(initiator, peer_addr)

  def _verify_one_to_one_ranging_add_remove_controlee(
      self, initiator: uwb_ranging_decorator.UwbRangingDecorator,
      responder: uwb_ranging_decorator.UwbRangingDecorator,
      initiator_params: uwb_ranging_params.UwbRangingParams,
      responder_params: uwb_ranging_params.UwbRangingParams,
      peer_addr: List[int],
      sub_session_id: Optional[int] = None,
      sub_session_key: Optional[List[int]] = None):
    """Verifies ranging between two uwb devices with dynamically added controlee.

    Args:
      initiator: The uwb device object.
      responder: The uwb device object.
      initiator_params: The ranging params for initiator.
      responder_params: The ranging params for responder.
      peer_addr: The new address of uwb device.
      sub_session_id: Sub session id for p-sts with individual controlee keys.
      sub_session_key: Sub session key for p-sts with individual controlee keys.
    """
    initiator.open_fira_ranging(initiator_params)
    initiator.start_fira_ranging()

    # change responder addr and verify peer cannot be found
    responder_params.update(device_address=peer_addr)
    if sub_session_id is not None:
      responder_params.update(sub_session_id=sub_session_id)
    if sub_session_key is not None:
      responder_params.update(sub_session_key=sub_session_key)
    responder.open_fira_ranging(responder_params)
    responder.start_fira_ranging()
    try:
      uwb_test_utils.verify_peer_found(initiator, peer_addr)
      asserts.fail("Peer found without reconfiguring initiator.")
    except signals.TestFailure:
      self.initiator.log.info("Peer %s not found as expected", peer_addr)

    # reconfigure initiator with new peer addr and verify peer found
    sub_session_id_list = None
    sub_session_key_list = None
    if sub_session_id is not None:
      sub_session_id_list = [sub_session_id]
    if sub_session_key is not None:
      sub_session_key_list = sub_session_key
    action = uwb_ranging_params.FiraParamEnums.MULTICAST_LIST_UPDATE_ACTION_ADD
    if sub_session_id is not None and sub_session_key is not None:
        action = uwb_ranging_params.FiraParamEnums.P_STS_MULTICAST_LIST_UPDATE_ACTION_ADD_16_BYTE
    controlee_params = uwb_ranging_params.UwbRangingControleeParams(
        action=action,
        address_list=[peer_addr],
        sub_session_id_list=sub_session_id_list,
        sub_session_key_list=sub_session_key_list)
    initiator.add_controlee_fira_ranging(controlee_params)
    uwb_test_utils.verify_peer_found(initiator, peer_addr)
    controlee_params = uwb_ranging_params.UwbRangingControleeParams(
        action=uwb_ranging_params.FiraParamEnums
        .MULTICAST_LIST_UPDATE_ACTION_DELETE,
        address_list=[peer_addr])
    initiator.remove_controlee_fira_ranging(controlee_params)
    try:
      uwb_test_utils.verify_peer_found(initiator, peer_addr)
      asserts.fail("Peer found after removing responder.")
    except signals.TestFailure:
      self.initiator.log.info("Peer %s not found as expected", peer_addr)

  def _verify_stop_initiator_callback(
      self, initiator: uwb_ranging_decorator.UwbRangingDecorator,
      responder: uwb_ranging_decorator.UwbRangingDecorator,
      initiator_params: uwb_ranging_params.UwbRangingParams,
      responder_params: uwb_ranging_params.UwbRangingParams,
      peer_addr: List[int]):
    """Verifies stop callback on initiator.

    Args:
      initiator: uwb device object.
      responder: uwb device object.
      initiator_params: ranging params for initiator.
      responder_params: ranging params for responder.
      peer_addr: address of uwb device.
    """

    # Verify ranging
    self._verify_one_to_one_ranging(initiator, responder, initiator_params,
                                    responder_params, peer_addr)

    # Verify Stopped callbacks
    initiator.stop_ranging()
    responder.verify_callback_received(
        "Stopped", timeout=RESPONDER_STOP_CALLBACK_TIMEOUT)

    # Restart and verify ranging
    initiator.start_fira_ranging()
    responder.start_fira_ranging()
    uwb_test_utils.verify_peer_found(initiator, peer_addr)

  def _verify_stop_responder_callback(
      self, initiator: uwb_ranging_decorator.UwbRangingDecorator,
      responder: uwb_ranging_decorator.UwbRangingDecorator,
      initiator_params: uwb_ranging_params.UwbRangingParams,
      responder_params: uwb_ranging_params.UwbRangingParams,
      peer_addr: List[int]):
    """Verifies stop callback on responder.

    Args:
      initiator: uwb device object.
      responder: uwb device object.
      initiator_params: ranging params for initiator.
      responder_params: ranging params for responder.
      peer_addr: address of uwb device.
    """

    # Verify ranging
    self._verify_one_to_one_ranging(initiator, responder, initiator_params,
                                    responder_params, peer_addr)

    # Verify Stopped callbacks
    responder.stop_ranging()

    # Restart and verify ranging
    responder.start_fira_ranging()
    uwb_test_utils.verify_peer_found(initiator, peer_addr)

  def _is_bg_ranging_supported(
      self, device: uwb_ranging_decorator.UwbRangingDecorator):
    """Checks if device supports bg ranging.

    Args:
      device: uwb device object.
    """
    return device.ad.uwb.getSpecificationInfo()["fira"]["background_ranging_support"]

  def _get_uci_version(
      self, device: uwb_ranging_decorator.UwbRangingDecorator):
    """Gets uci version from device.

    Args:
      device: uwb device object.
    """
    return device.ad.uwb.getSpecificationInfo()["fira"]["uci_version"]

  def _is_aosp_timesync_supported(
      self, device: uwb_ranging_decorator.UwbRangingDecorator):
    """Checks if device supports AOSP timesync.

    Args:
      device: uwb device object.
    """
    spec_info = device.ad.uwb.getSpecificationInfo()
    if "ccc" in spec_info:
        return spec_info["ccc"].get("aosp_timesync_supported", True)
    if "aliro" in spec_info:
        return spec_info["aliro"].get("aosp_timesync_supported", True)
    return False

  def _is_ranging_round_usage_supported(
      self, device: uwb_ranging_decorator.UwbRangingDecorator,
      ranging_round_usage_mask: int):
    """Checks if device supports ranging round usage.

    Args:
      device: uwb device object.
      ranging_round_usage_mask: ranging round usage mask to check.
    """
    spec_info = device.ad.uwb.getSpecificationInfo()
    fira_caps = spec_info.get("fira", {})
    ranging_round_caps = fira_caps.get("ranging_round_capabilities", 0)
    return (
        (ranging_round_caps & ranging_round_usage_mask)
            == ranging_round_usage_mask
    )

  def _is_scheduling_mode_supported(
      self, device: uwb_ranging_decorator.UwbRangingDecorator,
      scheduling_mode_mask: int):
    """Checks if device supports scheduling mode.

    Args:
      device: uwb device object.
      scheduling_mode_mask: scheduling mode mask to check.
    """
    spec_info = device.ad.uwb.getSpecificationInfo()
    fira_caps = spec_info.get("fira", {})
    scheduling_mode_caps = fira_caps.get("scheduling_mode_capabilities", 0)
    return (
        (scheduling_mode_caps & scheduling_mode_mask)
            == scheduling_mode_mask
    )

  def _is_contention_based_ranging_supported(
      self, device: uwb_ranging_decorator.UwbRangingDecorator):
    """Checks if device supports contention based ranging.

    Args:
      device: uwb device object.
    """
    return self._is_scheduling_mode_supported(
        device,
        uwb_ranging_params.FiraParamEnums
            .HAS_CONTENTION_BASED_RANGING_SUPPORT_MASK
    )

  def _is_time_scheduled_ranging_supported(
      self, device: uwb_ranging_decorator.UwbRangingDecorator):
    """Checks if device supports time scheduled ranging.

    Args:
      device: uwb device object.
    """
    return self._is_scheduling_mode_supported(
        device,
        uwb_ranging_params.FiraParamEnums
            .HAS_TIME_SCHEDULED_RANGING_SUPPORT_MASK,
    )

  def _is_hybrid_scheduled_ranging_supported(
      self, device: uwb_ranging_decorator.UwbRangingDecorator):
    """Checks if device supports hybrid scheduled ranging.

    Args:
      device: uwb device object.
    """
    return self._is_scheduling_mode_supported(
        device,
        uwb_ranging_params.FiraParamEnums
            .HAS_HYBRID_SCHEDULED_RANGING_SUPPORT_MASK,
    )

  def _is_4ab_supported(self, device: uwb_ranging_decorator.UwbRangingDecorator) -> bool:
    """Checks if device supports 15.4ab ranging.

    Args:
      device: uwb device object.
    """
    spec_info = device.ad.uwb.getSpecificationInfo()
    fira_caps = spec_info.get("fira", {})
    return fira_caps.get("4ab_nb_mms_supported", False)

  def _is_4ab_ranging_mode_supported(
      self, device: uwb_ranging_decorator.UwbRangingDecorator, ranging_mode: int
  ) -> bool:
    """Checks if device supports 15.4ab ranging mode.

    Args:
      device: uwb device object.
      ranging_mode: ranging mode to check.
    """
    spec_info = device.ad.uwb.getSpecificationInfo()
    fira_caps = spec_info.get("fira", {})
    supported_modes = fira_caps.get("supported_4abNbMms_ranging_modes", [])
    return ranging_mode in supported_modes

  def _verify_one_to_one_ranging_airplane_mode_toggle(
      self, initiator: uwb_ranging_decorator.UwbRangingDecorator,
      responder: uwb_ranging_decorator.UwbRangingDecorator,
      initiator_params: uwb_ranging_params.UwbRangingParams,
      responder_params: uwb_ranging_params.UwbRangingParams,
      peer_addr: List[int]):
    """Verifies ranging with airplane mode toggle.

    Args:
      initiator: uwb device object.
      responder: uwb device object.
      initiator_params: ranging params for initiator.
      responder_params: ranging params for responder.
      peer_addr: address of uwb device.

    """

    # Verify ranging before APM toggle
    self._verify_one_to_one_ranging(initiator, responder, initiator_params,
                                    responder_params, peer_addr)

    # Enable APM on initiator and verify callbacks
    initiator.clear_ranging_session_callback_events()
    responder.clear_ranging_session_callback_events()
    callback = "uwb_state_%s" % random.randint(1, 100)
    handler = initiator.ad.uwb.registerUwbAdapterStateCallback(callback)
    uwb_test_utils.set_airplane_mode(initiator.ad, True)
    uwb_test_utils.verify_uwb_state_callback(initiator.ad, "Disabled", handler)
    initiator.verify_callback_received("Closed")
    responder.verify_callback_received(
        "Stopped", timeout=RESPONDER_STOP_CALLBACK_TIMEOUT)

    # Disable APM, restart and verify ranging
    handler.getAll("UwbAdapterStateCallback")
    uwb_test_utils.set_airplane_mode(initiator.ad, False)
    uwb_test_utils.verify_uwb_state_callback(initiator.ad, "Inactive", handler)
    initiator.ad.uwb.unregisterUwbAdapterStateCallback(callback)
    initiator.open_fira_ranging(initiator_params)
    initiator.start_fira_ranging()
    responder.start_fira_ranging()
    uwb_test_utils.verify_peer_found(initiator, peer_addr)

    # Enable APM on responder and verify callbacks
    responder.clear_ranging_session_callback_events()
    callback = "uwb_state_%s" % random.randint(1, 100)
    handler = responder.ad.uwb.registerUwbAdapterStateCallback(callback)
    uwb_test_utils.set_airplane_mode(responder.ad, True)
    uwb_test_utils.verify_uwb_state_callback(responder.ad, "Disabled", handler)
    responder.verify_callback_received("Closed")

    # Disable APM, restart and verify ranging
    handler.getAll("UwbAdapterStateCallback")
    uwb_test_utils.set_airplane_mode(responder.ad, False)
    uwb_test_utils.verify_uwb_state_callback(responder.ad, "Inactive", handler)
    responder.ad.uwb.unregisterUwbAdapterStateCallback(callback)
    responder.open_fira_ranging(responder_params)
    responder.start_fira_ranging()
    uwb_test_utils.verify_peer_found(initiator, peer_addr)

  def _verify_one_to_one_ranging_reconfigure_ranging_interval(
      self, initiator: uwb_ranging_decorator.UwbRangingDecorator,
      block_stride_length: int, peer_addr: List[int]):
    """Verifies ranging with reconfigured ranging interval.

    Args:
      initiator: The uwb device object.
      block_stride_length: The new block stride length to reconfigure.
      peer_addr: address of the responder.
    """
    initiator.log.info("Reconfigure block stride length to: %s" %
                       block_stride_length)
    reconfigure_params = uwb_ranging_params.UwbRangingReconfigureParams(
        block_stride_length=block_stride_length)
    initiator.reconfigure_fira_ranging(reconfigure_params)
    uwb_test_utils.verify_peer_found(initiator, peer_addr, 0, 10)

  def _verify_add_controlee_when_opened_ranging_with_no_controlee(
        self, initiator: uwb_ranging_decorator.UwbRangingDecorator,
        responder: uwb_ranging_decorator.UwbRangingDecorator,
        initiator_params: uwb_ranging_params.UwbRangingParams,
        responder_params: uwb_ranging_params.UwbRangingParams,
        peer_addr: List[int],
        sub_session_id: Optional[int] = None,
        sub_session_key: Optional[List[int]] = None):
    """Verifies ranging between two uwb devices with dynamically added controlee.

    Args:
      initiator: The uwb device object.
      responder: The uwb device object.
      initiator_params: The ranging params for initiator.
      responder_params: The ranging params for responder.
      peer_addr: The new address of uwb device.
      sub_session_id: Sub session id for p-sts with individual controlee keys.
      sub_session_key: Sub session key for p-sts with individual controlee keys.
    """
    initiator.open_fira_ranging(initiator_params)

    if sub_session_id is not None:
        initiator_params.update(sub_session_id=sub_session_id)
        responder_params.update(sub_session_id=sub_session_id)
    if sub_session_key is not None:
        initiator_params.update(sub_session_key=sub_session_key)
        responder_params.update(sub_session_key=sub_session_key)
    responder.open_fira_ranging(responder_params)
    responder.start_fira_ranging()

    # reconfigure initiator with new peer addr and verify peer found
    sub_session_id_list = None
    sub_session_key_list = None
    if sub_session_id is not None:
        sub_session_id_list = [sub_session_id]
    if sub_session_key is not None:
        sub_session_key_list = sub_session_key
    action = uwb_ranging_params.FiraParamEnums.MULTICAST_LIST_UPDATE_ACTION_ADD
    if sub_session_id is not None and sub_session_key is not None:
        action = uwb_ranging_params.FiraParamEnums.P_STS_MULTICAST_LIST_UPDATE_ACTION_ADD_16_BYTE
    controlee_params = uwb_ranging_params.UwbRangingControleeParams(
        action=action,
        address_list=[peer_addr],
        sub_session_id_list=sub_session_id_list,
        sub_session_key_list=sub_session_key_list)
    initiator.add_controlee_fira_ranging(controlee_params)

    initiator.start_fira_ranging()
    uwb_test_utils.verify_peer_found(initiator, peer_addr)

  @staticmethod
  def _reset_snippet_fg_bg_state(
      device: uwb_ranging_decorator.UwbRangingDecorator,
  ):
    """Resets snippet app foreground/background state.

    Args:
      device: The uwb device object.
    """
    device.ad.adb.shell(
        ["cmd", "uwb", "simulate-app-state-change", "com.google.snippet.uwb"]
    )

  @staticmethod
  def _move_snippet_to_bg(device: uwb_ranging_decorator.UwbRangingDecorator):
    """Simulates moving snippet app to background.

    Args:
      device: The uwb device object.
    """
    device.ad.adb.shell([
        "cmd",
        "uwb",
        "simulate-app-state-change",
        "com.google.snippet.uwb",
        "background",
    ])

  @staticmethod
  def _move_snippet_to_fg(device: uwb_ranging_decorator.UwbRangingDecorator):
    """Simulates moving snippet app to foreground.

    Args:
      device: The uwb device object.
    """
    device.ad.adb.shell([
        "cmd",
        "uwb",
        "simulate-app-state-change",
        "com.google.snippet.uwb",
        "foreground",
    ])

  ### Test Cases ###

  @ApiTest(apis=[
      'android.content.AttributionSource#checkCallingUid',
      'android.os.Parcel#readPersistableBundle(java.lang.ClassLoader)',
      'android.os.Parcel#writeBlob(byte[])',
      'android.app.AlarmManager#setInexactRepeating(int, long, long, android.app.PendingIntent)',
      'java.util#copyOf(byte[], int)',
      'java.util#copyOfRange(byte[], int, int)',
      'android.uwb.RangingSession.Callback#onControleeRoleChanged(int)',
  ])
  def test_ranging_device_tracker_profile_default(self):
    """Verifies ranging with device tracker profile default values."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_device_tracker_profile_p_sts_default(self):
    """Verifies ranging with device tracker profile default values."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
        sts_config=uwb_ranging_params.FiraParamEnums.STS_CONFIG_PROVISIONED,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
        sts_config=uwb_ranging_params.FiraParamEnums.STS_CONFIG_PROVISIONED,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_nearby_share_profile_default(self):
    """Verifies ranging for device nearby share with default profile."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_nearby_share_profile_p_sts_default(self):
    """Verifies ranging for device nearby share with default profile."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
        sts_config=uwb_ranging_params.FiraParamEnums.STS_CONFIG_PROVISIONED,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
        sts_config=uwb_ranging_params.FiraParamEnums.STS_CONFIG_PROVISIONED,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_nearby_share_profile_reconfigure_controlee(self):
    """Verifies ranging for device nearby share with default profile."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging_reconfigured_controlee_params(
        self.initiator, self.responder, initiator_params, responder_params,
        self.new_responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_nearby_share_profile_p_sts_add_controlee(self):
    """Verifies ranging for device nearby share with default profile."""
    asserts.skip_if(
        self._get_uci_version(self.initiator) & 0xFF < 2
        or self._get_uci_version(self.responder) & 0xFF < 2,
        f"Provisioned STS individual key case is not supported",
    )
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
        sts_config=uwb_ranging_params.FiraParamEnums
        .STS_CONFIG_PROVISIONED_FOR_CONTROLEE_INDIVIDUAL_KEY,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
        sts_config=uwb_ranging_params.FiraParamEnums
        .STS_CONFIG_PROVISIONED_FOR_CONTROLEE_INDIVIDUAL_KEY,
    )
    self._verify_add_controlee_when_opened_ranging_with_no_controlee(
        self.initiator, self.responder, initiator_params, responder_params,
        self.responder_addr, self.p_sts_sub_session_id,
        self.p_sts_sub_session_key)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_nearby_share_profile_add_remove_controlee(self):
    """Verifies ranging for device nearby share with default profile."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
        rangingErrorStreakTimeoutMs=20000,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
        rangingErrorStreakTimeoutMs=20000,
    )
    self._verify_one_to_one_ranging_add_remove_controlee(
        self.initiator, self.responder, initiator_params, responder_params,
        self.new_responder_addr)
    # Verify session is stopped on the responder because removal of controlee from controller
    # should result in the controlee automatically stopping.
    try:
        self.responder.verify_callback_received("Stopped", timeout=60 * 1)
    except TimeoutError:
        asserts.fail(
            "Should receive ranging stop when the controlee is removed from session"
        )
    self.initiator.stop_ranging()

  def test_open_ranging_with_same_session_id_nearby_share(self):
    """Verifies ranging for device nearby share with same session id."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.close_ranging()
    self.initiator.close_ranging()
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_open_ranging_with_same_session_id_device_tracker(self):
    """Verifies ranging with device tracker profile with same session id."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.close_ranging()
    self.initiator.close_ranging()
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_nearby_share_reconfigure_ranging_interval(self):
    """Verifies ranging with default Fira parameters."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self._verify_one_to_one_ranging_reconfigure_ranging_interval(
        self.initiator, self.block_stride_length, self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_device_tracker_profile_reconfigure_ranging_interval(self):
    """Verifies ranging with device tracker profile default values."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self._verify_one_to_one_ranging_reconfigure_ranging_interval(
        self.initiator, self.block_stride_length, self.responder_addr)
    self.responder.stop_ranging(0, 10)
    self.initiator.stop_ranging(0, 10)

  def test_ranging_nearby_share_profile_reconfigure_ranging_interval(self):
    """Verifies ranging for device nearby share with default profile."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self._verify_one_to_one_ranging_reconfigure_ranging_interval(
        self.initiator, self.block_stride_length, self.responder_addr)
    self.responder.stop_ranging(0, 10)
    self.initiator.stop_ranging(0, 10)

  def test_ranging_device_tracker_profile_ch9_pr12(self):
    """Verifies ranging with device tracker for channel 9 and preamble 12."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        preamble=uwb_ranging_params.FiraParamEnums.UWB_PREAMBLE_CODE_INDEX_12,
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        preamble=uwb_ranging_params.FiraParamEnums.UWB_PREAMBLE_CODE_INDEX_12,
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_device_tracker_profile_ch5_pr11(self):
    """Verifies ranging with device tracker for channel 5 and preamble 11."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        channel=uwb_ranging_params.FiraParamEnums.UWB_CHANNEL_5,
        preamble=uwb_ranging_params.FiraParamEnums.UWB_PREAMBLE_CODE_INDEX_11,
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        channel=uwb_ranging_params.FiraParamEnums.UWB_CHANNEL_5,
        preamble=uwb_ranging_params.FiraParamEnums.UWB_PREAMBLE_CODE_INDEX_11,
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_device_tracker_profile_ch9_pr11(self):
    """Verifies device tracking profile with channel 9 and preamble 11."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        preamble=uwb_ranging_params.FiraParamEnums.UWB_PREAMBLE_CODE_INDEX_11,
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        preamble=uwb_ranging_params.FiraParamEnums.UWB_PREAMBLE_CODE_INDEX_11,
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_device_tracker_profile_ch5_pr10(self):
    """Verifies device tracking profile with channel 5 and preamble 10."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        channel=uwb_ranging_params.FiraParamEnums.UWB_CHANNEL_5,
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        channel=uwb_ranging_params.FiraParamEnums.UWB_CHANNEL_5,
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_device_tracker_profile_ch9_pr9(self):
    """Verifies ranging with device tracker for channel 9 and preamble 9."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        channel=uwb_ranging_params.FiraParamEnums.UWB_CHANNEL_9,
        preamble=uwb_ranging_params.FiraParamEnums.UWB_PREAMBLE_CODE_INDEX_9,
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        channel=uwb_ranging_params.FiraParamEnums.UWB_CHANNEL_9,
        preamble=uwb_ranging_params.FiraParamEnums.UWB_PREAMBLE_CODE_INDEX_9,
        multi_node_mode=uwb_ranging_params
        .FiraParamEnums.MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_device_tracker_profile_ch5_pr9(self):
    """Verifies ranging with device tracker for channel 5 and preamble 9."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        channel=uwb_ranging_params.FiraParamEnums.UWB_CHANNEL_5,
        preamble=uwb_ranging_params.FiraParamEnums.UWB_PREAMBLE_CODE_INDEX_9,
        multi_node_mode=uwb_ranging_params
        .FiraParamEnums.MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        channel=uwb_ranging_params.FiraParamEnums.UWB_CHANNEL_5,
        preamble=uwb_ranging_params.FiraParamEnums.UWB_PREAMBLE_CODE_INDEX_9,
        multi_node_mode=uwb_ranging_params
        .FiraParamEnums.MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_device_tracker_profile_ch5_pr12(self):
    """Verifies ranging with device tracker for channel 5 and preamble 12."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        channel=uwb_ranging_params.FiraParamEnums.UWB_CHANNEL_5,
        preamble=uwb_ranging_params.FiraParamEnums.UWB_PREAMBLE_CODE_INDEX_12,
        multi_node_mode=uwb_ranging_params
        .FiraParamEnums.MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        channel=uwb_ranging_params.FiraParamEnums.UWB_CHANNEL_5,
        preamble=uwb_ranging_params.FiraParamEnums.UWB_PREAMBLE_CODE_INDEX_12,
        multi_node_mode=uwb_ranging_params
        .FiraParamEnums.MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_device_tracker_profile_no_aoa_report(self):
    """Verifies ranging with device tracker profile with no aoa report."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        aoa_result_request=uwb_ranging_params.FiraParamEnums
        .AOA_RESULT_REQUEST_MODE_NO_AOA_REPORT,
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        aoa_result_request=uwb_ranging_params.FiraParamEnums
        .AOA_RESULT_REQUEST_MODE_NO_AOA_REPORT,
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    try:
      self.initiator.get_aoa_azimuth_measurement(self.responder_addr)
      asserts.fail("Received AoA measurement.")
    except ValueError:
      pass
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_nearby_share_profile_hopping_mode_disabled(self):
    """Verifies ranging with nearby share profile with hopping mode disabled."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        ranging_interval_ms=200,
        hopping_mode=uwb_ranging_params.FiraParamEnums.HOPPING_MODE_DISABLE,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        ranging_interval_ms=200,
        hopping_mode=uwb_ranging_params.FiraParamEnums.HOPPING_MODE_DISABLE,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_rr_ss_twr_deferred_default_params(self):
    """Verifies ranging with default Fira parameters and Ranging Round 1."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        ranging_round_usage=uwb_ranging_params.FiraParamEnums
        .RANGING_ROUND_USAGE_SS_TWR_DEFERRED_MODE,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        ranging_round_usage=uwb_ranging_params.FiraParamEnums
        .RANGING_ROUND_USAGE_SS_TWR_DEFERRED_MODE,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_rr_ss_twr_deferred_device_tracker_profile(self):
    """Verifies ranging with device tracker profile and ranging round 1."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
        ranging_round_usage=uwb_ranging_params.FiraParamEnums
        .RANGING_ROUND_USAGE_SS_TWR_DEFERRED_MODE,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
        ranging_round_usage=uwb_ranging_params.FiraParamEnums
        .RANGING_ROUND_USAGE_SS_TWR_DEFERRED_MODE,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_rr_ss_twr_deferred_nearby_share_profile(self):
    """Verifies ranging for nearby share profile and ranging round 1."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
        ranging_round_usage=uwb_ranging_params.FiraParamEnums
        .RANGING_ROUND_USAGE_SS_TWR_DEFERRED_MODE,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
        ranging_round_usage=uwb_ranging_params.FiraParamEnums
        .RANGING_ROUND_USAGE_SS_TWR_DEFERRED_MODE,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_stop_initiator_ranging_device_tracker_profile(self):
    """Verifies initiator stop ranging callbacks with device tracker profile."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    self._verify_stop_initiator_callback(
        self.initiator, self.responder, initiator_params, responder_params,
        self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_stop_initiator_ranging_nearby_share_profile(self):
    """Verifies initiator stop ranging callbacks for nearby share profile."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    self._verify_stop_initiator_callback(
        self.initiator, self.responder, initiator_params, responder_params,
        self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_stop_responder_ranging_device_tracker_profile(self):
    """Verifies responder stop ranging callbacks with device tracker profile."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    self._verify_stop_responder_callback(
        self.initiator, self.responder, initiator_params, responder_params,
        self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_stop_responder_ranging_nearby_share_profile(self):
    """Verifies responder stop ranging callbacks for nearby share profile."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    self._verify_stop_responder_callback(
        self.initiator, self.responder, initiator_params, responder_params,
        self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_device_tracker_profile_with_airplane_mode_toggle(self):
    """Verifies ranging with device tracker profile and airplane mode toggle."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging_airplane_mode_toggle(
        self.initiator, self.responder, initiator_params, responder_params,
        self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_nearby_share_profile_with_airplane_mode_toggle(self):
    """Verifies ranging for nearby share profile and APM toggle."""
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging_airplane_mode_toggle(
        self.initiator, self.responder, initiator_params, responder_params,
        self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_nearby_share_profile_move_to_bg_and_fg(self):
    """Verifies ranging with app moving background and foreground.

    Steps:
      1. Verifies ranging with default Fira parameters.
      2. Move app to background.
      3. Ensures the app does not receive range data notifications
      4. Move app to foreground.
      5. Ensures the app starts receiving range data notifications
    """
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(
        self.initiator,
        self.responder,
        initiator_params,
        responder_params,
        self.responder_addr,
    )

    self._move_snippet_to_bg(self.initiator)
    time.sleep(0.75)
    self.initiator.clear_ranging_session_callback_events()
    try:
      self.initiator.verify_callback_received("ReportReceived")
      asserts.fail(
          "Should not receive ranging reports when the app is in background"
      )
    except TimeoutError:
      # Expect to get a timeout error
      self.initiator.log.info("Did not get any ranging reports as expected")

    self._move_snippet_to_fg(self.initiator)
    self.initiator.clear_ranging_session_callback_events()
    try:
      self.initiator.verify_callback_received("ReportReceived")
    except TimeoutError:
      asserts.fail(
          "Should receive ranging reports when the app is in foreground"
      )
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_nearby_share_profile_move_to_bg_and_fg_with_range_data_ntf_disabled(self):
    """Verifies ranging with app moving background and foreground when range data ntf is disabled.

    Steps:
      1. Verifies ranging with default Fira parameters and range data ntf disabled.
      2. Ensures the app does not receive range data notifications
      3. Move app to background.
      4. Ensures the app does not receive range data notifications
      5. Move app to foreground.
      6. Ensures the app does not receive range data notifications
    """
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
        range_data_ntf_config=uwb_ranging_params.FiraParamEnums.RANGE_DATA_NTF_CONFIG_DISABLE,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(
        self.initiator,
        self.responder,
        initiator_params,
        responder_params,
        self.initiator_addr,
        verify_on_initiator=False,
    )

    self._move_snippet_to_bg(self.initiator)
    time.sleep(0.75)
    self.initiator.clear_ranging_session_callback_events()
    try:
      self.initiator.verify_callback_received("ReportReceived")
      asserts.fail(
          "Should not receive ranging reports when the app is in background"
      )
    except TimeoutError:
      # Expect to get a timeout error
      self.initiator.log.info("Did not get any ranging reports as expected")

    self._move_snippet_to_fg(self.initiator)
    time.sleep(0.75)
    self.initiator.clear_ranging_session_callback_events()
    try:
      self.initiator.verify_callback_received("ReportReceived")
      asserts.fail(
          "Should not receive ranging reports when the app is in background"
      )
    except TimeoutError:
      # Expect to get a timeout error
      self.initiator.log.info("Did not get any ranging reports as expected")

    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_nearby_share_profile_verify_app_in_bg_stops_session(self):
    """Verifies stop session callback with app staying in the background.

    Steps:
      1. Verifies ranging with default Fira parameters.
      2. Move app to background.
      3. Ensures the app does not receive range data notifications
      4. Remain in background.
      5. Ensures the session is stopped within 4 mins.
    """
    asserts.skip_if(
        self._is_bg_ranging_supported(self.initiator),
        f"Bg ranging is supported on {self.initiator}",
    )
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(
        self.initiator,
        self.responder,
        initiator_params,
        responder_params,
        self.responder_addr,
    )

    self._move_snippet_to_bg(self.initiator)
    time.sleep(0.75)
    self.initiator.clear_ranging_session_callback_events()
    try:
      self.initiator.verify_callback_received("ReportReceived")
      asserts.fail(
          "Should not receive ranging reports when the app is in background"
      )
    except TimeoutError:
      # Expect to get a timeout error
      self.initiator.log.info("Did not get any ranging reports as expected")

    # Verify session is stopped in the next 4 minutes.
    try:
      self.initiator.verify_callback_received("Stopped", timeout=60 * 4)
    except TimeoutError:
      asserts.fail(
          "Should receive ranging stop when the app is in background"
      )

  def test_ranging_nearby_share_profile_bg_fails(self):
    """Verifies opening a ranging session fails if app is in background.

    Steps:
      1. Move app to background.
      2. Ensures the app cannot open session.
    """
    asserts.skip_if(
        self._is_bg_ranging_supported(self.initiator),
        f"Bg ranging is supported on {self.initiator}",
    )
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    self._move_snippet_to_bg(self.initiator)
    self.initiator.open_fira_ranging(initiator_params, expect_to_succeed=False)

  def test_ranging_nearby_share_profile_no_valid_reports_stops_session(self):
    """Verifies ranging reports not received if peer not available.

    Steps:
      1. Verifies ranging with default Fira parameters.
      2. Reboot the responder to terminate session and cause report errors.
      3. Ensures the session is stopped within 2 mins.
    """
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        ranging_interval_ms=200,
        slots_per_ranging_round=20,
        in_band_termination_attempt_count=3,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)

    # Reboot responder and ensure peer is no longer seen in ranging reports
    def reboot_responder():
      self.responder.ad.reboot()
      self.responder.clear_all_ranging_sessions()
      uwb_test_utils.request_hw_enable_if_required(self.responder.ad)
      uwb_test_utils.initialize_uwb_country_code_if_not_set(self.responder.ad)

    # create a thread to reboot the responder and not block the main test.
    thread = threading.Thread(target=reboot_responder)
    thread.start()

    time.sleep(0.75)
    self.initiator.clear_ranging_session_callback_events()
    try:
      uwb_test_utils.verify_peer_found(self.initiator, self.responder_addr)
      asserts.fail("Peer found even though it was rebooted.")
    except signals.TestFailure:
      self.initiator.log.info("Peer %s not found as expected",
                              self.responder_addr)

    # Wait for 2 mins to stop the session.
    try:
      self.initiator.verify_callback_received("Stopped", timeout=60*2)
    except TimeoutError:
       asserts.fail(
           "Should receive ranging stop when peer is no longer present")

    # Ensure the responder is back after reboot.
    thread.join()

  @ApiTest(apis=[
      'android.uwb.RangingSession#createLogicalLink(android.uwb.LogicalLinkCreationParams)',
      'android.uwb.LogicalLinkCreationParams.Builder(int, android.uwb.UwbAddress)',
      'android.uwb.RangingSession#getLogicalLinkCreationParams(int)',
      'android.uwb.RangingSession#queryLogicalLinkMaxDataSizeBytes(int)',
      'android.uwb.RangingSession#closeLogicalLink(int)',
      'android.uwb.LogicalLinkCreationParams#getLogicalLinkClassLength()',
      'android.uwb.LogicalLinkCreationParams#getMaxSduSizeValue()',
      'android.uwb.LogicalLinkCreationParams#getLinkLayerModeSelector()',
      'android.uwb.RangingSession#createLogicalLink(android.uwb.LogicalLinkCreationParams)',
      'android.uwb.LogicalLinkCreationParams.Builder#setLogicalLinkClassLength(int)',
      'android.uwb.LogicalLinkConnectionRequest.Builder#LogicalLinkConnectionRequest.Builder(int, int, android.uwb.UwbAddress)',
      'android.uwb.LogicalLinkConnectionRequest.Builder#build()',
      'android.uwb.LogicalLinkConnectionRequest.Builder#setMaxSduSizeLength(int)',
      'android.uwb.LogicalLinkConnectionRequest.Builder#setMaxSduSizeValue(int)',
      'android.uwb.LogicalLinkConnectionRequest#getSourceAddress()',
      'android.uwb.LogicalLinkCreationParams#getDestinationAddress()',
      'android.uwb.LogicalLinkConnectionRequest#getConnectId()',
      'android.uwb.LogicalLinkConnectionRequest#getLinkLayerModeSelector()',
      'android.uwb.LogicalLinkConnectionParams.Builder#setReceiveWindowSize(int)',
      'android.uwb.LogicalLinkConnectionParams.Builder#setRepeatCountMax(int)',
      'android.uwb.LogicalLinkConnectionParams.Builder#setSourcePort(int)',
      'android.uwb.LogicalLinkConnectionParams.Builder#setMaxLinkLayerSduSize(int)',
      'android.uwb.LogicalLinkConnectionParams.Builder#setMaxTransceiveSduSize(int)',
      'android.uwb.LogicalLinkConnectionParams.Builder#setTransmitWindowSize(int)',
      'android.uwb.LogicalLinkConnectionParams.Builder#setDestinationPort(int)',
      'android.uwb.LogicalLinkConnectionParams.Builder#build()',
      'android.uwb.LogicalLinkConnectionParams.Builder#setLinkTimeout(int)',
      'android.uwb.LogicalLinkConnectionParams.Builder#setMaxLinkLayerPduSize(int)',
      'android.uwb.LogicalLinkConnectionParams.Builder#LogicalLinkConnectionParams.Builder(int, int)',
      'android.uwb.LogicalLinkConnectionParams#hasTransmitWindowSize()',
      'android.uwb.LogicalLinkConnectionParams#hasSourcePort()',
      'android.uwb.LogicalLinkConnectionParams#hasRepeatCountMax()',
      'android.uwb.LogicalLinkConnectionParams#hasDestinationPort()',
      'android.uwb.LogicalLinkConnectionParams#hasMaxLinkLayerSduSize()',
      'android.uwb.LogicalLinkConnectionParams#getDestinationPort()',
      'android.uwb.LogicalLinkConnectionParams#getLinkTimeout()',
      'android.uwb.LogicalLinkConnectionParams#getReceiveWindowSize()',
      'android.uwb.LogicalLinkConnectionParams#getSourcePort()',
      'android.uwb.LogicalLinkConnectionParams#getMaxLinkLayerSduSize()',
      'android.uwb.LogicalLinkConnectionParams#hasReceiveWindowSize()',
      'android.uwb.LogicalLinkConnectionParams#hasLinkTimeout()',
      'android.uwb.LogicalLinkConnectionParams#getRepeatCountMax()',
      'android.uwb.LogicalLinkConnectionParams#hasMaxLinkLayerPduSize()',
      'android.uwb.LogicalLinkConnectionParams#getStatus()',
      'android.uwb.LogicalLinkConnectionParams#getTransmitWindowSize()',
      'android.uwb.LogicalLinkConnectionParams#getMaxLinkLayerPduSize()',
  ])
  def test_logical_link_mode_connection_less_data_transfer_session(self):
    """Verifies data transmission over logical link mode in a FiRa 3.0+ session."""

    asserts.skip_if(
        not self.initiator.ad.uwb.getSpecificationInfo()["fira"]["logical_link_support"]
        or not self.responder.ad.uwb.getSpecificationInfo()["fira"]["logical_link_support"],
        "Logical link mode data transfer is not supported on one or both devices."
    )

    self.initiator.log.info("Starting logical link data transfer test")
    self.responder.log.info("Starting logical link data transfer test")

    # Configure ranging parameters for initiator and responder
    initiator_params, responder_params = self._create_data_transfer_params(
        link_layer_mode=uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_LOGICAL_LINK,
        ranging_round_usage=uwb_ranging_params.FiraParamEnums.RANGING_ROUND_USAGE_DS_TWR_DEFERRED_MODE,
        session_type=uwb_ranging_params.FiraParamEnums.SESSION_TYPE_RANGING_AND_IN_BAND_DATA,
    )

    # Logical link creation
    paramsV_1_0 = {
      "linkLayerMode": uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_CONNECTION_LESS_NON_SECURE,
      "destinationAddress": self.responder_addr,
      "logicalLinkClassLength": 0
    }

    paramsV_1_1 = {
      "linkLayerMode": uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_CONNECTION_LESS_NON_SECURE,
      "destinationAddress": self.responder_addr,
      "logicalLinkClassLength": 1,
      "maxSduTransmitSize": uwb_ranging_params.FiraParamEnums.SDU_SIZE_64_BYTES,
      "maxSduReceiveSize": uwb_ranging_params.FiraParamEnums.SDU_SIZE_128_BYTES
    }

    llVersion = self.initiator.ad.uwb.getSpecificationInfo()["fira"]["fira_logical_link_version"]

    major, minor = [int(v) for v in llVersion.split(".")]

    if minor >= 1:
      ll_params = paramsV_1_1
    else:
      ll_params = paramsV_1_0

    def data_transfer_logic(session):
      # Logical link param checks
      if not self.initiator.fira_get_logical_link_params(session):
          asserts.fail("Initiator: Failed to get logical link parameters for session %s", session)

      # Query max data size
      max_data_size = self.initiator.fira_query_logical_link_max_data_size(session)
      if max_data_size <= 0:
          asserts.fail("Initiator: Failed to query logical link max data size for session %s",
                       session)

      data = [0x11, 0x22]
      if not self.initiator.fira_send_logical_link_data(session, self.responder_addr, data):
          asserts.fail("Initiator: Failed to send logical link data for session %s: %s",
                       session, data)

      self.initiator.verify_callback_received("DataSent", session)
      self.responder.verify_callback_received("DataReceived", session, timeout=10)

      if not self.responder.fira_verify_logical_link_data(session, data):
          asserts.fail("Responder: Received data doesn't match expected data for session %s\n"
                       ":expected %s", session, data)

      if not self.responder.fira_get_logical_link_params(session):
          asserts.fail("Responder: Failed to get logical link parameters for session %s", session)
      data = [0x44, 0x88]
      if not self.responder.fira_send_logical_link_data(session, self.initiator_addr, data):
          asserts.fail("Responder: Failed to send logical link data for session %s: %s",
                       session, data)

      self.responder.verify_callback_received("DataSent", session)
      self.initiator.verify_callback_received("DataReceived", session, timeout=10)

      if not self.initiator.fira_verify_logical_link_data(session, data):
          asserts.fail("Initiator: Received data doesn't match expected data for session %s\n"
                       ":expected %s", session, data)

      max_data_size = self.responder.fira_query_logical_link_max_data_size(session)
      if max_data_size <= 0:
          asserts.fail("Responder: Failed to query logical link max data size for session %s",
                       session)

    self._run_data_transfer_test(
        initiator_params, responder_params, ll_params, data_transfer_logic
    )
    self.initiator.log.info("Logical link data transfer test completed successfully")
    self.responder.log.info("Logical link data transfer test completed successfully")

  def test_data_bandwidth(self):
    """Measures and calculates bandwidth of UWB logical link data transfer."""

    self.initiator.log.info("Starting logical link bandwidth test")
    self.responder.log.info("Starting logical link bandwidth test")

    # Scenario 1: Logical Link connection oriented (Dedicated)
    link_layer = uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_LOGICAL_LINK
    ranging_round = uwb_ranging_params.FiraParamEnums.RANGING_ROUND_USAGE_DATA_TRANSFER_MODE
    session_t = uwb_ranging_params.FiraParamEnums.SESSION_TYPE_DATA_TRANSFER
    ranging_interval = 50
    link_layer_mode = uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_CONNECTION_ORIENTED_SECURE

    # Scenario 2: Logical Link connection less (Dedicated)
    #link_layer = uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_LOGICAL_LINK
    #ranging_round = uwb_ranging_params.FiraParamEnums.RANGING_ROUND_USAGE_DATA_TRANSFER_MODE
    #session_t = uwb_ranging_params.FiraParamEnums.SESSION_TYPE_DATA_TRANSFER
    #ranging_interval = 50
    #link_layer_mode = uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_CONNECTION_LESS_NON_SECURE

    # Scenario 3: Logical Link connection less(In-band)
    # link_layer = uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_LOGICAL_LINK
    # ranging_round = uwb_ranging_params.FiraParamEnums.RANGING_ROUND_USAGE_DS_TWR_DEFERRED_MODE
    # session_t = uwb_ranging_params.FiraParamEnums.SESSION_TYPE_RANGING_AND_IN_BAND_DATA
    # ranging_interval = 96
    #link_layer_mode = uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_CONNECTION_LESS_NON_SECURE

    # Scenario 4: Bypass (Dedicated)
    # link_layer = uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_BYPASS
    # ranging_round = uwb_ranging_params.FiraParamEnums.RANGING_ROUND_USAGE_DATA_TRANSFER_MODE
    # session_t = uwb_ranging_params.FiraParamEnums.SESSION_TYPE_DATA_TRANSFER
    # ranging_interval = 50

    # Scenario 5: Bypass (In-band)
    # link_layer = uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_BYPASS
    # ranging_round = uwb_ranging_params.FiraParamEnums.RANGING_ROUND_USAGE_DS_TWR_DEFERRED_MODE
    # session_t = uwb_ranging_params.FiraParamEnums.SESSION_TYPE_RANGING_AND_IN_BAND_DATA
    # ranging_interval = 96

    initiator_params, responder_params = self._create_data_transfer_params(
        link_layer_mode=link_layer,
        ranging_round_usage=ranging_round,
        session_type=session_t,
        ranging_interval_ms=ranging_interval,
        slots_per_rr=25,
    )

    # Create logical link configuration
    llVersion = self.initiator.ad.uwb.getSpecificationInfo()["fira"][
        "fira_logical_link_version"
    ]
    ll_params = None
    if link_layer == uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_LOGICAL_LINK:
      major, minor = [int(v) for v in llVersion.split(".")]
      if minor >= 1:
        ll_params = {
            "linkLayerMode": link_layer_mode,
            "destinationAddress": self.responder_addr,
            "logicalLinkClassLength": 1,
            "maxSduTransmitSize": uwb_ranging_params.FiraParamEnums.SDU_SIZE_256_BYTES,
            "maxSduReceiveSize": uwb_ranging_params.FiraParamEnums.SDU_SIZE_512_BYTES,
        }
      else:
        ll_params = {
            "linkLayerMode": link_layer_mode,
            "destinationAddress": self.responder_addr,
            "logicalLinkClassLength": 0,
        }

    def data_transfer_logic(session):
      # Query max data size based on link layer mode
      if link_layer == uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_LOGICAL_LINK:
        max_data_size = self.initiator.fira_query_logical_link_max_data_size(
            session
        )
      else:
        max_data_size = self.initiator.fira_query_max_data_size(session)

      if max_data_size <= 0:
        asserts.fail("Initiator: Failed to query max data size")

      if session_t == uwb_ranging_params.FiraParamEnums.SESSION_TYPE_RANGING_AND_IN_BAND_DATA:
        payload_size = min(150, max_data_size - 20)
      elif link_layer == uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_LOGICAL_LINK:
        if link_layer_mode == uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_CONNECTION_ORIENTED_SECURE:
          payload_size = min(75, max_data_size - 25)
        else:
          payload_size = max_data_size - 25
      else:
        payload_size = max_data_size
      self.initiator.log.info(
          f"Query Max Data Size: {max_data_size}, Payload Size: {payload_size}"
      )

      # Prepare responder for batch receive
      if link_layer_mode == uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_CONNECTION_ORIENTED_SECURE:
        count = 60
      else:
        count = 250
      self.responder.fira_prepare_receive_logical_link_data_batch(session, count)

      # Trigger batch send on initiator
      self.initiator.log.info(f"Starting batch send of {count} packets")
      t_init_start = self.initiator.fira_send_logical_link_data_batch(
          session, self.responder_addr, count, payload_size
      )
      self.initiator.log.info(f"Batch send completed. Start time: {t_init_start}")

      # Wait for responder to finish receiving
      timeout_ms = 120000
      self.responder.log.info("Waiting for batch receive to complete")
      try:
        t_resp_end = (
            self.responder.fira_wait_for_receive_logical_link_data_batch(
                session, timeout_ms
            )
        )
        self.responder.log.info(
            f"Batch receive completed. End time: {t_resp_end}"
        )
      except Exception as e:
        asserts.fail(f"Responder failed to receive batch: {str(e)}")

      # Calculate bandwidth
      duration_ms = t_resp_end - t_init_start
      self.initiator.log.info(f"Raw Duration (ms): {duration_ms}")

      asserts.assert_true(
          duration_ms > 0,
          "Calculated duration is non-positive ("
          f"{duration_ms} ms). Clock sync offset might be too large.",
      )

      total_bits = payload_size * count * 8
      bandwidth_kbps = (total_bits / 1000.0) / (duration_ms / 1000.0)

      self.initiator.log.info(
          f"Calculated Bandwidth: {bandwidth_kbps:.4f} kbps (Total bits:"
          f" {total_bits}, Duration: {duration_ms} ms)"
      )

    self._run_data_transfer_test(
        initiator_params, responder_params, ll_params, data_transfer_logic, negotiation_delay=2
    )
    self.initiator.log.info("Logical link bandwidth test completed successfully")
    self.responder.log.info("Logical link bandwidth test completed successfully")

  def test_bypass_mode_data_transfer_session(self):
    """Verifies data transmission over bypass mode for in-band data transfer"""

    asserts.skip_if(
        not self.initiator.ad.uwb.getSpecificationInfo()["fira"]["logical_link_bypass_mode_support"]
        or not self.responder.ad.uwb.getSpecificationInfo()["fira"]["logical_link_bypass_mode_support"],
        "Logical link bypass mode data transfer is not supported on one or both devices."
    )

    self.initiator.log.info("Starting bypass mode data transfer test")
    self.responder.log.info("Starting bypass mode data transfer test")

    # Configure ranging parameters for initiator and responder
    initiator_params, responder_params = self._create_data_transfer_params(
        link_layer_mode=uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_BYPASS,
        ranging_round_usage=uwb_ranging_params.FiraParamEnums.RANGING_ROUND_USAGE_DS_TWR_DEFERRED_MODE,
        session_type=uwb_ranging_params.FiraParamEnums.SESSION_TYPE_RANGING_AND_IN_BAND_DATA,
    )

    def data_transfer_logic(session):
      max_data_size = self.initiator.fira_query_max_data_size(session)
      if max_data_size <= 0:
          asserts.fail("Initiator: Failed to query logical link max data size for session %s",
                       session)

      data = [random.randint(0, 255) for _ in range(20)]
      if not self.initiator.fira_send_bypass_data(session, self.responder_addr, data):
          asserts.fail("Initiator: Failed to send data for session %s: %s",
                       session, data)

      self.initiator.verify_callback_received("DataSent", session)
      self.responder.verify_callback_received("DataReceived", session)

      max_data_size = self.responder.fira_query_max_data_size(session)
      if max_data_size <= 0:
          asserts.fail("Responder: Failed to query logical link max data size for session %s",
                        session)

      data = [random.randint(0, 255) for _ in range(20)]
      if not self.responder.fira_send_bypass_data(session, self.initiator_addr, data):
          asserts.fail("Initiator: Failed to send logical link data for session %s: %s",
                       session, data)

      self.responder.verify_callback_received("DataSent", session)
      self.initiator.verify_callback_received("DataReceived", session)

    self._run_data_transfer_test(
        initiator_params, responder_params, None, data_transfer_logic
    )
    self.initiator.log.info("Bypass mode data transfer test completed successfully")
    self.responder.log.info("Bypass mode link data transfer test completed successfully")

  def test_logical_link_mode_dedicated_connection_less_data_transfer_session(self):
    """Verifies data transmission over logical link mode (Connection-Less) in a dedicated session."""

    spec_info = self.initiator.ad.uwb.getSpecificationInfo()
    fira_caps = spec_info.get("fira", {})
    ranging_round_caps = fira_caps.get("ranging_round_capabilities", 0)
    asserts.skip_if(
        not (ranging_round_caps & uwb_ranging_params.FiraParamEnums.HAS_DATA_TRANSFER_SUPPORT_MASK),
        "Ranging round capabilities does not support data transfer."
    )

    asserts.skip_if(
        not self.initiator.ad.uwb.getSpecificationInfo()["fira"]["logical_link_support"]
        or not self.responder.ad.uwb.getSpecificationInfo()["fira"]["logical_link_support"],
        "Logical link mode data transfer is not supported on one or both devices."
    )

    self.initiator.log.info("Starting logical link data transfer test")
    self.responder.log.info("Starting logical link data transfer test")

    # Configure ranging parameters for initiator and responder
    initiator_params, responder_params = self._create_data_transfer_params(
        link_layer_mode=uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_LOGICAL_LINK,
        ranging_round_usage=uwb_ranging_params.FiraParamEnums.RANGING_ROUND_USAGE_DATA_TRANSFER_MODE,
        session_type=uwb_ranging_params.FiraParamEnums.SESSION_TYPE_DATA_TRANSFER,
    )

    # Logical link creation configuration
    paramsV_1_0 = {
      "linkLayerMode": uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_CONNECTION_LESS_NON_SECURE,
      "destinationAddress": self.responder_addr,
      "logicalLinkClassLength": 0
    }

    paramsV_1_1 = {
      "linkLayerMode": uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_CONNECTION_LESS_NON_SECURE,
      "destinationAddress": self.responder_addr,
      "logicalLinkClassLength": 1,
    }

    llVersion = self.initiator.ad.uwb.getSpecificationInfo()["fira"]["fira_logical_link_version"]
    major, minor = [int(v) for v in llVersion.split(".")]

    if minor >= 1:
      ll_params = paramsV_1_1
    else:
      ll_params = paramsV_1_0

    def data_transfer_logic(session):
      # Query max data size (needed for payload calculation)
      max_data_size = self.initiator.fira_query_logical_link_max_data_size(session)
      if max_data_size <= 0:
          asserts.fail("Initiator: Failed to query logical link max data size for session %s",
                       session)
      self.initiator.log.info(f"Initiator: max size {max_data_size}")

      data = [random.randint(0, 255) for _ in range(max_data_size - 10)]
      if not self.initiator.fira_send_logical_link_data(session, self.responder_addr, data):
          asserts.fail("Initiator: Failed to send logical link data for session %s: %s",
                       session, data)

      self.initiator.verify_callback_received("DataSent", session)
      self.responder.verify_callback_received("DataReceived", session)

      # Query initiator parameters now when link is active
      if not self.initiator.fira_get_logical_link_params(session):
          asserts.fail("Initiator: Failed to get logical link parameters for session %s", session)

      if not self.responder.fira_get_logical_link_params(session):
          asserts.fail("Responder: Failed to get logical link parameters for session %s", session)

      if not self.responder.fira_verify_logical_link_data(session, data):
          asserts.fail("Initiator: Received data doesn't match expected data for session %s\n"
                       ":expected")

      # Query max data size (needed for payload calculation)
      max_data_size = self.responder.fira_query_logical_link_max_data_size(session)
      if max_data_size <= 0:
          asserts.fail("Responder: Failed to query logical link max data size for session %s",
                         session)
      self.responder.log.info(f"Responder: max size {max_data_size}")
      data = [random.randint(0, 255) for _ in range(max_data_size - 25)]
      if not self.responder.fira_send_logical_link_data(session, self.initiator_addr, data):
          asserts.fail("Responder: Failed to send logical link data for session %s: %s",
                       session, data)

      self.responder.verify_callback_received("DataSent", session)
      self.initiator.verify_callback_received("DataReceived", session)

    self._run_data_transfer_test(
        initiator_params, responder_params, ll_params, data_transfer_logic
    )

  def test_logical_link_mode_dedicated_connection_oriented_data_transfer_session(self):
    """Verifies data transmission over logical link mode (Connection-Oriented) in a dedicated session."""

    spec_info = self.initiator.ad.uwb.getSpecificationInfo()
    fira_caps = spec_info.get("fira", {})
    ranging_round_caps = fira_caps.get("ranging_round_capabilities", 0)
    asserts.skip_if(
        not (ranging_round_caps & uwb_ranging_params.FiraParamEnums.HAS_DATA_TRANSFER_SUPPORT_MASK),
        "Ranging round capabilities does not support data transfer."
    )

    asserts.skip_if(
        not self.initiator.ad.uwb.getSpecificationInfo()["fira"]["logical_link_support"]
        or not self.responder.ad.uwb.getSpecificationInfo()["fira"]["logical_link_support"],
        "Logical link mode data transfer is not supported on one or both devices."
    )

    self.initiator.log.info("Starting logical link dedicated connection-oriented data transfer test")
    self.responder.log.info("Starting logical link dedicated connection-oriented data transfer test")

    # Configure ranging parameters for initiator and responder
    initiator_params, responder_params = self._create_data_transfer_params(
        link_layer_mode=uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_LOGICAL_LINK,
        ranging_round_usage=uwb_ranging_params.FiraParamEnums.RANGING_ROUND_USAGE_DATA_TRANSFER_MODE,
        session_type=uwb_ranging_params.FiraParamEnums.SESSION_TYPE_DATA_TRANSFER,
    )

    # Logical link creation configuration (Connection-Oriented)
    paramsV_1_0 = {
      "linkLayerMode": uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_CONNECTION_ORIENTED_SECURE,
      "destinationAddress": self.responder_addr,
      "logicalLinkClassLength": 0
    }

    paramsV_1_1 = {
      "linkLayerMode": uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_CONNECTION_ORIENTED_SECURE,
      "destinationAddress": self.responder_addr,
      "logicalLinkClassLength": 1,
      "maxSduTransmitSize": uwb_ranging_params.FiraParamEnums.SDU_SIZE_64_BYTES,
      "maxSduReceiveSize": uwb_ranging_params.FiraParamEnums.SDU_SIZE_128_BYTES
    }

    llVersion = self.initiator.ad.uwb.getSpecificationInfo()["fira"]["fira_logical_link_version"]
    major, minor = [int(v) for v in llVersion.split(".")]

    if minor >= 1:
      ll_params = paramsV_1_1
    else:
      ll_params = paramsV_1_0

    def data_transfer_logic(session):
      # Query max data size (needed for payload calculation)
      max_data_size = self.initiator.fira_query_logical_link_max_data_size(session)
      if max_data_size <= 0:
          asserts.fail("Initiator: Failed to query logical link max data size for session %s",
                       session)
      self.initiator.log.info(f"Initiator: max size {max_data_size}")
      data = [random.randint(0, 255) for _ in range(max_data_size - 25)]
      if not self.initiator.fira_send_logical_link_data(session, self.responder_addr, data):
          asserts.fail("Initiator: Failed to send logical link data for session %s: %s",
                       session, data)

      self.initiator.verify_callback_received("DataSent", session)
      self.responder.verify_callback_received("DataReceived", session)

      # Query initiator parameters now when link is active
      if not self.initiator.fira_get_logical_link_params(session):
          asserts.fail("Initiator: Failed to get logical link parameters for session %s", session)

      if not self.responder.fira_get_logical_link_params(session):
          asserts.fail("Responder: Failed to get logical link parameters for session %s", session)

      if not self.responder.fira_verify_logical_link_data(session, data):
          asserts.fail("Initiator: Received data doesn't match expected data for session %s\n"
                       ":expected")

      # Query max data size (needed for payload calculation)
      max_data_size = self.responder.fira_query_logical_link_max_data_size(session)
      if max_data_size <= 0:
          asserts.fail("Responder: Failed to query logical link max data size for session %s",
                         session)
      self.responder.log.info(f"Responder: max size {max_data_size}")
      data = [random.randint(0, 255) for _ in range(max_data_size - 25)]
      if not self.responder.fira_send_logical_link_data(session, self.initiator_addr, data):
          asserts.fail("Responder: Failed to send logical link data for session %s: %s",
                       session, data)

      self.responder.verify_callback_received("DataSent", session)
      self.initiator.verify_callback_received("DataReceived", session)

    self._run_data_transfer_test(
        initiator_params, responder_params, ll_params, data_transfer_logic
    )

  def test_bypass_mode_dedicated_data_transfer_session(self):
    """Verifies data transmission over bypass mode for in-band data transfer"""

    spec_info = self.initiator.ad.uwb.getSpecificationInfo()
    fira_caps = spec_info.get("fira", {})
    ranging_round_caps = fira_caps.get("ranging_round_capabilities", 0)
    asserts.skip_if(
        not (ranging_round_caps & uwb_ranging_params.FiraParamEnums.HAS_DATA_TRANSFER_SUPPORT_MASK),
        "Ranging round capabilities does not support data transfer."
    )

    asserts.skip_if(
        not self.initiator.ad.uwb.getSpecificationInfo()["fira"]["logical_link_bypass_mode_support"]
        or not self.responder.ad.uwb.getSpecificationInfo()["fira"]["logical_link_bypass_mode_support"],
        "Logical link bypass mode data transfer is not supported on one or both devices."
    )

    self.initiator.log.info("Starting bypass mode data transfer test")
    self.responder.log.info("Starting bypass mode data transfer test")

    # Configure ranging parameters for initiator and responder
    initiator_params, responder_params = self._create_data_transfer_params(
        link_layer_mode=uwb_ranging_params.FiraParamEnums.LINK_LAYER_MODE_BYPASS,
        ranging_round_usage=uwb_ranging_params.FiraParamEnums.RANGING_ROUND_USAGE_DATA_TRANSFER_MODE,
        session_type=uwb_ranging_params.FiraParamEnums.SESSION_TYPE_DATA_TRANSFER,
    )

    def data_transfer_logic(session):
      max_data_size = self.initiator.fira_query_max_data_size(session)
      if max_data_size <= 0:
          asserts.fail("Initiator: Failed to query logical link max data size for session %s",
                       session)
      # TODO(b/521008742): Limit payload to 81 bytes (1 PDU) to avoid timeout/rejection
      # when sending larger payloads without DTPCM reconfiguration.
      payload_size = min(max_data_size, 81)

      data = [random.randint(0, 255) for _ in range(payload_size)]
      if not self.initiator.fira_send_bypass_data(session, self.responder_addr, data):
          asserts.fail("Initiator: Failed to send data for session %s: %s",
                       session, data)

      self.initiator.verify_callback_received("DataSent", session)
      self.responder.verify_callback_received("DataReceived", session)

      max_data_size = self.responder.fira_query_max_data_size(session)
      if max_data_size <= 0:
          asserts.fail("Responder: Failed to query logical link max data size for session %s",
                        session)
      payload_size = min(max_data_size, 81)
      data = [random.randint(0, 255) for _ in range(payload_size)]
      if not self.responder.fira_send_bypass_data(session, self.initiator_addr, data):
          asserts.fail("Responder: Failed to send bypass data for session %s: %s",
                       session, data)

      self.responder.verify_callback_received("DataSent", session)
      self.initiator.verify_callback_received("DataReceived", session)

    self._run_data_transfer_test(
        initiator_params, responder_params, None, data_transfer_logic, negotiation_delay=2
    )
    self.initiator.log.info("Bypass mode data transfer test completed successfully")
    self.responder.log.info("Bypass mode link data transfer test completed successfully")

  def test_ranging_device_tracker_profile_max_sessions_reject(self):
    """Verifies opening session fails after max sessions opened.

    Steps:
      1. Retrieves the max # of FIRA ranging sessions supported - X.
      2. Starts X sessions between the 2 devices are successful.
      3. Ensure that X + 1 session is rejected.
    """
    initiator_max_fira_ranging_sessions = (
        self.initiator.ad.uwb
        .getSpecificationInfo()["fira"]["max_ranging_session_number"])
    responder_max_fira_ranging_sessions = (
        self.responder.ad.uwb
        .getSpecificationInfo()["fira"]["max_ranging_session_number"])
    max_fira_ranging_sessions = min(initiator_max_fira_ranging_sessions,
                                    responder_max_fira_ranging_sessions)
    max_supported_session_count = (
        self.initiator.ad.uwb
        .getSpecificationInfo()["max_supported_session_count"])
    max_fira_ranging_sessions = min(max_supported_session_count,
                                    max_fira_ranging_sessions)
    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,  # Will be over-ridden
        destination_addresses=[self.responder_addr],  # Will be over-ridden
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240 * (1 + max_fira_ranging_sessions),
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,   # Will be over-ridden
        destination_addresses=[self.initiator_addr],   # Will be over-ridden
        multi_node_mode=uwb_ranging_params.FiraParamEnums
        .MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240 * (1 + max_fira_ranging_sessions),
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
    )
    # Generate a random session ID to avoid reusing the same session ID in
    # parallel setups.
    start_session_id = random.randint(100, 20000000)*100
    for i in range(max_fira_ranging_sessions):
      addr_i = [1, 1 + i]
      addr_r = [4, 1 + i]
      initiator_params.update(
        session_id=start_session_id + 1 + i,
        device_address = addr_i,
        destination_addresses = [addr_r],
      )
      responder_params.update(
        session_id=start_session_id + 1 + i,
        device_address = addr_r,
        destination_addresses = [addr_i],
      )
      self._verify_one_to_one_ranging(self.initiator, self.responder,
                                      initiator_params, responder_params,
                                      addr_r, session=i, timeout = 30)
      # Staggered start of sessions.
      # Ranging rounds are 240ms * (max_fira_ranging_sessions + 1)
      # so wait 200ms
      time.sleep(0.2)
    # This should fail.
    if max_fira_ranging_sessions == initiator_max_fira_ranging_sessions:
      initiator_params.update(session_id=10+max_fira_ranging_sessions)
      self.initiator.open_fira_ranging(initiator_params,
                                       session=max_fira_ranging_sessions,
                                       expect_to_succeed=False)
    if max_fira_ranging_sessions == responder_max_fira_ranging_sessions:
      responder_params.update(session_id=10+max_fira_ranging_sessions)
      self.responder.open_fira_ranging(responder_params,
                                       session=max_fira_ranging_sessions,
                                       expect_to_succeed=False)

    for i in range(max_fira_ranging_sessions):
      self.responder.stop_ranging(session=i, timeout=30)
      self.initiator.stop_ranging(session=i, timeout=30)

  def test_timesync_event(self):
    """Verifies timesync event callback.

    Test Steps:
    1. Responder (Server) starts advertising BLE GATT server.
    2. Initiator (Client) scans for Responder and gets its address and type.
    3. Initiator (Server) registers timesync callback for Responder's address.
    4. Initiator (Server) verifies onRegistered callback.
    5. Initiator (Client) connects to Responder via BLE GATT.
    6. Initiator (Server) verifies onTimesyncEvent callback.
    7. Responder (Server) calls serverSetPreferredPhy.
    8. Initiator (Server) verifies another onTimesyncEvent callback.
    """
    asserts.skip_if(
        not self.initiator.is_sdk_at_least("37.0")
        or not self.responder.is_sdk_at_least("37.0"),
        "Skipping Timesync test on devices if SDK < 37.0",
    )
    asserts.skip_if(
        self._is_emulator_device(self.initiator.ad)
        or self._is_emulator_device(self.responder.ad),
        f"Skipping Timesync test on emulators",
    )
    asserts.skip_if(
        not self._is_aosp_timesync_supported(self.initiator)
        or not self._is_aosp_timesync_supported(self.responder),
        f"Skipping Timesync test on devices if AOSP timesync is not supported",
    )
    uuid = "00001101-0000-1000-8000-00805f9b34fb"
    uwb_test_utils.set_bt_state_and_verify(self.responder.ad, True)
    uwb_test_utils.set_bt_state_and_verify(self.initiator.ad, True)
    self.responder.ad.bluetooth.reset()
    self.initiator.ad.bluetooth.reset()

    self.responder.log.info("Responder starting advertisement...")
    self.responder.ad.bluetooth.createAndAdvertiseServer(uuid)

    self.initiator.log.info("Initiator scanning for responder...")
    device_info = self.initiator.ad.bluetooth.scanForDevice(uuid)
    if not device_info:
      raise RuntimeError("Failed to discover responder device via BLE scan")

    server_address = device_info["address"]
    address_type = device_info["address_type"]
    self.initiator.log.info("Discovered server address: %s, type: %s" % (server_address, address_type))

    self.initiator.log.info("Registering timesync callback on initiator...")
    self.initiator.register_timesync_callback(server_address, address_type)
    self.initiator.verify_timesync_callback_received("onRegistered")

    self.initiator.log.info("Connecting initiator to responder...")
    self.initiator.ad.bluetooth.connectToFoundDevice()

    self.initiator.log.info("Waiting for first onTimesyncEvent on initiator...")
    event = self.initiator.verify_timesync_callback_received("onTimesyncEvent", timeout=5)
    self.initiator.log.info("Received first timesync event: %s" % event.data)
    asserts.assert_equal(
        event.data.get("status", 0),
        0,
        f"First timesync event failed with status {event.data.get('status')}",
    )

    # 500ms delay provides a safe buffer for initial LL control procedures
    # to complete while keeping the test fast.
    time.sleep(0.5)

    self.responder.log.info("Responder setting preferred PHY...")
    # PHY_LE_2M = 2, PHY_OPTION_NO_PREFERRED = 0
    self.responder.ad.bluetooth.serverSetPreferredPhy(2, 2, 0)

    self.initiator.log.info("Waiting for second onTimesyncEvent on initiator...")
    event = self.initiator.verify_timesync_callback_received("onTimesyncEvent", timeout=5)
    self.initiator.log.info("Received second timesync event: %s" % event.data)
    asserts.assert_equal(
        event.data.get("status", 0),
        0,
        f"Second timesync event failed with status {event.data.get('status')}",
    )

    self.initiator.ad.bluetooth.disconnectGatt(uuid)
    self.initiator.unregister_timesync_callback()

  def test_contention_based_ranging_ss_twr_session(self):
    """Verifies contention-based ranging with ss-twr session."""

    asserts.skip_if(
        self._is_emulator_device(self.initiator.ad)
        or self._is_emulator_device(self.responder.ad),
        f"Skipping contention-based ranging test on emulators")
    asserts.skip_if(
        not self._is_contention_based_ranging_supported(self.initiator)
        or not self._is_contention_based_ranging_supported(self.responder),
        f"Skipping contention-based ranging test on devices if contention-based ranging is not supported",
    )

    asserts.assert_true(
        self._is_ranging_round_usage_supported(
            self.initiator,
            uwb_ranging_params.FiraParamEnums.HAS_SS_TWR_NON_DEFERRED_SUPPORT_MASK),
        f"SS-TWR with Non-deferred Mode is mandatory for contention-based ranging",
    )
    asserts.assert_true(
        self._is_ranging_round_usage_supported(
            self.responder,
            uwb_ranging_params.FiraParamEnums.HAS_SS_TWR_NON_DEFERRED_SUPPORT_MASK),
        f"SS-TWR with Non-deferred Mode is mandatory for contention-based ranging",
    )

    initiator_params = uwb_ranging_params.UwbRangingParams(
        # session type
        session_type=uwb_ranging_params.FiraParamEnums.SESSION_TYPE_RANGING,
        # static parameters
        schedule_mode=uwb_ranging_params.FiraParamEnums.CONTENTION_BASED_RANGING,
        sts_config=uwb_ranging_params.FiraParamEnums.STS_CONFIG_STATIC,
        multi_node_mode=uwb_ranging_params.FiraParamEnums.MULTI_NODE_MODE_ONE_TO_MANY,
        rframe_config=uwb_ranging_params.FiraParamEnums.RFRAME_CONFIG_SP1,
        # dynamic parameters
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        ranging_round_usage=uwb_ranging_params.FiraParamEnums.RANGING_ROUND_USAGE_SS_TWR_NON_DEFERRED_MODE,
        channel=uwb_ranging_params.FiraParamEnums.UWB_CHANNEL_9,
        device_address=self.initiator_addr,
        slot_duration_rstu=2400,
        ranging_interval_ms=200,
        ranging_round_control=uwb_ranging_params.FiraParamEnums.DEFAULT_CONTENTION_BASED_RANGING_ROUND_CONTROL,
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        preamble=uwb_ranging_params.FiraParamEnums.UWB_PREAMBLE_CODE_INDEX_12,
        sfd_id=uwb_ranging_params.FiraParamEnums.SFD_ID_VALUE_2,
        slots_per_ranging_round=25,
        min_cap_size=5,
        max_cap_size=24,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        # session type
        session_type=uwb_ranging_params.FiraParamEnums.SESSION_TYPE_RANGING,
        # static parameters
        schedule_mode=uwb_ranging_params.FiraParamEnums.CONTENTION_BASED_RANGING,
        sts_config=uwb_ranging_params.FiraParamEnums.STS_CONFIG_STATIC,
        multi_node_mode=uwb_ranging_params.FiraParamEnums.MULTI_NODE_MODE_ONE_TO_MANY,
        rframe_config=uwb_ranging_params.FiraParamEnums.RFRAME_CONFIG_SP1,
        # dynamic parameters
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        ranging_round_usage=uwb_ranging_params.FiraParamEnums.RANGING_ROUND_USAGE_SS_TWR_NON_DEFERRED_MODE,
        channel=uwb_ranging_params.FiraParamEnums.UWB_CHANNEL_9,
        device_address=self.responder_addr,
        slot_duration_rstu=2400,
        ranging_interval_ms=200,
        ranging_round_control=uwb_ranging_params.FiraParamEnums.DEFAULT_CONTENTION_BASED_RANGING_ROUND_CONTROL,
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        preamble=uwb_ranging_params.FiraParamEnums.UWB_PREAMBLE_CODE_INDEX_12,
        sfd_id=uwb_ranging_params.FiraParamEnums.SFD_ID_VALUE_2,
        slots_per_ranging_round=25,
    )
    self._verify_one_to_one_ranging(self.initiator, self.responder,
                                    initiator_params, responder_params,
                                    self.responder_addr)
    self.responder.stop_ranging()
    self.initiator.stop_ranging()

  def test_ranging_fira_4ab_ranging_only(self):
    """Verifies 15.4ab ranging session configuration."""
    asserts.skip_if(
        not self._is_4ab_supported(self.initiator),
        "4ab is not supported on initiator",
    )
    asserts.skip_if(
        not self._is_4ab_supported(self.responder),
        "4ab is not supported on responder",
    )
    asserts.skip_if(
        not self._is_4ab_ranging_mode_supported(
            self.initiator,
            uwb_ranging_params.FiraParamEnums.FOUR_AB_RANGING_MODE_RANGING_ONLY,
        ),
        "4ab Ranging Only mode is not supported on initiator",
    )
    asserts.skip_if(
        not self._is_4ab_ranging_mode_supported(
            self.responder,
            uwb_ranging_params.FiraParamEnums.FOUR_AB_RANGING_MODE_RANGING_ONLY,
        ),
        "4ab Ranging Only mode is not supported on responder",
    )

    initiator_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_INITIATOR,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLLER,
        device_address=self.initiator_addr,
        destination_addresses=[self.responder_addr],
        multi_node_mode=uwb_ranging_params.FiraParamEnums.MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
        four_ab_num_fragments=5,
        four_ab_nb_channel=1,
        four_ab_cca_mode=True,
        four_ab_cca_duration=10,
        four_ab_ranging_mode=uwb_ranging_params.FiraParamEnums.FOUR_AB_RANGING_MODE_RANGING_ONLY,
        four_ab_phy_parameter_set=uwb_ranging_params.FiraParamEnums.FOUR_AB_PHY_PARAMETER_SET_0,
        four_ab_rp_slot_nb=5,
        four_ab_rsf_code_idx=1,
        four_ab_rsf_zeros=1,
        four_ab_msr=1,
        four_ab_rif_length=10,
        four_ab_report_mode=1,
    )
    responder_params = uwb_ranging_params.UwbRangingParams(
        device_role=uwb_ranging_params.FiraParamEnums.DEVICE_ROLE_RESPONDER,
        device_type=uwb_ranging_params.FiraParamEnums.DEVICE_TYPE_CONTROLEE,
        device_address=self.responder_addr,
        destination_addresses=[self.initiator_addr],
        multi_node_mode=uwb_ranging_params.FiraParamEnums.MULTI_NODE_MODE_UNICAST,
        ranging_interval_ms=240,
        slots_per_ranging_round=6,
        in_band_termination_attempt_count=3,
        four_ab_num_fragments=5,
        four_ab_nb_channel=1,
        four_ab_cca_mode=True,
        four_ab_cca_duration=10,
        four_ab_ranging_mode=uwb_ranging_params.FiraParamEnums.FOUR_AB_RANGING_MODE_RANGING_ONLY,
        four_ab_phy_parameter_set=uwb_ranging_params.FiraParamEnums.FOUR_AB_PHY_PARAMETER_SET_0,
        four_ab_rp_slot_nb=5,
        four_ab_rsf_code_idx=1,
        four_ab_rsf_zeros=1,
        four_ab_msr=1,
        four_ab_rif_length=10,
        four_ab_report_mode=1,
    )
    self._verify_one_to_one_ranging(
        self.initiator,
        self.responder,
        initiator_params,
        responder_params,
        self.responder_addr,
    )
    self.responder.stop_ranging()
    self.initiator.stop_ranging()


if __name__ == "__main__":
  if "--" in sys.argv:
    index = sys.argv.index("--")
    sys.argv = sys.argv[:1] + sys.argv[index + 1:]
  suite_runner.run_suite([RangingTest])
