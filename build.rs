fn main() {
    #[cfg(windows)]
    if std::env::var_os("CARGO_CFG_WINDOWS").is_some() {
        const ICON: &str = "assets/lock-on.ico";
        println!("cargo:rerun-if-changed={ICON}");
        winresource::WindowsResource::new()
            .set_icon(ICON)
            .set("ProductName", "Lock On")
            .set("FileDescription", "Lock On")
            .set("CompanyName", "Lock On")
            .set("OriginalFilename", "Lock On.exe")
            .compile()
            .expect("Unable to compile the Lock On Windows resources");
    }
}
