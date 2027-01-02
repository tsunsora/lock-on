use base64::{Engine, engine::general_purpose::URL_SAFE_NO_PAD};
use serde_json::Value;
use sha2::{Digest, Sha256};

// Both peers include the ID, parents, timestamps and every snapshot extension.
// Sort recursively because flattened metadata comes from unordered maps.
pub fn fingerprint(revision: &mut Value) -> String {
    revision.sort_all_objects();
    let mut hash = Sha256::new();
    serde_json::to_writer(&mut hash, revision).expect("JSON value");
    URL_SAFE_NO_PAD.encode(hash.finalize())
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn fingerprint_covers_identity_graph_and_nested_metadata() {
        let mut a = json!({"revisionId":"r","parents":["a","b"],"snapshot":{"x":{"b":1,"a":0}}});
        let mut b = json!({"snapshot":{"x":{"a":0,"b":1}},"parents":["a","b"],"revisionId":"r"});
        let expected = fingerprint(&mut a);
        assert_eq!(expected, fingerprint(&mut b));
        for (path, value) in [
            ("/revisionId", json!("other")),
            ("/parents/0", json!("c")),
            ("/snapshot/x/b", json!(2)),
        ] {
            let mut changed = a.clone();
            *changed.pointer_mut(path).unwrap() = value;
            assert_ne!(expected, fingerprint(&mut changed));
        }
    }
}
