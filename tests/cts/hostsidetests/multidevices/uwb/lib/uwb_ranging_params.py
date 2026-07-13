"""Class for UWB ranging parameters."""
# pylint: skip-file

import random
import dataclasses
from typing import Any, Dict, List, Optional


class FiraParamEnums:
  """Class for Fira parameter constants."""

  # channels
  UWB_CHANNEL_5 = 5
  UWB_CHANNEL_9 = 9

  # preamble codes
  UWB_PREAMBLE_CODE_INDEX_9 = 9
  UWB_PREAMBLE_CODE_INDEX_10 = 10
  UWB_PREAMBLE_CODE_INDEX_11 = 11
  UWB_PREAMBLE_CODE_INDEX_12 = 12

  # ranging device types
  DEVICE_TYPE_CONTROLEE = 0
  DEVICE_TYPE_CONTROLLER = 1

  # session type
  SESSION_TYPE_RANGING = 0
  SESSION_TYPE_RANGING_AND_IN_BAND_DATA = 1
  SESSION_TYPE_DATA_TRANSFER = 2
  SESSION_TYPE_RANGING_ONLY_PHASE = 3
  SESSION_TYPE_IN_BAND_DATA_PHASE = 4
  SESSION_TYPE_RANGING_WITH_DATA_PHASE = 5
  SESSION_TYPE_HUS_PRIMARY_SESSION = 0x9F
  SESSION_TYPE_DEVICE_TEST_MODE = 0xD0

  # ranging device roles
  DEVICE_ROLE_RESPONDER = 0
  DEVICE_ROLE_INITIATOR = 1

  # multi node modes
  MULTI_NODE_MODE_UNICAST = 0
  MULTI_NODE_MODE_ONE_TO_MANY = 1

  # hopping modes
  HOPPING_MODE_DISABLE = 0
  HOPPING_MODE_FIRA_HOPPING_ENABLE = 1

  # ranging round usage
  RANGING_ROUND_USAGE_SS_TWR_DEFERRED_MODE = 1
  RANGING_ROUND_USAGE_DS_TWR_DEFERRED_MODE = 2
  RANGING_ROUND_USAGE_SS_TWR_NON_DEFERRED_MODE = 3
  RANGING_ROUND_USAGE_DS_TWR_NON_DEFERRED_MODE = 4
  RANGING_ROUND_USAGE_ESS_TWR_NON_DEFERRED_MODE = 7
  RANGING_ROUND_USAGE_ADS_TWR_NON_DEFERRED_MODE = 8
  RANGING_ROUND_USAGE_DATA_TRANSFER_MODE = 9
  RANGING_ROUND_USAGE_HYBRID_RANGING_MODE = 0x0A

  # mac address mode
  MAC_ADDRESS_MODE_2_BYTES = 0
  MAC_ADDRESS_MODE_8_BYTES = 2

  # initiation time in ms
  INITIATION_TIME_MS = 0

  # slot duration rstu
  SLOT_DURATION_RSTU = 2400

  # ranging interval ms
  RANGING_INTERVAL_MS = 200

  # slots per ranging round
  SLOTS_PER_RR = 30

  # in band termination attempt count
  IN_BAND_TERMINATION_ATTEMPT_COUNT = 1

  # aoa report request
  AOA_RESULT_REQUEST_MODE_NO_AOA_REPORT = 0
  AOA_RESULT_REQUEST_MODE_REQ_AOA_RESULTS = 1

  # ranging round retries
  MAX_RANGING_ROUND_RETRIES = 0

  # block stride
  BLOCK_STRIDE_LENGTH = 0

  # list update actions
  MULTICAST_LIST_UPDATE_ACTION_ADD = 0
  MULTICAST_LIST_UPDATE_ACTION_DELETE = 1
  P_STS_MULTICAST_LIST_UPDATE_ACTION_ADD_16_BYTE = 2
  P_STS_MULTICAST_LIST_UPDATE_ACTION_ADD_32_BYTE = 3

  # sts config
  STS_CONFIG_STATIC = 0
  STS_CONFIG_PROVISIONED = 3
  STS_CONFIG_PROVISIONED_FOR_CONTROLEE_INDIVIDUAL_KEY = 4

  # rframe config
  RFRAME_CONFIG_SP0 = 0
  RFRAME_CONFIG_SP1 = 1
  RFRAME_CONFIG_SP3 = 3

  # Link layer mode
  LINK_LAYER_MODE_CONNECTION_LESS_NON_SECURE = 0
  LINK_LAYER_MODE_CONNECTION_LESS_SECURE = 1
  LINK_LAYER_MODE_CONNECTION_ORIENTED_NON_SECURE = 2
  LINK_LAYER_MODE_CONNECTION_ORIENTED_SECURE = 3
  LINK_LAYER_MODE_CONNECTION_LESS_UWBS_UWBS = 4
  LINK_LAYER_MODE_CONNECTION_ORIENTED_UWBS_UWBS = 5

  # ranging ntf config
  RANGE_DATA_NTF_CONFIG_DISABLE = 0
  RANGE_DATA_NTF_CONFIG_ENABLE = 1

  # Data transmission mode
  LINK_LAYER_MODE_BYPASS = 0x00
  LINK_LAYER_MODE_LOGICAL_LINK = 0x01
  CONNECT_ID_UNSPECIFIED = -1

  # PRF mode
  PRF_MODE_BPRF = 0
  PRF_MODE_HPRF = 1
  PRF_MODE_HPRF_HIGH_DATA_RATE = 2

  # 4ab Ranging Mode
  FOUR_AB_RANGING_MODE_DISABLED = 0
  FOUR_AB_RANGING_MODE_RANGING_ONLY = 1
  FOUR_AB_RANGING_MODE_DATA_TRANSFER_ONLY = 2
  FOUR_AB_RANGING_MODE_RANGING_AND_DATA_TRANSFER = 3

  # 4ab PHY Parameter Set
  FOUR_AB_PHY_PARAMETER_SET_0 = 0
  FOUR_AB_PHY_PARAMETER_SET_1 = 1
  FOUR_AB_PHY_PARAMETER_SET_2 = 2
  FOUR_AB_PHY_PARAMETER_SET_3 = 3
  FOUR_AB_PHY_PARAMETER_SET_4 = 4
  FOUR_AB_PHY_PARAMETER_SET_5 = 5
  FOUR_AB_PHY_PARAMETER_SET_6 = 6
  FOUR_AB_PHY_PARAMETER_SET_7 = 7

  # Max Sdu size value
  SDU_SIZE_64_BYTES = 0
  SDU_SIZE_128_BYTES = 1
  SDU_SIZE_192_BYTES = 2
  SDU_SIZE_256_BYTES = 3
  SDU_SIZE_384_BYTES = 4
  SDU_SIZE_512_BYTES = 5
  SDU_SIZE_760_BYTES = 6
  SDU_SIZE_1024_BYTES = 7
  SDU_SIZE_1536_BYTES = 8
  SDU_SIZE_2048_BYTES = 9
  SDU_SIZE_4096_BYTES = 10
  SDU_SIZE_8192_BYTES = 11
  SDU_SIZE_16384_BYTES = 12
  SDU_SIZE_32768_BYTES = 13

  # RangingRoundCapabilityFlag of FiraParams
  HAS_DS_TWR_SUPPORT_MASK = 1
  HAS_SS_TWR_SUPPORT_MASK = 1 << 1
  HAS_OWR_UL_TDOA_SUPPORT_MASK = 1 << 2
  HAS_OWR_DL_TDOA_SUPPORT_MASK = 1 << 3
  HAS_OWR_AOA_SUPPORT_MASK = 1 << 4
  HAS_ESS_TWR_SUPPORT_MASK = 1 << 5
  HAS_ADS_TWR_SUPPORT_MASK = 1 << 6
  HAS_DATA_TRANSFER_SUPPORT_MASK = 1 << 7
  HAS_ALIRO_DS_TWR_DEFERRED_SUPPORT_MASK = 1 << 8
  HAS_SS_TWR_NON_DEFERRED_SUPPORT_MASK = 1 << 9
  HAS_DS_TWR_NON_DEFERRED_SUPPORT_MASK = 1 << 10

  # SchedulingModeCapabilitiesFlag of FiraParams
  HAS_CONTENTION_BASED_RANGING_SUPPORT_MASK = 1
  HAS_TIME_SCHEDULED_RANGING_SUPPORT_MASK = 1 << 1
  HAS_HYBRID_SCHEDULED_RANGING_SUPPORT_MASK = 1 << 2

  # Schedule mode
  CONTENTION_BASED_RANGING = 0
  TIME_SCHEDULED_RANGING = 1
  HYBRID_SCHEDULED_RANGING = 2

  # Identifier for Start of Frame Delimiter (SFD) sequence
  SFD_ID_VALUE_0 = 0
  SFD_ID_VALUE_1 = 1
  SFD_ID_VALUE_2 = 2
  SFD_ID_VALUE_3 = 3
  SFD_ID_VALUE_4 = 4

  # Default ranging round control for time-scheduled ranging
  # - b0: Ranging Result Report Message (RRRM)
  #   - 1: a Controller shall schedule a Responder to send the
  #        Ranging Result Report Message (RRRM) in the Ranging Device
  #        Management List (RDML) (default)
  #   - 0: a Controller shall not schedule a Responder to send the Ranging
  #        Result Report Message (RRRM) in the Ranging Device Management
  #        List (RDML)
  #   - This bit shall be ignored by a Controlee
  # - b1: Control Message (CM)
  #   - 1: a Controller shall send a Control Message (CM) in-band and a
  #        Controlee shall expect a CM in-band (always set to 1)
  # - b2: Ranging Control Phase (RCP)
  #   - 0: Ranging Control Phase (RCP) is included in Ranging Phase (RP)
  #        (default)
  #   - 1: Ranging Control Phase (RCP) is excluded from Ranging Phase (RP)
  # - b6: Measurement Report Phase (MRP)
  #   - UWBS shall ignore this bit
  # - b7: Measurement Report Message (MRM)
  #   - 0: a Controller shall schedule Measurement Report Message (MRM) to be
  #        sent from the Initiator to the Responder(s) in the Ranging Device
  #        Management List (RDML) (default)
  #   - 1: a Controller shall schedule Measurement Report Message (MRM) to be
  #        sent from the Responder(s) to the Initiator in the Ranging Device
  #        Management List (RDML)
  DEFAULT_TIME_SCHEDULED_RANGING_ROUND_CONTROL = 0x03

  # Default ranging round control for contention-based ranging
  # - b0: Ranging Result Report Message (RRRM)
  #   - UWBS shall ignore this bit
  # - b1: Control Message (CM)
  #   - 1: a Controller shall send a Control Message (CM) in-band and a
  #        Controlee shall expect a CM in-band (always set to 1)
  # - b2: Ranging Control Phase (RCP)
  #   - 1: Ranging Control Phase (RCP) is excluded from Ranging Phase (RP)
  #        (always set to 1)
  # - b6: Measurement Report Phase (MRP)
  #   - 0: Measurement Report Phase (MRP) is not present (default)
  #   - 1: Measurement Report Phase (MRP) is present
  # - b7: Measurement Report Message (MRM)
  #   - UWBS shall ignore this bit
  DEFAULT_CONTENTION_BASED_RANGING_ROUND_CONTROL = 0x06


@dataclasses.dataclass
class UwbRangingReconfigureParams():
  """Class for UWB ranging reconfigure parameters.

  Attributes:
    action: Type of reconfigure action.
    address_list: new address list.
    block_stride_length: block stride length
    sub_session_id_list: provisioned sts sub session id list.
    sub_session_key_list: provisioned sts sub session key list.
  """
  action: Optional[int] = None
  address_list: Optional[List[List[int]]] = None
  block_stride_length: Optional[int] = None
  sub_session_id_list: Optional[List[int]] = None
  sub_session_key_list: Optional[List[int]] = None

  def to_dict(self) -> Dict[str, Any]:
    """Returns UWB ranging reconfigure parameters in dictionary for sl4a.

    Returns:
      UWB ranging reconfigure parameters in dictionary.
    """
    reconfigure_params = {}
    if self.address_list is not None:
      reconfigure_params["action"] = self.action
      reconfigure_params["addressList"] = self.address_list
      if self.sub_session_id_list is not None:
        reconfigure_params["subSessionIdList"] = self.sub_session_id_list
      if self.sub_session_key_list is not None:
        reconfigure_params["subSessionKeyList"] = self.sub_session_key_list
    elif self.block_stride_length is not None:
      reconfigure_params["blockStrideLength"] = self.block_stride_length
    return reconfigure_params


@dataclasses.dataclass
class UwbRangingControleeParams():
  """Class for UWB ranging controlee parameters.

  Attributes:
    action: Type of reconfigure action.
    address_list: new address list.
    sub_session_id_list: provisioned sts sub session id list.
    sub_session_key_list: provisioned sts sub session key list.
  """
  action: Optional[int] = None
  address_list: Optional[List[List[int]]] = None
  sub_session_id_list: Optional[List[int]] = None
  sub_session_key_list: Optional[List[int]] = None

  def to_dict(self) -> Dict[str, Any]:
    """Returns UWB ranging controlee parameters in dictionary for sl4a.

    Returns:
      UWB ranging controlee parameters in dictionary.
    """
    controlee_params = {}
    if self.action is not None:
      controlee_params["action"] = self.action
    if self.address_list is not None:
      controlee_params["addressList"] = self.address_list
    if self.sub_session_id_list is not None:
      controlee_params["subSessionIdList"] = self.sub_session_id_list
    if self.sub_session_key_list is not None:
      controlee_params["subSessionKeyList"] = self.sub_session_key_list
    return controlee_params


@dataclasses.dataclass
class UwbRangingParams():
  """Class for Uwb ranging parameters.

  Attributes:
    device_type: Type of ranging device - Controller or Controlee.
    device_role: Role of ranging device - Initiator or Responder.
    device_address: Address of the UWB device.
    destination_addresses: List of UWB peer addresses.
    channel: Channel for ranging. Possible values 5 or 9.
    preamble: Preamble for ranging.
    ranging_round_usage : Ranging Round Usage values.
    hopping_mode : Hopping modes.
    mac_address_mode : MAC address modes.
    initiation_time_ms : Initiation Time in ms.
    slot_duration_rstu : Slot duration RSTU.
    ranging_interval_ms : Ranging interval in ms.
    slots_per_ranging_round : Slots per Ranging Round.
    in_band_termination_attempt_count : In Band Termination Attempt count.
    aoa_result_request : AOA report request.
    max_ranging_round_retries : Max Ranging round retries.
    block_stride_length: Block Stride Length
    session_id: Ranging session ID.
    multi_node_mode: Ranging mode. Possible values 1 to 1 or 1 to many.
    vendor_id: Ranging device vendor ID.
    static_sts_iv: Static STS value.
    sts_config: STS config.
    session_key: Provisioned sts session key.
    sub_session_id: Ranging sub session ID.
    sub_session_key: Ranging sub session key.
    range_data_ntf_config: Range data ntf config.
    rframe_config: Ranging frame config.
    link_layer_mode: Data transmission mode
    session_type: Ranging session type
    schedule_mode: Schedule mode
    ranging_round_control: Ranging round control
    sfd_id: Identifier for Start of Frame Delimiter (SFD) sequence
    min_cap_size: Minimum CAP size
    max_cap_size: Maximum CAP size

  Example:
      An example of UWB ranging parameters passed to sl4a is below.

      self.initiator_params = {
        "sessionId": 10,
        "deviceType": FiraParamEnums.RANGING_DEVICE_TYPE_CONTROLLER,
        "deviceRole": FiraParamEnums.RANGING_DEVICE_ROLE_INITIATOR,
        "multiNodeMode": FiraParamEnums.MULTI_NODE_MODE_ONE_TO_MANY,
        "channel": FiraParamEnums.UWB_CHANNEL_9,
        "deviceAddress": [1, 2],
        "destinationAddresses": [[3, 4],],
        "vendorId": [5, 6],
        "staticStsIV": [5, 6, 7, 8, 9, 10],
      }

      The UwbRangingParams are passed to UwbManagerFacade#openRaningSession()
      from the open_ranging() method as a JSONObject.
      These are converted to FiraOpenSessionParams using
      UwbManagerFacade#generateFiraOpenSessionParams().
      If some of the values are skipped in the params, default values are used.
      Please see com/google/uwb/support/fira/FiraParams.java for more details
      on the default values.

      If the passed params are invalid, then open_ranging() will fail.
  """

  device_type: int
  device_role: int
  device_address: List[int]
  destination_addresses: Optional[List[List[int]]] = None
  session_id: int = random.randint(100, 0x7FFFFFFF)
  channel: int = FiraParamEnums.UWB_CHANNEL_9
  preamble: int = random.randint(9,12)
  multi_node_mode: int = FiraParamEnums.MULTI_NODE_MODE_ONE_TO_MANY
  ranging_round_usage: int = (
      FiraParamEnums.RANGING_ROUND_USAGE_DS_TWR_DEFERRED_MODE
  )
  mac_address_mode: int = FiraParamEnums.MAC_ADDRESS_MODE_2_BYTES
  initiation_time_ms: int = FiraParamEnums.INITIATION_TIME_MS
  slot_duration_rstu: int = FiraParamEnums.SLOT_DURATION_RSTU
  ranging_interval_ms: int = FiraParamEnums.RANGING_INTERVAL_MS
  slots_per_ranging_round: int = FiraParamEnums.SLOTS_PER_RR
  in_band_termination_attempt_count: int = (
      FiraParamEnums.IN_BAND_TERMINATION_ATTEMPT_COUNT
  )
  aoa_result_request: int = (
      FiraParamEnums.AOA_RESULT_REQUEST_MODE_REQ_AOA_RESULTS
  )
  hopping_mode: int = FiraParamEnums.HOPPING_MODE_FIRA_HOPPING_ENABLE
  max_ranging_round_retries: int = FiraParamEnums.MAX_RANGING_ROUND_RETRIES
  block_stride_length: int = FiraParamEnums.BLOCK_STRIDE_LENGTH
  vendor_id: List[int] = dataclasses.field(default_factory=lambda: [5, 6])
  static_sts_iv: List[int] = dataclasses.field(
      default_factory=lambda: [5, 6, 7, 8, 9, 10])
  sts_config: int = FiraParamEnums.STS_CONFIG_STATIC
  session_key: List[int] = dataclasses.field(
      default_factory=lambda: [1, 2, 3, 4, 5, 6, 7, 8, 8, 7, 6, 5, 4, 3, 2, 1]
  )
  sub_session_id: Optional[int] = None
  sub_session_key: Optional[List[int]] = None
  rframe_config: int = FiraParamEnums.RFRAME_CONFIG_SP3
  session_type: int = FiraParamEnums.SESSION_TYPE_RANGING
  link_layer_mode: int = FiraParamEnums.LINK_LAYER_MODE_BYPASS
  range_data_ntf_config: int = FiraParamEnums.RANGE_DATA_NTF_CONFIG_ENABLE
  session_data_transfer_status_ntf_config: bool = True
  rangingErrorStreakTimeoutMs: int = 10000
  schedule_mode: Optional[int] = None
  ranging_round_control: Optional[int] = None
  sfd_id: Optional[int] = None
  min_cap_size: Optional[int] = None
  max_cap_size: Optional[int] = None
  prf_mode: Optional[int] = None
  four_ab_num_fragments: Optional[int] = None
  four_ab_nb_channel: Optional[int] = None
  four_ab_cca_mode: Optional[bool] = None
  four_ab_cca_duration: Optional[int] = None
  four_ab_ranging_mode: Optional[int] = None
  four_ab_phy_parameter_set: Optional[int] = None
  four_ab_rp_slot_nb: Optional[int] = None
  four_ab_rsf_code_idx: Optional[int] = None
  four_ab_rsf_zeros: Optional[int] = None
  four_ab_msr: Optional[int] = None
  four_ab_rif_length: Optional[int] = None
  four_ab_report_mode: Optional[int] = None
  four_ab_device_irk: Optional[List[int]] = None
  four_ab_dst_irk: Optional[List[int]] = None
  four_ab_dst_rpa_prand: Optional[List[int]] = None

  def to_dict(self) -> Dict[str, Any]:
    """Returns UWB ranging parameters in dictionary for sl4a.

    Returns:
      UWB ranging parameters in dictionary.
    """
    dict = {
        "deviceType": self.device_type,
        "deviceRole": self.device_role,
        "deviceAddress": self.device_address,
        "channel": self.channel,
        "preamble": self.preamble,
        "rangingRoundUsage": self.ranging_round_usage,
        "macAddressMode": self.mac_address_mode,
        "initiationTimeMs": self.initiation_time_ms,
        "slotDurationRstu": self.slot_duration_rstu,
        "slotsPerRangingRound": self.slots_per_ranging_round,
        "rangingIntervalMs": self.ranging_interval_ms,
        "hoppingMode": self.hopping_mode,
        "rframeConfig": self.rframe_config,
        "maxRangingRoundRetries": self.max_ranging_round_retries,
        "inBandTerminationAttemptCount": self.in_band_termination_attempt_count,
        "aoaResultRequest": self.aoa_result_request,
        "blockStrideLength": self.block_stride_length,
        "sessionId": self.session_id,
        "multiNodeMode": self.multi_node_mode,
        "vendorId": self.vendor_id,
        "staticStsIV": self.static_sts_iv,
        "stsConfig": self.sts_config,
        "sessionKey": self.session_key,
        "rangeDataNtfConfig": self.range_data_ntf_config,
        "linkLayerMode": self.link_layer_mode,
        "sessionType": self.session_type,
        "sessionDataTransferStatusNtfConfig": self.session_data_transfer_status_ntf_config,
        "rangingErrorStreakTimeoutMs": self.rangingErrorStreakTimeoutMs
    }
    if self.destination_addresses is not None:
      dict["destinationAddresses"] = self.destination_addresses
    if self.sub_session_id is not None:
      dict["subSessionId"] = self.sub_session_id
    if self.sub_session_key is not None:
      dict["subSessionKey"] = self.sub_session_key
    if self.schedule_mode is not None:
      dict["scheduleMode"] = self.schedule_mode
    if self.ranging_round_control is not None:
      dict["rangingRoundControl"] = self.ranging_round_control
    if self.sfd_id is not None:
      dict["sfdId"] = self.sfd_id
    if self.min_cap_size is not None:
      dict["minCapSize"] = self.min_cap_size
    if self.max_cap_size is not None:
      dict["maxCapSize"] = self.max_cap_size
    if self.prf_mode is not None:
      dict["prfMode"] = self.prf_mode
    if self.four_ab_num_fragments is not None:
      dict["fourAbNumFragments"] = self.four_ab_num_fragments
    if self.four_ab_nb_channel is not None:
      dict["fourAbNbChannel"] = self.four_ab_nb_channel
    if self.four_ab_cca_mode is not None:
      dict["fourAbCcaMode"] = self.four_ab_cca_mode
    if self.four_ab_cca_duration is not None:
      dict["fourAbCcaDuration"] = self.four_ab_cca_duration
    if self.four_ab_ranging_mode is not None:
      dict["fourAbRangingMode"] = self.four_ab_ranging_mode
    if self.four_ab_phy_parameter_set is not None:
      dict["fourAbPhyParameterSet"] = self.four_ab_phy_parameter_set
    if self.four_ab_rp_slot_nb is not None:
      dict["fourAbRpSlotNb"] = self.four_ab_rp_slot_nb
    if self.four_ab_rsf_code_idx is not None:
      dict["fourAbRsfCodeIdx"] = self.four_ab_rsf_code_idx
    if self.four_ab_rsf_zeros is not None:
      dict["fourAbRsfZeros"] = self.four_ab_rsf_zeros
    if self.four_ab_msr is not None:
      dict["fourAbMsr"] = self.four_ab_msr
    if self.four_ab_rif_length is not None:
      dict["fourAbRifLength"] = self.four_ab_rif_length
    if self.four_ab_report_mode is not None:
      dict["fourAbReportMode"] = self.four_ab_report_mode
    if self.four_ab_device_irk is not None:
      dict["fourAbDeviceIrk"] = self.four_ab_device_irk
    if self.four_ab_dst_irk is not None:
      dict["fourAbDstIrk"] = self.four_ab_dst_irk
    if self.four_ab_dst_rpa_prand is not None:
      dict["fourAbDstRpaPrand"] = self.four_ab_dst_rpa_prand
    return dict

  def update(self, **kwargs: Any):
    """Updates the UWB parameters with the new values.

    Args:
      **kwargs: uwb attributes with new values.
    """
    for key, value in kwargs.items():
      if hasattr(self, key):
        setattr(self, key, value)
