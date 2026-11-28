use std::ffi::{CStr, CString};
use std::os::raw::c_char;
use std::ptr;
use std::sync::{Mutex, OnceLock};

use jni::objects::{GlobalRef, JClass, JObject, JString, JValue};
use jni::sys::{jboolean, jint, jlong, jstring};
use jni::{JNIEnv, JavaVM};
use serde_json::{json, Value};

static JVM: OnceLock<JavaVM> = OnceLock::new();
static VPN_SERVICE: OnceLock<Mutex<Option<GlobalRef>>> = OnceLock::new();

#[cfg(test)]
mod tests;

fn service_slot() -> &'static Mutex<Option<GlobalRef>> {
    VPN_SERVICE.get_or_init(|| Mutex::new(None))
}

unsafe extern "C" fn protect_socket(fd: i32) -> bool {
    let Some(vm) = JVM.get() else { return false };
    let service = match service_slot().lock() {
        Ok(guard) => guard.as_ref().cloned(),
        Err(poisoned) => poisoned.into_inner().as_ref().cloned(),
    };
    let Some(service) = service else { return false };
    let Ok(mut env) = vm.attach_current_thread() else {
        return false;
    };
    env.call_method(service.as_obj(), "protect", "(I)Z", &[JValue::Int(fd)])
        .and_then(|value| value.z())
        .unwrap_or(false)
}

unsafe fn take_core_reply(raw: *mut c_char) -> String {
    if raw.is_null() {
        return json!({"ok": false, "error": "core_no_reply"}).to_string();
    }
    let value = CStr::from_ptr(raw).to_string_lossy().into_owned();
    aether::ffi::aether_string_free(raw);
    safe_reply(&value)
}

/// Never forward free-form core errors to Java: upstream/API errors can contain response details.
/// Keep only fields required by the bridge and replace all error text with a stable code.
fn safe_reply(raw: &str) -> String {
    let Ok(mut value) = serde_json::from_str::<Value>(raw) else {
        return json!({"ok": false, "error": "core_reply_invalid"}).to_string();
    };
    let Some(object) = value.as_object_mut() else {
        return json!({"ok": false, "error": "core_reply_invalid"}).to_string();
    };
    if object.get("ok") == Some(&Value::Bool(false)) {
        return json!({"ok": false, "error": "core_operation_failed"}).to_string();
    }
    sanitize_value(&mut value);
    json!(value).to_string()
}

fn sanitize_value(value: &mut Value) {
    match value {
        Value::Object(object) => {
            object.retain(|key, _| {
                matches!(
                    key.as_str(),
                    "ok" | "error"
                        | "job"
                        | "state"
                        | "stage"
                        | "result"
                        | "identity"
                        | "version"
                        | "summary"
                        | "endpoint"
                        | "reachable"
                        | "rtt_ms"
                        | "ipv4"
                        | "ipv6"
                        | "ip"
                        | "port"
                        | "device_id"
                        | "assigned_endpoint"
                        | "gateway_proxy"
                        | "cert_issued_at"
                        | "organization"
                        | "has_masque_cert"
                        | "cert_usable"
                        | "bytes_up"
                        | "bytes_down"
                        | "masque_transport"
                )
            });
            for (key, child) in object.iter_mut() {
                if key == "error" {
                    *child = Value::String("core_operation_failed".to_string());
                } else {
                    sanitize_value(child);
                }
            }
        }
        Value::Array(items) => items.iter_mut().for_each(sanitize_value),
        _ => {}
    }
}

fn java_string(env: &mut JNIEnv<'_>, value: String) -> jstring {
    env.new_string(value)
        .map(|string| string.into_raw())
        .unwrap_or(ptr::null_mut())
}

fn read_java_string(env: &mut JNIEnv<'_>, value: &JString<'_>) -> Result<CString, String> {
    let text = env
        .get_string(value)
        .map_err(|_| "invalid_java_string")?
        .to_string_lossy()
        .into_owned();
    CString::new(text).map_err(|_| "string_contains_nul".to_string())
}

#[no_mangle]
pub extern "system" fn Java_app_devcop_app_engine_AetherNative_nativeAttach(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    vpn_service: JObject<'_>,
) -> jboolean {
    let Ok(vm) = env.get_java_vm() else { return 0 };
    if JVM.get().is_none() && JVM.set(vm).is_err() {
        return 0;
    }
    let Ok(service) = env.new_global_ref(vpn_service) else {
        return 0;
    };
    match service_slot().lock() {
        Ok(mut guard) => *guard = Some(service),
        Err(poisoned) => *poisoned.into_inner() = Some(service),
    }
    let response = unsafe {
        take_core_reply(aether::ffi::aether_set_socket_protector(
            Some(protect_socket),
            true,
        ))
    };
    if serde_json::from_str::<Value>(&response)
        .ok()
        .and_then(|value| value.get("ok").cloned())
        == Some(Value::Bool(true))
    {
        1
    } else {
        0
    }
}

#[no_mangle]
pub extern "system" fn Java_app_devcop_app_engine_AetherNative_nativeDetach(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
) {
    let _ = unsafe { take_core_reply(aether::ffi::aether_set_socket_protector(None, false)) };
    match service_slot().lock() {
        Ok(mut guard) => *guard = None,
        Err(poisoned) => *poisoned.into_inner() = None,
    }
}

#[no_mangle]
pub extern "system" fn Java_app_devcop_app_engine_AetherNative_nativeVersion(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
) -> jstring {
    let response = unsafe { take_core_reply(aether::ffi::aether_version()) };
    java_string(&mut env, response)
}

#[no_mangle]
pub extern "system" fn Java_app_devcop_app_engine_AetherNative_nativeIdentityOpen(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    payload: JString<'_>,
) -> jstring {
    let Ok(payload) = read_java_string(&mut env, &payload) else {
        return java_string(
            &mut env,
            json!({"ok": false, "error": "invalid_payload"}).to_string(),
        );
    };
    let response = unsafe { take_core_reply(aether::ffi::aether_identity_open(payload.as_ptr())) };
    java_string(&mut env, response)
}

#[no_mangle]
pub extern "system" fn Java_app_devcop_app_engine_AetherNative_nativeJobPoll(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    job_id: jlong,
) -> jstring {
    if job_id < 1 {
        return java_string(
            &mut env,
            json!({"ok": false, "error": "invalid_job"}).to_string(),
        );
    }
    let response = unsafe { take_core_reply(aether::ffi::aether_job_poll(job_id as u64)) };
    java_string(&mut env, response)
}

#[no_mangle]
pub extern "system" fn Java_app_devcop_app_engine_AetherNative_nativeJobCancel(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    job_id: jlong,
) -> jstring {
    if job_id < 1 {
        return java_string(
            &mut env,
            json!({"ok": false, "error": "invalid_job"}).to_string(),
        );
    }
    let response = unsafe { take_core_reply(aether::ffi::aether_job_cancel(job_id as u64)) };
    java_string(&mut env, response)
}

#[no_mangle]
pub extern "system" fn Java_app_devcop_app_engine_AetherNative_nativeJobFree(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    job_id: jlong,
) -> jstring {
    if job_id < 1 {
        return java_string(
            &mut env,
            json!({"ok": false, "error": "invalid_job"}).to_string(),
        );
    }
    let response = unsafe { take_core_reply(aether::ffi::aether_job_free(job_id as u64)) };
    java_string(&mut env, response)
}

#[no_mangle]
pub extern "system" fn Java_app_devcop_app_engine_AetherNative_nativeIdentityFree(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    identity_id: jlong,
) -> jstring {
    if identity_id < 1 {
        return java_string(
            &mut env,
            json!({"ok": false, "error": "invalid_identity"}).to_string(),
        );
    }
    let response =
        unsafe { take_core_reply(aether::ffi::aether_identity_free(identity_id as u64)) };
    java_string(&mut env, response)
}

#[no_mangle]
pub extern "system" fn Java_app_devcop_app_engine_AetherNative_nativeVerifyStart(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    identity_id: jlong,
    payload: JString<'_>,
) -> jstring {
    if identity_id < 1 {
        return java_string(
            &mut env,
            json!({"ok": false, "error": "invalid_identity"}).to_string(),
        );
    }
    let Ok(payload) = read_java_string(&mut env, &payload) else {
        return java_string(
            &mut env,
            json!({"ok": false, "error": "invalid_payload"}).to_string(),
        );
    };
    let response = unsafe {
        take_core_reply(aether::ffi::aether_verify_start(
            identity_id as u64,
            payload.as_ptr(),
        ))
    };
    java_string(&mut env, response)
}

#[no_mangle]
pub extern "system" fn Java_app_devcop_app_engine_AetherNative_nativeScanStart(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    identity_id: jlong,
    payload: JString<'_>,
) -> jstring {
    if identity_id < 1 {
        return java_string(
            &mut env,
            json!({"ok": false, "error": "invalid_identity"}).to_string(),
        );
    }
    let Ok(payload) = read_java_string(&mut env, &payload) else {
        return java_string(
            &mut env,
            json!({"ok": false, "error": "invalid_payload"}).to_string(),
        );
    };
    let response = unsafe {
        take_core_reply(aether::ffi::aether_scan_start(
            identity_id as u64,
            payload.as_ptr(),
        ))
    };
    java_string(&mut env, response)
}

#[no_mangle]
pub extern "system" fn Java_app_devcop_app_engine_AetherNative_nativeTunStart(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    identity_id: jlong,
    payload: JString<'_>,
    tun_fd: jint,
) -> jstring {
    if identity_id < 1 || tun_fd < 0 {
        return java_string(
            &mut env,
            json!({"ok": false, "error": "invalid_tunnel_arguments"}).to_string(),
        );
    }
    let Ok(payload) = read_java_string(&mut env, &payload) else {
        return java_string(
            &mut env,
            json!({"ok": false, "error": "invalid_payload"}).to_string(),
        );
    };
    let response = unsafe {
        take_core_reply(aether::ffi::aether_tun_start(
            identity_id as u64,
            payload.as_ptr(),
            tun_fd,
        ))
    };
    java_string(&mut env, response)
}
