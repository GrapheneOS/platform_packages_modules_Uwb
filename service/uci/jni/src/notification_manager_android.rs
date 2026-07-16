// Copyright 2022, The Android Open Source Project
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

//! Implementation of NotificationManagerAndroid and its builder.

use crate::jclass_name::{
    MULTICAST_LIST_UPDATE_STATUS_CLASS, RFTEST_LOOPBACK_CLASS, RFTEST_PERIODIC_TX_CLASS,
    RFTEST_PER_RX_CLASS, RFTEST_RX_CLASS, RFTEST_SR_RX_CLASS, RFTEST_SS_TWR_CLASS,
    UWB_4AB_NB_MMS_MEASUREMENT_CLASS, UWB_DL_TDOA_MEASUREMENT_CLASS, UWB_OWR_AOA_MEASUREMENT_CLASS,
    UWB_RADAR_DATA_CLASS, UWB_RADAR_SWEEP_DATA_CLASS, UWB_RANGING_DATA_CLASS,
    UWB_TWO_WAY_MEASUREMENT_CLASS,
};

use jni::errors::Error as JNIError;
use jni::objects::{GlobalRef, JClass, JMethodID, JObject, JValue};
use jni::signature::TypeSignature;
use jni::sys::jvalue;
use jni::{AttachGuard, JavaVM};
use log::{debug, error};
use std::collections::HashMap;

use std::sync::Arc;
use uwb_core::error::{Error as UwbError, Result as UwbResult};
use uwb_core::params::{ControleeStatusList, UwbAddress};
use uwb_core::uci::uci_manager_sync::{NotificationManager, NotificationManagerBuilder};
use uwb_core::uci::{
    BypassModeData, CoreNotification, DataRcvNotification, LogicalLinkModeData,
    RadarDataRcvNotification, RangingMeasurements, RfTestLoopbackData, RfTestNotification,
    RfTestPerRxData, RfTestRxData, RfTestSrRxData, RfTestSsTwrData, SessionNotification,
    SessionRangeData,
};
use uwb_uci_packets::{
    radar_bytes_per_sample_value, ControleeDeviceRole, ExtendedAddressDlTdoaRangingMeasurement,
    ExtendedAddressDlTdoaRangingMeasurementV2, ExtendedAddressOwrAoaRangingMeasurement,
    ExtendedAddressTwoWayRangingMeasurement, LinkLayerMode, MacAddressIndicator,
    RangingMeasurementType, SessionState, ShortAddressDlTdoaRangingMeasurement,
    ShortAddressDlTdoaRangingMeasurementV2, ShortAddressOwrAoaRangingMeasurement,
    ShortAddressTwoWayRangingMeasurement, StatusCode,
};

// Byte size of mac address length:
const SHORT_MAC_ADDRESS_LEN: i32 = 2;
const EXTENDED_MAC_ADDRESS_LEN: i32 = 8;
const MAX_RADAR_VENDOR_DATA_LEN: i32 = 256;

// Maximum allowed number of Java Object to be allocated inside with_local_frame
const MAX_JAVA_OBJECTS_CAPACITY: i32 = 50;

#[derive(Debug, PartialEq)]
enum MacAddress {
    Short(u16),
    Extended(u64),
}
impl MacAddress {
    fn into_ne_bytes(self) -> Vec<u8> {
        match self {
            MacAddress::Short(val) => val.to_ne_bytes().into(),
            MacAddress::Extended(val) => val.to_ne_bytes().into(),
        }
    }
}

struct TwoWayRangingMeasurement {
    mac_address: MacAddress,
    status: StatusCode,
    nlos: u8,
    distance: u16,
    aoa_azimuth: u16,
    aoa_azimuth_fom: u8,
    aoa_elevation: u16,
    aoa_elevation_fom: u8,
    aoa_destination_azimuth: u16,
    aoa_destination_azimuth_fom: u8,
    aoa_destination_elevation: u16,
    aoa_destination_elevation_fom: u8,
    slot_index: u8,
    rssi: u8,
}

struct OwrAoaRangingMeasurement {
    mac_address: MacAddress,
    status: StatusCode,
    nlos: u8,
    frame_sequence_number: u8,
    block_index: u16,
    aoa_azimuth: u16,
    aoa_azimuth_fom: u8,
    aoa_elevation: u16,
    aoa_elevation_fom: u8,
}

impl From<ShortAddressTwoWayRangingMeasurement> for TwoWayRangingMeasurement {
    fn from(measurement: ShortAddressTwoWayRangingMeasurement) -> Self {
        TwoWayRangingMeasurement {
            mac_address: MacAddress::Short(measurement.mac_address),
            status: (measurement.status),
            nlos: (measurement.nlos),
            distance: (measurement.distance),
            aoa_azimuth: (measurement.aoa_azimuth),
            aoa_azimuth_fom: (measurement.aoa_azimuth_fom),
            aoa_elevation: (measurement.aoa_elevation),
            aoa_elevation_fom: (measurement.aoa_elevation_fom),
            aoa_destination_azimuth: (measurement.aoa_destination_azimuth),
            aoa_destination_azimuth_fom: (measurement.aoa_destination_azimuth_fom),
            aoa_destination_elevation: (measurement.aoa_destination_elevation),
            aoa_destination_elevation_fom: (measurement.aoa_destination_elevation_fom),
            slot_index: (measurement.slot_index),
            rssi: (measurement.rssi),
        }
    }
}

impl From<ExtendedAddressTwoWayRangingMeasurement> for TwoWayRangingMeasurement {
    fn from(measurement: ExtendedAddressTwoWayRangingMeasurement) -> Self {
        TwoWayRangingMeasurement {
            mac_address: MacAddress::Extended(measurement.mac_address),
            status: (measurement.status),
            nlos: (measurement.nlos),
            distance: (measurement.distance),
            aoa_azimuth: (measurement.aoa_azimuth),
            aoa_azimuth_fom: (measurement.aoa_azimuth_fom),
            aoa_elevation: (measurement.aoa_elevation),
            aoa_elevation_fom: (measurement.aoa_elevation_fom),
            aoa_destination_azimuth: (measurement.aoa_destination_azimuth),
            aoa_destination_azimuth_fom: (measurement.aoa_destination_azimuth_fom),
            aoa_destination_elevation: (measurement.aoa_destination_elevation),
            aoa_destination_elevation_fom: (measurement.aoa_destination_elevation_fom),
            slot_index: (measurement.slot_index),
            rssi: (measurement.rssi),
        }
    }
}

impl From<ShortAddressOwrAoaRangingMeasurement> for OwrAoaRangingMeasurement {
    fn from(measurement: ShortAddressOwrAoaRangingMeasurement) -> Self {
        OwrAoaRangingMeasurement {
            mac_address: MacAddress::Short(measurement.mac_address),
            status: (measurement.status),
            nlos: (measurement.nlos),
            frame_sequence_number: (measurement.frame_sequence_number),
            block_index: (measurement.block_index),
            aoa_azimuth: (measurement.aoa_azimuth),
            aoa_azimuth_fom: (measurement.aoa_azimuth_fom),
            aoa_elevation: (measurement.aoa_elevation),
            aoa_elevation_fom: (measurement.aoa_elevation_fom),
        }
    }
}

impl From<ExtendedAddressOwrAoaRangingMeasurement> for OwrAoaRangingMeasurement {
    fn from(measurement: ExtendedAddressOwrAoaRangingMeasurement) -> Self {
        OwrAoaRangingMeasurement {
            mac_address: MacAddress::Extended(measurement.mac_address),
            status: (measurement.status),
            nlos: (measurement.nlos),
            frame_sequence_number: (measurement.frame_sequence_number),
            block_index: (measurement.block_index),
            aoa_azimuth: (measurement.aoa_azimuth),
            aoa_azimuth_fom: (measurement.aoa_azimuth_fom),
            aoa_elevation: (measurement.aoa_elevation),
            aoa_elevation_fom: (measurement.aoa_elevation_fom),
        }
    }
}

struct DlTdoaRangingMeasurement {
    mac_address: MacAddress,
    pub status: u8,
    pub message_type: u8,
    pub message_control: u16,
    pub block_index: u16,
    pub round_index: u8,
    pub nlos: u8,
    pub aoa_azimuth: u16,
    pub aoa_azimuth_fom: u8,
    pub aoa_elevation: u16,
    pub aoa_elevation_fom: u8,
    pub rssi: u8,
    pub tx_timestamp: u64,
    pub rx_timestamp: u64,
    pub tx_timestamp_v2: Vec<u8>,
    pub rx_timestamp_v2: Vec<u8>,
    pub anchor_cfo: u16,
    pub cfo: u16,
    pub initiator_reply_time: u32,
    pub responder_reply_time: u32,
    pub initiator_responder_tof: u16,
    pub dt_anchor_location: Vec<u8>,
    pub ranging_rounds: Vec<u8>,
    pub supercluster_id: i32,
}

impl From<ExtendedAddressDlTdoaRangingMeasurement> for DlTdoaRangingMeasurement {
    fn from(measurement: ExtendedAddressDlTdoaRangingMeasurement) -> Self {
        DlTdoaRangingMeasurement {
            mac_address: MacAddress::Extended(measurement.mac_address),
            status: (measurement.measurement.status),
            message_type: (measurement.measurement.message_type),
            message_control: (measurement.measurement.message_control),
            block_index: (measurement.measurement.block_index),
            round_index: (measurement.measurement.round_index),
            nlos: (measurement.measurement.nlos),
            aoa_azimuth: (measurement.measurement.aoa_azimuth),
            aoa_azimuth_fom: (measurement.measurement.aoa_azimuth_fom),
            aoa_elevation: (measurement.measurement.aoa_elevation),
            aoa_elevation_fom: (measurement.measurement.aoa_elevation_fom),
            rssi: (measurement.measurement.rssi),
            tx_timestamp: (measurement.measurement.tx_timestamp),
            rx_timestamp: (measurement.measurement.rx_timestamp),
            tx_timestamp_v2: Vec::new(),
            rx_timestamp_v2: Vec::new(),
            anchor_cfo: (measurement.measurement.anchor_cfo),
            cfo: (measurement.measurement.cfo),
            initiator_reply_time: (measurement.measurement.initiator_reply_time),
            responder_reply_time: (measurement.measurement.responder_reply_time),
            initiator_responder_tof: (measurement.measurement.initiator_responder_tof),
            dt_anchor_location: (measurement.measurement.dt_anchor_location),
            ranging_rounds: (measurement.measurement.ranging_rounds),
            supercluster_id: i32::MAX,
        }
    }
}

impl From<ExtendedAddressDlTdoaRangingMeasurementV2> for DlTdoaRangingMeasurement {
    fn from(measurement: ExtendedAddressDlTdoaRangingMeasurementV2) -> Self {
        DlTdoaRangingMeasurement {
            mac_address: MacAddress::Extended(measurement.mac_address),
            status: (measurement.measurement.status),
            message_type: (measurement.measurement.message_type),
            message_control: (measurement.measurement.message_control as u16),
            block_index: (measurement.measurement.block_index),
            round_index: (measurement.measurement.round_index),
            nlos: (measurement.measurement.nlos),
            aoa_azimuth: (measurement.measurement.aoa_azimuth),
            aoa_azimuth_fom: (measurement.measurement.aoa_azimuth_fom),
            aoa_elevation: (measurement.measurement.aoa_elevation),
            aoa_elevation_fom: (measurement.measurement.aoa_elevation_fom),
            rssi: (measurement.measurement.rssi),
            tx_timestamp: 0,
            rx_timestamp: 0,
            tx_timestamp_v2: (measurement.measurement.tx_timestamp.clone()),
            rx_timestamp_v2: (measurement.measurement.rx_timestamp.clone()),
            anchor_cfo: (measurement.measurement.anchor_cfo),
            cfo: (measurement.measurement.cfo),
            initiator_reply_time: (measurement.measurement.initiator_reply_time),
            responder_reply_time: (measurement.measurement.responder_reply_time),
            initiator_responder_tof: (measurement.measurement.initiator_responder_tof),
            dt_anchor_location: (measurement.measurement.anchor_location.clone()),
            ranging_rounds: (measurement.measurement.ranging_rounds.clone()),
            supercluster_id: (measurement
                .measurement
                .supercluster_id
                .map(i32::from)
                .unwrap_or(i32::MAX)),
        }
    }
}

impl From<ShortAddressDlTdoaRangingMeasurement> for DlTdoaRangingMeasurement {
    fn from(measurement: ShortAddressDlTdoaRangingMeasurement) -> Self {
        DlTdoaRangingMeasurement {
            mac_address: MacAddress::Short(measurement.mac_address),
            status: (measurement.measurement.status),
            message_type: (measurement.measurement.message_type),
            message_control: (measurement.measurement.message_control),
            block_index: (measurement.measurement.block_index),
            round_index: (measurement.measurement.round_index),
            nlos: (measurement.measurement.nlos),
            aoa_azimuth: (measurement.measurement.aoa_azimuth),
            aoa_azimuth_fom: (measurement.measurement.aoa_azimuth_fom),
            aoa_elevation: (measurement.measurement.aoa_elevation),
            aoa_elevation_fom: (measurement.measurement.aoa_elevation_fom),
            rssi: (measurement.measurement.rssi),
            tx_timestamp: (measurement.measurement.tx_timestamp),
            rx_timestamp: (measurement.measurement.rx_timestamp),
            tx_timestamp_v2: Vec::new(),
            rx_timestamp_v2: Vec::new(),
            anchor_cfo: (measurement.measurement.anchor_cfo),
            cfo: (measurement.measurement.cfo),
            initiator_reply_time: (measurement.measurement.initiator_reply_time),
            responder_reply_time: (measurement.measurement.responder_reply_time),
            initiator_responder_tof: (measurement.measurement.initiator_responder_tof),
            dt_anchor_location: (measurement.measurement.dt_anchor_location),
            ranging_rounds: (measurement.measurement.ranging_rounds),
            supercluster_id: i32::MAX,
        }
    }
}

impl From<ShortAddressDlTdoaRangingMeasurementV2> for DlTdoaRangingMeasurement {
    fn from(measurement: ShortAddressDlTdoaRangingMeasurementV2) -> Self {
        DlTdoaRangingMeasurement {
            mac_address: MacAddress::Short(measurement.mac_address),
            status: (measurement.measurement.status),
            message_type: (measurement.measurement.message_type),
            message_control: (measurement.measurement.message_control as u16),
            block_index: (measurement.measurement.block_index),
            round_index: (measurement.measurement.round_index),
            nlos: (measurement.measurement.nlos),
            aoa_azimuth: (measurement.measurement.aoa_azimuth),
            aoa_azimuth_fom: (measurement.measurement.aoa_azimuth_fom),
            aoa_elevation: (measurement.measurement.aoa_elevation),
            aoa_elevation_fom: (measurement.measurement.aoa_elevation_fom),
            rssi: (measurement.measurement.rssi),
            tx_timestamp: 0,
            rx_timestamp: 0,
            tx_timestamp_v2: (measurement.measurement.tx_timestamp.clone()),
            rx_timestamp_v2: (measurement.measurement.rx_timestamp.clone()),
            anchor_cfo: (measurement.measurement.anchor_cfo),
            cfo: (measurement.measurement.cfo),
            initiator_reply_time: (measurement.measurement.initiator_reply_time),
            responder_reply_time: (measurement.measurement.responder_reply_time),
            initiator_responder_tof: (measurement.measurement.initiator_responder_tof),
            dt_anchor_location: (measurement.measurement.anchor_location.clone()),
            ranging_rounds: (measurement.measurement.ranging_rounds.clone()),
            supercluster_id: (measurement
                .measurement
                .supercluster_id
                .map(i32::from)
                .unwrap_or(i32::MAX)),
        }
    }
}

pub(crate) struct NotificationManagerAndroid {
    pub chip_id: String,
    // 'static annotation is needed as env is 'sent' by tokio::task::spawn_local.
    pub env: AttachGuard<'static>,
    /// Global reference to the class loader object (java/lang/ClassLoader) from the java thread
    /// that local java UCI classes can be loaded.
    /// See http://yangyingchao.github.io/android/2015/01/13/Android-JNI-FindClass-Error.html
    pub class_loader_obj: GlobalRef,
    /// Global reference to the java class holding the various UCI notification callback functions.
    pub callback_obj: GlobalRef,
    // *_jmethod_id are cached for faster callback using call_method_unchecked
    pub jmethod_id_map: HashMap<String, JMethodID>,
    // jclass are cached for faster callback
    pub jclass_map: HashMap<String, GlobalRef>,
}

// TODO(b/246678053): Need to add callbacks for Data Packet Rx, and Data Packet Tx events (like
// DATA_CREDIT_NTF, DATA_STATUS_NTF).
impl NotificationManagerAndroid {
    /// Finds JClass stored in jclass map. Should be a member function, but disjoint field borrow
    /// checker fails and mutability of individual fields has to be annotated.
    fn find_local_class<'a>(
        jclass_map: &'a mut HashMap<String, GlobalRef>,
        class_loader_obj: &GlobalRef,
        env: &mut AttachGuard<'static>,
        class_name: &str,
    ) -> Result<&'a JClass<'static>, JNIError> {
        // Look for cached class
        if jclass_map.get(class_name).is_none() {
            // Find class using the class loader object, needed as this call is initiated from a
            // different native thread.

            let env_class_name = env.new_string(class_name).map_err(|e| {
                error!("UCI JNI: failed to create Java String: {e:?}");
                e
            })?;
            let class_value = env
                .call_method(
                    class_loader_obj.as_obj(),
                    "findClass",
                    "(Ljava/lang/String;)Ljava/lang/Class;",
                    &[JValue::Object(&env_class_name)],
                )
                .map_err(|e| {
                    error!("UCI JNI: failed to find java class {class_name}: {e:?}");
                    e
                })?;
            let jclass = match class_value.l() {
                Ok(obj) => Ok(JClass::from(obj)),
                Err(e) => {
                    error!("UCI JNI: failed to find java class {class_name}: {e:?}");
                    Err(e)
                }
            }?;
            // Cache JClass as a global reference.
            jclass_map.insert(
                class_name.to_owned(),
                env.new_global_ref(jclass).map_err(|e| {
                    error!("UCI JNI: global reference conversion failed: {e:?}");
                    e
                })?,
            );
        }
        // Return JClass
        Ok(jclass_map.get(class_name).unwrap().as_obj().into())
    }

    fn cached_jni_call(
        &mut self,
        name: &str,
        sig: &str,
        args: &[jvalue],
    ) -> Result<JObject<'_>, JNIError> {
        debug!("UCI JNI: callback {name}");
        let type_signature = TypeSignature::from_str(sig).map_err(|e| {
            error!("UCI JNI: Invalid type signature: {e:?}");
            e
        })?;
        if type_signature.args.len() != args.len() {
            error!(
                "UCI: type_signature requires {} args, but {} is provided",
                type_signature.args.len(),
                args.len()
            );
            return Err(jni::errors::Error::InvalidArgList(type_signature));
        }
        let name_signature = name.to_owned() + sig;
        let class = self.env.get_object_class(self.callback_obj.as_obj())?;
        if !self.jmethod_id_map.contains_key(&name_signature) {
            self.jmethod_id_map.insert(
                name_signature.clone(),
                self.env.get_method_id(class, name, sig).map_err(|e| {
                    error!("UCI JNI: failed to get method: {e:?}");
                    e
                })?,
            );
        }

        // SAFETY: THIS IS NOT CURRENTLY SAFE. IT WAS NOT SAFE BEFORE WE UPDATED.
        //
        // The method does not check the incoming values against the type signature, nor does it
        // have any reason to believe they are real values and not wild pointers as it is accepting
        // `jvalue`.
        //
        // With 0.22, it will be easier to make this safe, and it's no less safe than it was
        // before, so we'll fix it then.
        match unsafe {
            self.env.call_method_unchecked(
                self.callback_obj.as_obj(),
                self.jmethod_id_map.get(&name_signature).unwrap().to_owned(),
                type_signature.ret,
                args,
            )
        } {
            Ok(_) => Ok(JObject::null()),
            Err(e) => {
                error!("UCI JNI: callback {name} failed!");
                if let JNIError::JavaException = e {
                    let _ = self.env.exception_clear();
                }
                Err(e)
            }
        }
    }

    fn on_session_status_notification(
        &mut self,
        session_id: u32,
        session_token: u32,
        session_state: SessionState,
        reason_code: u8,
    ) -> Result<JObject<'_>, JNIError> {
        self.cached_jni_call(
            "onSessionStatusNotificationReceived",
            "(JIII)V",
            &[
                JValue::Long(session_id as i64).as_jni(),
                JValue::Int(session_token as i32).as_jni(),
                JValue::Int(session_state as i32).as_jni(),
                JValue::Int(reason_code as i32).as_jni(),
            ],
        )
    }

    fn on_session_update_multicast_notification(
        &mut self,
        session_id: u32,
        remaining_multicast_list_size: usize,
        status_list: ControleeStatusList,
    ) -> Result<JObject<'_>, JNIError> {
        let remaining_multicast_list_size: i32 =
            remaining_multicast_list_size.try_into().map_err(|_| JNIError::InvalidCtorReturn)?;
        let mac_address_vec: Vec<[u8; 2]>;
        let subsession_id_vec: Vec<_>;
        let status_vec: Vec<_>;
        let count: i32;
        match status_list {
            ControleeStatusList::V1(status_list) => {
                count = status_list.len().try_into().map_err(|_| JNIError::InvalidCtorReturn)?;
                (mac_address_vec, (subsession_id_vec, status_vec)) = status_list
                    .into_iter()
                    .map(|cs| (cs.mac_address, (cs.subsession_id as i64, i32::from(cs.status))))
                    .unzip();
            }
            ControleeStatusList::V2(status_list) => {
                count = status_list.len().try_into().map_err(|_| JNIError::InvalidCtorReturn)?;
                (mac_address_vec, (subsession_id_vec, status_vec)) = status_list
                    .into_iter()
                    .map(|cs| (cs.mac_address, (0_i64, i32::from(cs.status))))
                    .unzip();
            }
        }
        let subsession_id_jlongarray = self.env.new_long_array(count)?;
        let status_jintarray = self.env.new_int_array(count)?;

        let mac_address_vec_i8 =
            mac_address_vec.iter().flat_map(|&[a, b]| vec![a as i8, b as i8]).collect::<Vec<i8>>();
        let mac_address_slice: &[i8] = &mac_address_vec_i8;
        let mac_address_jbytearray = self.env.new_byte_array(mac_address_slice.len() as i32)?;

        self.env.set_byte_array_region(&mac_address_jbytearray, 0, mac_address_slice)?;
        self.env.set_long_array_region(&subsession_id_jlongarray, 0, &subsession_id_vec)?;
        self.env.set_int_array_region(&status_jintarray, 0, &status_vec)?;
        let multicast_update_jclass = NotificationManagerAndroid::find_local_class(
            &mut self.jclass_map,
            &self.class_loader_obj,
            &mut self.env,
            MULTICAST_LIST_UPDATE_STATUS_CLASS,
        )?;
        let method_sig = "(L".to_owned() + MULTICAST_LIST_UPDATE_STATUS_CLASS + ";)V";

        let mac_address_jobject = JObject::from(mac_address_jbytearray);
        let subsession_id_jobject = JObject::from(subsession_id_jlongarray);
        let status_jobject = JObject::from(status_jintarray);

        let multicast_update_jobject = self.env.new_object(
            multicast_update_jclass,
            "(JII[B[J[I)V",
            &[
                JValue::Long(session_id as i64),
                JValue::Int(remaining_multicast_list_size),
                JValue::Int(count),
                JValue::Object(&mac_address_jobject),
                JValue::Object(&subsession_id_jobject),
                JValue::Object(&status_jobject),
            ],
        )?;
        self.cached_jni_call(
            "onMulticastListUpdateNotificationReceived",
            &method_sig,
            &[JValue::Object(&multicast_update_jobject).as_jni()],
        )
    }

    fn on_session_dl_tdoa_v2_range_data_notification(
        &mut self,
        range_data: SessionRangeData,
    ) -> Result<JObject<'_>, JNIError> {
        let raw_notification_jbytearray =
            self.env.byte_array_from_slice(&range_data.raw_ranging_data)?;
        let measurement_jclass = NotificationManagerAndroid::find_local_class(
            &mut self.jclass_map,
            &self.class_loader_obj,
            &mut self.env,
            UWB_DL_TDOA_MEASUREMENT_CLASS,
        )?;
        let bytearray_len: i32 = match &range_data.ranging_measurements {
            uwb_core::uci::RangingMeasurements::ShortAddressDltdoaV2(_) => SHORT_MAC_ADDRESS_LEN,
            uwb_core::uci::RangingMeasurements::ExtendedAddressDltdoaV2(_) => {
                EXTENDED_MAC_ADDRESS_LEN
            }
            _ => {
                return Err(JNIError::InvalidCtorReturn);
            }
        };
        let address_jbytearray = self.env.new_byte_array(bytearray_len)?;
        let anchor_location = self.env.new_byte_array(0)?;
        let active_ranging_rounds = self.env.new_byte_array(0)?;

        let address_jobject = JObject::from(address_jbytearray);
        let anchor_jobject = JObject::from(anchor_location);
        let active_ranging_rounds_jobject = JObject::from(active_ranging_rounds);

        let zero_initiated_measurement_jobject = self
            .env
            .new_object(
                measurement_jclass,
                "([BIIIIIIIIIIIJJIIJJI[B[BI)V",
                &[
                    JValue::Object(&address_jobject),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Long(0),
                    JValue::Long(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Long(0),
                    JValue::Long(0),
                    JValue::Int(0),
                    JValue::Object(&anchor_jobject),
                    JValue::Object(&active_ranging_rounds_jobject),
                    JValue::Int(i32::MAX),
                ],
            )
            .map_err(|e| {
                error!("UCI JNI: measurement object creation failed: {e:?}");
                e
            })?;
        let measurement_count: i32 = match &range_data.ranging_measurements {
            RangingMeasurements::ShortAddressDltdoaV2(v) => v.len(),
            RangingMeasurements::ExtendedAddressDltdoaV2(v) => v.len(),
            _ => {
                return Err(JNIError::InvalidCtorReturn);
            }
        }
        .try_into()
        .map_err(|_| JNIError::InvalidCtorReturn)?;
        let mac_indicator = match &range_data.ranging_measurements {
            RangingMeasurements::ShortAddressDltdoaV2(_) => MacAddressIndicator::ShortAddress,
            RangingMeasurements::ExtendedAddressDltdoaV2(_) => MacAddressIndicator::ExtendedAddress,
            _ => {
                return Err(JNIError::InvalidCtorReturn);
            }
        };

        let measurements_jobjectarray = self.env.new_object_array(
            measurement_count,
            measurement_jclass,
            zero_initiated_measurement_jobject,
        )?;

        for (i, measurement) in match range_data.ranging_measurements {
            RangingMeasurements::ShortAddressDltdoaV2(v) => {
                v.into_iter().map(DlTdoaRangingMeasurement::from).collect::<Vec<_>>()
            }
            RangingMeasurements::ExtendedAddressDltdoaV2(v) => {
                v.into_iter().map(DlTdoaRangingMeasurement::from).collect::<Vec<_>>()
            }
            _ => Vec::new(),
        }
        .into_iter()
        .enumerate()
        {
            // cast to i8 as java do not support unsigned:
            let mac_address_i8 = measurement
                .mac_address
                .into_ne_bytes()
                .iter()
                .map(|b| b.to_owned() as i8)
                .collect::<Vec<_>>();
            let mac_address_jbytearray = self.env.new_byte_array(mac_address_i8.len() as i32)?;
            self.env.set_byte_array_region(&mac_address_jbytearray, 0, &mac_address_i8)?;

            let dt_anchor_location_jbytearray =
                self.env.byte_array_from_slice(&measurement.dt_anchor_location)?;

            let ranging_rounds_jbytearray =
                self.env.byte_array_from_slice(&measurement.ranging_rounds)?;

            let tx_timestamp_v2_jbytearray =
                self.env.byte_array_from_slice(&measurement.tx_timestamp_v2)?;

            let rx_timestamp_v2_jbytearray =
                self.env.byte_array_from_slice(&measurement.rx_timestamp_v2)?;

            let mac_address_jobject = JObject::from(mac_address_jbytearray);
            let dt_anchor_location_jobject = JObject::from(dt_anchor_location_jbytearray);
            let ranging_rounds_jobject = JObject::from(ranging_rounds_jbytearray);
            let tx_timestamp_v2_jobject = JObject::from(tx_timestamp_v2_jbytearray);
            let rx_timestamp_v2_jobject = JObject::from(rx_timestamp_v2_jbytearray);

            let measurement_jobject = self
                .env
                .new_object(
                    measurement_jclass,
                    "([BIIIIIIIIIIIJJ[B[BIIJJI[B[BI)V",
                    &[
                        JValue::Object(&mac_address_jobject),
                        JValue::Int(measurement.status as i32),
                        JValue::Int(measurement.message_type as i32),
                        JValue::Int(measurement.message_control as i32),
                        JValue::Int(measurement.block_index as i32),
                        JValue::Int(measurement.round_index as i32),
                        JValue::Int(measurement.nlos as i32),
                        JValue::Int(measurement.aoa_azimuth as i32),
                        JValue::Int(measurement.aoa_azimuth_fom as i32),
                        JValue::Int(measurement.aoa_elevation as i32),
                        JValue::Int(measurement.aoa_elevation_fom as i32),
                        JValue::Int(measurement.rssi as i32),
                        JValue::Long(measurement.tx_timestamp as i64),
                        JValue::Long(measurement.rx_timestamp as i64),
                        JValue::Object(&tx_timestamp_v2_jobject),
                        JValue::Object(&rx_timestamp_v2_jobject),
                        JValue::Int(measurement.anchor_cfo as i32),
                        JValue::Int(measurement.cfo as i32),
                        JValue::Long(measurement.initiator_reply_time as i64),
                        JValue::Long(measurement.responder_reply_time as i64),
                        JValue::Int(measurement.initiator_responder_tof as i32),
                        JValue::Object(&dt_anchor_location_jobject),
                        JValue::Object(&ranging_rounds_jobject),
                        JValue::Int(measurement.supercluster_id),
                    ],
                )
                .map_err(|e| {
                    error!("UCI JNI: measurement object creation failed: {e:?}");
                    e
                })?;
            self.env
                .set_object_array_element(&measurements_jobjectarray, i as i32, measurement_jobject)
                .map_err(|e| {
                    error!("UCI JNI: measurement object copy failed: {e:?}");
                    e
                })?;
        }
        // Create UwbRangingData
        let ranging_data_jclass = NotificationManagerAndroid::find_local_class(
            &mut self.jclass_map,
            &self.class_loader_obj,
            &mut self.env,
            UWB_RANGING_DATA_CLASS,
        )?;

        let method_sig = "(JJIJIJII[L".to_owned() + UWB_DL_TDOA_MEASUREMENT_CLASS + ";[B)V";

        let measurements_jobject = JObject::from(measurements_jobjectarray);
        let raw_notification_jobject = JObject::from(raw_notification_jbytearray);

        let range_data_jobject = self
            .env
            .new_object(
                ranging_data_jclass,
                &method_sig,
                &[
                    JValue::Long(range_data.sequence_number as i64),
                    // session_token below has already been mapped to session_id by uci layer.
                    JValue::Long(range_data.session_token as i64),
                    JValue::Int(range_data.rcr_indicator as i32),
                    JValue::Long(range_data.current_ranging_interval_ms as i64),
                    JValue::Int(range_data.ranging_measurement_type as i32),
                    JValue::Long(range_data.hus_primary_session_id as i64),
                    JValue::Int(mac_indicator as i32),
                    JValue::Int(measurement_count),
                    JValue::Object(&measurements_jobject),
                    JValue::Object(&raw_notification_jobject),
                ],
            )
            .map_err(|e| {
                error!("UCI JNI: Ranging Data object creation failed: {e:?}");
                e
            })?;

        let method_sig = "(L".to_owned() + UWB_RANGING_DATA_CLASS + ";)V";
        self.cached_jni_call(
            "onRangeDataNotificationReceived",
            &method_sig,
            &[JValue::Object(&range_data_jobject).as_jni()],
        )
    }

    // TODO(b/246678053): Re-factor usage of the RangingMeasurement enum below, to extract the
    // fields in a common/caller method (and preferably not handle TwoWay/OwrAoa in this method).
    fn on_session_4ab_nb_mms_range_data_notification(
        &mut self,
        range_data: SessionRangeData,
    ) -> Result<JObject<'_>, JNIError> {
        let raw_notification_jbytearray =
            self.env.byte_array_from_slice(&range_data.raw_ranging_data)?;
        let measurement_jclass = NotificationManagerAndroid::find_local_class(
            &mut self.jclass_map,
            &self.class_loader_obj,
            &mut self.env,
            UWB_4AB_NB_MMS_MEASUREMENT_CLASS,
        )?;

        let measurement_count: i32 = match &range_data.ranging_measurements {
            uwb_core::uci::RangingMeasurements::RpaAddress4abNbMms(v) => v.len(),
            _ => return Err(JNIError::InvalidCtorReturn),
        }
        .try_into()
        .unwrap_or(0);

        let mac_indicator = MacAddressIndicator::RpaAddress;

        let rpa_hash = self.env.new_byte_array(3)?;
        let rpa_hash_obj = JObject::from(rpa_hash);
        let zero_initiated_measurement_jobject = self
            .env
            .new_object(
                measurement_jclass,
                "([BIJI)V",
                &[JValue::Object(&rpa_hash_obj), JValue::Int(0), JValue::Long(0), JValue::Int(0)],
            )
            .map_err(|e| {
                error!("UCI JNI: measurement object creation failed: {e:?}");
                e
            })?;

        let measurements_jobjectarray = self.env.new_object_array(
            measurement_count,
            measurement_jclass,
            zero_initiated_measurement_jobject,
        )?;

        for (i, measurement) in match range_data.ranging_measurements {
            uwb_core::uci::RangingMeasurements::RpaAddress4abNbMms(v) => v,
            _ => Vec::new(),
        }
        .into_iter()
        .enumerate()
        {
            let rpa_hash_i8 = measurement.rpa_hash.to_le_bytes()[0..3]
                .iter()
                .map(|&b| b as i8)
                .collect::<Vec<_>>();
            let rpa_hash_jarray = self.env.new_byte_array(3)?;
            self.env.set_byte_array_region(&rpa_hash_jarray, 0, &rpa_hash_i8)?;

            let rpa_hash_obj = JObject::from(rpa_hash_jarray);

            let measurement_jobject = self.env.new_object(
                measurement_jclass,
                "([BIJI)V",
                &[
                    JValue::Object(&rpa_hash_obj),
                    JValue::Int(measurement.status.into()),
                    JValue::Long(measurement.distance as i64),
                    JValue::Int(measurement.rssi.into()),
                ],
            )?;

            self.env.set_object_array_element(
                &measurements_jobjectarray,
                i as i32,
                measurement_jobject,
            )?;
        }

        let ranging_data_jclass = NotificationManagerAndroid::find_local_class(
            &mut self.jclass_map,
            &self.class_loader_obj,
            &mut self.env,
            UWB_RANGING_DATA_CLASS,
        )?;
        let method_sig = "(JJIJIJII[L".to_owned() + UWB_4AB_NB_MMS_MEASUREMENT_CLASS + ";[B)V";

        let measurements_jobject = JObject::from(measurements_jobjectarray);
        let raw_notification_jobject = JObject::from(raw_notification_jbytearray);
        let range_data_jobject = self
            .env
            .new_object(
                ranging_data_jclass,
                method_sig,
                &[
                    JValue::Long(range_data.sequence_number as i64),
                    JValue::Long(range_data.session_token as i64),
                    JValue::Int(range_data.rcr_indicator as i32),
                    JValue::Long(range_data.current_ranging_interval_ms as i64),
                    JValue::Int(range_data.ranging_measurement_type as i32),
                    JValue::Long(range_data.hus_primary_session_id as i64),
                    JValue::Int(mac_indicator as i32),
                    JValue::Int(measurement_count),
                    JValue::Object(&measurements_jobject),
                    JValue::Object(&raw_notification_jobject),
                ],
            )
            .map_err(|e| {
                error!("UCI JNI: Ranging Data object creation failed: {e:?}");
                e
            })?;
        let method_sig = "(L".to_owned() + UWB_RANGING_DATA_CLASS + ";)V";
        self.cached_jni_call(
            "onRangeDataNotificationReceived",
            &method_sig,
            &[JValue::Object(&range_data_jobject).as_jni()],
        )
    }

    fn on_session_dl_tdoa_range_data_notification(
        &mut self,
        range_data: SessionRangeData,
    ) -> Result<JObject<'_>, JNIError> {
        let raw_notification_jbytearray =
            self.env.byte_array_from_slice(&range_data.raw_ranging_data)?;
        let measurement_jclass = NotificationManagerAndroid::find_local_class(
            &mut self.jclass_map,
            &self.class_loader_obj,
            &mut self.env,
            UWB_DL_TDOA_MEASUREMENT_CLASS,
        )?;
        let bytearray_len: i32 = match &range_data.ranging_measurements {
            uwb_core::uci::RangingMeasurements::ShortAddressDltdoa(_) => SHORT_MAC_ADDRESS_LEN,
            uwb_core::uci::RangingMeasurements::ExtendedAddressDltdoa(_) => {
                EXTENDED_MAC_ADDRESS_LEN
            }
            _ => {
                return Err(JNIError::InvalidCtorReturn);
            }
        };
        let address_jbytearray = self.env.new_byte_array(bytearray_len)?;
        let anchor_location = self.env.new_byte_array(12)?;
        let active_ranging_rounds = self.env.new_byte_array(16)?;

        let address_jobject = JObject::from(address_jbytearray);
        let anchor_jobject = JObject::from(anchor_location);
        let active_ranging_rounds_jobject = JObject::from(active_ranging_rounds);

        let zero_initiated_measurement_jobject = self
            .env
            .new_object(
                measurement_jclass,
                "([BIIIIIIIIIIIJJIIJJI[B[B)V",
                &[
                    JValue::Object(&address_jobject),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Long(0),
                    JValue::Long(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Long(0),
                    JValue::Long(0),
                    JValue::Int(0),
                    JValue::Object(&anchor_jobject),
                    JValue::Object(&active_ranging_rounds_jobject),
                ],
            )
            .map_err(|e| {
                error!("UCI JNI: measurement object creation failed: {e:?}");
                e
            })?;
        let measurement_count: i32 = match &range_data.ranging_measurements {
            RangingMeasurements::ShortAddressDltdoa(v) => v.len(),
            RangingMeasurements::ExtendedAddressDltdoa(v) => v.len(),
            _ => {
                return Err(JNIError::InvalidCtorReturn);
            }
        }
        .try_into()
        .map_err(|_| JNIError::InvalidCtorReturn)?;
        let mac_indicator = match &range_data.ranging_measurements {
            RangingMeasurements::ShortAddressDltdoa(_) => MacAddressIndicator::ShortAddress,
            RangingMeasurements::ExtendedAddressDltdoa(_) => MacAddressIndicator::ExtendedAddress,
            _ => {
                return Err(JNIError::InvalidCtorReturn);
            }
        };

        let measurements_jobjectarray = self.env.new_object_array(
            measurement_count,
            measurement_jclass,
            zero_initiated_measurement_jobject,
        )?;

        for (i, measurement) in match range_data.ranging_measurements {
            RangingMeasurements::ShortAddressDltdoa(v) => {
                v.into_iter().map(DlTdoaRangingMeasurement::from).collect::<Vec<_>>()
            }
            RangingMeasurements::ExtendedAddressDltdoa(v) => {
                v.into_iter().map(DlTdoaRangingMeasurement::from).collect::<Vec<_>>()
            }
            _ => Vec::new(),
        }
        .into_iter()
        .enumerate()
        {
            // cast to i8 as java do not support unsigned:
            let mac_address_i8 = measurement
                .mac_address
                .into_ne_bytes()
                .iter()
                .map(|b| b.to_owned() as i8)
                .collect::<Vec<_>>();
            let mac_address_jbytearray = self.env.new_byte_array(mac_address_i8.len() as i32)?;
            self.env.set_byte_array_region(&mac_address_jbytearray, 0, &mac_address_i8)?;

            let dt_anchor_location_jbytearray =
                self.env.byte_array_from_slice(&measurement.dt_anchor_location)?;

            let ranging_rounds_jbytearray =
                self.env.byte_array_from_slice(&measurement.ranging_rounds)?;

            let mac_address_jobject = JObject::from(mac_address_jbytearray);
            let dt_anchor_location_jobject = JObject::from(dt_anchor_location_jbytearray);
            let ranging_rounds_jobject = JObject::from(ranging_rounds_jbytearray);

            let measurement_jobject = self
                .env
                .new_object(
                    measurement_jclass,
                    "([BIIIIIIIIIIIJJIIJJI[B[B)V",
                    &[
                        JValue::Object(&mac_address_jobject),
                        JValue::Int(measurement.status as i32),
                        JValue::Int(measurement.message_type as i32),
                        JValue::Int(measurement.message_control as i32),
                        JValue::Int(measurement.block_index as i32),
                        JValue::Int(measurement.round_index as i32),
                        JValue::Int(measurement.nlos as i32),
                        JValue::Int(measurement.aoa_azimuth as i32),
                        JValue::Int(measurement.aoa_azimuth_fom as i32),
                        JValue::Int(measurement.aoa_elevation as i32),
                        JValue::Int(measurement.aoa_elevation_fom as i32),
                        JValue::Int(measurement.rssi as i32),
                        JValue::Long(measurement.tx_timestamp as i64),
                        JValue::Long(measurement.rx_timestamp as i64),
                        JValue::Int(measurement.anchor_cfo as i32),
                        JValue::Int(measurement.cfo as i32),
                        JValue::Long(measurement.initiator_reply_time as i64),
                        JValue::Long(measurement.responder_reply_time as i64),
                        JValue::Int(measurement.initiator_responder_tof as i32),
                        JValue::Object(&dt_anchor_location_jobject),
                        JValue::Object(&ranging_rounds_jobject),
                    ],
                )
                .map_err(|e| {
                    error!("UCI JNI: measurement object creation failed: {e:?}");
                    e
                })?;
            self.env
                .set_object_array_element(&measurements_jobjectarray, i as i32, measurement_jobject)
                .map_err(|e| {
                    error!("UCI JNI: measurement object copy failed: {e:?}");
                    e
                })?;
        }
        // Create UwbRangingData
        let ranging_data_jclass = NotificationManagerAndroid::find_local_class(
            &mut self.jclass_map,
            &self.class_loader_obj,
            &mut self.env,
            UWB_RANGING_DATA_CLASS,
        )?;

        let method_sig = "(JJIJIJII[L".to_owned() + UWB_DL_TDOA_MEASUREMENT_CLASS + ";[B)V";

        let measurements_jobject = JObject::from(measurements_jobjectarray);
        let raw_notification_jobject = JObject::from(raw_notification_jbytearray);

        let range_data_jobject = self
            .env
            .new_object(
                ranging_data_jclass,
                &method_sig,
                &[
                    JValue::Long(range_data.sequence_number as i64),
                    // session_token below has already been mapped to session_id by uci layer.
                    JValue::Long(range_data.session_token as i64),
                    JValue::Int(range_data.rcr_indicator as i32),
                    JValue::Long(range_data.current_ranging_interval_ms as i64),
                    JValue::Int(range_data.ranging_measurement_type as i32),
                    JValue::Long(range_data.hus_primary_session_id as i64),
                    JValue::Int(mac_indicator as i32),
                    JValue::Int(measurement_count),
                    JValue::Object(&measurements_jobject),
                    JValue::Object(&raw_notification_jobject),
                ],
            )
            .map_err(|e| {
                error!("UCI JNI: Ranging Data object creation failed: {e:?}");
                e
            })?;

        let method_sig = "(L".to_owned() + UWB_RANGING_DATA_CLASS + ";)V";
        self.cached_jni_call(
            "onRangeDataNotificationReceived",
            &method_sig,
            &[JValue::Object(&range_data_jobject).as_jni()],
        )
    }

    fn on_two_way_range_data_notification(
        &mut self,
        bytearray_len: i32,
        measurement_count: i32,
        measurements: Vec<TwoWayRangingMeasurement>,
    ) -> Result<jni::objects::JObjectArray<'static>, JNIError> {
        let measurement_jclass = NotificationManagerAndroid::find_local_class(
            &mut self.jclass_map,
            &self.class_loader_obj,
            &mut self.env,
            UWB_TWO_WAY_MEASUREMENT_CLASS,
        )?;
        let address_jbytearray = self.env.new_byte_array(bytearray_len)?;
        let address_jobject = JObject::from(address_jbytearray);

        let zero_initiated_measurement_jobject = self
            .env
            .new_object(
                measurement_jclass,
                "([BIIIIIIIIIIIII)V",
                &[
                    JValue::Object(&address_jobject),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                    JValue::Int(0),
                ],
            )
            .map_err(|e| {
                error!("UCI JNI: measurement object creation failed: {e:?}");
                e
            })?;

        let measurements_jobjectarray = self.env.new_object_array(
            measurement_count,
            measurement_jclass,
            zero_initiated_measurement_jobject,
        )?;
        for (i, measurement) in measurements.into_iter().enumerate() {
            // cast to i8 as java do not support unsigned:
            let mac_address_i8 = measurement
                .mac_address
                .into_ne_bytes()
                .iter()
                .map(|b| b.to_owned() as i8)
                .collect::<Vec<_>>();
            let mac_address_jbytearray = self.env.new_byte_array(mac_address_i8.len() as i32)?;
            self.env.set_byte_array_region(&mac_address_jbytearray, 0, &mac_address_i8)?;
            // casting as i32 is fine since it is wider than actual integer type.

            let mac_address_jobject = JObject::from(mac_address_jbytearray);
            let measurement_jobject = self
                .env
                .new_object(
                    measurement_jclass,
                    "([BIIIIIIIIIIIII)V",
                    &[
                        JValue::Object(&mac_address_jobject),
                        JValue::Int(i32::from(measurement.status)),
                        JValue::Int(measurement.nlos as i32),
                        JValue::Int(measurement.distance as i32),
                        JValue::Int(measurement.aoa_azimuth as i32),
                        JValue::Int(measurement.aoa_azimuth_fom as i32),
                        JValue::Int(measurement.aoa_elevation as i32),
                        JValue::Int(measurement.aoa_elevation_fom as i32),
                        JValue::Int(measurement.aoa_destination_azimuth as i32),
                        JValue::Int(measurement.aoa_destination_azimuth_fom as i32),
                        JValue::Int(measurement.aoa_destination_elevation as i32),
                        JValue::Int(measurement.aoa_destination_elevation_fom as i32),
                        JValue::Int(measurement.slot_index as i32),
                        JValue::Int(measurement.rssi as i32),
                    ],
                )
                .map_err(|e| {
                    error!("UCI JNI: measurement object creation failed: {e:?}");
                    e
                })?;
            self.env
                .set_object_array_element(&measurements_jobjectarray, i as i32, measurement_jobject)
                .map_err(|e| {
                    error!("UCI JNI: measurement object copy failed: {e:?}");
                    e
                })?;
        }

        Ok(measurements_jobjectarray)
    }

    fn on_session_owr_aoa_range_data_notification(
        &mut self,
        range_data: SessionRangeData,
    ) -> Result<JObject<'_>, JNIError> {
        if range_data.ranging_measurement_type != RangingMeasurementType::OwrAoa {
            return Err(JNIError::InvalidCtorReturn);
        }

        let raw_notification_jbytearray =
            self.env.byte_array_from_slice(&range_data.raw_ranging_data)?;

        let (mac_indicator, measurement): (MacAddressIndicator, OwrAoaRangingMeasurement) =
            match range_data.ranging_measurements {
                RangingMeasurements::ExtendedAddressOwrAoa(m) => {
                    (MacAddressIndicator::ExtendedAddress, m.into())
                }
                RangingMeasurements::ShortAddressOwrAoa(m) => {
                    (MacAddressIndicator::ShortAddress, m.into())
                }
                _ => {
                    return Err(JNIError::InvalidCtorReturn);
                }
            };

        // cast to i8 as java do not support unsigned.
        let mac_address_i8 = measurement
            .mac_address
            .into_ne_bytes()
            .iter()
            .map(|b| b.to_owned() as i8)
            .collect::<Vec<_>>();
        // casting as i32 is fine since it is wider than actual integer type.
        let mac_address_jbytearray = self.env.new_byte_array(mac_address_i8.len() as i32)?;
        self.env.set_byte_array_region(&mac_address_jbytearray, 0, &mac_address_i8)?;
        let mac_address_jobject = JObject::from(mac_address_jbytearray);

        let measurement_jclass = NotificationManagerAndroid::find_local_class(
            &mut self.jclass_map,
            &self.class_loader_obj,
            &mut self.env,
            UWB_OWR_AOA_MEASUREMENT_CLASS,
        )?;
        let measurement_jobject = self
            .env
            .new_object(
                measurement_jclass,
                "([BIIIIIIII)V",
                &[
                    JValue::Object(&mac_address_jobject),
                    JValue::Int(i32::from(measurement.status)),
                    JValue::Int(measurement.nlos as i32),
                    JValue::Int(measurement.frame_sequence_number as i32),
                    JValue::Int(measurement.block_index as i32),
                    JValue::Int(measurement.aoa_azimuth as i32),
                    JValue::Int(measurement.aoa_azimuth_fom as i32),
                    JValue::Int(measurement.aoa_elevation as i32),
                    JValue::Int(measurement.aoa_elevation_fom as i32),
                ],
            )
            .map_err(|e| {
                error!("UCI JNI: OwrAoA measurement jobject creation failed: {e:?}");
                e
            })?;

        // Create UwbRangingData
        let ranging_data_jclass = NotificationManagerAndroid::find_local_class(
            &mut self.jclass_map,
            &self.class_loader_obj,
            &mut self.env,
            UWB_RANGING_DATA_CLASS,
        )?;
        let method_sig = "(JJIJIJIIL".to_owned() + UWB_OWR_AOA_MEASUREMENT_CLASS + ";[B)V";

        let raw_notification_jobject = JObject::from(raw_notification_jbytearray);

        let range_data_jobject = self
            .env
            .new_object(
                ranging_data_jclass,
                &method_sig,
                &[
                    JValue::Long(range_data.sequence_number as i64),
                    // session_token below has already been mapped to session_id by uci layer.
                    JValue::Long(range_data.session_token as i64),
                    JValue::Int(range_data.rcr_indicator as i32),
                    JValue::Long(range_data.current_ranging_interval_ms as i64),
                    JValue::Int(range_data.ranging_measurement_type as i32),
                    JValue::Long(range_data.hus_primary_session_id as i64),
                    JValue::Int(mac_indicator as i32),
                    JValue::Int(1), // measurement_count
                    JValue::Object(&measurement_jobject),
                    JValue::Object(&raw_notification_jobject),
                ],
            )
            .map_err(|e| {
                error!("UCI JNI: Ranging Data object creation failed: {e:?}");
                e
            })?;
        let method_sig = "(L".to_owned() + UWB_RANGING_DATA_CLASS + ";)V";
        self.cached_jni_call(
            "onRangeDataNotificationReceived",
            &method_sig,
            &[JValue::Object(&range_data_jobject).as_jni()],
        )
    }

    fn on_session_two_way_range_data_notification(
        &mut self,
        range_data: SessionRangeData,
    ) -> Result<JObject<'_>, JNIError> {
        let raw_notification_jbytearray =
            self.env.byte_array_from_slice(&range_data.raw_ranging_data)?;

        let (bytearray_len, mac_indicator) = match &range_data.ranging_measurements {
            RangingMeasurements::ExtendedAddressTwoWay(_) => {
                (EXTENDED_MAC_ADDRESS_LEN, MacAddressIndicator::ExtendedAddress)
            }
            RangingMeasurements::ShortAddressTwoWay(_) => {
                (SHORT_MAC_ADDRESS_LEN, MacAddressIndicator::ShortAddress)
            }
            _ => {
                return Err(JNIError::InvalidCtorReturn);
            }
        };

        let measurement_count: i32 = match &range_data.ranging_measurements {
            RangingMeasurements::ShortAddressTwoWay(v) => v.len().try_into(),
            RangingMeasurements::ExtendedAddressTwoWay(v) => v.len().try_into(),
            _ => {
                return Err(JNIError::InvalidCtorReturn);
            }
        }
        .map_err(|_| JNIError::InvalidCtorReturn)?;

        let measurements_jobjectarray = match range_data.ranging_measurement_type {
            RangingMeasurementType::TwoWay => {
                let measurements = match range_data.ranging_measurements {
                    RangingMeasurements::ExtendedAddressTwoWay(v) => {
                        v.into_iter().map(TwoWayRangingMeasurement::from).collect::<Vec<_>>()
                    }
                    RangingMeasurements::ShortAddressTwoWay(v) => {
                        v.into_iter().map(TwoWayRangingMeasurement::from).collect::<Vec<_>>()
                    }
                    _ => return Err(JNIError::InvalidCtorReturn),
                };
                self.on_two_way_range_data_notification(
                    bytearray_len,
                    measurement_count,
                    measurements,
                )?
            }
            _ => {
                return Err(JNIError::InvalidCtorReturn);
            }
        };

        // Create UwbRangingData
        let ranging_data_jclass = NotificationManagerAndroid::find_local_class(
            &mut self.jclass_map,
            &self.class_loader_obj,
            &mut self.env,
            UWB_RANGING_DATA_CLASS,
        )?;
        let method_sig = "(JJIJIJII[L".to_owned() + UWB_TWO_WAY_MEASUREMENT_CLASS + ";[B)V";

        let measurements_jobject = JObject::from(measurements_jobjectarray);
        let raw_notification_jobject = JObject::from(raw_notification_jbytearray);
        let range_data_jobject = self
            .env
            .new_object(
                ranging_data_jclass,
                &method_sig,
                &[
                    JValue::Long(range_data.sequence_number as i64),
                    // session_token below has already been mapped to session_id by uci layer.
                    JValue::Long(range_data.session_token as i64),
                    JValue::Int(range_data.rcr_indicator as i32),
                    JValue::Long(range_data.current_ranging_interval_ms as i64),
                    JValue::Int(range_data.ranging_measurement_type as i32),
                    JValue::Long(range_data.hus_primary_session_id as i64),
                    JValue::Int(mac_indicator as i32),
                    JValue::Int(measurement_count),
                    JValue::Object(&measurements_jobject),
                    JValue::Object(&raw_notification_jobject),
                ],
            )
            .map_err(|e| {
                error!("UCI JNI: Ranging Data object creation failed: {e:?}");
                e
            })?;
        let method_sig = "(L".to_owned() + UWB_RANGING_DATA_CLASS + ";)V";
        self.cached_jni_call(
            "onRangeDataNotificationReceived",
            &method_sig,
            &[JValue::Object(&range_data_jobject).as_jni()],
        )
    }

    fn on_data_transfer_status_notification(
        &mut self,
        connect_id: u32,
        uci_sequence_number: u16,
        status_code: u8,
        tx_count: u8,
    ) -> Result<JObject<'_>, JNIError> {
        self.cached_jni_call(
            "onDataSendStatus",
            "(JIJI)V",
            &[
                JValue::Long(connect_id as i64).as_jni(),
                JValue::Int(status_code as i32).as_jni(),
                JValue::Long(uci_sequence_number as i64).as_jni(),
                JValue::Int(tx_count as i32).as_jni(),
            ],
        )
    }

    fn on_data_transfer_phase_config_notification(
        &mut self,
        session_id: u32,
        status_code: u8,
    ) -> Result<JObject<'_>, JNIError> {
        self.cached_jni_call(
            "onDataTransferPhaseConfigNotificationReceived",
            "(JI)V",
            &[JValue::Long(session_id as i64).as_jni(), JValue::Int(status_code as i32).as_jni()],
        )
    }

    fn on_session_role_change_notification(
        &mut self,
        session_id: u32,
        device_role: ControleeDeviceRole,
    ) -> Result<JObject<'_>, JNIError> {
        self.cached_jni_call(
            "onControleeRoleChanged",
            "(JI)V",
            &[JValue::Long(session_id as i64).as_jni(), JValue::Int(device_role as i32).as_jni()],
        )
    }

    fn on_rf_periodic_tx_notification(
        &mut self,
        status: u8,
        raw_notification_data: &[u8],
    ) -> Result<JObject<'_>, JNIError> {
        let raw_notification_jbytearray = self.env.byte_array_from_slice(raw_notification_data)?;
        let raw_notification_jobject = JObject::from(raw_notification_jbytearray);

        let periodic_tx_jclass = NotificationManagerAndroid::find_local_class(
            &mut self.jclass_map,
            &self.class_loader_obj,
            &mut self.env,
            RFTEST_PERIODIC_TX_CLASS,
        )?;
        let method_sig = "(L".to_owned() + RFTEST_PERIODIC_TX_CLASS + ";)V";

        let periodic_tx_jobject = self.env.new_object(
            periodic_tx_jclass,
            "(I[B)V",
            &[JValue::Int(status as i32), JValue::Object(&raw_notification_jobject)],
        )?;
        self.cached_jni_call(
            "onPeriodicTxDataNotificationReceived",
            &method_sig,
            &[JValue::Object(&periodic_tx_jobject).as_jni()],
        )
    }

    fn on_rf_per_rx_notification(
        &mut self,
        per_rx_data: RfTestPerRxData,
    ) -> Result<JObject<'_>, JNIError> {
        let raw_notification_jbytearray =
            self.env.byte_array_from_slice(&per_rx_data.raw_notification_data)?;
        let raw_notification_jobject = JObject::from(raw_notification_jbytearray);

        let per_rx_jclass = NotificationManagerAndroid::find_local_class(
            &mut self.jclass_map,
            &self.class_loader_obj,
            &mut self.env,
            RFTEST_PER_RX_CLASS,
        )?;
        let method_sig = "(L".to_owned() + RFTEST_PER_RX_CLASS + ";)V";

        let per_rx_jobject = self.env.new_object(
            per_rx_jclass,
            "(IJJJJJJJJJJJJJ[B)V",
            &[
                JValue::Int(i32::from(per_rx_data.status)),
                JValue::Long(per_rx_data.attempts as i64),
                JValue::Long(per_rx_data.acq_detect as i64),
                JValue::Long(per_rx_data.acq_reject as i64),
                JValue::Long(per_rx_data.rx_fail as i64),
                JValue::Long(per_rx_data.sync_cir_ready as i64),
                JValue::Long(per_rx_data.sfd_fail as i64),
                JValue::Long(per_rx_data.sfd_found as i64),
                JValue::Long(per_rx_data.phr_dec_error as i64),
                JValue::Long(per_rx_data.phr_bit_error as i64),
                JValue::Long(per_rx_data.psdu_dec_error as i64),
                JValue::Long(per_rx_data.psdu_bit_error as i64),
                JValue::Long(per_rx_data.sts_found as i64),
                JValue::Long(per_rx_data.eof as i64),
                JValue::Object(&raw_notification_jobject),
            ],
        )?;
        self.cached_jni_call(
            "onPerRxDataNotificationReceived",
            &method_sig,
            &[JValue::Object(&per_rx_jobject).as_jni()],
        )
    }

    fn on_rf_loopback_notification(
        &mut self,
        loopback_data: RfTestLoopbackData,
    ) -> Result<JObject<'_>, JNIError> {
        // Convert psdu_data to JNI byte array
        let psdu_data_jbytearray = self.env.byte_array_from_slice(&loopback_data.psdu_data)?;
        let psdu_data_jobject = JObject::from(psdu_data_jbytearray);

        let raw_notification_jbytearray =
            self.env.byte_array_from_slice(&loopback_data.raw_notification_data)?;
        let raw_notification_jobject = JObject::from(raw_notification_jbytearray);

        let loopback_jclass = NotificationManagerAndroid::find_local_class(
            &mut self.jclass_map,
            &self.class_loader_obj,
            &mut self.env,
            RFTEST_LOOPBACK_CLASS,
        )?;
        let method_sig = "(L".to_owned() + RFTEST_LOOPBACK_CLASS + ";)V";

        let loopback_jobject = self.env.new_object(
            loopback_jclass,
            "(IJIJIIII[B[B)V",
            &[
                JValue::Int(i32::from(loopback_data.status)),
                JValue::Long(loopback_data.tx_ts_int as i64),
                JValue::Int(loopback_data.tx_ts_frac as i32),
                JValue::Long(loopback_data.rx_ts_int as i64),
                JValue::Int(loopback_data.rx_ts_frac as i32),
                JValue::Int(loopback_data.aoa_azimuth as i32),
                JValue::Int(loopback_data.aoa_elevation as i32),
                JValue::Int(loopback_data.phr as i32),
                JValue::Object(&psdu_data_jobject),
                JValue::Object(&raw_notification_jobject),
            ],
        )?;
        self.cached_jni_call(
            "onLoopbackDataNotificationReceived",
            &method_sig,
            &[JValue::Object(&loopback_jobject).as_jni()],
        )
    }

    fn on_rf_rx_notification(&mut self, rf_rx_data: RfTestRxData) -> Result<JObject<'_>, JNIError> {
        let dt_psdu_data_jbytearray =
            self.env.byte_array_from_slice(&rf_rx_data.rx_data.psdu_data)?;
        let dt_psdu_data_jobject = JObject::from(dt_psdu_data_jbytearray);

        let raw_notification_jbytearray =
            self.env.byte_array_from_slice(&rf_rx_data.raw_notification_data)?;
        let raw_notification_jobject = JObject::from(raw_notification_jbytearray);

        let rx_jclass = NotificationManagerAndroid::find_local_class(
            &mut self.jclass_map,
            &self.class_loader_obj,
            &mut self.env,
            RFTEST_RX_CLASS,
        )?;
        let method_sig = "(L".to_owned() + RFTEST_RX_CLASS + ";)V";

        let rx_jobject = self.env.new_object(
            rx_jclass,
            "(IJIIIII[B[B)V",
            &[
                JValue::Int(i32::from(rf_rx_data.rx_data.status)),
                JValue::Long(rf_rx_data.rx_data.rx_done_ts_int as i64),
                JValue::Int(rf_rx_data.rx_data.rx_done_ts_frac as i32),
                JValue::Int(rf_rx_data.rx_data.aoa_azimuth as i32),
                JValue::Int(rf_rx_data.rx_data.aoa_elevation as i32),
                JValue::Int(rf_rx_data.rx_data.toa_gap as i32),
                JValue::Int(rf_rx_data.rx_data.phr as i32),
                JValue::Object(&dt_psdu_data_jobject),
                JValue::Object(&raw_notification_jobject),
            ],
        )?;
        self.cached_jni_call(
            "onRxDataNotificationReceived",
            &method_sig,
            &[JValue::Object(&rx_jobject).as_jni()],
        )
    }

    fn on_sr_rx_notification(&mut self, data: RfTestSrRxData) -> Result<JObject<'_>, JNIError> {
        let dt_sts_detect_bitmap_jbytearray =
            self.env.byte_array_from_slice(&data.sr_rx_data.sts_detect_bitmap)?;
        let dt_sts_detect_bitmap_jobject = JObject::from(dt_sts_detect_bitmap_jbytearray);
        let raw_notification_jbytearray =
            self.env.byte_array_from_slice(&data.raw_notification_data)?;
        let raw_notification_jobject = JObject::from(raw_notification_jbytearray);

        let sr_rx_jclass = NotificationManagerAndroid::find_local_class(
            &mut self.jclass_map,
            &self.class_loader_obj,
            &mut self.env,
            RFTEST_SR_RX_CLASS,
        )?;
        let method_sig = "(L".to_owned() + RFTEST_SR_RX_CLASS + ";)V";

        let sr_rx_jobject = self.env.new_object(
            sr_rx_jclass,
            "(IJJJJJJJJJ[B[B)V",
            &[
                JValue::Int(i32::from(data.sr_rx_data.status)),
                JValue::Long(data.sr_rx_data.attempts as i64),
                JValue::Long(data.sr_rx_data.acq_detect as i64),
                JValue::Long(data.sr_rx_data.acq_reject as i64),
                JValue::Long(data.sr_rx_data.rx_fail as i64),
                JValue::Long(data.sr_rx_data.sync_cir_ready as i64),
                JValue::Long(data.sr_rx_data.sfd_fail as i64),
                JValue::Long(data.sr_rx_data.sfd_found as i64),
                JValue::Long(data.sr_rx_data.sts_found as i64),
                JValue::Long(data.sr_rx_data.eof as i64),
                JValue::Object(&dt_sts_detect_bitmap_jobject),
                JValue::Object(&raw_notification_jobject),
            ],
        )?;
        self.cached_jni_call(
            "onSrRxDataNotificationReceived",
            &method_sig,
            &[JValue::Object(&sr_rx_jobject).as_jni()],
        )
    }

    fn on_ss_twr_notification(&mut self, data: RfTestSsTwrData) -> Result<JObject<'_>, JNIError> {
        let raw_notification_jbytearray =
            self.env.byte_array_from_slice(&data.raw_notification_data)?;
        let raw_notification_jobject = JObject::from(raw_notification_jbytearray);

        let ss_twr_jclass = NotificationManagerAndroid::find_local_class(
            &mut self.jclass_map,
            &self.class_loader_obj,
            &mut self.env,
            RFTEST_SS_TWR_CLASS,
        )?;
        let method_sig = "(L".to_owned() + RFTEST_SS_TWR_CLASS + ";)V";

        let ss_twr_jobject = self.env.new_object(
            ss_twr_jclass,
            "(IJ[B)V",
            &[
                JValue::Int(i32::from(data.ss_twr_data.status)),
                JValue::Long(data.ss_twr_data.measurement as i64),
                JValue::Object(&raw_notification_jobject),
            ],
        )?;
        self.cached_jni_call(
            "onSsTwrDataNotificationReceived",
            &method_sig,
            &[JValue::Object(&ss_twr_jobject).as_jni()],
        )
    }

    fn on_create_logical_link_notification(
        &mut self,
        ll_connect_id: u32,
        status_code: u8,
        max_sdu_size_len: u8,
        max_sdu_size_value: u8,
    ) -> Result<JObject<'_>, JNIError> {
        self.cached_jni_call(
            "onLogicalLinkCreateNotification",
            "(JIII)V",
            &[
                JValue::Long(ll_connect_id as i64).as_jni(),
                JValue::Int(status_code as i32).as_jni(),
                JValue::Int(max_sdu_size_len as i32).as_jni(),
                JValue::Int(max_sdu_size_value as i32).as_jni(),
            ],
        )
    }

    fn on_logical_link_closed(
        &mut self,
        connect_id: u32,
        status_code: u8,
    ) -> Result<JObject<'_>, JNIError> {
        self.cached_jni_call(
            "onLogicalLinkClosed",
            "(JI)V",
            &[JValue::Long(connect_id as i64).as_jni(), JValue::Int(status_code as i32).as_jni()],
        )
    }

    fn on_remote_logical_link_requested(
        &mut self,
        session_token: u32,
        connect_id: u32,
        link_layer_mode: u8,
        source_mac_address: UwbAddress,
        max_sdu_size_len: u8,
        max_sdu_size_value: u8,
    ) -> Result<JObject<'_>, JNIError> {
        let source_address_jbytearray = match source_mac_address {
            UwbAddress::Short(a) => self.env.byte_array_from_slice(&a)?,
            UwbAddress::Extended(a) => self.env.byte_array_from_slice(&a)?,
        };
        let source_address_jobject = JObject::from(source_address_jbytearray);
        self.cached_jni_call(
            "onRemoteLogicalLinkRequested",
            "(JJI[BII)V",
            &[
                JValue::Long(session_token as i64).as_jni(),
                JValue::Long(connect_id as i64).as_jni(),
                JValue::Int(link_layer_mode as i32).as_jni(),
                JValue::Object(&source_address_jobject).as_jni(),
                JValue::Int(max_sdu_size_len as i32).as_jni(),
                JValue::Int(max_sdu_size_value as i32).as_jni(),
            ],
        )
    }
}

impl NotificationManager for NotificationManagerAndroid {
    fn on_core_notification(&mut self, core_notification: CoreNotification) -> UwbResult<()> {
        debug!("UCI JNI: core notification callback.");
        // SAFETY: The duplicate env is not directly used to produce references, only to invoke
        // with_local_frame. This means that it is guaranteed that trivially, all references
        // created are guaranteed to be released before the current frame ends.
        let mut env = unsafe { self.env.unsafe_clone() };
        env.with_local_frame(MAX_JAVA_OBJECTS_CAPACITY, |env| {
            let env_chip_id_jobject = env.new_string(&self.chip_id).map_err(|e| {
                error!("UCI JNI: failed to create Java String: {e:?}");
                e
            })?;

            match core_notification {
                CoreNotification::DeviceStatus(device_state) => self.cached_jni_call(
                    "onDeviceStatusNotificationReceived",
                    "(ILjava/lang/String;)V",
                    &[
                        JValue::Int(device_state as i32).as_jni(),
                        JValue::Object(&env_chip_id_jobject).as_jni(),
                    ],
                ),
                CoreNotification::GenericError(generic_error) => self.cached_jni_call(
                    "onCoreGenericErrorNotificationReceived",
                    "(ILjava/lang/String;)V",
                    &[
                        JValue::Int(i32::from(generic_error)).as_jni(),
                        JValue::Object(&env_chip_id_jobject).as_jni(),
                    ],
                ),
            }
        })
        .map_err(|e| {
            error!("on_core_notification error: {e:?}");
            UwbError::ForeignFunctionInterface
        })?;

        Ok(())
    }

    fn on_session_notification(
        &mut self,
        session_notification: SessionNotification,
    ) -> UwbResult<()> {
        debug!("UCI JNI: session notification callback.");
        // SAFETY: The duplicate env is not directly used to produce references, only to invoke
        // with_local_frame. This means that it is guaranteed that trivially, all references
        // created are guaranteed to be released before the current frame ends.
        let mut env = unsafe { self.env.unsafe_clone() };
        env.with_local_frame(MAX_JAVA_OBJECTS_CAPACITY, |_env| {
            match session_notification {
                SessionNotification::Status {
                    session_id,
                    session_token,
                    session_state,
                    reason_code,
                } => self.on_session_status_notification(
                    session_id,
                    session_token,
                    session_state,
                    reason_code,
                ),
                SessionNotification::UpdateControllerMulticastListV1 {
                    session_token,
                    remaining_multicast_list_size,
                    status_list,
                } => self.on_session_update_multicast_notification(
                    session_token,
                    remaining_multicast_list_size,
                    ControleeStatusList::V1(status_list),
                ),
                SessionNotification::UpdateControllerMulticastListV2 {
                    session_token,
                    status_list,
                } => self.on_session_update_multicast_notification(
                    session_token,
                    0_usize,
                    ControleeStatusList::V2(status_list),
                ),
                // TODO(b/246678053): Match here on range_data.ranging_measurement_type instead.
                SessionNotification::SessionInfo(range_data) => {
                    match range_data.ranging_measurements {
                        uwb_core::uci::RangingMeasurements::ShortAddressTwoWay(_) => {
                            self.on_session_two_way_range_data_notification(range_data)
                        }
                        uwb_core::uci::RangingMeasurements::ExtendedAddressTwoWay(_) => {
                            self.on_session_two_way_range_data_notification(range_data)
                        }
                        uwb_core::uci::RangingMeasurements::ShortAddressOwrAoa(_) => {
                            self.on_session_owr_aoa_range_data_notification(range_data)
                        }
                        uwb_core::uci::RangingMeasurements::ExtendedAddressOwrAoa(_) => {
                            self.on_session_owr_aoa_range_data_notification(range_data)
                        }
                        uwb_core::uci::RangingMeasurements::ShortAddressDltdoa(_) => {
                            self.on_session_dl_tdoa_range_data_notification(range_data)
                        }
                        uwb_core::uci::RangingMeasurements::ExtendedAddressDltdoa(_) => {
                            self.on_session_dl_tdoa_range_data_notification(range_data)
                        }
                        uwb_core::uci::RangingMeasurements::ShortAddressDltdoaV2(_) => {
                            self.on_session_dl_tdoa_v2_range_data_notification(range_data)
                        }
                        uwb_core::uci::RangingMeasurements::ExtendedAddressDltdoaV2(_) => {
                            self.on_session_dl_tdoa_v2_range_data_notification(range_data)
                        }
                        uwb_core::uci::RangingMeasurements::RpaAddress4abNbMms(_) => {
                            self.on_session_4ab_nb_mms_range_data_notification(range_data)
                        }
                    }
                }
                SessionNotification::DataTransferStatus {
                    connect_id,
                    uci_sequence_number,
                    status,
                    tx_count,
                } => self.on_data_transfer_status_notification(
                    connect_id,
                    uci_sequence_number,
                    u8::from(status),
                    tx_count,
                ),
                // This session notification should not come here, as it's handled within
                // UciManager, for internal state management related to sending data packet(s).
                SessionNotification::DataCredit { session_token, credit_availability } => {
                    error!(
                        "UCI JNI: Received unexpected DataCredit notification for \
                            session_token {session_token}, credit_availability {credit_availability:?}"
                    );
                    Err(JNIError::InvalidCtorReturn)
                }
                SessionNotification::SessionRoleChangeNtf { session_token, device_role } => {
                    self.on_session_role_change_notification(session_token, device_role)
                }
                SessionNotification::DataTransferPhaseConfig { session_token, status } => {
                    self.on_data_transfer_phase_config_notification(session_token, u8::from(status))
                }
                SessionNotification::CreateLogicalLink { connect_id, status, max_sdu_size_len,
                    max_sdu_size_value } => {
                    self.on_create_logical_link_notification(connect_id, u8::from(status),
                        max_sdu_size_len, max_sdu_size_value )
                }
                SessionNotification::LogicalLinkUwbsClose { connect_id, status } => {
                    self.on_logical_link_closed(connect_id, u8::from(status))
                }
                SessionNotification::LogicalLinkUwbsCreate {
                    session_token,
                    connect_id,
                    link_layer_mode,
                    source_mac_address,
                    max_sdu_size_len,
                    max_sdu_size_value,
                } => self.on_remote_logical_link_requested(
                    session_token,
                    connect_id,
                    link_layer_mode,
                    source_mac_address,
                    max_sdu_size_len,
                    max_sdu_size_value,
                ),
            }
        })
        .map_err(|e| {
            error!("on_session_notification error {e:?}");
            UwbError::ForeignFunctionInterface
        })?;
        Ok(())
    }

    fn on_vendor_notification(
        &mut self,
        vendor_notification: uwb_core::params::RawUciMessage,
    ) -> UwbResult<()> {
        debug!("UCI JNI: vendor notification callback.");
        // SAFETY: The duplicate env is not directly used to produce references, only to invoke
        // with_local_frame. This means that it is guaranteed that trivially, all references
        // created are guaranteed to be released before the current frame ends.
        let mut env = unsafe { self.env.unsafe_clone() };
        env.with_local_frame(MAX_JAVA_OBJECTS_CAPACITY, |_env| {
            let payload_jbytearray =
                self.env.byte_array_from_slice(&vendor_notification.payload)?;

            let payload_jobject = JObject::from(payload_jbytearray);
            self.cached_jni_call(
                "onVendorUciNotificationReceived",
                "(II[B)V",
                &[
                    // Java only has signed integer. The range for signed int32 should be sufficient.
                    JValue::Int(
                        vendor_notification
                            .gid
                            .try_into()
                            .map_err(|_| JNIError::InvalidCtorReturn)?,
                    )
                    .as_jni(),
                    JValue::Int(
                        vendor_notification
                            .oid
                            .try_into()
                            .map_err(|_| JNIError::InvalidCtorReturn)?,
                    )
                    .as_jni(),
                    JValue::Object(&payload_jobject).as_jni(),
                ],
            )
        })
        .map_err(|e| {
            error!("on_vendor_notification error: {e:?}");
            UwbError::ForeignFunctionInterface
        })?;
        Ok(())
    }

    fn on_data_rcv_notification(
        &mut self,
        data_rcv_notification: DataRcvNotification,
    ) -> UwbResult<()> {
        debug!("UCI JNI: Data Rcv notification callback.");
        // SAFETY: The duplicate env is not directly used to produce references, only to invoke
        // with_local_frame. This means that it is guaranteed that trivially, all references
        // created are guaranteed to be released before the current frame ends.
        let mut env = unsafe { self.env.unsafe_clone() };
        env.with_local_frame(MAX_JAVA_OBJECTS_CAPACITY, |_env| {
            // Handle the notification based on the variant
            match data_rcv_notification {
                DataRcvNotification::BypassMode(BypassModeData {
                    session_token,
                    status,
                    uci_sequence_num,
                    source_address,
                    payload,
                }) => {
                    // Convert source address to byte array (Short or Extended)
                    let source_address_jbytearray = match source_address {
                        UwbAddress::Short(a) => self.env.byte_array_from_slice(&a)?,
                        UwbAddress::Extended(a) => self.env.byte_array_from_slice(&a)?,
                    };

                    let source_address_jobject = JObject::from(source_address_jbytearray);

                    let payload_jbytearray = self.env.byte_array_from_slice(&payload)?;
                    let payload_jobject = JObject::from(payload_jbytearray);

                    // Call JNI method for BypassMode
                    self.cached_jni_call(
                        "onDataReceived",
                        "(JIIJ[B[B)V",
                        &[
                            JValue::Long(session_token as i64).as_jni(),
                            JValue::Int(LinkLayerMode::BypassMode.into()).as_jni(),
                            JValue::Int(i32::from(status)).as_jni(),
                            JValue::Long(uci_sequence_num as i64).as_jni(),
                            JValue::Object(&source_address_jobject).as_jni(),
                            JValue::Object(&payload_jobject).as_jni(),
                        ],
                    )
                }

                // Handle the LogicalLinkModeData case
                DataRcvNotification::LogicalLinkMode(LogicalLinkModeData {
                    connect_id,
                    uci_sequence_num,
                    payload,
                }) => {
                    let payload_jbytearray = self.env.byte_array_from_slice(&payload)?;
                    let payload_jobject = JObject::from(payload_jbytearray);

                    // For LogicalLinkMode, use the default address (0xFFFF) as the source address
                    let default_address = [0xFF, 0xFF]; // 0xFFFF as 2-byte array
                    let source_address_jbytearray =
                        self.env.byte_array_from_slice(&default_address)?;
                    let source_address_jobject = JObject::from(source_address_jbytearray);

                    // Call JNI method for LogicalLinkMode
                    self.cached_jni_call(
                        "onDataReceived",
                        "(JIIJ[B[B)V",
                        &[
                            JValue::Long(connect_id as i64).as_jni(),
                            JValue::Int(LinkLayerMode::LogicalLinkMode.into()).as_jni(),
                            JValue::Int(StatusCode::UciStatusOk.into()).as_jni(),
                            JValue::Long(uci_sequence_num as i64).as_jni(),
                            JValue::Object(&source_address_jobject).as_jni(),
                            JValue::Object(&payload_jobject).as_jni(),
                        ],
                    )
                }
            }
        })
        .map_err(|e| {
            error!("on_data_rcv_notification error: {e:?}");
            UwbError::ForeignFunctionInterface
        })?;

        Ok(())
    }

    fn on_radar_data_rcv_notification(
        &mut self,
        radar_data_rcv_notification: RadarDataRcvNotification,
    ) -> UwbResult<()> {
        debug!("UCI JNI: Radar Data Rcv notification callback.");
        // SAFETY: The duplicate env is not directly used to produce references, only to invoke
        // with_local_frame. This means that it is guaranteed that trivially, all references
        // created are guaranteed to be released before the current frame ends.
        let mut env = unsafe { self.env.unsafe_clone() };
        env.with_local_frame(MAX_JAVA_OBJECTS_CAPACITY, |_env| {
            let radar_sweep_data_jclass = NotificationManagerAndroid::find_local_class(
                &mut self.jclass_map,
                &self.class_loader_obj,
                &mut self.env,
                UWB_RADAR_SWEEP_DATA_CLASS,
            )?;

            let max_sample_data_length =
                radar_bytes_per_sample_value(radar_data_rcv_notification.bits_per_sample) as i32
                    * radar_data_rcv_notification.samples_per_sweep as i32;
            let sample_data_jbytearray = self.env.new_byte_array(max_sample_data_length)?;
            let vendor_data_jbytearray = self.env.new_byte_array(MAX_RADAR_VENDOR_DATA_LEN)?;

            let sample_data_jobject = JObject::from(sample_data_jbytearray);
            let vendor_data_jobject = JObject::from(vendor_data_jbytearray);

            let sweep_data_sig: &str = "(JJ[B[B)V";

            let zero_initiated_sweep_data = self
                .env
                .new_object(
                    radar_sweep_data_jclass,
                    sweep_data_sig,
                    &[
                        JValue::Long(0),
                        JValue::Long(0),
                        JValue::Object(&vendor_data_jobject),
                        JValue::Object(&sample_data_jobject),
                    ],
                )
                .map_err(|e| {
                    error!("UCI JNI: zero initiated RadarSweepData object creation failed: {e:?}");
                    e
                })?;

            let radar_sweep_data_jobjectarray = self
                .env
                .new_object_array(
                    radar_data_rcv_notification.sweep_data.len() as i32,
                    radar_sweep_data_jclass,
                    zero_initiated_sweep_data,
                )
                .map_err(|e| {
                    error!("UCI JNI: RadarSweepData object array creation failed: {e:?}");
                    e
                })?;

            for (i, sweep_data) in radar_data_rcv_notification.sweep_data.into_iter().enumerate() {
                let vendor_data_jbytearray =
                    self.env.byte_array_from_slice(&sweep_data.vendor_specific_data)?;
                let sample_data_jbytearray =
                    self.env.byte_array_from_slice(&sweep_data.sample_data)?;
                let vendor_data_jobject = JObject::from(vendor_data_jbytearray);
                let sample_data_jobject = JObject::from(sample_data_jbytearray);
                let sweep_data_jobject = self
                    .env
                    .new_object(
                        radar_sweep_data_jclass,
                        sweep_data_sig,
                        &[
                            JValue::Long(sweep_data.sequence_number as i64),
                            JValue::Long(sweep_data.timestamp as i64),
                            JValue::Object(&vendor_data_jobject),
                            JValue::Object(&sample_data_jobject),
                        ],
                    )
                    .map_err(|e| {
                        error!("UCI JNI: RadarSweepData object creation failed: {e:?}");
                        e
                    })?;

                self.env
                    .set_object_array_element(
                        &radar_sweep_data_jobjectarray,
                        i as i32,
                        sweep_data_jobject,
                    )
                    .map_err(|e| {
                        error!("UCI JNI: sweep_data_jobject copy into jobjectarray failed: {e:?}");
                        e
                    })?;
            }

            let radar_sweep_data_array_jobject = JObject::from(radar_sweep_data_jobjectarray);

            let radar_data_jclass = NotificationManagerAndroid::find_local_class(
                &mut self.jclass_map,
                &self.class_loader_obj,
                &mut self.env,
                UWB_RADAR_DATA_CLASS,
            )?;

            let radar_data_jobject = self
                .env
                .new_object(
                    radar_data_jclass,
                    "(JIIIII[L".to_owned() + UWB_RADAR_SWEEP_DATA_CLASS + ";)V",
                    &[
                        // session_token below has already been mapped to session_id by uci layer.
                        JValue::Long(radar_data_rcv_notification.session_token as i64),
                        JValue::Int(radar_data_rcv_notification.status as i32),
                        JValue::Int(radar_data_rcv_notification.radar_data_type as i32),
                        JValue::Int(radar_data_rcv_notification.samples_per_sweep as i32),
                        JValue::Int(radar_data_rcv_notification.bits_per_sample as i32),
                        JValue::Int(radar_data_rcv_notification.sweep_offset as i32),
                        JValue::Object(&radar_sweep_data_array_jobject),
                    ],
                )
                .map_err(|e| {
                    error!("UCI JNI: UwbRadarData object creation failed: {e:?}");
                    e
                })?;

            let method_sig = "(L".to_owned() + UWB_RADAR_DATA_CLASS + ";)V";

            self.cached_jni_call(
                "onRadarDataMessageReceived",
                &method_sig,
                &[JValue::Object(&radar_data_jobject).as_jni()],
            )
        })
        .map_err(|e| {
            error!("on_radar_data_rcv_notification error: {e:?}");
            UwbError::ForeignFunctionInterface
        })?;
        Ok(())
    }

    fn on_rf_test_notification(
        &mut self,
        rf_test_notification: RfTestNotification,
    ) -> UwbResult<()> {
        debug!("UCI JNI: RF test notification callback.");
        // SAFETY: The duplicate env is not directly used to produce references, only to invoke
        // with_local_frame. This means that it is guaranteed that trivially, all references
        // created are guaranteed to be released before the current frame ends.
        let mut env = unsafe { self.env.unsafe_clone() };
        env.with_local_frame(MAX_JAVA_OBJECTS_CAPACITY, |_env| match rf_test_notification {
            RfTestNotification::TestPeriodicTxNtf { status, raw_notification_data } => {
                self.on_rf_periodic_tx_notification(u8::from(status), &raw_notification_data)
            }
            RfTestNotification::TestPerRxNtf(per_rx_data) => {
                self.on_rf_per_rx_notification(per_rx_data)
            }
            RfTestNotification::TestLoopbackNtf(loopback_data) => {
                self.on_rf_loopback_notification(loopback_data)
            }
            RfTestNotification::TestRxNtf(rf_rx_data) => self.on_rf_rx_notification(rf_rx_data),
            RfTestNotification::TestSrRxNtf(data) => self.on_sr_rx_notification(data),
            RfTestNotification::TestSsTwrNtf(data) => self.on_ss_twr_notification(data),
        })
        .map_err(|e| {
            error!("on_rf_test_notification error: {e:?}");
            UwbError::ForeignFunctionInterface
        })?;
        Ok(())
    }
}
pub(crate) struct NotificationManagerAndroidBuilder {
    pub chip_id: String,
    pub vm: &'static Arc<JavaVM>,
    pub class_loader_obj: GlobalRef,
    pub callback_obj: GlobalRef,
}

impl NotificationManagerBuilder for NotificationManagerAndroidBuilder {
    type NotificationManager = NotificationManagerAndroid;

    fn build(self) -> Option<Self::NotificationManager> {
        match self.vm.attach_current_thread() {
            Ok(env) => Some(NotificationManagerAndroid {
                chip_id: self.chip_id,
                env,
                class_loader_obj: self.class_loader_obj,
                callback_obj: self.callback_obj,
                jmethod_id_map: HashMap::new(),
                jclass_map: HashMap::new(),
            }),
            _ => None,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_get_two_way_ranigng_measurement_from_short_address_two_way_ranging_measurement() {
        let short_address_measurement = ShortAddressTwoWayRangingMeasurement {
            mac_address: 0x1234,
            status: StatusCode::UciStatusOk,
            nlos: 0,
            distance: 1,
            aoa_azimuth: 2,
            aoa_azimuth_fom: 3,
            aoa_elevation: 4,
            aoa_elevation_fom: 5,
            aoa_destination_azimuth: 6,
            aoa_destination_azimuth_fom: 7,
            aoa_destination_elevation: 8,
            aoa_destination_elevation_fom: 9,
            slot_index: 10,
            rssi: 11,
        };
        let measurement = TwoWayRangingMeasurement::from(short_address_measurement.clone());
        assert_eq!(
            measurement.mac_address,
            MacAddress::Short(short_address_measurement.mac_address)
        );
        assert_eq!(measurement.status, short_address_measurement.status);
        assert_eq!(measurement.nlos, short_address_measurement.nlos);
        assert_eq!(measurement.distance, short_address_measurement.distance);
        assert_eq!(measurement.aoa_azimuth, short_address_measurement.aoa_azimuth);
        assert_eq!(measurement.aoa_azimuth_fom, short_address_measurement.aoa_azimuth_fom);
        assert_eq!(measurement.aoa_elevation, short_address_measurement.aoa_elevation);
        assert_eq!(measurement.aoa_elevation_fom, short_address_measurement.aoa_elevation_fom);
        assert_eq!(
            measurement.aoa_destination_azimuth,
            short_address_measurement.aoa_destination_azimuth
        );
        assert_eq!(
            measurement.aoa_destination_azimuth_fom,
            short_address_measurement.aoa_destination_azimuth_fom
        );
        assert_eq!(
            measurement.aoa_destination_elevation,
            short_address_measurement.aoa_destination_elevation
        );
        assert_eq!(
            measurement.aoa_destination_elevation_fom,
            short_address_measurement.aoa_destination_elevation_fom
        );
        assert_eq!(measurement.slot_index, short_address_measurement.slot_index);
        assert_eq!(measurement.rssi, short_address_measurement.rssi);
    }

    #[test]
    fn test_get_two_way_ranigng_measurement_from_extended_address_two_way_ranging_measurement() {
        let extended_address_measurement = ExtendedAddressTwoWayRangingMeasurement {
            mac_address: 0x1234_5678,
            status: StatusCode::UciStatusOk,
            nlos: 0,
            distance: 1,
            aoa_azimuth: 2,
            aoa_azimuth_fom: 3,
            aoa_elevation: 4,
            aoa_elevation_fom: 5,
            aoa_destination_azimuth: 6,
            aoa_destination_azimuth_fom: 7,
            aoa_destination_elevation: 8,
            aoa_destination_elevation_fom: 9,
            slot_index: 10,
            rssi: 11,
        };
        let measurement = TwoWayRangingMeasurement::from(extended_address_measurement.clone());
        assert_eq!(
            measurement.mac_address,
            MacAddress::Extended(extended_address_measurement.mac_address)
        );
        assert_eq!(measurement.status, extended_address_measurement.status);
        assert_eq!(measurement.nlos, extended_address_measurement.nlos);
        assert_eq!(measurement.distance, extended_address_measurement.distance);
        assert_eq!(measurement.aoa_azimuth, extended_address_measurement.aoa_azimuth);
        assert_eq!(measurement.aoa_azimuth_fom, extended_address_measurement.aoa_azimuth_fom);
        assert_eq!(measurement.aoa_elevation, extended_address_measurement.aoa_elevation);
        assert_eq!(measurement.aoa_elevation_fom, extended_address_measurement.aoa_elevation_fom);
        assert_eq!(
            measurement.aoa_destination_azimuth,
            extended_address_measurement.aoa_destination_azimuth
        );
        assert_eq!(
            measurement.aoa_destination_azimuth_fom,
            extended_address_measurement.aoa_destination_azimuth_fom
        );
        assert_eq!(
            measurement.aoa_destination_elevation,
            extended_address_measurement.aoa_destination_elevation
        );
        assert_eq!(
            measurement.aoa_destination_elevation_fom,
            extended_address_measurement.aoa_destination_elevation_fom
        );
        assert_eq!(measurement.slot_index, extended_address_measurement.slot_index);
        assert_eq!(measurement.rssi, extended_address_measurement.rssi);
    }

    #[test]
    fn test_get_owr_aoa_ranging_measurement_from_short_address_measurement() {
        let short_address_measurement = ShortAddressOwrAoaRangingMeasurement {
            mac_address: 0x1234,
            status: StatusCode::UciStatusOk,
            nlos: 0,
            frame_sequence_number: 1,
            block_index: 2,
            aoa_azimuth: 3,
            aoa_azimuth_fom: 4,
            aoa_elevation: 5,
            aoa_elevation_fom: 6,
        };
        let measurement = OwrAoaRangingMeasurement::from(short_address_measurement.clone());
        assert_eq!(
            measurement.mac_address,
            MacAddress::Short(short_address_measurement.mac_address)
        );
        assert_eq!(measurement.status, short_address_measurement.status);
        assert_eq!(measurement.nlos, short_address_measurement.nlos);
        assert_eq!(
            measurement.frame_sequence_number,
            short_address_measurement.frame_sequence_number
        );
        assert_eq!(measurement.block_index, short_address_measurement.block_index);
        assert_eq!(measurement.aoa_azimuth, short_address_measurement.aoa_azimuth);
        assert_eq!(measurement.aoa_azimuth_fom, short_address_measurement.aoa_azimuth_fom);
        assert_eq!(measurement.aoa_elevation, short_address_measurement.aoa_elevation);
        assert_eq!(measurement.aoa_elevation_fom, short_address_measurement.aoa_elevation_fom);
    }

    #[test]
    fn test_get_owr_aoa_ranging_measurement_from_extended_address_measurement() {
        let extended_address_measurement = ExtendedAddressOwrAoaRangingMeasurement {
            mac_address: 0x1234_5678,
            status: StatusCode::UciStatusOk,
            nlos: 0,
            frame_sequence_number: 1,
            block_index: 2,
            aoa_azimuth: 3,
            aoa_azimuth_fom: 4,
            aoa_elevation: 5,
            aoa_elevation_fom: 6,
        };
        let measurement = OwrAoaRangingMeasurement::from(extended_address_measurement.clone());
        assert_eq!(
            measurement.mac_address,
            MacAddress::Extended(extended_address_measurement.mac_address)
        );
        assert_eq!(measurement.status, extended_address_measurement.status);
        assert_eq!(measurement.nlos, extended_address_measurement.nlos);
        assert_eq!(
            measurement.frame_sequence_number,
            extended_address_measurement.frame_sequence_number
        );
        assert_eq!(measurement.block_index, extended_address_measurement.block_index);
        assert_eq!(measurement.aoa_azimuth, extended_address_measurement.aoa_azimuth);
        assert_eq!(measurement.aoa_azimuth_fom, extended_address_measurement.aoa_azimuth_fom);
        assert_eq!(measurement.aoa_elevation, extended_address_measurement.aoa_elevation);
        assert_eq!(measurement.aoa_elevation_fom, extended_address_measurement.aoa_elevation_fom);
    }

    #[test]
    fn test_get_dl_tdoa_ranging_measurement_from_short_address_measurement() {
        let bytes = [
            // All Fields in Little Endian (LE)
            0x0a, 0x01, 0x33, 0x05, // 2(Mac address), Status, Message Type
            0x53, 0x05, 0x02, 0x05, // 2(Message control), 2(Block Index)
            0x07, 0x09, 0x0a, 0x01, // Round Index, NLoS, 2(AoA Azimuth)
            0x02, 0x05, 0x07, 0x09, // AoA Azimuth FOM, 2(AoA Elevation), AoA Elevation FOM
            0x0a, 0x01, 0x02, 0x05, // RSSI, 3(Tx Timestamp..)
            0x07, 0x09, 0x0a, 0x01, // 4(Tx Timestamp..)
            0x02, 0x05, 0x07, 0x09, // Tx Timestamp, 3(Rx Timestamp..)
            0x05, 0x07, 0x09, 0x0a, // 2(Rx Timestamp), 2(Anchor Cfo)
            0x01, 0x02, 0x05, 0x07, // 2(Cfo), 2(Initiator Reply Time..)
            0x09, 0x05, 0x07, 0x09, // 2(Initiator Reply Time), 2(Responder Reply Time..)
            0x0a, 0x01, 0x02, 0x05, // 2(Responder Reply Time), 2(Initiator-Responder ToF)
            0x07, 0x09, 0x07, 0x09, // 4(Anchor Location..)
            0x05, 0x07, 0x09, 0x0a, // 4(Anchor Location..)
            0x01, 0x02, 0x05, 0x07, // 2(Anchor Location..), 2(Active Ranging Rounds..)
            0x09, 0x0a, 0x01, 0x02, // 4(Active Ranging Rounds..)
            0x05, 0x07, 0x09, 0x05, // 4(Active Ranging Rounds)
        ];
        let short_address_measurement_vec =
            ShortAddressDlTdoaRangingMeasurement::decode_full(&bytes, 1).unwrap();
        let short_address_measurement = &short_address_measurement_vec[0];
        let measurement = DlTdoaRangingMeasurement::from(short_address_measurement.clone());
        assert_eq!(
            measurement.mac_address,
            MacAddress::Short(short_address_measurement.mac_address)
        );
        assert_eq!(measurement.status, short_address_measurement.measurement.status);
        assert_eq!(measurement.message_type, short_address_measurement.measurement.message_type);
        assert_eq!(
            measurement.message_control,
            short_address_measurement.measurement.message_control
        );
        assert_eq!(measurement.block_index, short_address_measurement.measurement.block_index);
        assert_eq!(measurement.round_index, short_address_measurement.measurement.round_index);
        assert_eq!(measurement.nlos, short_address_measurement.measurement.nlos);
        assert_eq!(measurement.aoa_azimuth, short_address_measurement.measurement.aoa_azimuth);
        assert_eq!(
            measurement.aoa_azimuth_fom,
            short_address_measurement.measurement.aoa_azimuth_fom
        );
        assert_eq!(measurement.aoa_elevation, short_address_measurement.measurement.aoa_elevation);
        assert_eq!(
            measurement.aoa_elevation_fom,
            short_address_measurement.measurement.aoa_elevation_fom
        );
        assert_eq!(measurement.rssi, short_address_measurement.measurement.rssi);
        assert_eq!(measurement.tx_timestamp, short_address_measurement.measurement.tx_timestamp);
        assert_eq!(measurement.rx_timestamp, short_address_measurement.measurement.rx_timestamp);
        assert_eq!(measurement.anchor_cfo, short_address_measurement.measurement.anchor_cfo);
        assert_eq!(measurement.cfo, short_address_measurement.measurement.cfo);
        assert_eq!(
            measurement.initiator_reply_time,
            short_address_measurement.measurement.initiator_reply_time
        );
        assert_eq!(
            measurement.responder_reply_time,
            short_address_measurement.measurement.responder_reply_time
        );
        assert_eq!(
            measurement.initiator_responder_tof,
            short_address_measurement.measurement.initiator_responder_tof
        );
        assert_eq!(
            measurement.dt_anchor_location,
            short_address_measurement.measurement.dt_anchor_location
        );
        assert_eq!(
            measurement.ranging_rounds,
            short_address_measurement.measurement.ranging_rounds
        );
    }

    #[test]
    fn test_get_dl_tdoa_ranging_measurement_from_extended_address_measurement() {
        let bytes = [
            // All Fields in Little Endian (LE)
            0x0a, 0x01, 0x33, 0x05, // 4(Mac address..)
            0x33, 0x05, 0x02, 0x05, // 4(Mac address)
            0x07, 0x09, 0x0a, 0x01, // Status, Message Type, 2(Message control),
            0x02, 0x05, 0x07, 0x09, // 2(Block Index), Round Index, NLoS,
            0x0a, 0x01, 0x02, 0x05, // 2(AoA Azimuth), AoA Azimuth FOM, 1(AoA Elevation..)
            0x07, 0x09, 0x0a, // 1(AoA Elevation), AoA Elevation FOM, RSSI,
            0x01, 0x02, 0x05, 0x07, // 4(Tx Timestamp..)
            0x09, 0x05, 0x07, 0x09, // 4(Tx Timestamp),
            0x0a, 0x01, 0x02, 0x05, // 4(Rx Timestamp..)
            0x07, 0x09, 0x05, 0x07, // 4(Rx Timestamp)
            0x09, 0x0a, 0x01, 0x02, // 2(Anchor Cfo), 2(Cfo),
            0x05, 0x07, 0x09, 0x05, // 4(Initiator Reply Time)
            0x07, 0x09, 0x0a, 0x01, // 4(Responder Reply Time),
            0x02, 0x05, 0x02, 0x05, // 2(Initiator-Responder ToF), 2(Active Ranging Rounds)
        ];
        let extended_address_measurement_vec =
            ExtendedAddressDlTdoaRangingMeasurement::decode_full(&bytes, 1).unwrap();
        let extended_address_measurement = &extended_address_measurement_vec[0];

        let measurement = DlTdoaRangingMeasurement::from(extended_address_measurement.clone());
        assert_eq!(
            measurement.mac_address,
            MacAddress::Extended(extended_address_measurement.mac_address)
        );
        assert_eq!(measurement.status, extended_address_measurement.measurement.status);
        assert_eq!(measurement.message_type, extended_address_measurement.measurement.message_type);
        assert_eq!(
            measurement.message_control,
            extended_address_measurement.measurement.message_control
        );
        assert_eq!(measurement.block_index, extended_address_measurement.measurement.block_index);
        assert_eq!(measurement.round_index, extended_address_measurement.measurement.round_index);
        assert_eq!(measurement.nlos, extended_address_measurement.measurement.nlos);
        assert_eq!(measurement.aoa_azimuth, extended_address_measurement.measurement.aoa_azimuth);
        assert_eq!(
            measurement.aoa_azimuth_fom,
            extended_address_measurement.measurement.aoa_azimuth_fom
        );
        assert_eq!(
            measurement.aoa_elevation,
            extended_address_measurement.measurement.aoa_elevation
        );
        assert_eq!(
            measurement.aoa_elevation_fom,
            extended_address_measurement.measurement.aoa_elevation_fom
        );
        assert_eq!(measurement.rssi, extended_address_measurement.measurement.rssi);
        assert_eq!(measurement.tx_timestamp, extended_address_measurement.measurement.tx_timestamp);
        assert_eq!(measurement.rx_timestamp, extended_address_measurement.measurement.rx_timestamp);
        assert_eq!(measurement.anchor_cfo, extended_address_measurement.measurement.anchor_cfo);
        assert_eq!(measurement.cfo, extended_address_measurement.measurement.cfo);
        assert_eq!(
            measurement.initiator_reply_time,
            extended_address_measurement.measurement.initiator_reply_time
        );
        assert_eq!(
            measurement.responder_reply_time,
            extended_address_measurement.measurement.responder_reply_time
        );
        assert_eq!(
            measurement.initiator_responder_tof,
            extended_address_measurement.measurement.initiator_responder_tof
        );
        assert_eq!(
            measurement.dt_anchor_location,
            extended_address_measurement.measurement.dt_anchor_location
        );
        assert_eq!(
            measurement.ranging_rounds,
            extended_address_measurement.measurement.ranging_rounds
        );
    }
}
