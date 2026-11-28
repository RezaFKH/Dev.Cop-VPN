use super::safe_reply;

#[test]
fn core_replies_strip_credentials_and_free_form_errors() {
    let raw = r#"{
        "ok": true,
        "identity": 7,
        "summary": {"ipv4":"100.64.0.2", "has_masque_cert":true},
        "result": {
            "access_token":"do-not-leak-token",
            "wg_private_key":"do-not-leak-private-key",
            "error":"server echoed do-not-leak-response"
        }
    }"#;
    let safe = safe_reply(raw);
    assert!(safe.contains("\"identity\":7"));
    assert!(safe.contains("\"has_masque_cert\":true"));
    assert!(!safe.contains("do-not-leak"));
    assert!(safe.contains("core_operation_failed"));
}

#[test]
fn scan_and_identity_summaries_keep_only_non_secret_fields() {
    let raw = r#"{"ok":true,"state":"done","result":{"ok":true,"identity":8,"masque_transport":"h2","summary":{"device_id":"device-1","ipv4":"100.64.0.2","assigned_endpoint":"162.159.198.1:443","access_token":"secret"},"endpoint":{"ip":"162.159.198.2","port":443,"rtt_ms":27,"private_key":"secret"}}}"#;
    let safe: serde_json::Value = serde_json::from_str(&safe_reply(raw)).unwrap();
    assert_eq!(safe["result"]["identity"], 8);
    assert_eq!(safe["result"]["masque_transport"], "h2");
    assert_eq!(safe["result"]["summary"]["device_id"], "device-1");
    assert_eq!(safe["result"]["endpoint"]["ip"], "162.159.198.2");
    assert_eq!(safe["result"]["endpoint"]["port"], 443);
    assert!(!safe.to_string().contains("secret"));

    let stats: serde_json::Value = serde_json::from_str(&safe_reply(
        r#"{"ok":true,"state":"running","bytes_up":1234,"bytes_down":5678,"private_key":"secret"}"#,
    ))
    .unwrap();
    assert_eq!(stats["bytes_up"], 1234);
    assert_eq!(stats["bytes_down"], 5678);
    assert!(!stats.to_string().contains("secret"));
}

#[test]
fn malformed_and_failed_replies_are_reduced_to_safe_codes() {
    let malformed: serde_json::Value = serde_json::from_str(&safe_reply("not-json")).unwrap();
    assert_eq!(malformed["ok"], false);
    assert_eq!(malformed["error"], "core_reply_invalid");

    let failed: serde_json::Value = serde_json::from_str(&safe_reply(
        r#"{"ok":false,"error":"secret endpoint response"}"#,
    ))
    .unwrap();
    assert_eq!(failed["ok"], false);
    assert_eq!(failed["error"], "core_operation_failed");
}
