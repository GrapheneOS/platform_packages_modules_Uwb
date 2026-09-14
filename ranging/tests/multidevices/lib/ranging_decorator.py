# pylint: skip-file
import copy
import dataclasses
from enum import IntEnum, StrEnum
import logging
from typing import Set, Dict
from uuid import uuid4
from lib.dltdoa import MessageType
from lib.params import RangingPreference
from lib.params import RawResponderRangingParams
from lib.params import DeviceParams
from lib.params import MotionState
from mobly.controllers.android_device import AndroidDevice
from mobly.controllers.android_device_lib.callback_handler_v2 import (
    CallbackHandlerV2,
)
from mobly.snippet.callback_event import CallbackEvent


CALLBACK_WAIT_TIME_SEC = 15.0
PACKAGE = "com.google.snippet.ranging"

class RangingTechnology(IntEnum):
  UWB = 0
  BLE_CS = 1
  WIFI_RTT = 2
  BLE_RSSI = 3
  WIFI_STA_RTT = 4
  WIFI_PD = 5
  LOCATION = 6
  UWB_4AB_NB_MMS = 7


class Event(StrEnum):
  OPENED = "OPENED"
  OPEN_FAILED = "OPEN_FAILED"
  STARTED = "STARTED"
  DATA = "DATA"
  DL_TDOA_MEASUREMENT = "DL_TDOA_MEASUREMENT"
  MOTION_RECEIVED = "MOTION_RECEIVED"
  STOPPED = "STOPPED"
  CLOSED = "CLOSED"
  OOB_SEND_CAPABILITIES_REQUEST = "OOB_SEND_CAPABILITIES_REQUEST",
  OOB_SEND_CAPABILITIES_RESPONSE = "OOB_SEND_CAPABILITIES_RESPONSE",
  OOB_SEND_SET_CONFIGURATION = "OOB_SEND_SET_CONFIGURATION",
  OOB_SEND_STOP_RANGING = "OOB_SEND_STOP_RANGING",
  OOB_SEND_UNKNOWN = "OOB_SEND_UNKNOWN",
  OOB_CLOSED = "OOB_CLOSED"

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


class RangingDecorator:

  def __init__(self, ad: AndroidDevice):
    """Initialize the ranging device.

    Args:
        ad: android device object
    """
    self.id = str(uuid4())
    self.ad = ad
    self._callback_events: Dict[str, CallbackHandlerV2] = {}
    self.log = self.ad.log
    self.uwb_address = None
    self.bt_addr = None

  def start_ranging(
      self, session_handle: str, preference: RangingPreference
  ):
    """Start ranging with the specified preference. """
    handler = self.ad.ranging.startRanging(
        session_handle, dataclasses.asdict(preference)
    )
    self._callback_events[session_handle] = handler

  def add_device_to_session(
          self, session_handle: str, config: RawResponderRangingParams
  ):
    """Adding device to session with specified responding params"""
    payload = {"peer_params": dataclasses.asdict(config.peer_params)}
    self.ad.ranging.addDeviceToRangingSession(session_handle, payload)

  def remove_device_from_session(
          self, session_handle: str, preference: DeviceParams
  ):
    """Remove device from active raging session"""
    payload = {"peer_id": preference.peer_id}
    self.ad.ranging.removeDeviceFromRangingSession(session_handle, payload)

  def update_foreground_state(self, session_handle: str, app_in_foreground: bool):
    """Update app foreground state for ranging session."""
    self.ad.ranging.updateForegroundStateForTesting(session_handle, app_in_foreground)

  def move_snippet_to_bg(self):
    """Simulates moving snippet app to background."""
    self.ad.adb.shell([
      "cmd",
      "ranging",
      "simulate-app-state-change",
      PACKAGE,
      "background",
    ])


  def move_snippet_to_fg(self):
    """Simulates moving snippet app to foreground."""
    self.ad.adb.shell([
      "cmd",
      "ranging",
      "simulate-app-state-change",
      PACKAGE,
      "foreground",
    ])

  def inject_ranging_data(self, session_handle: str, peer_id: str, data: dict | list):
    """Injects simulated ranging data."""
    if isinstance(data, dict):
      data = [data]
    self.ad.ranging.injectDataForTesting(session_handle, peer_id, data)

  def start_ranging_and_assert_opened(
      self, session_handle: str, preference: RangingPreference
  ):
    """Start ranging with the specified preference and wait for onStarted event.

    Throws:
      CallbackHandlerTimeoutError if ranging does not successfully start.
    """
    self.start_ranging(session_handle, preference)
    self.assert_ranging_event_received(session_handle, Event.OPENED)

  def is_ranging_technology_supported(
      self, ranging_technology: RangingTechnology
  ) -> bool:
    """Checks whether a specific ranging technology is supported by the device"""
    return self.ad.ranging.isTechnologySupported(ranging_technology)

  def is_sdk_at_least(self, min_version: str) -> bool:
    """Checks whether the device's SDK version is at least the target version."""
    sdk_full_str = self.ad.build_info.get('build_version_sdk_full', '')
    if not sdk_full_str:
      sdk_full_str = self.ad.build_info.get('build_version_sdk', '')
    return _is_sdk_at_least(sdk_full_str, min_version)

  def is_flag_enabled(self, flag_name: str) -> bool:
    """Checks whether a specific ranging aconfig flag is enabled."""
    return self.ad.ranging.isRangingFlagEnabled(flag_name)

  def is_ble_cs_tak_enabled(self) -> bool:
    """Checks whether BLE CS TAK feature is enabled via aconfig flag and DeviceConfig / overlay."""
    if not self.is_flag_enabled("rangingBleCsTakBugFixUpdates26Q4"):
      return False

    packages_to_check = [
        "com.google.android.uwb.resources",
        "com.android.uwb.resources",
    ]

    for pkg in packages_to_check:
      try:
        res = self.ad.adb.shell(["cmd", "overlay", "lookup", pkg, f"{pkg}:bool/ble_cs_tak_enabled"])
        if isinstance(res, bytes):
          res = res.decode("utf-8")
        res = res.strip().lower()
        if res == "true":
          return True
        elif res == "false":
          return False
      except Exception as e:
        logging.warning("Failed to look up ble_cs_tak_enabled for %s: %s", pkg, e)

    return False

  def stop_ranging(self, session_handle: str):
    self.ad.ranging.stopRanging(session_handle)

  def assert_closed(self, session_handle: str):
    self.assert_close_ranging_event_received(session_handle)
    self._callback_events.pop(session_handle)

  def stop_ranging_and_assert_closed(self, session_handle: str):
    """Stop ranging and wait for onStopped event.

    Throws:
      CallbackHandlerTimeoutError if ranging was not successfully stopped.
    """
    self.stop_ranging(session_handle)
    self.assert_closed(session_handle)

  def assert_close_ranging_event_received(self, session_handle: str):
    self.assert_ranging_event_received(session_handle, Event.CLOSED)

  def assert_ranging_event_received(
      self,
      session_handle: str,
      event: Event,
      timeout_s: float = CALLBACK_WAIT_TIME_SEC,
  ) -> CallbackEvent:
    """Asserts that the expected event is received before a timeout.

    Args:
      session_handle: identifier for the ranging session.
      event: expected ranging event.
      timeout_s: timeout in seconds.

    Returns:
      The event

    Throws:
      CallbackHandlerTimeoutError if the expected event was not received.
    """
    handler = self._callback_events[session_handle]
    return handler.waitAndGet(event, timeout=timeout_s)

  def assert_motion_event_received(
          self,
          session_handle: str,
          expected_state: MotionState,
          timeout_s: float = CALLBACK_WAIT_TIME_SEC,
  ) -> CallbackEvent:
    """Asserts that the motion event is received before a timeout."""
    event = self.assert_ranging_event_received(
      session_handle, Event.MOTION_RECEIVED, timeout_s
    )
    if event.data["motionState"] != expected_state:
      raise ValueError(
        f"Expected motion state {expected_state}, but got {event.data['motionState']}"
      )
    return event

  def assert_ranging_technology_started(
      self,
      session_handle: str,
      technology: RangingTechnology,
      timeout_s: float = CALLBACK_WAIT_TIME_SEC,
  ) -> CallbackEvent:
    """Asserts that the technology started event is received before a timeout."""
    event = self.assert_ranging_event_received(
        session_handle, Event.STARTED, timeout_s
    )
    if event.data["technology"] != technology:
      raise ValueError(
          f"Expected technology {technology} to be started, but got"
          f" {event.data['technology']}"
    )
    return event

  def assert_ranging_technology_stopped(
      self,
      session_handle: str,
      technology: RangingTechnology,
      timeout_s: float = CALLBACK_WAIT_TIME_SEC,
  ) -> CallbackEvent:
    """Asserts that the technology stopped event is received before a timeout."""
    event = self.assert_ranging_event_received(
        session_handle, Event.STOPPED, timeout_s
    )
    if event.data["technology"] != technology:
      raise ValueError(
          f"Expected technology {technology} to be stopped, but got"
          f" {event.data['technology']}"
    )
    return event

  def verify_received_data_from_peer_using_technologies(
      self,
      session_handle: str,
      peer_id: str,
      technologies: Set[RangingTechnology],
      timeout_s: float = CALLBACK_WAIT_TIME_SEC,
  ) -> bool:
    """Verifies that the peer sends us data from all provided technologies before a timeout.

    Args:
      session_handle: unique identifier for the ranging session.
      peer_id: UUID of the peer.
      technologies: set of ranging technologies over which we want to receive
        data.
      timeout_s: timeout in seconds.

    Returns:
        True if peer was found, False otherwise
    """
    remaining_technologies = copy.deepcopy(technologies)

    def predicate(event):
      technology = event.data["technology"]

      if event.data["peer_id"] == peer_id and technology in copy.deepcopy(
          remaining_technologies
      ):
        remaining_technologies.remove(technology)

      return not bool(remaining_technologies)

    handler = self._callback_events[session_handle]
    try:
      handler.waitForEvent(Event.DATA, predicate, timeout=timeout_s)
      return True
    except Exception:
      return False

  def verify_received_data_from_peer(
      self,
      session_handle: str,
      peer_id: str,
      timeout_s: float = CALLBACK_WAIT_TIME_SEC,
  ) -> bool:
    """Verifies that the peer sends us data using any technology before a timeout.

    Args:
      session_handle: unique identifier for the ranging session.
      peer_id: UUID of the peer.
      timeout_s: timeout in seconds.

    Returns:
        True if peer received data, False otherwise
    """

    def predicate(event):
      return event.data["peer_id"] == peer_id

    handler = self._callback_events[session_handle]
    try:
      handler.waitForEvent(Event.DATA, predicate, timeout=timeout_s)
      return True
    except Exception:
      return False

  def assert_received_dltdoa_message_type(
      self,
      session_handle: str,
      anchor_address: bytes,
      message_type: MessageType,
      timeout_s: float = CALLBACK_WAIT_TIME_SEC,
  ) -> CallbackEvent:
    """Asserts that the anchor sends us measurement of the provided measurement type before a timeout.

    Args:
      session_handle: unique identifier for the ranging session.
      anchor_address: MAC address of the anchor.
      message_type: message type of the measurement.
      timeout_s: timeout in seconds.

    Returns:
      The event

    Throws:
      CallbackHandlerTimeoutError if the expected event was not received.
    """

    def predicate(event):
      return (
          event.data["anchor_address"] == anchor_address and
          event.data["message_type"] == message_type
      )

    handler = self._callback_events[session_handle]
    return handler.waitForEvent(
        Event.DL_TDOA_MEASUREMENT, predicate, timeout=timeout_s)

  def clear_ranging_sessions(self):
    """Stop all ranging sessions and clear callback events"""
    for session_handle in self._callback_events.keys():
      self.ad.ranging.stopRanging(session_handle)

    self._callback_events.clear()

  def get_callback_handler(self, session_handle: str) -> CallbackHandlerV2:
    """Get the mobly CallbackHandler associated with the provided session"""
    return self._callback_events.get(session_handle, None)

  def clear_event_cache(self):
    """Clears all the cached events """
    self.ad.ranging.clearEventCache()

