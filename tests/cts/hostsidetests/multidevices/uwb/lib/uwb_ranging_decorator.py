"""Decorator for UWB ranging methods."""
# pylint: skip-file

import time
from typing import List
from lib import uwb_ranging_params
from mobly.controllers import android_device
from mobly.controllers.android_device_lib import jsonrpc_client_base
from mobly.snippet import errors

CALLBACK_WAIT_TIME_SEC = 3
STOP_CALLBACK_WAIT_TIME_SEC = 6

def _parse_version(version_str: str) -> list[int]:
  try:
    return [int(x) for x in version_str.split('.') if x.strip().isdigit()]
  except ValueError:
    return []


def _is_sdk_at_least(sdk_version_str: str, min_version_str: str) -> bool:
  sdk_parts = _parse_version(sdk_version_str)
  min_parts = _parse_version(min_version_str)
  max_len = max(len(sdk_parts), len(min_parts))
  sdk_parts += [0] * (max_len - len(sdk_parts))
  min_parts += [0] * (max_len - len(min_parts))
  return sdk_parts >= min_parts


class UwbRangingDecorator():
  """Decorator for Uwb ranging methods."""

  def __init__(self, ad: android_device.AndroidDevice):
    """Initialize the ranging device.

    Args:
      ad: android device object

    Usage:
      The ranging methods should be called in the following order
      1. open_ranging()
      2. start_ranging()
      3. find peer, distance measurement, aoa measurements.
      4. stop_ranging()
      5. close_ranging()
    """
    self.ad = ad
    self._callback_keys = {}
    self._event_handlers = {}
    self._timesync_event_handlers = {}
    self.log = self.ad.log

  def clear_ranging_session_callback_events(self, ranging_session_id: int = 0):
    """Clear 'RangingSessionCallback' events from EventCache.

    Args:
      ranging_session_id: ranging session id.
    """
    handler = self._event_handlers[ranging_session_id]
    handler.getAll("RangingSessionCallback")

  def verify_callback_received(self,
                               ranging_event: str,
                               session: int = 0,
                               timeout: int = CALLBACK_WAIT_TIME_SEC):
    """Verifies if the expected callback is received.

    Args:
      ranging_event: Expected ranging event.
      session: ranging session.
      timeout: callback timeout.

    Raises:
      TimeoutError: if the expected callback event is not received.
    """
    handler = self._event_handlers[session]
    start_time = time.time()
    while time.time() - start_time < timeout:
      try:
        event = handler.waitAndGet("RangingSessionCallback", timeout=timeout)
        event_received = event.data["rangingSessionEvent"]
        self.ad.log.debug("Received event - %s" % event_received)
        if event_received == ranging_event:
          self.ad.log.debug("Received the '%s' callback in %ss" %
                            (ranging_event, round(time.time() - start_time, 2)))
          self.clear_ranging_session_callback_events(session)
          return
      except errors.CallbackHandlerTimeoutError as e:
        self.log.warn("Failed to receive 'RangingSessionCallback' event")
    raise TimeoutError("Failed to receive '%s' event" % ranging_event)

  def open_fira_ranging(self,
                        params: uwb_ranging_params.UwbRangingParams,
                        session: int = 0,
                        expect_to_succeed: bool = True):
    """Opens fira ranging session.

    Args:
      params: UWB ranging parameters.
      session: ranging session.
      expect_to_succeed: Whether the session open is expected to succeed.
    """
    callback_key = "fira_session_%s" % session
    handler = self.ad.uwb.openFiraRangingSession(callback_key, params.to_dict())
    self._event_handlers[session] = handler
    if expect_to_succeed:
      self.verify_callback_received("Opened", session)
      self._callback_keys[session] = callback_key
    else:
      self.verify_callback_received("OpenFailed", session)

  def start_fira_ranging(self, session: int = 0):
    """Starts Fira ranging session.

    Args:
      session: ranging session.
    """
    self.ad.uwb.startFiraRangingSession(self._callback_keys[session])
    self.verify_callback_received("Started", session)

  def fira_create_logical_link(self, session: int, params: dict, timeout: int = 10):
    """Creates a logical link in an existing FIRA ranging session.

    Args:
        session: The ranging session ID.
        params: A dictionary representing LogicalLinkParams.
    """
    self.ad.uwb.firaCreateLogicalLink(self._callback_keys[session], params)
    self.verify_callback_received("LogicalLinkCreated", session, timeout)

  def fira_get_logical_link_params(self, session: int) -> bool:
    """Retrieves logical link parameters for a given FIRA ranging session based on connect ID.

    Args:
        session: The ranging session ID whose logical link parameters are to be retrieved.
    """
    return self.ad.uwb.getLogicalLinkParams(self._callback_keys[session])

  def fira_query_logical_link_max_data_size(self, session: int) -> int:
    """Queries the maximum data size allowed for logical link in a FIRA session.

    Args:
        session: The ranging session ID.

    Returns:
        Maximum data size in bytes if successful, else -1.
    """
    return self.ad.uwb.queryLogicalLinkMaxDataSizeBytes(self._callback_keys[session])

  def fira_query_max_data_size(self, session: int) -> int:
    """Queries the maximum data size allowed for a FIRA session.

    Args:
        session: The ranging session ID.

    Returns:
        Maximum data size in bytes if successful, else -1.
    """
    return self.ad.uwb.queryMaxDataSizeBytes(self._callback_keys[session])

  def fira_get_logical_link_max_sdu_size(self, session: int, connect_id: int) -> int:
    """Gets the maximum Logical Link SDU size from logical link params.

    Args:
        session: The ranging session ID.
        connect_id: The connection identifier.

    Returns:
        Maximum SDU size in bytes if successful, else error code.
    """
    return self.ad.uwb.getLogicalLinkMaxSduSize(self._callback_keys[session], connect_id)

  def fira_send_logical_link_data(self, session: int, address: list, data: bytes) -> bool:
    """Sends data over a UWB logical link in a FIRA ranging session.

    Args:
        session: The ranging session ID.
        data: Byte array of data to send.

    Returns:
        True if data was sent successfully, False otherwise.
    """
    try:
        self.ad.uwb.sendLogicalLinkData(self._callback_keys[session], address, data)
        return True
    except Exception as e:
        self.log.error("Failed to send logical link data for session %s: %s", session, str(e))
        return False

  def fira_prepare_receive_logical_link_data_batch(self, session: int, count: int):
    """Prepares to receive a batch of logical link data.

    Args:
        session: The ranging session ID.
        count: The expected number of packets.
    """
    self.ad.uwb.prepareReceiveLogicalLinkDataBatch(self._callback_keys[session], count)

  def fira_wait_for_receive_logical_link_data_batch(self, session: int, timeout_ms: int) -> int:
    """Waits for a batch of logical link data to be received.

    Args:
        session: The ranging session ID.
        timeout_ms: Timeout in milliseconds.

    Returns:
        The timestamp when the last packet was received.
    """
    return self.ad.uwb.waitForReceiveLogicalLinkDataBatch(self._callback_keys[session], timeout_ms)

  def fira_send_logical_link_data_batch(self, session: int, peer_address: list, count: int, size: int) -> int:
    """Sends a batch of data over UWB logical link.

    Args:
        session: The ranging session ID.
        peer_address: The address of the peer device.
        count: The number of packets to send.
        size: The size of each packet.

    Returns:
        The start timestamp of the batch send.
    """
    return self.ad.uwb.sendLogicalLinkDataBatch(self._callback_keys[session], peer_address, count, size)

  def fira_set_data_transfer_phase_config(self, session: int, config: dict) -> bool:
    """Sets the data transfer phase configuration for a FIRA ranging session.

    Args:
        session: The ranging session ID.
        config: Dictionary containing the configuration.

    Returns:
        True if configuration was set successfully, False otherwise.
    """
    try:
        self.ad.uwb.setDataTransferPhaseConfig(self._callback_keys[session], config)
        return True
    except Exception as e:
        self.log.error("Failed to set data transfer phase config for session %s: %s", session, str(e))
        return False

  def fira_send_bypass_data(self, session: int, address: list, data: bytes) -> bool:
    """Sends bypass data to a specific device in a FIRA ranging session.

    Args:
        session: The ranging session ID.
        address: list, peer address.
        data: Byte array of data to send.

    Returns:
        True if data was sent successfully, False otherwise.
    """
    try:
        self.ad.uwb.sendBypassData(self._callback_keys[session], address, data)
        return True
    except Exception as e:
        self.log.error("Failed to send bypass data for session %s: %s", session, str(e))
        return False

  def fira_verify_logical_link_data(self, session: int, expected_data: bytes) -> bool:
    """Verifies if the received data on a UWB logical link matches the expected data.

    Args:
        session: The ranging session ID.
        expected_data: Byte array of data expected to be received.

    Returns:
        True if the received data matches the expected data, False otherwise.
    """
    try:
        return self.ad.uwb.verifyData(self._callback_keys[session], expected_data)
    except Exception as e:
        self.log.error("Failed to verify logical link data for session %s: %s", session, str(e))
        return False


  def reconfigure_fira_ranging(
      self,
      params: uwb_ranging_params.UwbRangingReconfigureParams,
      session: int = 0):
    """Reconfigures Fira ranging parameters.

    Args:
      params: UWB reconfigured params.
      session: ranging session.
    """
    self.ad.uwb.reconfigureFiraRangingSession(self._callback_keys[session],
                                              params.to_dict())
    self.verify_callback_received("Reconfigured", session)

  def add_controlee_fira_ranging(
      self,
      params: uwb_ranging_params.UwbRangingControleeParams,
      session: int = 0,
  ):
    """Reconfigures Fira ranging to add controlee.

    Args:
      params: UWB controlee params.
      session: ranging session.
    """
    self.ad.uwb.addControleeFiraRangingSession(
        self._callback_keys[session], params.to_dict()
    )
    self.verify_callback_received("ControleeAdded", session)

  def remove_controlee_fira_ranging(
      self,
      params: uwb_ranging_params.UwbRangingControleeParams,
      session: int = 0,
  ):
    """Reconfigures Fira ranging to add controlee.

    Args:
      params: UWB controlee params.
      session: ranging session.
    """
    self.ad.uwb.removeControleeFiraRangingSession(
        self._callback_keys[session], params.to_dict()
    )
    self.verify_callback_received("ControleeRemoved", session)

  def is_uwb_peer_found(self, addr: List[int], session: int = 0, timeout: int = CALLBACK_WAIT_TIME_SEC) -> bool:
    """Verifies if the UWB peer is found.

    Args:
      addr: peer address.
      session: ranging session.

    Returns:
      True if peer is found, False if not.
    """
    self.verify_callback_received("ReportReceived", session, timeout=timeout)
    return self.ad.uwb.isUwbPeerFound(self._callback_keys[session], addr)

  def get_distance_measurement(self,
                               addr: List[int],
                               session: int = 0) -> float:
    """Returns distance measurement from peer.

    Args:
      addr: peer address.
      session: ranging session.

    Returns:
      Distance measurement in float.

    Raises:
      ValueError: if the DistanceMeasurement object is null.
    """
    try:
      return self.ad.uwb.getDistanceMeasurement(self._callback_keys[session],
                                                addr)
    except jsonrpc_client_base.ApiError as api_error:
      raise ValueError("Failed to get distance measurement.") from api_error

  def get_aoa_azimuth_measurement(self,
                                  addr: List[int],
                                  session: int = 0) -> float:
    """Returns AoA azimuth measurement data from peer.

    Args:
      addr: list, peer address.
      session: ranging session.

    Returns:
      AoA azimuth measurement in radians in float.

    Raises:
      ValueError: if the AngleMeasurement object is null.
    """
    try:
      return self.ad.uwb.getAoAAzimuthMeasurement(
          self._callback_keys[session], addr)
    except jsonrpc_client_base.ApiError as api_error:
      raise ValueError("Failed to get azimuth measurement.") from api_error

  def get_aoa_altitude_measurement(self,
                                   addr: List[int],
                                   session: int = 0) -> float:
    """Gets UWB AoA altitude measurement data.

    Args:
      addr: list, peer address.
      session: ranging session.

    Returns:
      AoA altitude measurement in radians in float.

    Raises:
      ValueError: if the AngleMeasurement object is null.
    """
    try:
      return self.ad.uwb.getAoAAltitudeMeasurement(
          self._callback_keys[session], addr)
    except jsonrpc_client_base.ApiError as api_error:
      raise ValueError("Failed to get altitude measurement.") from api_error

  def get_rssi_measurement(self, addr: List[int], session: int = 0) -> int:
    """Returns RSSI measurement from both devices.

    Args:
      addr: peer address.
      session: ranging session.

    Returns:
      RSSI measurement in int.

    Raises:
      ValueError: if the RSSI Measurement object is null.
    """
    try:
      return self.ad.uwb.getRssiDbmMeasurement(self._callback_keys[session],
                                               addr)
    except errors.ApiError as api_error:
      raise ValueError("Failed to get RSSI measurement.") from api_error

  def register_timesync_callback(self, mac_address: str, address_type: int):
    """Registers timesync callback.

    Args:
      mac_address: peer mac address.
      address_type: peer address type.
    """
    key = "timesync_key"
    handler = self.ad.uwb.registerTimesyncCallback(key, mac_address, address_type)
    self._timesync_event_handlers[key] = handler

  def unregister_timesync_callback(self):
    """Unregisters timesync callback.
    """
    key = "timesync_key"
    self.ad.uwb.unregisterTimesyncCallback(key)
    self._timesync_event_handlers.pop(key, None)

  def verify_timesync_callback_received(self,
                                        timesync_event: str,
                                        timeout: int = CALLBACK_WAIT_TIME_SEC):
    """Verifies if the expected timesync callback is received.

    Args:
      timesync_event: Expected timesync event.
      timeout: callback timeout.

    Raises:
      TimeoutError: if the expected timesync callback event is not received.
    """
    key = "timesync_key"
    handler = self._timesync_event_handlers[key]
    start_time = time.time()
    while time.time() - start_time < timeout:
      try:
        event = handler.waitAndGet("TimesyncCallback", timeout=timeout)
        event_received = event.data["timesyncEvent"]
        self.ad.log.debug("Received event - %s" % event_received)
        if event_received == timesync_event:
          self.ad.log.debug("Received the '%s' timesync callback in %ss" %
                            (timesync_event, round(time.time() - start_time, 2)))
          return event
      except errors.CallbackHandlerTimeoutError as e:
        self.log.warn("Failed to receive 'TimesyncCallback' event")
    raise TimeoutError("Failed to receive '%s' timesync event" % timesync_event)

  def stop_ranging(self, session: int = 0, timeout: int = STOP_CALLBACK_WAIT_TIME_SEC):
    """Stops UWB ranging session.

    Args:
      session: ranging session.
      timeout: timeout for stop to complete.
    """
    handler = self._event_handlers[session]
    events = handler.getAll("RangingSessionCallback")
    already_stopped = False
    for event in events:
      if event.data.get("rangingSessionEvent") == "Stopped":
        already_stopped = True
        self.ad.log.debug("Session %s already stopped (found in cache)" % session)
        break

    if not already_stopped:
      self.ad.uwb.stopRangingSession(self._callback_keys[session])
      self.verify_callback_received("Stopped", session, timeout)

  def close_ranging(self, session: int = 0):
    """Closes ranging session.

    Args:
      session: ranging session.
    """
    if session not in self._callback_keys:
      return
    self.clear_ranging_session_callback_events(session)
    self.ad.uwb.closeRangingSession(self._callback_keys[session])
    self.verify_callback_received("Closed", session)
    self._callback_keys.pop(session, None)
    self._event_handlers.pop(session, None)

  def close_all_ranging_sessions(self):
    """Closes all ranging sessions.

    Args:
    """
    for session in self._callback_keys:
      self.clear_ranging_session_callback_events(session)
      self.ad.uwb.closeRangingSession(self._callback_keys[session])
      self.verify_callback_received("Closed", session)
    self.clear_all_ranging_sessions()

  def clear_all_ranging_sessions(self):
    """Clear all ranging sessions from internal map (for ex: after reboot).

    Args:
    """
    self._callback_keys.clear()
    self._event_handlers.clear()

  def is_sdk_at_least(self, min_version: str) -> bool:
    """Checks whether the device's SDK version is at least the target version."""
    sdk_full_str = self.ad.build_info.get('build_version_sdk_full', '')
    if not sdk_full_str:
      sdk_full_str = self.ad.build_info.get('build_version_sdk', '')
    return _is_sdk_at_least(sdk_full_str, min_version)