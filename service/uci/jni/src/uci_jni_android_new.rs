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

//! Implementation of JNI functions.

use crate::dispatcher::Dispatcher;
use crate::helper::{boolean_result_helper, byte_result_helper, option_result_helper};
use crate::jclass_name::{
    CONFIG_STATUS_DATA_CLASS, DT_RANGING_ROUNDS_STATUS_CLASS, MULTICAST_LIST_UPDATE_STATUS_CLASS,
    POWER_STATS_CLASS, TLV_DATA_CLASS, UWB_DEVICE_INFO_RESPONSE_CLASS,
    UWB_LOGICAL_LINK_CREATE_RESPONSE, UWB_LOGICAL_LINK_GET_PARAMS_CLASS, UWB_RANGING_DATA_CLASS,
    VENDOR_RESPONSE_CLASS,
};
use crate::unique_jvm;

use jni::JNIEnv;
use jni::errors::Error as JNIError;
use jni::objects::{GlobalRef, JByteArray, JIntArray, JObject, JObjectArray, JString, JValue};
use jni::signature::ReturnType;
use jni::sys::{jboolean, jbyte, jint, jlong, jshort};

use log::{debug, error};
use pdl_runtime::Packet;
use std::convert::TryInto;
use std::iter::zip;
use uwb_core::error::{Error, Result};
use uwb_core::params::{
    AndroidRadarConfigResponse, AppConfigTlv, ControllerPhaseList, CountryCode,
    CreateLogicalLinkResponse, GetDeviceInfoResponse, GetLogicalLinkParamResponse, RadarConfigTlv,
    RadarConfigTlvType, RawAppConfigTlv, RawUciMessage, RfTestConfigResponse, RfTestConfigTlv,
    SessionUpdateControllerMulticastResponse, SessionUpdateDtTagRangingRoundsResponse,
    SetAppConfigResponse,
};
use uwb_uci_packets::{
    AppConfigTlvType, CapTlv, Controlee, Controlee_V2_0_16_Byte_Version,
    Controlee_V2_0_32_Byte_Version, ControleePhaseList, Controlees, MacAddressIndicator,
    PowerStats, ResetConfig, SessionState, SessionType, StatusCode, UpdateMulticastListAction,
};

/// Macro capturing the name of the function calling this macro.
///
/// function_name()! -> &'static str
/// Returns the function name as 'static reference.
macro_rules! function_name {
    () => {{
        // Declares function f inside current function.
        fn f() {}
        fn type_name_of<T>(_: T) -> &'static str {
            std::any::type_name::<T>()
        }
        // type name of f is struct_or_crate_name::calling_function_name::f
        let name = type_name_of(f);
        // Find and cut the rest of the path:
        // Third to last character, up to the first semicolon: is calling_function_name
        match &name[..name.len() - 3].rfind(':') {
            Some(pos) => &name[pos + 1..name.len() - 3],
            None => &name[..name.len() - 3],
        }
    }};
}

/// Initialize native library. Captures VM:
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeInit<'caller>(
    mut env: JNIEnv<'caller>,
    _obj: JObject<'caller>,
) -> jboolean {
    logger::init(
        logger::Config::default()
            .with_tag_on_device("uwb")
            .with_max_level(log::LevelFilter::Trace)
            .with_filter("trace,jni=info"),
    );
    debug!("{}: enter", function_name!());
    boolean_result_helper(native_init(&mut env), function_name!())
}

fn native_init<'local>(env: &mut JNIEnv<'local>) -> Result<()> {
    let jvm = env.get_java_vm().map_err(|_| Error::ForeignFunctionInterface)?;
    unique_jvm::set_once(jvm)
}

fn create_device_info_response<'local>(
    rsp: GetDeviceInfoResponse,
    env: &mut JNIEnv<'local>,
) -> Result<JObject<'local>> {
    let device_info_response_class = env
        .find_class(UWB_DEVICE_INFO_RESPONSE_CLASS)
        .map_err(|_| Error::ForeignFunctionInterface)?;

    let vendor_spec_info_jbytearray = env
        .byte_array_from_slice(rsp.vendor_spec_info.as_ref())
        .map_err(|_| Error::ForeignFunctionInterface)?;
    let vendor_spec_info_jobject = JObject::from(vendor_spec_info_jbytearray);

    match env.new_object(
        device_info_response_class,
        "(IIIII[B)V",
        &[
            JValue::Int(i32::from(rsp.status)),
            JValue::Int(rsp.uci_version as i32),
            JValue::Int(rsp.mac_version as i32),
            JValue::Int(rsp.phy_version as i32),
            JValue::Int(rsp.uci_test_version as i32),
            JValue::Object(&vendor_spec_info_jobject),
        ],
    ) {
        Ok(o) => Ok(o),
        Err(_) => Err(Error::ForeignFunctionInterface),
    }
}

/// Turn on Single UWB chip.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeDoInitialize<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    chip_id: JString<'caller>,
) -> JObject<'caller> {
    debug!("{}: enter", function_name!());
    match option_result_helper(native_do_initialize(&mut env, obj, chip_id), function_name!()) {
        Some(rsp) => create_device_info_response(rsp, &mut env)
            .inspect_err(|e| {
                error!("{} failed with {:?}", function_name!(), &e);
            })
            .unwrap_or(JObject::null()),
        None => JObject::null(),
    }
}

fn native_do_initialize<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    chip_id: JString<'local>,
) -> Result<GetDeviceInfoResponse> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    uci_manager.open_hal()
}

/// Turn off single UWB chip.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeDoDeinitialize<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    chip_id: JString<'caller>,
) -> jboolean {
    debug!("{}: enter", function_name!());
    boolean_result_helper(native_do_deinitialize(&mut env, obj, chip_id), function_name!())
}

fn native_do_deinitialize<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    chip_id: JString<'local>,
) -> Result<()> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    uci_manager.close_hal(true)
}

/// Get nanos. Not currently used and returns placeholder value.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeGetTimestampResolutionNanos<
    'caller,
>(
    _env: JNIEnv<'caller>,
    _obj: JObject<'caller>,
) -> jlong {
    debug!("{}: enter", function_name!());
    0
}

/// Reset a single UWB device by sending UciDeviceReset command. Return value defined by
/// <AndroidRoot>/external/uwb/src/rust/uwb_uci_packets/uci_packets.pdl
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeDeviceReset<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    _reset_config: jbyte,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    byte_result_helper(native_device_reset(&mut env, obj, chip_id), function_name!())
}

fn native_device_reset<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    chip_id: JString<'local>,
) -> Result<()> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    uci_manager.device_reset(ResetConfig::UwbsReset)
}

/// Init the session on a single UWB device. Return value defined by uci_packets.pdl
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeSessionInit<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    session_id: jint,
    session_type: jbyte,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    byte_result_helper(
        native_session_init(&mut env, obj, session_id, session_type, chip_id),
        function_name!(),
    )
}

fn native_session_init<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    session_id: jint,
    session_type: jbyte,
    chip_id: JString<'local>,
) -> Result<()> {
    let session_type =
        SessionType::try_from(session_type as u8).map_err(|_| Error::BadParameters)?;
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    uci_manager.session_init(session_id as u32, session_type)
}

/// DeInit the session on a single UWB device. Return value defined by uci_packets.pdl
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeSessionDeInit<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    session_id: jint,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    byte_result_helper(native_session_deinit(&mut env, obj, session_id, chip_id), function_name!())
}

fn native_session_deinit<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    session_id: jint,
    chip_id: JString<'local>,
) -> Result<()> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    uci_manager.session_deinit(session_id as u32)
}

/// Get session count on a single UWB device. return -1 if failed
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeGetSessionCount<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    match option_result_helper(native_get_session_count(&mut env, obj, chip_id), function_name!()) {
        // Max session count is 5, will not overflow i8
        Some(c) => c as i8,
        None => -1,
    }
}

fn native_get_session_count<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    chip_id: JString<'local>,
) -> Result<u8> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    uci_manager.session_get_count()
}

/// Start ranging on a single UWB device. Return value defined by uci_packets.pdl
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeRangingStart<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    session_id: jint,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    byte_result_helper(native_ranging_start(&mut env, obj, session_id, chip_id), function_name!())
}

fn native_ranging_start<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    session_id: jint,
    chip_id: JString<'local>,
) -> Result<()> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    uci_manager.range_start(session_id as u32)
}

/// Stop ranging on a single UWB device. Return value defined by uci_packets.pdl
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeRangingStop<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    session_id: jint,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    byte_result_helper(native_ranging_stop(&mut env, obj, session_id, chip_id), function_name!())
}

fn native_ranging_stop<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    session_id: jint,
    chip_id: JString<'local>,
) -> Result<()> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    uci_manager.range_stop(session_id as u32)
}

/// Get session stateon a single UWB device. Return -1 if failed
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeGetSessionState<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    session_id: jint,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    match option_result_helper(
        native_get_session_state(&mut env, obj, session_id, chip_id),
        function_name!(),
    ) {
        // SessionState does not overflow i8
        Some(s) => s as i8,
        None => -1,
    }
}

fn native_get_session_state<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    session_id: jint,
    chip_id: JString<'local>,
) -> Result<SessionState> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    uci_manager.session_get_state(session_id as u32)
}

fn parse_app_config_tlv_vec(no_of_params: i32, mut byte_array: &[u8]) -> Result<Vec<AppConfigTlv>> {
    let mut tlvs = Vec::<AppConfigTlv>::new();
    for _ in 0..no_of_params {
        let (tlv, remainder) =
            RawAppConfigTlv::decode(byte_array).map_err(|_| Error::BadParameters)?;
        byte_array = remainder;
        tlvs.push(tlv.into());
    }
    if !byte_array.is_empty() {
        return Err(Error::BadParameters);
    }
    Ok(tlvs)
}

fn parse_radar_config_tlv_vec(
    no_of_params: i32,
    mut byte_array: &[u8],
) -> Result<Vec<RadarConfigTlv>> {
    let mut tlvs = Vec::<RadarConfigTlv>::new();
    for _ in 0..no_of_params {
        let (tlv, remainder) =
            RadarConfigTlv::decode(byte_array).map_err(|_| Error::BadParameters)?;
        byte_array = remainder;
        tlvs.push(tlv);
    }
    if !byte_array.is_empty() {
        return Err(Error::BadParameters);
    }
    Ok(tlvs)
}

fn create_radar_config_response<'local>(
    response: AndroidRadarConfigResponse,
    env: &mut JNIEnv<'local>,
) -> Result<JObject<'local>> {
    let uwb_config_status_class =
        env.find_class(CONFIG_STATUS_DATA_CLASS).map_err(|_| Error::ForeignFunctionInterface)?;
    let mut buf = Vec::<u8>::new();
    for config_status in &response.config_status {
        buf.push(u8::from(config_status.cfg_id));
        buf.push(u8::from(config_status.status));
    }
    let config_status_jbytearray =
        env.byte_array_from_slice(&buf).map_err(|_| Error::ForeignFunctionInterface)?;

    let config_status_jobject = JObject::from(config_status_jbytearray);
    let config_status_jobject = env
        .new_object(
            uwb_config_status_class,
            "(II[B)V",
            &[
                JValue::Int(i32::from(response.status)),
                JValue::Int(response.config_status.len() as i32),
                JValue::Object(&config_status_jobject),
            ],
        )
        .map_err(|_| Error::ForeignFunctionInterface)?;
    Ok(config_status_jobject)
}

fn create_set_config_response<'local>(
    response: SetAppConfigResponse,
    env: &mut JNIEnv<'local>,
) -> Result<JObject<'local>> {
    let uwb_config_status_class =
        env.find_class(CONFIG_STATUS_DATA_CLASS).map_err(|_| Error::ForeignFunctionInterface)?;
    let mut buf = Vec::<u8>::new();
    for config_status in &response.config_status {
        buf.push(u8::from(config_status.cfg_id));
        buf.push(u8::from(config_status.status));
    }
    let config_status_jbytearray =
        env.byte_array_from_slice(&buf).map_err(|_| Error::ForeignFunctionInterface)?;

    let config_status_jobject = JObject::from(config_status_jbytearray);
    let config_status_jobject = env
        .new_object(
            uwb_config_status_class,
            "(II[B)V",
            &[
                JValue::Int(i32::from(response.status)),
                JValue::Int(response.config_status.len() as i32),
                JValue::Object(&config_status_jobject),
            ],
        )
        .map_err(|_| Error::ForeignFunctionInterface)?;
    Ok(config_status_jobject)
}

/// Set app configurations on a single UWB device. Return null JObject if failed.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeSetAppConfigurations<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    session_id: jint,
    no_of_params: jint,
    _app_config_param_len: jint, // TODO(ningyuan): Obsolete parameter
    app_config_params: JByteArray<'caller>,
    chip_id: JString<'caller>,
) -> JObject<'caller> {
    debug!("{}: enter", function_name!());
    match option_result_helper(
        native_set_app_configurations(
            &mut env,
            obj,
            session_id,
            no_of_params,
            app_config_params,
            chip_id,
        ),
        function_name!(),
    ) {
        Some(config_response) => create_set_config_response(config_response, &mut env)
            .inspect_err(|e| {
                error!("{} failed with {:?}", function_name!(), &e);
            })
            .unwrap_or(JObject::null()),
        None => JObject::null(),
    }
}

fn native_set_app_configurations<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    session_id: jint,
    no_of_params: jint,
    app_config_params: JByteArray<'local>,
    chip_id: JString<'local>,
) -> Result<SetAppConfigResponse> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    let config_byte_array =
        env.convert_byte_array(app_config_params).map_err(|_| Error::ForeignFunctionInterface)?;
    let tlvs = parse_app_config_tlv_vec(no_of_params, &config_byte_array)?;
    uci_manager.session_set_app_config(session_id as u32, tlvs)
}

fn parse_rf_test_config_tlv_vec(
    no_of_params: i32,
    mut byte_array: &[u8],
) -> Result<Vec<RfTestConfigTlv>> {
    let mut tlvs = Vec::<RfTestConfigTlv>::new();
    for _ in 0..no_of_params {
        let (tlv, remainder) =
            RfTestConfigTlv::decode(byte_array).map_err(|_| Error::BadParameters)?;
        byte_array = remainder;
        tlvs.push(tlv);
    }
    if !byte_array.is_empty() {
        return Err(Error::BadParameters);
    }
    Ok(tlvs)
}

fn create_rf_test_config_response<'local>(
    response: RfTestConfigResponse,
    env: &mut JNIEnv<'local>,
) -> Result<JObject<'local>> {
    let uwb_config_status_class =
        env.find_class(CONFIG_STATUS_DATA_CLASS).map_err(|_| Error::ForeignFunctionInterface)?;
    let mut buf = Vec::<u8>::new();
    for config_status in &response.config_status {
        buf.push(u8::from(config_status.cfg_id));
        buf.push(u8::from(config_status.status));
    }
    let config_status_jbytearray =
        env.byte_array_from_slice(&buf).map_err(|_| Error::ForeignFunctionInterface)?;

    let config_status_jobject = JObject::from(config_status_jbytearray);
    let config_status_jobject = env
        .new_object(
            uwb_config_status_class,
            "(II[B)V",
            &[
                JValue::Int(i32::from(response.status)),
                JValue::Int(response.config_status.len() as i32),
                JValue::Object(&config_status_jobject),
            ],
        )
        .map_err(|_| Error::ForeignFunctionInterface)?;
    Ok(config_status_jobject)
}

/// Set Test configurations on a single UWB device. Return null JObject if failed.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeSetRfTestAppConfigurations<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    session_id: jint,
    no_of_params: jint,
    _rf_test_app_config_param_len: jint,
    rf_test_app_config_params: JByteArray<'caller>,
    chip_id: JString<'caller>,
) -> JObject<'caller> {
    debug!("{}: enter", function_name!());
    match option_result_helper(
        native_set_rf_test_app_configurations(
            &mut env,
            obj,
            session_id,
            no_of_params,
            rf_test_app_config_params,
            chip_id,
        ),
        function_name!(),
    ) {
        Some(config_response) => create_rf_test_config_response(config_response, &mut env)
            .inspect_err(|e| {
                error!("{} failed with {:?}", function_name!(), &e);
            })
            .unwrap_or(JObject::null()),
        None => JObject::null(),
    }
}

fn native_set_rf_test_app_configurations<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    session_id: jint,
    no_of_params: jint,
    app_config_params: JByteArray<'local>,
    chip_id: JString<'local>,
) -> Result<RfTestConfigResponse> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    let config_byte_array =
        env.convert_byte_array(app_config_params).map_err(|_| Error::ForeignFunctionInterface)?;
    let tlvs = parse_rf_test_config_tlv_vec(no_of_params, &config_byte_array)?;
    uci_manager.session_set_rf_test_app_config(session_id as u32, tlvs)
}

/// Stop rf test session on a single UWB device. Return value defined by uci_packets.pdl
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeStopRfTest<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    byte_result_helper(native_stop_rf_test(&mut env, obj, chip_id), function_name!())
}

fn native_stop_rf_test<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    chip_id: JString<'local>,
) -> Result<()> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    uci_manager.stop_rf_test()
}

/// Test RF periodic tx test. Return value defined by uci_packets.pdl
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeTestPeriodicTx<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    psdu_data: JByteArray<'caller>,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    byte_result_helper(
        native_rf_test_periodic_tx(&mut env, obj, psdu_data, chip_id),
        function_name!(),
    )
}

fn native_rf_test_periodic_tx<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    psdu_data: JByteArray<'local>,
    chip_id: JString<'local>,
) -> Result<()> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    let psdu_data_bytearray =
        env.convert_byte_array(psdu_data).map_err(|_| Error::ForeignFunctionInterface)?;
    uci_manager.rf_test_periodic_tx(psdu_data_bytearray)
}

/// Test RF per rx test. Return value defined by uci_packets.pdl
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeTestPerRx<'caller>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    psdu_data: JByteArray<'caller>,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    byte_result_helper(native_rf_test_per_rx(&mut env, obj, psdu_data, chip_id), function_name!())
}

fn native_rf_test_per_rx<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    psdu_data: JByteArray<'local>,
    chip_id: JString<'local>,
) -> Result<()> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    let psdu_data_bytearray =
        env.convert_byte_array(psdu_data).map_err(|_| Error::ForeignFunctionInterface)?;
    uci_manager.rf_test_per_rx(psdu_data_bytearray)
}

/// Test RF loopback test. Return value defined by uci_packets.pdl
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeTestLoopback<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    psdu_data: JByteArray<'caller>,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    byte_result_helper(native_rf_test_loopback(&mut env, obj, psdu_data, chip_id), function_name!())
}

fn native_rf_test_loopback<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    psdu_data: JByteArray<'local>,
    chip_id: JString<'local>,
) -> Result<()> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    let psdu_data_bytearray =
        env.convert_byte_array(psdu_data).map_err(|_| Error::ForeignFunctionInterface)?;
    uci_manager.rf_test_loopback(psdu_data_bytearray)
}

/// Test RF rx test. Return value defined by uci_packets.pdl
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeTestRx<'caller>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    byte_result_helper(native_test_rx(&mut env, obj, chip_id), function_name!())
}

fn native_test_rx<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    chip_id: JString<'local>,
) -> Result<()> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    uci_manager.rf_test_rx()
}

/// Test RF SR rx test. Return value defined by uci_packets.pdl
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeTestSrRx<'caller>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    byte_result_helper(native_test_sr_rx(&mut env, obj, chip_id), function_name!())
}

fn native_test_sr_rx<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    chip_id: JString<'local>,
) -> Result<()> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    uci_manager.rf_test_sr_rx()
}

/// Test RF SS TWR test. Return value defined by uci_packets.pdl
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeTestSsTwr<'caller>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    byte_result_helper(native_test_ss_twr(&mut env, obj, chip_id), function_name!())
}

fn native_test_ss_twr<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    chip_id: JString<'local>,
) -> Result<()> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    uci_manager.rf_test_ss_twr()
}

/// Set radar app configurations on a single UWB device. Return null JObject if failed.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeSetRadarAppConfigurations<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    session_id: jint,
    no_of_params: jint,
    _radar_config_param_len: jint,
    radar_config_params: JByteArray<'caller>,
    chip_id: JString<'caller>,
) -> JObject<'caller> {
    debug!("{}: enter", function_name!());
    match option_result_helper(
        native_set_radar_app_configurations(
            &mut env,
            obj,
            session_id,
            no_of_params,
            radar_config_params,
            chip_id,
        ),
        function_name!(),
    ) {
        Some(config_response) => create_radar_config_response(config_response, &mut env)
            .inspect_err(|e| {
                error!("{} failed with {:?}", function_name!(), &e);
            })
            .unwrap_or(JObject::null()),
        None => JObject::null(),
    }
}

fn native_set_radar_app_configurations<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    session_id: jint,
    no_of_params: jint,
    radar_config_params: JByteArray<'local>,
    chip_id: JString<'local>,
) -> Result<AndroidRadarConfigResponse> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    let config_byte_array =
        env.convert_byte_array(radar_config_params).map_err(|_| Error::ForeignFunctionInterface)?;
    let tlvs = parse_radar_config_tlv_vec(no_of_params, &config_byte_array)?;
    uci_manager.android_set_radar_config(session_id as u32, tlvs)
}

/// Get radar app configurations on a single UWB device. Return null JObject if failed.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeGetRadarAppConfigurations<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    session_id: jint,
    _no_of_params: jint,
    _radar_config_param_len: jint,
    radar_config_params: JByteArray<'caller>,
    chip_id: JString<'caller>,
) -> JObject<'caller> {
    debug!("{}: enter", function_name!());
    match option_result_helper(
        native_get_radar_app_configurations(
            &mut env,
            obj,
            session_id,
            radar_config_params,
            chip_id,
        ),
        function_name!(),
    ) {
        Some(v) => create_get_radar_config_response(v, &mut env)
            .inspect_err(|e| {
                error!("{} failed with {:?}", function_name!(), &e);
            })
            .unwrap_or(JObject::null()),
        None => JObject::null(),
    }
}

fn native_get_radar_app_configurations<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    session_id: jint,
    radar_config_params: JByteArray<'local>,
    chip_id: JString<'local>,
) -> Result<Vec<RadarConfigTlv>> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)
        .map_err(|_| Error::ForeignFunctionInterface)?;
    let config_byte_array =
        env.convert_byte_array(radar_config_params).map_err(|_| Error::ForeignFunctionInterface)?;
    let tlvs_types = config_byte_array
        .into_iter()
        .map(RadarConfigTlvType::try_from)
        .map(std::result::Result::ok)
        .collect::<Option<Vec<_>>>()
        .ok_or(Error::BadParameters)?;
    uci_manager.android_get_radar_config(session_id as u32, tlvs_types)
}

fn parse_hybrid_controller_config_phase_list(
    number_of_phases: usize,
    byte_array: &[u8],
) -> Result<Vec<ControllerPhaseList>> {
    let mut controller_phase_list: Vec<ControllerPhaseList> = vec![];
    let mut i = 0;
    while i < byte_array.len() {
        let session_token = u32::from_le_bytes(byte_array[i..(i + 4)].try_into().unwrap());
        let start_slot_index = u16::from_le_bytes(byte_array[(i + 4)..(i + 6)].try_into().unwrap());
        let end_slot_index = u16::from_le_bytes(byte_array[(i + 6)..(i + 8)].try_into().unwrap());
        let control = byte_array[i + 8];
        const MAC_ADDRESS_BIT_MASK: u8 = 0x01;

        match MacAddressIndicator::try_from(control & MAC_ADDRESS_BIT_MASK)
            .map_err(|_| Error::BadParameters)?
        {
            MacAddressIndicator::ShortAddress => {
                let mut short_mac_address = [0; 2];
                const PHASE_LIST_SHORT_ADDRESS_SIZE: usize = 11;
                short_mac_address.copy_from_slice(&byte_array[(i + 9)..(i + 11)]);
                let phase_list = ControllerPhaseList {
                    session_token,
                    start_slot_index,
                    end_slot_index,
                    control,
                    mac_address: short_mac_address.to_vec(),
                };
                i += PHASE_LIST_SHORT_ADDRESS_SIZE;
                controller_phase_list.push(phase_list);
            }
            MacAddressIndicator::ExtendedAddress => {
                let mut extended_mac_address = [0; 8];
                const PHASE_LIST_EXTENDED_ADDRESS_SIZE: usize = 17;
                extended_mac_address.copy_from_slice(&byte_array[(i + 9)..(i + 17)]);
                let phase_list = ControllerPhaseList {
                    session_token,
                    start_slot_index,
                    end_slot_index,
                    control,
                    mac_address: extended_mac_address.to_vec(),
                };
                i += PHASE_LIST_EXTENDED_ADDRESS_SIZE;
                controller_phase_list.push(phase_list);
            }
            _ => {
                return Err(Error::BadParameters);
            }
        };
    }
    if controller_phase_list.len() != number_of_phases {
        return Err(Error::BadParameters);
    }
    Ok(controller_phase_list)
}

/// Set hybrid session controller configurations. Return null JObject if failed.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeSetHybridSessionControllerConfigurations<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    session_id: jint,
    number_of_phases: jint,
    phase_list: JByteArray<'caller>,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    byte_result_helper(
        native_set_hybrid_session_controller_configurations(
            &mut env,
            obj,
            session_id,
            number_of_phases,
            phase_list,
            chip_id,
        ),
        function_name!(),
    )
}

fn native_set_hybrid_session_controller_configurations<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    session_id: jint,
    number_of_phases: jint,
    phase_list: JByteArray<'local>,
    chip_id: JString<'local>,
) -> Result<()> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    let phase_list_bytes =
        env.convert_byte_array(phase_list).map_err(|_| Error::ForeignFunctionInterface)?;
    let phase_list =
        parse_hybrid_controller_config_phase_list(number_of_phases as usize, &phase_list_bytes)?;

    uci_manager.session_set_hybrid_controller_config(
        session_id as u32,
        number_of_phases as u8,
        phase_list,
    )
}

fn parse_hybrid_controlee_config_phase_list(
    number_of_phases: usize,
    byte_array: &[u8],
) -> Result<Vec<ControleePhaseList>> {
    const CONTROLEE_PHASE_LIST_SIZE: usize = 4;
    let controlee_phase_list = byte_array
        .chunks(CONTROLEE_PHASE_LIST_SIZE)
        .filter(|chunk| chunk.len() == CONTROLEE_PHASE_LIST_SIZE)
        .map(|chunk| {
            let session_token = u32::from_le_bytes(chunk[0..4].try_into().unwrap());
            ControleePhaseList { session_token }
        })
        .collect::<Vec<ControleePhaseList>>();
    if controlee_phase_list.len() != number_of_phases {
        return Err(Error::BadParameters);
    }

    Ok(controlee_phase_list)
}

/// Set hybrid session controlee configurations. Return null JObject if failed.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeSetHybridSessionControleeConfigurations<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    session_id: jint,
    number_of_phases: jint,
    phase_list: JByteArray<'caller>,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    byte_result_helper(
        native_set_hybrid_session_controlee_configurations(
            &mut env,
            obj,
            session_id,
            number_of_phases,
            phase_list,
            chip_id,
        ),
        function_name!(),
    )
}

fn native_set_hybrid_session_controlee_configurations<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    session_id: jint,
    number_of_phases: jint,
    phase_list: JByteArray<'local>,
    chip_id: JString<'local>,
) -> Result<()> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    let phase_list_bytes =
        env.convert_byte_array(phase_list).map_err(|_| Error::ForeignFunctionInterface)?;
    let controlee_phase_list =
        parse_hybrid_controlee_config_phase_list(number_of_phases as usize, &phase_list_bytes)?;

    uci_manager.session_set_hybrid_controlee_config(session_id as u32, controlee_phase_list)
}

fn create_get_config_response<'local>(
    tlvs: Vec<AppConfigTlv>,
    env: &mut JNIEnv<'local>,
) -> Result<JObject<'local>> {
    let tlv_data_class =
        env.find_class(TLV_DATA_CLASS).map_err(|_| Error::ForeignFunctionInterface)?;
    let tlvs_len = tlvs.len();
    let mut buf = Vec::<u8>::new();
    for tlv in tlvs.into_iter() {
        let tlv = tlv.into_inner();
        buf.push(u8::from(tlv.cfg_id));
        buf.push(tlv.v.len() as u8);
        buf.extend(&tlv.v);
    }
    let tlvs_jbytearray =
        env.byte_array_from_slice(&buf).map_err(|_| Error::ForeignFunctionInterface)?;

    let tlvs_jobject = JObject::from(tlvs_jbytearray);
    let tlvs_jobject_env = env
        .new_object(
            tlv_data_class,
            "(II[B)V",
            &[
                JValue::Int(i32::from(StatusCode::UciStatusOk)),
                JValue::Int(tlvs_len as i32),
                JValue::Object(&tlvs_jobject),
            ],
        )
        .map_err(|_| Error::ForeignFunctionInterface)?;
    Ok(tlvs_jobject_env)
}

fn create_get_radar_config_response<'local>(
    tlvs: Vec<RadarConfigTlv>,
    env: &mut JNIEnv<'local>,
) -> Result<JObject<'local>> {
    let tlv_data_class =
        env.find_class(TLV_DATA_CLASS).map_err(|_| Error::ForeignFunctionInterface)?;
    let tlvs_len = tlvs.len();
    let mut buf = Vec::<u8>::new();
    for tlv in tlvs.into_iter() {
        buf.push(u8::from(tlv.cfg_id));
        buf.push(tlv.v.len() as u8);
        buf.extend(&tlv.v);
    }
    let tlvs_jbytearray =
        env.byte_array_from_slice(&buf).map_err(|_| Error::ForeignFunctionInterface)?;

    let tlvs_jobject = JObject::from(tlvs_jbytearray);
    let tlvs_jobject_env = env
        .new_object(
            tlv_data_class,
            "(II[B)V",
            &[
                JValue::Int(i32::from(StatusCode::UciStatusOk)),
                JValue::Int(tlvs_len as i32),
                JValue::Object(&tlvs_jobject),
            ],
        )
        .map_err(|_| Error::ForeignFunctionInterface)?;
    Ok(tlvs_jobject_env)
}

/// Get app configurations on a single UWB device. Return null JObject if failed.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeGetAppConfigurations<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    session_id: jint,
    _no_of_params: jint,
    _app_config_param_len: jint,
    app_config_params: JByteArray<'caller>,
    chip_id: JString<'caller>,
) -> JObject<'caller> {
    debug!("{}: enter", function_name!());
    match option_result_helper(
        native_get_app_configurations(&mut env, obj, session_id, app_config_params, chip_id),
        function_name!(),
    ) {
        Some(v) => create_get_config_response(v, &mut env)
            .inspect_err(|e| {
                error!("{} failed with {:?}", function_name!(), &e);
            })
            .unwrap_or(JObject::null()),
        None => JObject::null(),
    }
}

fn native_get_app_configurations<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    session_id: jint,
    app_config_params: JByteArray<'local>,
    chip_id: JString<'local>,
) -> Result<Vec<AppConfigTlv>> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)
        .map_err(|_| Error::ForeignFunctionInterface)?;
    let app_config_bytearray =
        env.convert_byte_array(app_config_params).map_err(|_| Error::ForeignFunctionInterface)?;
    uci_manager.session_get_app_config(
        session_id as u32,
        app_config_bytearray
            .into_iter()
            .map(AppConfigTlvType::try_from)
            .map(std::result::Result::ok)
            .collect::<Option<Vec<_>>>()
            .ok_or(Error::BadParameters)?,
    )
}

fn create_cap_response<'local>(
    tlvs: Vec<CapTlv>,
    env: &mut JNIEnv<'local>,
) -> Result<JObject<'local>> {
    let tlv_data_class =
        env.find_class(TLV_DATA_CLASS).map_err(|_| Error::ForeignFunctionInterface)?;
    let mut buf = Vec::<u8>::new();
    for tlv in &tlvs {
        buf.push(u8::from(tlv.t));
        buf.push(tlv.v.len() as u8);
        buf.extend(&tlv.v);
    }
    let tlvs_jbytearray =
        env.byte_array_from_slice(&buf).map_err(|_| Error::ForeignFunctionInterface)?;

    let tlvs_jobject = JObject::from(tlvs_jbytearray);
    let tlvs_jobject_env = env
        .new_object(
            tlv_data_class,
            "(II[B)V",
            &[
                JValue::Int(i32::from(StatusCode::UciStatusOk)),
                JValue::Int(tlvs.len() as i32),
                JValue::Object(&tlvs_jobject),
            ],
        )
        .map_err(|_| Error::ForeignFunctionInterface)?;
    Ok(tlvs_jobject_env)
}

/// Get capability info on a single UWB device. Return null JObject if failed.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeGetCapsInfo<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    chip_id: JString<'caller>,
) -> JObject<'caller> {
    debug!("{}: enter", function_name!());
    match option_result_helper(native_get_caps_info(&mut env, obj, chip_id), function_name!()) {
        Some(v) => create_cap_response(v, &mut env)
            .inspect_err(|e| {
                error!("{} failed with {:?}", function_name!(), &e);
            })
            .unwrap_or(JObject::null()),
        None => JObject::null(),
    }
}

fn native_get_caps_info<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    chip_id: JString<'local>,
) -> Result<Vec<CapTlv>> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    uci_manager.core_get_caps_info()
}

fn create_session_update_controller_multicast_response<'local>(
    response: SessionUpdateControllerMulticastResponse,
    env: &mut JNIEnv<'local>,
) -> Result<JObject<'local>> {
    let session_update_controller_multicast_data_class = env
        .find_class(MULTICAST_LIST_UPDATE_STATUS_CLASS)
        .map_err(|_| Error::ForeignFunctionInterface)?;

    let (count, mac_address_jobject, status_jobject) = if response.status == StatusCode::UciStatusOk
    {
        (0, JObject::null(), JObject::null())
    } else {
        let count = response.status_list.len() as i32;
        let (mac_address_vec, status_vec): (Vec<[u8; 2]>, Vec<_>) = response
            .status_list
            .into_iter()
            .map(|cs| (cs.mac_address, i32::from(cs.status)))
            .unzip();

        let mac_address_vec_i8 =
            mac_address_vec.iter().flat_map(|&[a, b]| vec![a as i8, b as i8]).collect::<Vec<i8>>();

        let mac_address_jbytearray = env
            .new_byte_array(mac_address_vec_i8.len() as i32)
            .map_err(|_| Error::ForeignFunctionInterface)?;

        let _ = env.set_byte_array_region(&mac_address_jbytearray, 0, &mac_address_vec_i8);
        let mac_address_jobject = JObject::from(mac_address_jbytearray);
        let status_jintarray =
            env.new_int_array(count).map_err(|_| Error::ForeignFunctionInterface)?;

        let _ = env.set_int_array_region(&status_jintarray, 0, &status_vec);
        let status_jobject = JObject::from(status_jintarray);
        (count, mac_address_jobject, status_jobject)
    };
    match env.new_object(
        session_update_controller_multicast_data_class,
        "(JII[B[J[I)V",
        &[
            JValue::Long(0_i64),
            JValue::Int(0_i32),
            JValue::Int(count),
            JValue::Object(&mac_address_jobject),
            JValue::Object(&JObject::null()),
            JValue::Object(&status_jobject),
        ],
    ) {
        Ok(o) => Ok(o),
        Err(_) => Err(Error::ForeignFunctionInterface),
    }
}

/// Update multicast list on a single UWB device. Return value defined by uci_packets.pdl
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeControllerMulticastListUpdate<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    session_id: jint,
    action: jbyte,
    no_of_controlee: jbyte,
    addresses: JByteArray<'caller>,
    sub_session_ids: JIntArray<'caller>,
    sub_session_keys: JByteArray<'caller>,
    chip_id: JString<'caller>,
    is_multicast_list_ntf_v2_supported: jboolean,
    is_multicast_list_rsp_v2_supported: jboolean,
) -> JObject<'caller> {
    debug!("{}: enter", function_name!());
    match option_result_helper(
        native_controller_multicast_list_update(
            &mut env,
            obj,
            session_id,
            action,
            no_of_controlee,
            addresses,
            sub_session_ids,
            sub_session_keys,
            chip_id,
            is_multicast_list_ntf_v2_supported,
            is_multicast_list_rsp_v2_supported,
        ),
        function_name!(),
    ) {
        Some(v) => create_session_update_controller_multicast_response(v, &mut env)
            .inspect_err(|e| {
                error!("{} failed with {:?}", function_name!(), &e);
            })
            .unwrap_or(JObject::null()),
        None => JObject::null(),
    }
}

// Function is used only once that copies arguments from JNI
#[allow(clippy::too_many_arguments)]
fn native_controller_multicast_list_update<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    session_id: jint,
    action: jbyte,
    no_of_controlee: jbyte,
    addresses: JByteArray<'local>,
    sub_session_ids: JIntArray<'local>,
    sub_session_keys: JByteArray<'local>,
    chip_id: JString<'local>,
    is_multicast_list_ntf_v2_supported: jboolean,
    is_multicast_list_rsp_v2_supported: jboolean,
) -> Result<SessionUpdateControllerMulticastResponse> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;

    let addresses_bytes =
        env.convert_byte_array(addresses).map_err(|_| Error::ForeignFunctionInterface)?;

    let address_list: Vec<[u8; 2]> =
        addresses_bytes.chunks_exact(2).map(|chunk| [chunk[0], chunk[1]]).collect();

    let mut sub_session_id_list = vec![
        0i32;
        env.get_array_length(&sub_session_ids)
            .map_err(|_| Error::ForeignFunctionInterface)?
            .try_into()
            .map_err(|_| Error::BadParameters)?
    ];
    env.get_int_array_region(sub_session_ids, 0, &mut sub_session_id_list)
        .map_err(|_| Error::ForeignFunctionInterface)?;
    if address_list.len() != sub_session_id_list.len()
        || address_list.len() != no_of_controlee as usize
    {
        return Err(Error::BadParameters);
    }
    let controlee_list = match UpdateMulticastListAction::try_from(action as u8)
        .map_err(|_| Error::BadParameters)?
    {
        UpdateMulticastListAction::AddControlee | UpdateMulticastListAction::RemoveControlee => {
            Controlees::NoSessionKey(
                zip(address_list, sub_session_id_list)
                    .map(|(a, s)| Controlee { short_address: a, subsession_id: s as u32 })
                    .collect::<Vec<Controlee>>(),
            )
        }
        UpdateMulticastListAction::AddControleeWithShortSubSessionKey => {
            if sub_session_keys.is_null() {
                Controlees::NoSessionKey(
                    zip(address_list, sub_session_id_list)
                        .map(|(a, s)| Controlee { short_address: a, subsession_id: s as u32 })
                        .collect::<Vec<Controlee>>(),
                )
            } else {
                Controlees::ShortSessionKey(
                    zip(
                        zip(address_list, sub_session_id_list),
                        env.convert_byte_array(sub_session_keys)
                            .map_err(|_| Error::ForeignFunctionInterface)?
                            .chunks(16),
                    )
                    .map(|((address, id), key)| {
                        Ok(Controlee_V2_0_16_Byte_Version {
                            short_address: address,
                            subsession_id: id as u32,
                            subsession_key: key.try_into().map_err(|_| Error::BadParameters)?,
                        })
                    })
                    .collect::<Result<Vec<Controlee_V2_0_16_Byte_Version>>>()?,
                )
            }
        }
        UpdateMulticastListAction::AddControleeWithLongSubSessionKey => {
            if sub_session_keys.is_null() {
                Controlees::NoSessionKey(
                    zip(address_list, sub_session_id_list)
                        .map(|(a, s)| Controlee { short_address: a, subsession_id: s as u32 })
                        .collect::<Vec<Controlee>>(),
                )
            } else {
                Controlees::LongSessionKey(
                    zip(
                        zip(address_list, sub_session_id_list),
                        env.convert_byte_array(sub_session_keys)
                            .map_err(|_| Error::ForeignFunctionInterface)?
                            .chunks(32),
                    )
                    .map(|((address, id), key)| {
                        Ok(Controlee_V2_0_32_Byte_Version {
                            short_address: address,
                            subsession_id: id as u32,
                            subsession_key: key.try_into().map_err(|_| Error::BadParameters)?,
                        })
                    })
                    .collect::<Result<Vec<Controlee_V2_0_32_Byte_Version>>>()?,
                )
            }
        }
    };
    uci_manager.session_update_controller_multicast_list(
        session_id as u32,
        UpdateMulticastListAction::try_from(action as u8).map_err(|_| Error::BadParameters)?,
        controlee_list,
        is_multicast_list_ntf_v2_supported != 0,
        is_multicast_list_rsp_v2_supported != 0,
    )
}

/// Set country code on a single UWB device. Return value defined by uci_packets.pdl
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeSetCountryCode<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    country_code: JByteArray<'caller>,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    byte_result_helper(
        native_set_country_code(&mut env, obj, country_code, chip_id),
        function_name!(),
    )
}

fn native_set_country_code<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    country_code: JByteArray<'local>,
    chip_id: JString<'local>,
) -> Result<()> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    let country_code =
        env.convert_byte_array(country_code).map_err(|_| Error::ForeignFunctionInterface)?;
    debug!("Country code: {country_code:?}");
    if country_code.len() != 2 {
        return Err(Error::BadParameters);
    }
    uci_manager.android_set_country_code(
        CountryCode::new(&[country_code[0], country_code[1]]).ok_or(Error::BadParameters)?,
    )
}

/// Set log mode.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeSetLogMode<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    log_mode_jstring: JString<'caller>,
) -> jboolean {
    debug!("{}: enter", function_name!());
    boolean_result_helper(native_set_log_mode(&mut env, obj, log_mode_jstring), function_name!())
}

fn native_set_log_mode<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    log_mode_jstring: JString<'local>,
) -> Result<()> {
    let dispatcher = Dispatcher::get_dispatcher(env, obj)?;
    let logger_mode_str = String::from(
        env.get_string(&log_mode_jstring).map_err(|_| Error::ForeignFunctionInterface)?,
    );
    debug!("UCI log: log started in {} mode", &logger_mode_str);
    let logger_mode = logger_mode_str.try_into()?;
    dispatcher.set_logger_mode(logger_mode)
}

// # Safety
//
// For this to be safe, the validity of msg should be checked before calling.
unsafe fn create_vendor_response<'local>(
    msg: RawUciMessage,
    env: &mut JNIEnv<'local>,
) -> Result<JObject<'local>> {
    let vendor_response_class =
        env.find_class(VENDOR_RESPONSE_CLASS).map_err(|_| Error::ForeignFunctionInterface)?;

    let payload_jobject = JObject::from(
        env.byte_array_from_slice(&msg.payload).map_err(|_| Error::ForeignFunctionInterface)?,
    );

    match env.new_object(
        vendor_response_class,
        "(BII[B)V",
        &[
            JValue::Byte(u8::from(StatusCode::UciStatusOk) as i8),
            JValue::Int(msg.gid as i32),
            JValue::Int(msg.oid as i32),
            JValue::Object(&payload_jobject),
        ],
    ) {
        Ok(obj) => Ok(obj),
        Err(_) => Err(Error::ForeignFunctionInterface),
    }
}

fn create_invalid_vendor_response<'local>(env: &mut JNIEnv<'local>) -> Result<JObject<'local>> {
    let vendor_response_class =
        env.find_class(VENDOR_RESPONSE_CLASS).map_err(|_| Error::ForeignFunctionInterface)?;
    match env.new_object(
        vendor_response_class,
        "(BII[B)V",
        &[
            JValue::Byte(u8::from(StatusCode::UciStatusFailed) as i8),
            JValue::Int(-1),
            JValue::Int(-1),
            JValue::Object(&JObject::null()),
        ],
    ) {
        Ok(obj) => Ok(obj),
        Err(_) => Err(Error::ForeignFunctionInterface),
    }
}

/// # Safety
///
/// `response` should be checked before calling to ensure safety.
unsafe fn create_ranging_round_status<'local>(
    response: SessionUpdateDtTagRangingRoundsResponse,
    env: &mut JNIEnv<'local>,
) -> Result<JObject<'local>> {
    let dt_ranging_rounds_update_status_class = env
        .find_class(DT_RANGING_ROUNDS_STATUS_CLASS)
        .map_err(|_| Error::ForeignFunctionInterface)?;
    let indexes = response.ranging_round_indexes;

    let indexes_jobject = JObject::from(
        env.byte_array_from_slice(indexes.as_ref()).map_err(|_| Error::ForeignFunctionInterface)?,
    );

    match env.new_object(
        dt_ranging_rounds_update_status_class,
        "(II[B)V",
        &[
            JValue::Int(i32::from(response.status)),
            JValue::Int(indexes.len() as i32),
            JValue::Object(&indexes_jobject),
        ],
    ) {
        Ok(o) => Ok(o),
        Err(_) => Err(Error::ForeignFunctionInterface),
    }
}

/// # Safety
/// - The `response` must be a valid and properly initialized `CreateLogicalLinkResponse`.
/// - The returned `JObject` must be properly initialized and owned.
unsafe fn create_logical_link_create_response<'local>(
    response: CreateLogicalLinkResponse,
    env: &mut JNIEnv<'local>,
) -> Result<JObject<'local>> {
    let create_ll_response_class = env
        .find_class(UWB_LOGICAL_LINK_CREATE_RESPONSE)
        .map_err(|_| Error::ForeignFunctionInterface)?;

    match env.new_object(
        create_ll_response_class,
        "(II)V",
        &[JValue::Int(i32::from(response.status)), JValue::Int(response.connect_id as i32)],
    ) {
        Ok(o) => Ok(o),
        Err(_) => Err(Error::ForeignFunctionInterface),
    }
}

/// Send Raw vendor command on a single UWB device. Returns an invalid response if failed.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeSendRawVendorCmd<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    mt: jint,
    gid: jint,
    oid: jint,
    payload_jarray: JByteArray<'caller>,
    chip_id: JString<'caller>,
) -> JObject<'caller> {
    debug!("{}: enter", function_name!());
    match option_result_helper(
        native_send_raw_vendor_cmd(&mut env, obj, mt, gid, oid, payload_jarray, chip_id),
        function_name!(),
    ) {
        // Note: unwrap() here is not desirable, but unavoidable given non-null object is returned
        // even for failing cases.

        // Safety: create_vendor_response is unsafe, however msg is safely returned from
        // native_send_raw_vendor_cmd.
        Some(msg) => unsafe {
            create_vendor_response(msg, &mut env)
                .inspect_err(|e| {
                    error!("{} failed with {:?}", function_name!(), &e);
                })
                .unwrap_or_else(|_| create_invalid_vendor_response(&mut env).unwrap())
        },
        None => create_invalid_vendor_response(&mut env).unwrap(),
    }
}

fn native_send_raw_vendor_cmd<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    mt: jint,
    gid: jint,
    oid: jint,
    payload_jarray: JByteArray<'local>,
    chip_id: JString<'local>,
) -> Result<RawUciMessage> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    let payload =
        env.convert_byte_array(payload_jarray).map_err(|_| Error::ForeignFunctionInterface)?;
    if mt == 0xFF && gid == 0xFF && oid == 0xFF {
        let enable = payload.first().copied().unwrap_or(0) != 0;
        uci_manager.set_uci_passthrough_mode(enable)?;
        return Ok(RawUciMessage { gid: 0xFF, oid: 0xFF, payload: vec![] });
    }
    uci_manager.raw_uci_cmd(mt as u32, gid as u32, oid as u32, payload)
}

fn create_power_stats<'local>(
    power_stats: PowerStats,
    env: &mut JNIEnv<'local>,
) -> Result<JObject<'local>> {
    let power_stats_class =
        env.find_class(POWER_STATS_CLASS).map_err(|_| Error::ForeignFunctionInterface)?;
    match env.new_object(
        power_stats_class,
        "(IIII)V",
        &[
            JValue::Int(power_stats.idle_time_ms as i32),
            JValue::Int(power_stats.tx_time_ms as i32),
            JValue::Int(power_stats.rx_time_ms as i32),
            JValue::Int(power_stats.total_wake_count as i32),
        ],
    ) {
        Ok(o) => Ok(o),
        Err(_) => Err(Error::ForeignFunctionInterface),
    }
}

/// Get UWB power stats on a single UWB device. Returns a null object if failed.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeGetPowerStats<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    chip_id: JString<'caller>,
) -> JObject<'caller> {
    debug!("{}: enter", function_name!());
    match option_result_helper(native_get_power_stats(&mut env, obj, chip_id), function_name!()) {
        Some(ps) => create_power_stats(ps, &mut env)
            .inspect_err(|e| {
                error!("{} failed with {:?}", function_name!(), &e);
            })
            .unwrap_or(JObject::null()),
        None => JObject::null(),
    }
}

fn native_get_power_stats<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    chip_id: JString<'local>,
) -> Result<PowerStats> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    uci_manager.android_get_power_stats()
}

/// Update ranging rounds for DT-TAG
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeSessionUpdateDtTagRangingRounds<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    session_id: jint,
    _ranging_rounds: jint,
    ranging_round_indexes: JByteArray<'caller>,
    chip_id: JString<'caller>,
) -> JObject<'caller> {
    debug!("{}: enter", function_name!());
    match option_result_helper(
        native_set_ranging_rounds_dt_tag(
            &mut env,
            obj,
            session_id as u32,
            ranging_round_indexes,
            chip_id,
        ),
        function_name!(),
    ) {
        // Safety: rr is safely returned from native_set_ranging_rounds_dt_tag
        Some(rr) => unsafe {
            create_ranging_round_status(rr, &mut env)
                .inspect_err(|e| {
                    error!("{} failed with {:?}", function_name!(), &e);
                })
                .unwrap_or(JObject::null())
        },
        None => JObject::null(),
    }
}

fn native_set_ranging_rounds_dt_tag<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    session_id: u32,
    ranging_round_indexes: JByteArray<'local>,
    chip_id: JString<'local>,
) -> Result<SessionUpdateDtTagRangingRoundsResponse> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    let indexes = env
        .convert_byte_array(ranging_round_indexes)
        .map_err(|_| Error::ForeignFunctionInterface)?;
    uci_manager.session_update_dt_tag_ranging_rounds(session_id, indexes)
}

/// Send a data packet to the remote device.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeSendData<'caller>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    connect_id: jint,
    link_layer_mode: jbyte,
    address: JByteArray<'caller>,
    uci_sequence_number: jshort,
    app_payload_data: JByteArray<'caller>,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    byte_result_helper(
        native_send_data(
            &mut env,
            obj,
            connect_id,
            link_layer_mode,
            address,
            uci_sequence_number,
            app_payload_data,
            chip_id,
        ),
        function_name!(),
    )
}

#[allow(clippy::too_many_arguments)]
fn native_send_data<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    connect_id: jint,
    link_layer_mode: jbyte,
    address: JByteArray<'local>,
    uci_sequence_number: jshort,
    app_payload_data: JByteArray<'local>,
    chip_id: JString<'local>,
) -> Result<()> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)
        .map_err(|_| Error::ForeignFunctionInterface)?;
    let address_bytearray =
        env.convert_byte_array(address).map_err(|_| Error::ForeignFunctionInterface)?;
    let app_payload_data_bytearray =
        env.convert_byte_array(app_payload_data).map_err(|_| Error::ForeignFunctionInterface)?;
    uci_manager.send_data_packet(
        connect_id as u32,
        link_layer_mode as u8,
        address_bytearray,
        uci_sequence_number as u16,
        app_payload_data_bytearray,
    )
}

/// Get max application data size, that can be sent by the UWBS. Return 0 if failed.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeQueryDataSize<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    connect_id: jint,
    chip_id: JString<'caller>,
) -> jshort {
    debug!("{}: enter", function_name!());
    match option_result_helper(
        native_query_data_size(&mut env, obj, connect_id, chip_id),
        function_name!(),
    ) {
        Some(s) => s.try_into().unwrap(),
        None => 0,
    }
}

fn native_query_data_size<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    connect_id: jint,
    chip_id: JString<'local>,
) -> Result<u16> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)
        .map_err(|_| Error::ForeignFunctionInterface)?;
    uci_manager.session_query_max_data_size(connect_id as u32)
}

/// Set data transfer phase configuration
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeSessionDataTransferPhaseConfig<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    session_id: jint,
    dtpcm_repetition: jbyte,
    data_transfer_control: jbyte,
    dtpml_size: jbyte,
    mac_address: JByteArray<'caller>,
    slot_bitmap: JByteArray<'caller>,
    stop_data_transfer: JByteArray<'caller>,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    byte_result_helper(
        native_session_data_transfer_phase_config(
            &mut env,
            obj,
            session_id,
            dtpcm_repetition,
            data_transfer_control,
            dtpml_size,
            mac_address,
            slot_bitmap,
            stop_data_transfer,
            chip_id,
        ),
        function_name!(),
    )
}

#[allow(clippy::too_many_arguments)]
fn native_session_data_transfer_phase_config<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    session_id: jint,
    dtpcm_repetition: jbyte,
    data_transfer_control: jbyte,
    dtpml_size: jbyte,
    mac_address: JByteArray<'local>,
    slot_bitmap: JByteArray<'local>,
    stop_data_transfer: JByteArray<'local>,
    chip_id: JString<'local>,
) -> Result<()> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)
        .map_err(|_| Error::ForeignFunctionInterface)?;
    uci_manager.session_data_transfer_phase_config(
        session_id as u32,
        dtpcm_repetition as u8,
        data_transfer_control as u8,
        dtpml_size as u8,
        env.convert_byte_array(mac_address).map_err(|_| Error::ForeignFunctionInterface)?,
        env.convert_byte_array(slot_bitmap).map_err(|_| Error::ForeignFunctionInterface)?,
        env.convert_byte_array(stop_data_transfer).map_err(|_| Error::ForeignFunctionInterface)?,
    )
}

/// Get UWBS timestamp, Return 0 if failed.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeQueryUwbTimestamp<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    chip_id: JString<'caller>,
) -> jlong {
    debug!("{}: enter", function_name!());
    match option_result_helper(native_query_time_stamp(&mut env, obj, chip_id), function_name!()) {
        Some(s) => s.try_into().unwrap(),
        None => 0,
    }
}

fn native_query_time_stamp<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    chip_id: JString<'local>,
) -> Result<u64> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)
        .map_err(|_| Error::ForeignFunctionInterface)?;
    uci_manager.core_query_uwb_timestamp()
}

/// Sends a command to create a logical link layer with a remote device.
/// Returns a `LogicalLinkCreateResponse` object on success, or `null` on failure.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeCreateLogicalLayer<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    session_id: jint,
    link_layer_mode: jbyte,
    address: JByteArray<'caller>,
    max_sdu_size_len: jbyte,
    max_sdu_size_value: jbyte,
    chip_id: JString<'caller>,
) -> JObject<'caller> {
    let func_name = function_name!();
    debug!("{func_name}: enter");
    match option_result_helper(
        native_create_logical_layer(
            &mut env,
            obj,
            session_id,
            link_layer_mode,
            address,
            max_sdu_size_len,
            max_sdu_size_value,
            chip_id,
        ),
        func_name,
    ) {
        // Safety: native_create_logical_layer guarantees that if it returns Some(clls),
        // then clls is a valid CreateLogicalLinkResponse that we own and can safely pass
        // to create_logical_link_create_response.
        Some(clls) => unsafe {
            create_logical_link_create_response(clls, &mut env)
                .inspect_err(|e| {
                    error!("{} failed with {:?}", func_name, &e);
                })
                .unwrap_or(JObject::null())
        },
        None => JObject::null(),
    }
}

#[allow(clippy::too_many_arguments)]
fn native_create_logical_layer<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    session_id: jint,
    link_layer_mode: jbyte,
    address: JByteArray<'local>,
    max_sdu_size_len: jbyte,
    max_sdu_size_value: jbyte,
    chip_id: JString<'local>,
) -> Result<CreateLogicalLinkResponse> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)
        .map_err(|_| Error::ForeignFunctionInterface)?;
    let address_bytearray =
        env.convert_byte_array(address).map_err(|_| Error::ForeignFunctionInterface)?;
    uci_manager.create_logical_link_layer(
        session_id as u32,
        link_layer_mode as u8,
        address_bytearray,
        max_sdu_size_len as u8,
        max_sdu_size_value as u8,
    )
}

/// Close logical link with llConnectID
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeCloseLogicalLink<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    connect_id: jint,
    chip_id: JString<'caller>,
) -> jbyte {
    debug!("{}: enter", function_name!());
    byte_result_helper(
        native_close_logical_link(&mut env, obj, connect_id, chip_id),
        function_name!(),
    )
}

fn native_close_logical_link<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    connect_id: jint,
    chip_id: JString<'local>,
) -> Result<()> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)
        .map_err(|_| Error::ForeignFunctionInterface)?;
    uci_manager.close_logical_link(connect_id as u32)
}

fn create_get_logical_link_param_response<'local>(
    response: GetLogicalLinkParamResponse,
    env: &mut JNIEnv<'local>,
) -> Result<JObject<'local>> {
    let get_logical_link_param_class = env
        .find_class(UWB_LOGICAL_LINK_GET_PARAMS_CLASS)
        .map_err(|_| Error::ForeignFunctionInterface)?;

    let logical_link_params = response.logical_link_params;

    let logical_link_params_jobject = JObject::from(
        env.byte_array_from_slice(logical_link_params.as_ref())
            .map_err(|_| Error::ForeignFunctionInterface)?,
    );
    match env.new_object(
        get_logical_link_param_class,
        "(II[B)V",
        &[
            JValue::Int(i32::from(response.status)),
            JValue::Int(i32::from(response.control_field)),
            JValue::Object(&logical_link_params_jobject),
        ],
    ) {
        Ok(o) => Ok(o),
        Err(_) => Err(Error::ForeignFunctionInterface),
    }
}

/// Get the logical link parameters associated with the logical link ID.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeGetLogicalLinkParams<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    connect_id: jint,
    chip_id: JString<'caller>,
) -> JObject<'caller> {
    debug!("{}: enter", function_name!());
    match option_result_helper(
        native_get_logical_link_params(&mut env, obj, connect_id, chip_id),
        function_name!(),
    ) {
        Some(response) => create_get_logical_link_param_response(response, &mut env)
            .inspect_err(|e| {
                error!("{} failed with {:?}", function_name!(), &e);
            })
            .unwrap_or(JObject::null()),
        None => JObject::null(),
    }
}

fn native_get_logical_link_params<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    connect_id: jint,
    chip_id: JString<'local>,
) -> Result<GetLogicalLinkParamResponse> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)?;
    uci_manager.get_logical_link_params(connect_id as u32)
}

/// Get session token for the UWB session.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeGetSessionToken<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    session_id: jint,
    chip_id: JString<'caller>,
) -> jlong {
    debug!("{}: enter", function_name!());
    match option_result_helper(
        native_get_session_token(&mut env, obj, session_id, chip_id),
        function_name!(),
    ) {
        Some(s) => s.try_into().unwrap(),
        None => 0,
    }
}

fn native_get_session_token<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    session_id: jint,
    chip_id: JString<'local>,
) -> Result<u32> {
    let uci_manager = Dispatcher::get_uci_manager(env, obj, chip_id)
        .map_err(|_| Error::ForeignFunctionInterface)?;
    uci_manager.get_session_token(session_id as u32)
}

/// Get the class loader object. Has to be called from a JNIEnv where the local java classes are
/// loaded. Results in a global reference to the class loader object that can be used to look for
/// classes in other native thread.
fn get_class_loader_obj<'local>(env: &mut JNIEnv<'local>) -> Result<GlobalRef> {
    let ranging_data_class =
        env.find_class(UWB_RANGING_DATA_CLASS).map_err(|_| Error::ForeignFunctionInterface)?;
    let ranging_data_class_class =
        env.get_object_class(&ranging_data_class).map_err(|_| Error::ForeignFunctionInterface)?;
    let get_class_loader_method = env
        .get_method_id(ranging_data_class_class, "getClassLoader", "()Ljava/lang/ClassLoader;")
        .map_err(|_| Error::ForeignFunctionInterface)?;
    // SAFETY: getClassLoader is a known method available on every class, and the type matches
    let class_loader = unsafe {
        env.call_method_unchecked(
            ranging_data_class,
            get_class_loader_method,
            ReturnType::Object,
            &[JValue::Void.as_jni()],
        )
        .map_err(|_| Error::ForeignFunctionInterface)?
    };
    let class_loader_jobject = class_loader.l().map_err(|_| Error::ForeignFunctionInterface)?;
    env.new_global_ref(class_loader_jobject).map_err(|_| Error::ForeignFunctionInterface)
}

/// Create the dispatcher. Returns pointer to Dispatcher casted as jlong that owns the dispatcher.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeDispatcherNew<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
    chip_ids_jarray: JObjectArray<'caller>,
) -> jlong {
    debug!("{}: enter", function_name!());
    match option_result_helper(
        native_dispatcher_new(&mut env, obj, chip_ids_jarray),
        function_name!(),
    ) {
        Some(ptr) => ptr as jlong,
        None => 0,
    }
}

fn native_dispatcher_new<'local>(
    env: &mut JNIEnv<'local>,
    obj: JObject<'local>,
    chip_ids_jarray: JObjectArray<'local>,
) -> Result<*const Dispatcher> {
    let chip_ids_len: i32 =
        env.get_array_length(&chip_ids_jarray).map_err(|_| Error::ForeignFunctionInterface)?;
    let chip_ids = (0..chip_ids_len)
        .map(|i| {
            let elem = env.get_object_array_element(&chip_ids_jarray, i)?;
            let elem_ref = &elem;
            let jstr = elem_ref.into();
            let mutf8 = env.get_string(jstr)?;
            let s = String::from(mutf8);
            Ok(s)
        })
        .collect::<std::result::Result<Vec<_>, JNIError>>()
        .map_err(|_| Error::ForeignFunctionInterface)?;
    let class_loader_obj = get_class_loader_obj(env)?;
    Dispatcher::new_dispatcher(
        unique_jvm::get_static_ref().ok_or(Error::Unknown)?,
        class_loader_obj,
        env.new_global_ref(obj).map_err(|_| Error::ForeignFunctionInterface)?,
        &chip_ids,
    )?;
    Dispatcher::get_dispatcher_ptr()
}

/// Destroys the dispatcher.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_android_server_uwb_jni_NativeUwbManager_nativeDispatcherDestroy<
    'caller,
>(
    mut env: JNIEnv<'caller>,
    obj: JObject<'caller>,
) {
    debug!("{}: enter", function_name!());
    if option_result_helper(native_dispatcher_destroy(&mut env, obj), function_name!()).is_some() {
        debug!("The dispatcher is successfully destroyed.");
    }
}

fn native_dispatcher_destroy<'local>(env: &mut JNIEnv<'local>, obj: JObject<'local>) -> Result<()> {
    let dispatcher_ptr_long = env
        .get_field(obj, "mDispatcherPointer", "J")
        .map_err(|_| Error::ForeignFunctionInterface)?
        .j()
        .map_err(|_| Error::ForeignFunctionInterface)?;
    if Dispatcher::get_dispatcher_ptr()? as jlong == dispatcher_ptr_long {
        Dispatcher::destroy_dispatcher()
    } else {
        Err(Error::BadParameters)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    use tokio::runtime::Builder;
    use uwb_core::params::RfTestConfigTlvType;
    use uwb_core::uci::mock_uci_manager::MockUciManager;
    use uwb_core::uci::uci_manager_sync::{
        NotificationManager, NotificationManagerBuilder, UciManagerSync,
    };
    use uwb_core::uci::{
        CoreNotification, DataRcvNotification, RadarDataRcvNotification, SessionNotification,
    };
    use uwb_uci_packets::RadarConfigTlvType;

    struct NullNotificationManager {}
    impl NotificationManager for NullNotificationManager {
        fn on_core_notification<'local>(
            &mut self,
            _core_notification: CoreNotification,
        ) -> Result<()> {
            Ok(())
        }
        fn on_session_notification<'local>(
            &mut self,
            _session_notification: SessionNotification,
        ) -> Result<()> {
            Ok(())
        }
        fn on_vendor_notification<'local>(
            &mut self,
            _vendor_notification: RawUciMessage,
        ) -> Result<()> {
            Ok(())
        }
        fn on_data_rcv_notification<'local>(
            &mut self,
            _data_rcv_notf: DataRcvNotification,
        ) -> Result<()> {
            Ok(())
        }
        /// Callback for RadarDataRcvNotification.
        fn on_radar_data_rcv_notification<'local>(
            &mut self,
            _radar_data_rcv_notification: RadarDataRcvNotification,
        ) -> Result<()> {
            Ok(())
        }

        fn on_rf_test_notification<'local>(
            &mut self,
            _: uwb_core::uci::RfTestNotification,
        ) -> std::result::Result<(), uwb_core::error::Error> {
            Ok(())
        }
    }

    struct NullNotificationManagerBuilder {}

    impl NullNotificationManagerBuilder {
        fn new() -> Self {
            Self {}
        }
    }

    impl NotificationManagerBuilder for NullNotificationManagerBuilder {
        type NotificationManager = NullNotificationManager;

        fn build<'local>(self) -> Option<Self::NotificationManager> {
            Some(NullNotificationManager {})
        }
    }

    /// Checks validity of the function_name! macro.
    #[test]
    fn test_function_name() {
        assert_eq!(function_name!(), "test_function_name");
    }

    /// Checks native_set_app_configurations by mocking non-jni logic.
    #[test]
    fn test_native_set_app_configurations() {
        // Constructs mock UciManagerSync.
        let test_rt = Builder::new_multi_thread().enable_all().build().unwrap();
        let mut uci_manager_impl = MockUciManager::new();
        uci_manager_impl.expect_session_set_app_config(
            42, // Session id
            vec![
                AppConfigTlv::new(AppConfigTlvType::DeviceType, vec![1]),
                AppConfigTlv::new(AppConfigTlvType::RangingRoundUsage, vec![1]),
            ],
            vec![],
            Ok(SetAppConfigResponse { status: StatusCode::UciStatusOk, config_status: vec![] }),
        );
        let uci_manager_sync = UciManagerSync::new_mock(
            uci_manager_impl,
            test_rt.handle().to_owned(),
            NullNotificationManagerBuilder::new(),
        )
        .unwrap();

        let app_config_byte_array: Vec<u8> = vec![
            0, 1, 1, // DeviceType: controller
            1, 1, 1, // RangingRoundUsage: DS_TWR
        ];
        let tlvs = parse_app_config_tlv_vec(2, &app_config_byte_array).unwrap();
        assert!(uci_manager_sync.session_set_app_config(42, tlvs).is_ok());
    }

    #[test]
    fn test_parse_radar_config_tlv_vec() {
        let radar_config_tlv_vec: Vec<u8> = vec![
            0x0, 0x2, 0x0, 0x1, // The first tlv
            0x1, 0x1, 0x1, // The second tlv
        ];
        let tlvs = parse_radar_config_tlv_vec(2, &radar_config_tlv_vec).unwrap();
        assert_eq!(
            tlvs[0],
            RadarConfigTlv { cfg_id: RadarConfigTlvType::RadarTimingParams, v: vec![0x0, 0x1] }
        );
        assert_eq!(
            tlvs[1],
            RadarConfigTlv { cfg_id: RadarConfigTlvType::SamplesPerSweep, v: vec![0x1] }
        );
    }

    #[test]
    fn test_parse_hybrid_controller_config_phase_list() {
        let mut raw_controller_config_phase_list = vec![
            0x1, 0x0, 0x0, 0x0, // session token
            0x1, 0x0, // start slot index
            0x2, 0x0, // end slot index
            0x0, // control: short mac address, contention free period
            0x1, 0x2, // mac address
        ];
        let mut phase_list =
            parse_hybrid_controller_config_phase_list(1, &raw_controller_config_phase_list)
                .unwrap();
        assert_eq!(
            vec![uwb_uci_packets::ControllerPhaseList {
                session_token: 1,
                start_slot_index: 1,
                end_slot_index: 2,
                control: 0,
                mac_address: [0x1, 0x2].to_vec()
            }],
            phase_list
        );

        raw_controller_config_phase_list = vec![
            0x1, 0x0, 0x0, 0x0, // session token
            0x1, 0x0, // start slot index
            0x2, 0x0, // end slot index
            0x1, // control: extended mac address, contention free period
            0x1, 0x2, 0x3, 0x4, 0x5, 0x6, 0x7, 0x8, // mac address
        ];
        phase_list =
            parse_hybrid_controller_config_phase_list(1, &raw_controller_config_phase_list)
                .unwrap();
        assert_eq!(
            vec![uwb_uci_packets::ControllerPhaseList {
                session_token: 1,
                start_slot_index: 1,
                end_slot_index: 2,
                control: 1,
                mac_address: [0x1, 0x2, 0x3, 0x4, 0x5, 0x6, 0x7, 0x8].to_vec()
            }],
            phase_list
        );

        raw_controller_config_phase_list = vec![
            0x1, 0x0, 0x0, 0x0, // session token
            0x1, 0x0, // start slot index
            0x2, 0x0, // end slot index
            0x2, // control: short mac address, contention access period
            0x1, 0x2, // mac address
        ];
        phase_list =
            parse_hybrid_controller_config_phase_list(1, &raw_controller_config_phase_list)
                .unwrap();
        assert_eq!(
            vec![uwb_uci_packets::ControllerPhaseList {
                session_token: 1,
                start_slot_index: 1,
                end_slot_index: 2,
                control: 2,
                mac_address: [0x1, 0x2].to_vec()
            }],
            phase_list
        );

        raw_controller_config_phase_list = vec![
            0x1, 0x0, 0x0, 0x0, // session token
            0x1, 0x0, // start slot index
            0x2, 0x0, // end slot index
            0x3, // control: extended mac address, contention access period
            0x1, 0x2, 0x3, 0x4, 0x5, 0x6, 0x7, 0x8, // mac address
        ];
        phase_list =
            parse_hybrid_controller_config_phase_list(1, &raw_controller_config_phase_list)
                .unwrap();
        assert_eq!(
            vec![uwb_uci_packets::ControllerPhaseList {
                session_token: 1,
                start_slot_index: 1,
                end_slot_index: 2,
                control: 3,
                mac_address: [0x1, 0x2, 0x3, 0x4, 0x5, 0x6, 0x7, 0x8].to_vec()
            }],
            phase_list
        );
    }

    #[test]
    fn test_parse_hybrid_controlee_config_phase_list() {
        let raw_controlee_config_phase_list = vec![
            0x1, 0x0, 0x0, 0x0, // session token
        ];
        let phase_list =
            parse_hybrid_controlee_config_phase_list(1, &raw_controlee_config_phase_list).unwrap();
        assert_eq!(vec![ControleePhaseList { session_token: 1 }], phase_list);
    }

    #[test]
    fn test_parse_rf_test_config_tlv_vec() {
        let rf_test_config_tlv_vec: Vec<u8> = vec![
            0x00, 0x01, 0x0a, // NUM_PACKETS (0x00), length 1, value 10
            0x01, 0x01, 0x05, // T_GAP (0x01), length 1, value 5
        ];
        let tlvs = parse_rf_test_config_tlv_vec(2, &rf_test_config_tlv_vec).unwrap();
        assert_eq!(tlvs.len(), 2);
        assert_eq!(tlvs[0].cfg_id, RfTestConfigTlvType::NumPackets);
        assert_eq!(tlvs[0].v, vec![0x0a]);
        assert_eq!(tlvs[1].cfg_id, RfTestConfigTlvType::TGap);
        assert_eq!(tlvs[1].v, vec![0x05]);
    }
}
