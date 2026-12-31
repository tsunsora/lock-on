//! App updates live outside catalog/sync jobs. Only a packaged copy can replace itself.
use super::{
    App, Result, Store, now,
    release::{self, Asset},
    update_install::{self, Package},
};
use std::{
    fs,
    path::{Path, PathBuf},
    sync::mpsc::{self, Receiver, TryRecvError},
};

const INSTALLED: &str = env!("CARGO_PKG_VERSION");
const KEY: &str = "appUpdater";
const DAY: i64 = 86_400_000;
const HOUR: i64 = 3_600_000;

#[derive(serde::Serialize, serde::Deserialize)]
#[serde(default)]
struct Local {
    daily: bool,
    automatic: bool,
    checked: i64,
    asset: Option<Asset>,
}
impl Default for Local {
    fn default() -> Self {
        Self {
            daily: true,
            automatic: false,
            checked: 0,
            asset: None,
        }
    }
}
impl Local {
    fn save(&self, db: &Store) -> Result<()> {
        db.set(
            KEY,
            &serde_json::to_string(self).map_err(crate::store::err)?,
        )
    }
    fn change_mode(&mut self, cmd: &str, save: impl FnOnce(&Self) -> Result<()>) -> Result<()> {
        let previous = (self.daily, self.automatic);
        self.daily = cmd != "manual";
        self.automatic = cmd == "auto";
        if let Err(error) = save(self) {
            (self.daily, self.automatic) = previous;
            return Err(error);
        }
        Ok(())
    }
}

enum Event {
    Checked(Result<Option<Asset>>),
    Progress(u8),
    Cached(bool),
    Downloaded(Result<()>),
}

pub struct Updates {
    local: Local,
    package: Option<Package>,
    // In review profiles let the real mode persist, without enabling any
    // background check, download or installer.
    show_preferences: bool,
    dir: PathBuf,
    worker: Option<Receiver<Event>>,
    fresh: bool,
    ready: bool,
    restarting: bool,
    problem: Option<String>,
    next: i64,
}
impl Updates {
    pub fn load(db: &Store, base: &Path, testing: bool) -> Self {
        // QA/scratch profiles must never launch installers against the real app.
        let sandbox = testing || std::env::var_os("LOCKON_LAB").is_some();
        let package = if sandbox {
            None
        } else {
            update_install::installed_package()
        };
        let mut local: Local = db
            .get(KEY, "")
            .ok()
            .and_then(|s| serde_json::from_str(&s).ok())
            .unwrap_or_default();
        let dir = base.join("app-updates");
        local.automatic &= local.daily;
        if let Some(old) = &local.asset
            && !old.valid_for(INSTALLED, package.unwrap_or(Package::Zip))
        {
            // Do not trust a persisted filename for cleanup or launching.
            if package.is_some_and(|k| old.installed_file(INSTALLED, k)) {
                let _ = fs::remove_file(old.path(&dir));
            }
            local.asset = None;
            local.checked = 0;
        }
        let next = if local.checked > now() {
            0
        } else {
            local.checked.saturating_add(DAY)
        };
        Self {
            local,
            package,
            show_preferences: package.is_some() || testing,
            dir,
            worker: None,
            fresh: false,
            ready: false,
            restarting: false,
            problem: None,
            next,
        }
    }
    fn failed_install(&self) -> bool {
        self.local.asset.as_ref().is_some_and(|a| {
            fs::read_to_string(self.dir.join("install-failed.txt"))
                .is_ok_and(|s| s.trim() == a.sha256)
        })
    }
    pub fn present(&self, app: &App) {
        app.set_update_supported(self.show_preferences);
        app.set_daily_updates(self.local.daily);
        app.set_automatic_updates(self.local.automatic);
        if self.worker.is_some() {
            return;
        }
        app.set_update_busy(false);
        app.set_update_progress(-1);
        let mut action = "";
        let status = if let Some(asset) = &self.local.asset {
            let v = &asset.version;
            if !self.fresh {
                format!("Version {v} was found. Check again to verify it.")
            } else if self.package.is_none() {
                action = "View release";
                format!("Version {v} is available on GitHub.")
            } else if self.ready {
                action = "Restart and update";
                if self.failed_install() {
                    format!("Version {v} did not install. Try again.")
                } else if self.local.automatic {
                    format!("Version {v} will install when you close Lock On.")
                } else {
                    format!("Version {v} is verified and ready to install.")
                }
            } else {
                action = "Download";
                format!(
                    "Version {v} is available ({} MB).",
                    asset.size.div_ceil(1_000_000)
                )
            }
        } else if self.local.checked > 0 {
            let stamp = chrono::DateTime::from_timestamp_millis(self.local.checked)
                .map(|x| {
                    x.with_timezone(&chrono::Local)
                        .format("%b %e, %H:%M")
                        .to_string()
                })
                .unwrap_or_default();
            format!("Up to date · Checked {stamp}")
        } else {
            "Check GitHub for a newer version.".into()
        };
        app.set_update_action(action.into());
        app.set_update_status(self.problem.as_ref().unwrap_or(&status).as_str().into());
    }
    fn begin(
        &mut self,
        app: &App,
        status: &str,
        job: impl FnOnce(&mpsc::Sender<Event>) -> Event + Send + 'static,
    ) {
        self.problem = None;
        let (tx, rx) = mpsc::channel();
        self.worker = Some(rx);
        app.set_update_busy(true);
        app.set_update_action("".into());
        app.set_update_status(status.into());
        app.set_update_progress(-1);
        let notify = crate::worker_finished(app);
        std::thread::spawn(move || {
            if tx.send(job(&tx)).is_ok() {
                notify();
            }
        });
    }
    fn check(&mut self, app: &App) {
        let kind = self.package.unwrap_or(Package::Zip);
        self.next = now() + DAY;
        self.begin(app, "Checking GitHub…", move |_| {
            Event::Checked(release::latest(INSTALLED, kind))
        });
    }
    fn download(&mut self, app: &App) {
        if self.package.is_none() {
            return;
        }
        if !self.fresh {
            self.check(app);
            return;
        }
        let Some(asset) = self.local.asset.clone() else {
            return;
        };
        let dir = self.dir.clone();
        self.begin(
            app,
            &format!("Downloading {}…", asset.version),
            move |tx| {
                Event::Downloaded(asset.download(&dir, |p| {
                    let _ = tx.send(Event::Progress(p));
                }))
            },
        );
        app.set_update_progress(0);
    }
    fn install(&mut self, reopen: bool) -> Result<()> {
        if self.restarting || !self.fresh || !self.ready || self.worker.is_some() {
            return Ok(());
        }
        let (Some(kind), Some(asset)) = (self.package, &self.local.asset) else {
            return Ok(());
        };
        if !reopen && (!self.local.automatic || self.failed_install()) {
            return Ok(());
        }
        update_install::launch(kind, &asset.path(&self.dir), &asset.sha256, reopen)?;
        self.restarting = true;
        Ok(())
    }
    pub fn on_exit(&mut self) {
        let _ = self.install(false);
    }
    pub fn action(&mut self, db: &Store, app: &App, cmd: &str) -> Result<()> {
        match cmd {
            "manual" | "daily" | "auto" if self.show_preferences => {
                self.local.change_mode(cmd, |local| local.save(db))?;
                if self.package.is_some()
                    && self.worker.is_none()
                    && self.local.automatic
                    && !self.ready
                    && self.local.asset.is_some()
                {
                    self.download(app);
                }
            }
            _ if self.worker.is_some() => return Ok(()),
            "check" => self.check(app),
            "apply" if self.package.is_none() => {
                // A developer build only opens the release page.
                let root = std::env::var_os("SystemRoot")
                    .ok_or("Open GitHub Releases to download Lock On.")?;
                std::process::Command::new(Path::new(&root).join("explorer.exe"))
                    .arg("https://github.com/tsunsora/lock-on/releases/latest")
                    .spawn()
                    .map_err(crate::store::err)?;
            }
            "apply" if self.ready => {
                if self
                    .local
                    .asset
                    .as_ref()
                    .is_none_or(|asset| !asset.path(&self.dir).is_file())
                {
                    self.ready = false;
                    self.problem = Some("The download is missing. Download it again.".into());
                } else if let Err(e) = self.install(true) {
                    self.problem = Some(e);
                } else {
                    slint::quit_event_loop().map_err(crate::store::err)?;
                }
            }
            "apply" => self.download(app),
            _ => return Ok(()),
        }
        self.present(app);
        Ok(())
    }
    pub fn poll(&mut self, db: &Store, app: &App) -> Result<()> {
        if self.worker.is_none() && self.package.is_some() && self.local.daily && now() >= self.next
        {
            self.check(app);
        }
        while let Some(rx) = &self.worker {
            let event = match rx.try_recv() {
                Ok(Event::Progress(p)) => {
                    app.set_update_progress(p.into());
                    continue;
                }
                Ok(e) => e,
                Err(TryRecvError::Empty) => return Ok(()),
                Err(TryRecvError::Disconnected) => {
                    Event::Downloaded(Err("The update was interrupted. Try again.".into()))
                }
            };
            self.worker = None;
            match event {
                Event::Checked(Ok(found)) => {
                    if self.local.asset != found {
                        self.ready = false;
                        if let Some(old) = self.local.asset.take()
                            && self.package.is_some()
                        {
                            let _ = fs::remove_file(old.path(&self.dir));
                        }
                        self.local.asset = found;
                    }
                    self.fresh = true;
                    self.local.checked = now();
                    self.present(app);
                    self.local.save(db)?;
                    // Never authorize installation from persisted metadata alone.
                    // Bind any cached file to a fresh, trusted release digest.
                    if let Some(asset) = self.local.asset.clone()
                        && self.package.is_some()
                        && !self.ready
                    {
                        let dir = self.dir.clone();
                        if asset.path(&dir).is_file() {
                            self.begin(app, "Verifying downloaded update…", move |_| {
                                Event::Cached(asset.cached(&dir))
                            });
                        } else if self.local.automatic {
                            self.download(app);
                        }
                    }
                }
                Event::Cached(valid) => {
                    self.ready = valid;
                    if !valid {
                        if self.local.automatic {
                            self.download(app);
                        } else {
                            self.problem = Some(
                                "The saved update failed verification. Download it again.".into(),
                            );
                        }
                    }
                }
                Event::Downloaded(Ok(())) => {
                    self.ready = true;
                }
                Event::Checked(Err(e)) => {
                    // Being offline once should not postpone the check by a day.
                    self.next = now() + HOUR;
                    self.problem = Some(e);
                }
                Event::Downloaded(Err(e)) => self.problem = Some(e),
                Event::Progress(_) => unreachable!(),
            }
            self.present(app);
        }
        Ok(())
    }
}

#[test]
fn failed_mode_change_cannot_authorize_installation() {
    let mut local = Local::default();
    local.change_mode("manual", |_| Ok(())).unwrap();
    assert!(
        local
            .change_mode("auto", |_| Err("Write failed".into()))
            .is_err()
    );
    assert!(!local.daily && !local.automatic);
}
