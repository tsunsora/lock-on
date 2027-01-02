fn main() {
    let config = slint_build::CompilerConfiguration::new()
        .with_edition((1, 19))
        .with_style("fluent".into())
        .with_debug_info(false)
        .embed_resources(slint_build::EmbedResourcesKind::EmbedFiles);
    slint_build::compile_with_config("ui/app.slint", config)
        .expect("Unable to compile the Lock On UI");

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
