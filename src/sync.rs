use crate::{
    catalog,
    model::Deck,
    store::{Result, Store, err, id, now},
};
use axum::{
    Json, Router,
    body::Bytes,
    extract::{DefaultBodyLimit, Query, State},
    http::{HeaderMap, Method, StatusCode, Uri},
    response::{IntoResponse, Response},
};
use hyper_util::{rt::TokioIo, service::TowerToHyperService};
use mdns_sd::{ServiceDaemon, ServiceEvent, ServiceInfo};
use rustls::pki_types::{CertificateDer, PrivatePkcs8KeyDer};
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use std::{
    collections::HashMap,
    sync::{Arc, Mutex},
    time::Duration,
};
use subtle::ConstantTimeEq;
use tokio::sync::oneshot;
const KIND: &str = "_lockon._tcp.local.";
fn hash(bytes: impl AsRef<[u8]>) -> String {
    format!("{:x}", Sha256::digest(bytes))
}
fn number(fp: &str, nonce: &str) -> String {
    let v = u64::from_str_radix(&hash(format!("{fp}:{nonce}"))[..12], 16).unwrap() % 1000000;
    format!("{:03} {:03}", v / 1000, v % 1000)
}
fn code() -> String {
    (0..8)
        .map(|_| b"ABCDEFGHJKLMNPQRSTUVWXYZ23456789"[rand::random_range(0..32)] as char)
        .collect()
}
#[derive(Clone)]
pub struct Prompt {
    pub id: String,
    pub title: String,
    pub detail: String,
    pub accept: &'static str,
    pub number: String,
    pub decks: Vec<String>,
}

impl Prompt {
    fn new(title: String, detail: &str, accept: &'static str) -> Self {
        Self {
            id: id(),
            title,
            detail: detail.into(),
            accept,
            number: String::new(),
            decks: Vec::new(),
        }
    }
}

type Pending = (Prompt, oneshot::Sender<bool>);
fn share_copies(decks: &[Deck]) -> Vec<Deck> {
    decks
        .iter()
        .cloned()
        .map(|mut d| {
            d.name = d.name.chars().take(80).collect();
            d.matches.clear();
            d.folder = None;
            d.deleted = false;
            d
        })
        .collect()
}

#[derive(Default)]
struct Live {
    code: String,
    expires: i64,
    catalog: Option<(u64, String)>,
    code_failures: u8,
    declined_pairing: HashMap<String, i64>,
    pending: Option<Pending>,
    notice: String,
    feedback: HashMap<String, String>,
    declined_until: HashMap<String, i64>,
    paired: Option<String>,
    nearby: HashMap<String, (String, String)>,
    offers: HashMap<(String, String), (Value, i64)>,
}
impl Live {
    fn rotate_code(&mut self) {
        self.code = code();
        self.expires = now() + 600_000;
        self.code_failures = 0;
    }
    fn matches_offer(&self, key: &(String, String), field: &str, value: &Value) -> bool {
        value.is_string()
            && self
                .offers
                .get(key)
                .is_some_and(|(offer, until)| *until > now() && offer[field] == *value)
    }
}
#[derive(Clone)]
struct Host {
    db: Store,
    uid: String,
    fp: String,
    name: String,
    live: Arc<Mutex<Live>>,
}
pub struct Sync {
    host: Host,
    pub port: u16,
    addresses: Option<Mutex<(std::time::Instant, Vec<String>)>>,
    mdns: Option<ServiceDaemon>,
    _runtime: tokio::runtime::Runtime,
}
impl Drop for Sync {
    fn drop(&mut self) {
        if let Some(d) = self.mdns.take() {
            let _ = d.shutdown();
        }
    }
}
impl Sync {
    pub fn start(db: Store, local: bool) -> Result<Self> {
        let mut cert = db.get("cert", "")?;
        let mut key = db.get("key", "")?;
        if cert.is_empty() || key.is_empty() {
            let pair = rcgen::generate_simple_self_signed(vec![
                "localhost".to_string(),
                "127.0.0.1".to_string(),
            ])
            .map_err(err)?;
            cert = json!(pair.cert.der().as_ref()).to_string();
            key = json!(pair.key_pair.serialize_der()).to_string();
            db.set("key", &key)?;
            db.set("cert", &cert)?;
        }
        let cert: Vec<u8> = serde_json::from_str(&cert).map_err(err)?;
        let key: Vec<u8> = serde_json::from_str(&key).map_err(err)?;
        let host = Host {
            uid: db.get("id", "")?,
            name: db.get("device", "Lock On Desktop")?,
            db,
            fp: hash(&cert),
            live: Arc::new(Mutex::new(Live {
                code: code(),
                expires: now() + 600000,
                ..Default::default()
            })),
        };
        let listener = (53340..53350)
            .find_map(|p| {
                std::net::TcpListener::bind((if local { "127.0.0.1" } else { "0.0.0.0" }, p)).ok()
            })
            .ok_or("All sync ports in use")?;
        let port = listener.local_addr().map_err(err)?.port();
        listener.set_nonblocking(true).map_err(err)?;
        let config = rustls::ServerConfig::builder_with_provider(Arc::new(
            rustls::crypto::ring::default_provider(),
        ))
        .with_safe_default_protocol_versions()
        .map_err(err)?
        .with_no_client_auth()
        .with_single_cert(
            vec![CertificateDer::from(cert)],
            PrivatePkcs8KeyDer::from(key).into(),
        )
        .map_err(err)?;
        let tls = tokio_rustls::TlsAcceptor::from(Arc::new(config));
        let rt = tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .enable_all()
            .build()
            .map_err(err)?;
        let routes = Router::new()
            .fallback(route)
            .layer(DefaultBodyLimit::max(24 * 1024 * 1024))
            .with_state(host.clone());
        let tcp = {
            let _guard = rt.enter();
            tokio::net::TcpListener::from_std(listener).map_err(err)?
        };
        rt.spawn(async move {
            let permits = Arc::new(tokio::sync::Semaphore::new(32));
            loop {
                // One aborted connection or a brief shortage of handles must
                // not end sync until the next launch.
                let Ok((socket, _)) = tcp.accept().await else {
                    tokio::time::sleep(Duration::from_millis(200)).await;
                    continue;
                };
                let Ok(permit) = permits.clone().try_acquire_owned() else {
                    continue;
                };
                let tls = tls.clone();
                let router = routes.clone();
                tokio::spawn(async move {
                    let _keep = permit;
                    if let Ok(Ok(stream)) =
                        tokio::time::timeout(Duration::from_secs(6), tls.accept(socket)).await
                    {
                        let http = hyper::server::conn::http1::Builder::new()
                            .keep_alive(false)
                            .serve_connection(
                                TokioIo::new(stream),
                                TowerToHyperService::new(router),
                            );
                        let _ = tokio::time::timeout(Duration::from_secs(95), http).await;
                    }
                });
            }
        });
        let addresses =
            (!local).then(|| Mutex::new((std::time::Instant::now(), local_addresses())));
        let mdns = if local {
            None
        } else {
            announce(&host, port).ok()
        };
        Ok(Self {
            host,
            port,
            addresses,
            mdns,
            _runtime: rt,
        })
    }
    pub fn status(&self) -> (String, String, Option<Prompt>, Vec<(String, String)>) {
        let mut live = self.host.live.lock().unwrap();
        let t = now();
        let expired = live
            .offers
            .iter()
            .filter(|(_, v)| v.1 <= t)
            .map(|(k, _)| k.clone())
            .collect::<Vec<_>>();
        for k in expired {
            live.offers.remove(&k);
            live.feedback.insert(
                k.1,
                "No response. Open Sync on the phone and try again.".into(),
            );
            live.notice = "The request timed out.".into();
        }
        if live.pending.as_ref().is_some_and(|p| p.1.is_closed()) {
            live.pending = None;
        }
        if t >= live.expires {
            live.rotate_code();
        }
        (
            live.code.clone(),
            live.notice.clone(),
            live.pending.as_ref().map(|p| p.0.clone()),
            live.nearby.values().cloned().collect(),
        )
    }
    /// Refresh after network changes. Only the isolated test host pairs over loopback.
    fn addresses(&self) -> Vec<String> {
        let Some(known) = &self.addresses else {
            return vec!["127.0.0.1".into()];
        };
        let mut known = known.lock().unwrap();
        if known.0.elapsed() >= Duration::from_secs(5) {
            *known = (std::time::Instant::now(), local_addresses());
        }
        known.1.clone()
    }
    pub fn pairing(&self, index: usize, code: &str) -> (usize, Option<(String, String)>) {
        let addresses = self.addresses();
        let count = addresses.len();
        let selected = index.checked_rem(count).map(|i| {
            let address = &addresses[i];
            (format!("{address}:{}", self.port), self.uri(address, code))
        });
        (count, selected)
    }
    pub fn uri(&self, address: &str, code: &str) -> String {
        format!(
            "lockon://pair?host={address}&port={}&code={code}&fp={}",
            self.port, self.host.fp
        )
    }
    pub fn answer(&self, uid: &str, accept: bool) -> Result<()> {
        let mut live = self.host.live.lock().map_err(err)?;
        if live.pending.as_ref().is_none_or(|p| p.0.id != uid) {
            return Err("This request expired.".into());
        }
        let (_, tx) = live.pending.take().unwrap();
        tx.send(accept)
            .map_err(|_| "The other device disconnected.".into())
    }
    pub fn new_code(&self) {
        self.host.live.lock().unwrap().rotate_code();
    }
    pub fn just_paired(&self) -> Option<String> {
        self.host.live.lock().unwrap().paired.take()
    }
    pub fn feedback(&self, peer: &str) -> (String, bool) {
        let live = self.host.live.lock().unwrap();
        (
            live.feedback.get(peer).cloned().unwrap_or_default(),
            live.offers.keys().any(|k| k.1 == peer),
        )
    }
    pub fn cancel(&self, peer: &str) {
        let mut live = self.host.live.lock().unwrap();
        let count = live.offers.len();
        live.offers.retain(|k, _| k.1 != peer);
        if count != live.offers.len() {
            live.feedback.insert(peer.into(), "Stopped waiting".into());
            live.notice = "Stopped waiting. Copies already received may still be saved.".into();
        }
    }
    /// Clear transient state after the pairing has been removed from storage.
    pub fn forget(&self, peer: &str) {
        let mut live = self.host.live.lock().unwrap();
        live.offers.retain(|k, _| k.1 != peer);
        live.feedback.remove(peer);
        if live.paired.as_deref() == Some(peer) {
            live.paired = None;
        }
        live.notice = "Device forgotten".into();
    }
    pub fn offer(&self, peer: &str, kind: &str, decks: &[Deck]) -> Result<()> {
        let h = &self.host;
        if kind == "share" && !(1..=50).contains(&decks.len()) {
            return Err("Choose 1 to 50 decks.".into());
        }
        if kind == "share" && decks.iter().any(|d| d.deleted || d.entries.len() > 500) {
            return Err("Only send active decks with up to 500 entries.".into());
        }
        let (route, payload) = match kind {
            "invite" => (
                "invites",
                json!({"inviteId":id(),"hostDeviceId":h.uid,"hostName":h.name}),
            ),
            "share" => (
                "shares",
                json!({"shareId":id(),"senderId":h.uid,"senderName":h.name,"dataFormatVersion":3,"decks":share_copies(decks)}),
            ),
            mode => (
                "mirror/requests",
                json!({"requestId":id(),"hostDeviceId":h.uid,"hostName":h.name,"mode":mode}),
            ),
        };
        let mut live = h.live.lock().map_err(err)?;
        let t = now();
        live.offers
            .retain(|k, (_, until)| k.1 != peer || *until > t);
        if live.offers.keys().any(|k| k.1 == peer) {
            return Err("A request is already waiting on this phone.".into());
        }
        live.feedback.insert(
            peer.into(),
            match kind {
                "invite" => "Waiting for pairing…",
                "share" => "Waiting for the phone to accept…",
                _ => "Waiting for sync…",
            }
            .into(),
        );
        live.offers
            .insert((route.into(), peer.into()), (payload, now() + 90000));
        live.notice = match kind {
            "share" => "On the phone, open Sync and choose Receive deck copies.",
            "invite" => "Open Sync on the phone or scan the QR code.",
            _ => "On the phone, open Sync and choose Check computer requests.",
        }
        .into();
        Ok(())
    }
}
fn local_addresses() -> Vec<String> {
    let found = if_addrs::get_if_addrs()
        .unwrap_or_default()
        .into_iter()
        .filter_map(|i| match i.ip() {
            std::net::IpAddr::V4(ip) if ip.is_private() => Some(ip),
            _ => None,
        })
        .collect();
    // Connecting a UDP socket only selects a route. It sends nothing.
    let routed = std::net::UdpSocket::bind(("0.0.0.0", 0))
        .and_then(|s| s.connect(("192.0.2.1", 9)).and_then(|_| s.local_addr()))
        .ok()
        .map(|a| a.ip());
    order_addresses(found, routed)
}
// Virtual adapters also have private addresses, and a phone cannot reach them.
fn order_addresses(
    mut found: Vec<std::net::Ipv4Addr>,
    routed: Option<std::net::IpAddr>,
) -> Vec<String> {
    found.sort_by_key(|ip| (Some(std::net::IpAddr::V4(*ip)) != routed, *ip));
    found.dedup();
    found.iter().map(ToString::to_string).collect()
}
fn announce(h: &Host, port: u16) -> Result<ServiceDaemon> {
    let daemon = ServiceDaemon::new().map_err(err)?;
    let props = [
        ("id", h.uid.as_str()),
        ("name", h.name.as_str()),
        ("fp", h.fp.as_str()),
        ("pv", "1"),
        ("df", "3"),
        ("role", "desktop"),
    ];
    let tag = format!("lockon-{}", &h.uid[..8]);
    let info = ServiceInfo::new(KIND, &tag, &format!("{tag}.local."), "", port, &props[..])
        .map_err(err)?
        .enable_addr_auto();
    daemon.register(info).map_err(err)?;
    let rx = daemon.browse(KIND).map_err(err)?;
    let active = h.live.clone();
    std::thread::spawn(move || {
        while let Ok(event) = rx.recv() {
            let mut live = active.lock().unwrap();
            match event {
                ServiceEvent::ServiceResolved(s)
                    if s.get_property_val_str("role") == Some("phone")
                        && s.get_property_val_str("df") == Some("3") =>
                {
                    if let Some(device) = s.get_property_val_str("id") {
                        live.nearby.insert(
                            s.get_fullname().into(),
                            (
                                device.into(),
                                s.get_property_val_str("name").unwrap_or("Phone").into(),
                            ),
                        );
                    }
                }
                ServiceEvent::ServiceRemoved(_, name) => {
                    live.nearby.remove(&name);
                }
                _ => (),
            }
        }
    });
    Ok(daemon)
}
impl Host {
    async fn ask(&self, message: Prompt) -> Result<bool> {
        let (tx, rx) = oneshot::channel();
        let uid = message.id.clone();
        {
            let mut l = self.live.lock().map_err(err)?;
            if l.pending.as_ref().is_some_and(|p| !p.1.is_closed()) {
                return Err("Another request is waiting".into());
            }
            l.pending = Some((message, tx));
        }
        let accepted = matches!(
            tokio::time::timeout(Duration::from_secs(60), rx).await,
            Ok(Ok(true))
        );
        let mut l = self.live.lock().map_err(err)?;
        if l.pending.as_ref().is_some_and(|p| p.0.id == uid) {
            l.pending = None
        }
        Ok(accepted)
    }
    async fn request(
        &self,
        path: &str,
        q: HashMap<String, String>,
        token: &str,
        mut v: Value,
    ) -> Result<Value> {
        let device = |s: &str| -> Result<String> {
            if s.is_empty() || s.len() > 128 {
                Err("Missing device identity".into())
            } else {
                Ok(s.into())
            }
        };
        let text = |k: &str| v[k].as_str().unwrap_or("");
        let name = |k: &str| {
            text(k)
                .chars()
                .filter(|c| !c.is_control())
                .take(60)
                .collect::<String>()
        };
        let after = q
            .get("after")
            .and_then(|s| s.parse::<i64>().ok())
            .unwrap_or(0);
        let fingerprint = || -> Result<String> {
            // Android rechecks identity on every invitation poll. Avoid parsing
            // the entire card database when the installed catalog hasn't changed.
            let generation = self.db.catalog_generation()?;
            if let Some((cached, key)) = &self.live.lock().map_err(err)?.catalog
                && *cached == generation
            {
                return Ok(key.clone());
            }
            let f = catalog::raw(&self.db)?;
            let key = format!("{}@{}", f["catalogId"].as_str().unwrap_or(""), f["version"]);
            self.live.lock().map_err(err)?.catalog = Some((generation, key.clone()));
            Ok(key)
        };
        match path {
            "hello" => {
                // A pinned computer can keep the same identity and address
                // after forgetting a phone. Only disclose the caller's pairing.
                let paired = if token.is_empty() {
                    None
                } else {
                    self.db.authenticate(&hash(token))?
                };
                return Ok(
                    json!({"app":"lock-on","protocolVersion":1,"minProtocolVersion":1,"dataFormatVersion":3,"deviceId":self.uid,"deviceName":self.name,"pairedDeviceId":paired,"appVersion":env!("CARGO_PKG_VERSION"),"receivesDecks":true,"mirrors":true,"atomicMirror":true,"mergeDiff":true,"catalog":fingerprint()?}),
                );
            }
            "invites/decline" => {
                let peer = device(text("deviceId"))?;
                let key = ("invites".to_string(), peer.clone());
                let mut live = self.live.lock().map_err(err)?;
                if !live.matches_offer(&key, "inviteId", &v["inviteId"]) {
                    return Err("Invitation expired".into());
                }
                live.offers.remove(&key);
                live.feedback.insert(peer, "Pairing declined".into());
                live.notice = "Pairing declined".into();
                return Ok(Value::Null);
            }
            "pair" => {
                let peer = device(text("deviceId"))?;
                if peer == self.uid || v["protocolVersion"].as_i64().unwrap_or(1) != 1 {
                    return Err("Incompatible device".into());
                }
                let key = ("invites".to_string(), peer.clone());
                let invited = !v["inviteId"].is_null();
                let entered = text("pairingCode").trim().to_uppercase();
                let valid = |l: &Live| -> Result<()> {
                    if invited && !l.matches_offer(&key, "inviteId", &v["inviteId"]) {
                        return Err("The invitation expired. Invite the phone again.".into());
                    }
                    if !entered.is_empty()
                        && (now() >= l.expires
                            || !bool::from(entered.as_bytes().ct_eq(l.code.as_bytes())))
                    {
                        return Err("Invalid pairing code".into());
                    }
                    Ok(())
                };
                if entered.is_empty() && text("nonce").is_empty() {
                    return Err("Missing verification number".into());
                }
                {
                    let mut l = self.live.lock().map_err(err)?;
                    let t = now();
                    l.declined_pairing.retain(|_, until| *until > t);
                    if l.declined_pairing.contains_key(&peer) && !invited {
                        return Ok(
                            json!({"accepted":false,"message":"Pairing declined. Try again in a minute."}),
                        );
                    }
                    if let Err(e) = valid(&l) {
                        if e == "Invalid pairing code" {
                            l.code_failures += 1;
                            if l.code_failures >= 5 {
                                l.rotate_code();
                            }
                        }
                        return Err(e);
                    }
                }
                let mut prompt = Prompt::new(
                    if invited {
                        "Invitation accepted"
                    } else {
                        "Pairing request"
                    }
                    .into(),
                    &format!(
                        "{}\nPair only if both screens show this number.",
                        name("deviceName")
                    ),
                    "Pair",
                );
                prompt.number = number(&self.fp, text("nonce"));
                let approved = self.ask(prompt).await?;
                let mut l = self.live.lock().map_err(err)?;
                // The user can cancel or replace an invitation, or rotate the
                // QR code, while a prior approval dialog is still on screen.
                valid(&l)?;
                if !approved {
                    if invited {
                        l.offers.remove(&key);
                    }
                    l.declined_pairing.insert(peer.clone(), now() + 60_000);
                    l.feedback.insert(peer, "Pairing declined".into());
                    l.notice = "Pairing declined".into();
                    return Ok(json!({"accepted":false,"message":"Pairing declined"}));
                }
                let secret = format!("{}{}", id(), id());
                self.db.pair(&peer, &name("deviceName"), &hash(&secret))?;
                l.rotate_code();
                l.offers.remove(&key);
                l.declined_pairing.remove(&peer);
                l.feedback.insert(peer.clone(), "Paired".into());
                l.paired = Some(peer);
                l.notice = "Device paired".into();
                return Ok(
                    json!({"accepted":true,"authToken":secret,"hostDeviceId":self.uid,"hostDeviceName":self.name}),
                );
            }
            "share" => {
                if v["dataFormatVersion"] != 3 {
                    return Err("Incompatible format".into());
                }
                let sender = device(text("senderId"))?;
                let mut decks: Vec<Deck> =
                    serde_json::from_value(v["decks"].clone()).map_err(err)?;
                decks.retain(|d| !d.deleted);
                if !(1..=50).contains(&decks.len()) || decks.iter().any(|d| d.entries.len() > 500) {
                    return Ok(
                        json!({"accepted":false,"message":"Send 1 to 50 active decks, with up to 500 entries each."}),
                    );
                }
                {
                    let mut live = self.live.lock().map_err(err)?;
                    let current = now();
                    live.declined_until.retain(|_, until| *until > current);
                    if live.declined_until.contains_key(&sender) {
                        return Ok(
                            json!({"accepted":false,"message":"Declined a moment ago. Try again in a minute."}),
                        );
                    }
                }
                // Strip private fields before validation and counting. A bad
                // quantity must not overflow the confirmation dialog's total.
                let decks = share_copies(&decks);
                for deck in &decks {
                    crate::store::validate(deck)?;
                }
                let mut prompt = Prompt::new(
                    format!(
                        "Accept {} {}?",
                        decks.len(),
                        if decks.len() == 1 { "deck" } else { "decks" }
                    ),
                    &format!(
                        "From {}\nSave as new decks. Existing decks stay unchanged.",
                        name("senderName")
                    ),
                    "Accept",
                );
                prompt.decks = decks
                    .iter()
                    .map(|d| format!("{}   ·   {} main", d.name, d.count("MAIN")))
                    .collect();
                if !self.ask(prompt).await? {
                    self.live
                        .lock()
                        .map_err(err)?
                        .declined_until
                        .insert(sender, now() + 30_000);
                    return Ok(json!({"accepted":false,"declined":true}));
                }
                self.db.import(&decks)?;
                self.live.lock().map_err(err)?.notice = format!(
                    "Saved {} {}.",
                    decks.len(),
                    if decks.len() == 1 { "deck" } else { "decks" }
                );
                return Ok(json!({"accepted":true,"saved":decks.len()}));
            }
            _ => (),
        }
        let auth = if token.is_empty() {
            None
        } else {
            self.db.authenticate(&hash(token))?
        };
        let peer = if matches!(path, "invites" | "shares" | "shares/answer") {
            let peer = device(if path.ends_with("answer") {
                text("deviceId")
            } else {
                q.get("device").map_or("", String::as_str)
            })?;
            if path != "invites"
                && self.db.peers()?.iter().any(|p| p.0 == peer)
                && auth.as_ref() != Some(&peer)
            {
                return Err("Unauthorized".into());
            }
            peer
        } else {
            auth.ok_or("Unauthorized")?
        };
        match path {
            "sync/diff" => self.db.merge_diff(&v),
            "sync/rows" => self.db.merge_rows(&v),
            "sync/push" => self.db.push(&v),
            "sync/pull" => self.db.pull(
                after,
                q.get("limit").and_then(|s| s.parse().ok()).unwrap_or(200),
            ),
            "sync/wait" => {
                for _ in 0..96 {
                    if self.db.changed(after)? {
                        return Ok(json!({"changed":true}));
                    }
                    tokio::time::sleep(Duration::from_millis(250)).await
                }
                Ok(json!({"changed":false}))
            }
            "mirror/state" => self.db.mirror_state(&self.name, &fingerprint()?),
            "mirror/catalog" => {
                Ok(json!({"file":catalog::raw(&self.db)?,"origin":"FILE","updateUrl":null}))
            }
            "mirror" => {
                if v["state"]["deviceId"] != peer {
                    return Err("Unauthorized".into());
                }
                let check_request = |live: &Live| -> Result<()> {
                    if !v["requestId"].is_null() {
                        let key = ("mirror/requests".to_string(), peer.clone());
                        if !live.matches_offer(&key, "requestId", &v["requestId"])
                            || live.offers[&key].0["mode"] != "TAKE"
                        {
                            return Err("Replacement request expired.".into());
                        }
                    }
                    Ok(())
                };
                {
                    let live = self.live.lock().map_err(err)?;
                    check_request(&live)?;
                }
                let generation = self.db.generation()?;
                let phone = self
                    .db
                    .peers()?
                    .into_iter()
                    .find(|p| p.0 == peer)
                    .map(|p| p.1)
                    .ok_or("Unauthorized")?;
                if !self.ask(Prompt::new("Replace everything on this computer?".into(),&format!("The library, settings and card list on this computer will match {phone}. Decks only on this computer will be removed."),"Replace")).await? {
                    return Err("Replacement declined".into());
                }
                if self.db.authenticate(&hash(token))?.as_deref() != Some(peer.as_str()) {
                    return Err("Unauthorized".into());
                }
                {
                    let live = self.live.lock().map_err(err)?;
                    check_request(&live)?;
                }
                // Snapshot-only clients do not send a generation. Protect edits
                // made while their replacement dialog was on screen as well.
                if v.get("revisions").is_none() && v.get("expectedGeneration").is_none() {
                    v["expectedGeneration"] = json!(generation);
                }
                let result = self.db.mirror(&v)?;
                self.live
                    .lock()
                    .map_err(err)?
                    .feedback
                    .insert(peer, "Sync complete".into());
                Ok(result)
            }
            "invites" | "shares" | "mirror/requests" => {
                // A confirmation dialog may outlive the offer. Rechecking its
                // ID must never wait for (or return) the next request.
                let field = if path == "shares" {
                    "shareId"
                } else {
                    "requestId"
                };
                let expected = q.get(field);
                let k = (path.to_string(), peer);
                for _ in 0..95 {
                    if let Some((offer, t)) = self.live.lock().map_err(err)?.offers.get(&k)
                        && *t > now()
                        && !q.get("answered").is_some_and(|s| offer["inviteId"] == *s)
                    {
                        if expected.is_some_and(|id| offer[field] != *id) {
                            return Ok(Value::Null);
                        }
                        // The pairing can change during a long poll.
                        if path != "invites" {
                            let paired = self.db.peers()?.iter().any(|p| p.0 == k.1);
                            if paired && self.db.authenticate(&hash(token))?.as_ref() != Some(&k.1)
                                || !paired && path != "shares"
                            {
                                return Err("Unauthorized".into());
                            }
                        }
                        // A phone confirming a previously fetched share only
                        // needs the identity, not a second copy of every deck.
                        if path == "shares" && expected.is_some() {
                            return Ok(
                                json!({"shareId":offer[field],"senderId":offer["senderId"]}),
                            );
                        }
                        return Ok(offer.clone());
                    }
                    if expected.is_some() {
                        return Ok(Value::Null);
                    }
                    tokio::time::sleep(Duration::from_millis(250)).await
                }
                Ok(Value::Null)
            }
            "shares/answer" | "mirror/requests/answer" => {
                let mut live = self.live.lock().map_err(err)?;
                let k = (path.trim_end_matches("/answer").to_string(), peer.clone());
                let field = if path == "shares/answer" {
                    "shareId"
                } else {
                    "requestId"
                };
                if text("deviceId") != peer || !live.matches_offer(&k, field, &v[field]) {
                    return Err("Request expired".into());
                }
                live.offers.remove(&k);
                let result = if path == "shares/answer" {
                    if v["response"]["incomplete"] == true {
                        "Transfer incomplete. Check the phone before retrying.".into()
                    } else if v["response"]["accepted"] == true {
                        let n = v["response"]["saved"].as_u64().unwrap_or(1);
                        format!("Saved {n} {}", if n == 1 { "deck" } else { "decks" })
                    } else {
                        "Declined".into()
                    }
                } else if v["done"] == true {
                    "Sync complete".into()
                } else {
                    "Sync declined or incomplete".into()
                };
                live.feedback.insert(peer, result.clone());
                live.notice = result;
                Ok(Value::Null)
            }
            _ => Err("Unknown request".into()),
        }
    }
}
async fn route(
    State(host): State<Host>,
    method: Method,
    uri: Uri,
    Query(query): Query<HashMap<String, String>>,
    headers: HeaderMap,
    body: Bytes,
) -> Response {
    let Some(path) = uri.path().strip_prefix("/v1/") else {
        return StatusCode::NOT_FOUND.into_response();
    };
    let post = matches!(
        path,
        "pair"
            | "invites/decline"
            | "sync/push"
            | "sync/diff"
            | "sync/rows"
            | "share"
            | "mirror"
            | "shares/answer"
            | "mirror/requests/answer"
    );
    if method != if post { Method::POST } else { Method::GET } {
        return StatusCode::METHOD_NOT_ALLOWED.into_response();
    }
    if path == "share" && body.len() > 4194304 {
        return StatusCode::PAYLOAD_TOO_LARGE.into_response();
    }
    let token = headers
        .get("authorization")
        .and_then(|v| v.to_str().ok())
        .and_then(|s| s.strip_prefix("Bearer "))
        .unwrap_or("");
    let v = if post {
        match serde_json::from_slice(&body) {
            Ok(v) => v,
            Err(_) => return StatusCode::BAD_REQUEST.into_response(),
        }
    } else {
        Value::Null
    };
    match host.request(path, query, token, v).await {
        Ok(Value::Null) => StatusCode::NO_CONTENT.into_response(),
        Ok(v) => Json(v).into_response(),
        Err(e) => {
            let status = if e == "Unauthorized" || e == "Invalid pairing code" {
                StatusCode::UNAUTHORIZED
            } else {
                StatusCode::UNPROCESSABLE_ENTITY
            };
            (status, Json(json!({"message":e}))).into_response()
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn pairing_prefers_the_routed_address_and_stays_empty_offline() {
        let ip = |s: &str| s.parse::<std::net::Ipv4Addr>().unwrap();
        let found = vec![ip("192.168.1.20"), ip("172.24.0.1"), ip("192.168.1.20")];
        assert_eq!(
            order_addresses(found.clone(), Some(ip("192.168.1.20").into())),
            ["192.168.1.20", "172.24.0.1"]
        );
        assert_eq!(order_addresses(found, None), ["172.24.0.1", "192.168.1.20"]);
        assert!(order_addresses(vec![], None).is_empty());
    }
    #[test]
    fn cancelled_invite_cannot_pair_or_consume_its_replacement() {
        let db = Store::open(&std::env::temp_dir().join(id()), &[], None).unwrap();
        let host = Sync::start(db.clone(), true).unwrap();
        host.offer("phone", "invite", &[]).unwrap();
        let key = ("invites".to_string(), "phone".to_string());
        let first = host.host.live.lock().unwrap().offers[&key].0["inviteId"].clone();
        let request =
            json!({"inviteId":first,"nonce":"test","deviceId":"phone","deviceName":"Phone"});
        let task = {
            let peer = host.host.clone();
            let req = request.clone();
            host._runtime
                .spawn(async move { peer.request("pair", HashMap::new(), "", req).await })
        };
        for _ in 0..100 {
            if host.status().2.is_some() {
                break;
            }
            std::thread::sleep(Duration::from_millis(10));
        }
        let pending = host.status().2.unwrap();
        host.cancel("phone");
        host.offer("phone", "invite", &[]).unwrap();
        host.answer(&pending.id, true).unwrap();
        assert!(host._runtime.block_on(task).unwrap().is_err());
        assert!(db.peers().unwrap().is_empty());
        assert!(host.feedback("phone").1);
        assert!(
            host._runtime
                .block_on(host.host.request("pair", HashMap::new(), "", request))
                .is_err()
        );
        let second = {
            let mut live = host.host.live.lock().unwrap();
            let offer = live.offers.get_mut(&key).unwrap();
            offer.1 = now() - 1;
            offer.0["inviteId"].clone()
        };
        let request = json!({"inviteId":second,"nonce":"test","deviceId":"phone"});
        assert!(
            host._runtime
                .block_on(host.host.request("pair", HashMap::new(), "", request))
                .is_err()
        );
        assert!(host.status().2.is_none());
        assert!(db.peers().unwrap().is_empty());
    }
    #[test]
    fn pair_and_sync() {
        let db = Store::open(
            &std::env::temp_dir().join(id()),
            &[Deck {
                name: "Example".into(),
                ..Default::default()
            }],
            None,
        )
        .unwrap();
        let host = Sync::start(db.clone(), true).unwrap();
        let cert: Vec<u8> = serde_json::from_str(&db.get("cert", "").unwrap()).unwrap();
        let mut roots = rustls::RootCertStore::empty();
        roots.add(CertificateDer::from(cert)).unwrap();
        let config = rustls::ClientConfig::builder()
            .with_root_certificates(roots)
            .with_no_client_auth();
        let agent = ureq::AgentBuilder::new()
            .tls_config(Arc::new(config))
            .timeout(Duration::from_secs(8))
            .build();
        let url = format!("https://127.0.0.1:{}/v1", host.port);
        let read =
            |r: ureq::Response| serde_json::from_reader::<_, Value>(r.into_reader()).unwrap();
        let hello = read(agent.get(&format!("{url}/hello")).call().unwrap());
        assert_eq!(hello["dataFormatVersion"], 3);
        assert_eq!(hello["mergeDiff"], true);
        for endpoint in ["sync/diff", "sync/rows"] {
            assert!(matches!(
                agent.post(&format!("{url}/{endpoint}")).send_string("{}"),
                Err(ureq::Error::Status(401, _))
            ));
        }
        assert!(matches!(
            agent.get(&format!("{url}/sync/pull")).call(),
            Err(ureq::Error::Status(401, _))
        ));
        db.set("catalog", r#"{"catalogId":"test","version":2}"#)
            .unwrap();
        assert_eq!(
            read(agent.get(&format!("{url}/hello")).call().unwrap())["catalog"],
            "test@2"
        );
        db.set("catalog", catalog::SAMPLE).unwrap();
        let previous_code = host.status().0;
        host.new_code();
        assert!(matches!(
            agent.post(&format!("{url}/pair")).send_string(
                &json!({"deviceId":"test","pairingCode":previous_code,"nonce":"example"})
                    .to_string()
            ),
            Err(ureq::Error::Status(401, _))
        ));
        let long_name = format!("{} East", "N".repeat(55));
        let incoming = json!({"senderId":"phone","senderName":long_name,"dataFormatVersion":3,
            "decks":[{"name":"Sample"},{"name":"Removed","deleted":true}]})
        .to_string();
        let send = || {
            read(
                agent
                    .post(&format!("{url}/share"))
                    .send_string(&incoming)
                    .unwrap(),
            )
        };
        std::thread::scope(|scope| {
            let request = scope.spawn(&send);
            for _ in 0..100 {
                if host.status().2.is_some() {
                    break;
                }
                std::thread::sleep(Duration::from_millis(15));
            }
            let prompt = host.status().2.unwrap();
            assert!(prompt.detail.contains(&long_name));
            assert_eq!(prompt.decks.len(), 1);
            assert!(prompt.decks[0].starts_with("Sample"));
            host.answer(&prompt.id, false).unwrap();
            assert_eq!(request.join().unwrap()["declined"], true);
        });
        assert_eq!(send()["accepted"], false);
        let token = std::thread::scope(|scope| {
            let request = scope.spawn(|| {
                agent.post(&format!("{url}/pair")).send_string(
                    &json!({"deviceId":"test","deviceName":long_name,"nonce":"example"})
                        .to_string(),
                )
            });
            for _ in 0..100 {
                if host.status().2.is_some() {
                    break;
                }
                std::thread::sleep(Duration::from_millis(15))
            }
            assert!(host.status().2.unwrap().number == number(&host.host.fp, "example"));
            assert!(host.status().2.unwrap().detail.contains(&long_name));
            assert!(host.answer("expired", true).is_err());
            let uid = host.status().2.unwrap().id;
            host.answer(&uid, true).unwrap();
            read(request.join().unwrap().unwrap())["authToken"]
                .as_str()
                .unwrap()
                .to_string()
        });
        let auth = format!("Bearer {token}");
        let pairing = || {
            read(
                agent
                    .get(&format!("{url}/hello"))
                    .set("Authorization", &auth)
                    .call()
                    .unwrap(),
            )["pairedDeviceId"]
                .clone()
        };
        assert_eq!(pairing(), "test");
        assert!(hello["pairedDeviceId"].is_null());
        let post = |path: &str, data: Value| {
            read(
                agent
                    .post(&format!("{url}/{path}"))
                    .set("Authorization", &auth)
                    .send_string(&data.to_string())
                    .unwrap(),
            )
        };
        let plan = post("sync/diff", json!({"hashes":[]}));
        assert_eq!(plan["send"], json!([]));
        let subset = post("sync/rows", json!({"rows":plan["receive"]}));
        let again = post("sync/diff", json!({"hashes":[plan["receive"][0][1]]}));
        assert_eq!(again, json!({"send":[],"receive":[]}));
        // Existing clients still replay complete history using the v1 cursor.
        let page = read(
            agent
                .get(&format!("{url}/sync/pull"))
                .set("Authorization", &auth)
                .call()
                .unwrap(),
        );
        assert_eq!(page["revisions"][0]["snapshot"]["name"], "Example");
        assert_eq!(subset["revisions"], page["revisions"]);
        let reply = read(
            agent
                .post(&format!("{url}/sync/push"))
                .set("Authorization", &auth)
                .send_string(&page.to_string())
                .unwrap(),
        );
        assert_eq!(reply["alreadyKnown"], 1);
        host.offer("test", "TAKE", &[]).unwrap();
        let replacement = read(
            agent
                .get(&format!("{url}/mirror/requests?device=test"))
                .set("Authorization", &auth)
                .call()
                .unwrap(),
        );
        host.cancel("test");
        let check = |path: &str, field: &str, offer: &Value| {
            agent
                .get(&format!(
                    "{url}/{path}?device=test&{field}={}",
                    offer[field].as_str().unwrap()
                ))
                .set("Authorization", &auth)
                .call()
                .unwrap()
                .status()
        };
        assert_eq!(check("mirror/requests", "requestId", &replacement), 204);
        let request = json!({"requestId":replacement["requestId"],"state":{"deviceId":"test"}});
        assert!(matches!(
            agent
                .post(&format!("{url}/mirror"))
                .set("Authorization", &auth)
                .send_string(&request.to_string()),
            Err(ureq::Error::Status(422, _))
        ));
        assert!(host.status().2.is_none());
        host.offer("test", "MERGE", &[]).unwrap();
        let offer = read(
            agent
                .get(&format!("{url}/mirror/requests?device=test"))
                .set("Authorization", &auth)
                .call()
                .unwrap(),
        );
        assert_eq!(offer["mode"], "MERGE");
        assert_eq!(check("mirror/requests", "requestId", &replacement), 204);
        assert_eq!(check("mirror/requests", "requestId", &offer), 200);
        let answer = json!({"requestId":offer["requestId"],"deviceId":"test","done":true});
        assert_eq!(
            agent
                .post(&format!("{url}/mirror/requests/answer"))
                .set("Authorization", &auth)
                .send_string(&answer.to_string())
                .unwrap()
                .status(),
            204
        );
        assert_eq!(host.feedback("test"), ("Sync complete".into(), false));
        host.offer(
            "test",
            "share",
            &[Deck {
                name: "Share".into(),
                folder: Some("Private".into()),
                matches: vec![Default::default()],
                ..Default::default()
            }],
        )
        .unwrap();
        let share = read(
            agent
                .get(&format!("{url}/shares?device=test"))
                .set("Authorization", &auth)
                .call()
                .unwrap(),
        );
        assert_eq!(share["decks"][0]["matches"], json!([]));
        assert!(share["decks"][0]["folder"].is_null());
        assert!(host.feedback("test").1);
        assert_eq!(check("shares", "shareId", &share), 200);
        host.cancel("test");
        assert_eq!(check("shares", "shareId", &share), 204);
        assert!(!host.feedback("test").1);
        let stale =
            json!({"deviceId":"test","shareId":share["shareId"],"response":{"accepted":true}});
        assert!(matches!(
            agent
                .post(&format!("{url}/shares/answer"))
                .set("Authorization", &auth)
                .send_string(&stale.to_string()),
            Err(ureq::Error::Status(422, _))
        ));
        let snapshot = read(
            agent
                .get(&format!("{url}/mirror/state"))
                .set("Authorization", &auth)
                .call()
                .unwrap(),
        );
        assert_eq!(snapshot["decks"][0]["snapshot"]["name"], "Example");
        for (response, expected) in [
            (json!({"accepted":true,"saved":1}), "Saved 1 deck"),
            (json!({"accepted":false}), "Declined"),
            (
                json!({"accepted":false,"incomplete":true}),
                "Transfer incomplete. Check the phone before retrying.",
            ),
        ] {
            host.offer("test", "share", &[Deck::default()]).unwrap();
            let share = read(
                agent
                    .get(&format!("{url}/shares?device=test"))
                    .set("Authorization", &auth)
                    .call()
                    .unwrap(),
            );
            let answer = json!({"deviceId":"test","shareId":share["shareId"],"response":response});
            assert_eq!(
                agent
                    .post(&format!("{url}/shares/answer"))
                    .set("Authorization", &auth)
                    .send_string(&answer.to_string())
                    .unwrap()
                    .status(),
                204
            );
            assert_eq!(host.feedback("test"), (expected.into(), false));
        }
        host.offer("test", "GIVE", &[]).unwrap();
        db.forget("test").unwrap();
        host.forget("test");
        assert!(pairing().is_null());
        assert_eq!(host.feedback("test"), (String::new(), false));
        assert!(host.just_paired().is_none());
        host.offer("test", "invite", &[]).unwrap();
        let invite = read(
            agent
                .get(&format!("{url}/invites?device=test"))
                .call()
                .unwrap(),
        );
        let decline = |id: &Value| {
            agent
                .post(&format!("{url}/invites/decline"))
                .send_string(&json!({"deviceId":"test","inviteId":id}).to_string())
        };
        assert!(matches!(
            decline(&json!("stale")),
            Err(ureq::Error::Status(422, _))
        ));
        assert!(host.feedback("test").1);
        assert_eq!(decline(&invite["inviteId"]).unwrap().status(), 204);
        assert_eq!(host.feedback("test"), ("Pairing declined".into(), false));
        assert!(matches!(
            agent
                .get(&format!("{url}/sync/pull"))
                .set("Authorization", &auth)
                .call(),
            Err(ureq::Error::Status(401, _))
        ));
    }
}
