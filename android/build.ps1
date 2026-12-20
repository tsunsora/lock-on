#Requires -Version 7.3
param([string]$Sdk=$env:ANDROID_HOME, [switch]$Emulator, [switch]$Sample, [switch]$TestProfile, [switch]$Release)
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
Push-Location $PSScriptRoot
try {
    if ($Release -and ($Sample -or $TestProfile)) { throw 'Release signing requires the full build.' }
    if (!$Sdk) {
        $Sdk = ((Get-Content ../local.properties | Where-Object { $_ -match '^sdk.dir=' }) -replace '^sdk.dir=','').Replace('\:',':').Replace('\\','\')
    }
    $env:PATH="$env:JAVA_HOME\bin;$env:PATH"
    $bt="$Sdk/build-tools/36.0.0"
    $jar="$Sdk/platforms/android-36/android.jar"
    $llvm="$Sdk/ndk/28.2.13676358/toolchains/llvm/prebuilt/windows-x86_64/bin"
    $run=Join-Path $PSScriptRoot ("out/"+[guid]::NewGuid())
    $assets="$run/assets"
    $dirs=@("$run/classes","$run/dex","$run/res/drawable","$run/res/drawable-nodpi",$assets)
    New-Item -ItemType Directory -Force -Path $dirs | Out-Null
    # Android 8+ masks adaptive icons itself. Keep the full-bleed background
    # separate from the foreground, including Android 13 themed icons.
    Copy-Item -Path "$PSScriptRoot/res/*" -Destination "$run/res" -Recurse -Force
    Copy-Item ../assets/lock-on-window.png "$run/res/drawable-nodpi/launch_mark.png"
    Copy-Item ../assets/gundam-card-back.webp "$run/res/drawable-nodpi/gundam_card_back.webp"
    Copy-Item ../assets/quicksand-bold.ttf,../licenses/Quicksand-OFL.txt,../licenses/Lucide-ISC.txt -Destination $assets
    # Build vector drawables from the same 24-unit stroke icons as the desktop.
    foreach ($name in (Get-ChildItem -LiteralPath ../assets -Filter *.svg -File | Sort-Object Name).BaseName) {
        $svg=[xml](Get-Content "../assets/$name.svg" -Raw)
        $group=$svg.svg.g
        if ($svg.svg.viewBox -ne '0 0 24 24' -or $svg.svg.ChildNodes.Count -ne 1 -or
            $group.fill -ne 'none' -or !$group.stroke -or !$group.'stroke-width' -or
            !$group.'stroke-linecap' -or !$group.'stroke-linejoin' -or !$group.path) {
            throw "Unsupported icon format in $name.svg. Expected a 24-unit stroked path group."
        }
        $paths=foreach ($path in $group.ChildNodes) {
            if ($path.LocalName -ne 'path' -or !$path.d -or $path.Attributes.Count -ne 1) {
                throw "Unsupported shape or per-path styling in $name.svg."
            }
            '<path android:strokeColor="{0}" android:strokeWidth="{1}" android:strokeLineCap="{2}" android:strokeLineJoin="{3}" android:pathData="{4}" />' -f `
                $group.stroke,$group.'stroke-width',$group.'stroke-linecap',$group.'stroke-linejoin',$path.d
        }
        $vector='<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">' + ($paths -join '') + '</vector>'
        Set-Content -LiteralPath "$run/res/drawable/ui_$name.xml" -Value $vector -Encoding utf8
    }
    $catalog=if ($Sample) {'../assets/sample-catalog.json'} else {'../local/catalog.json'}
    Copy-Item $catalog "$assets/catalog.json"
    Copy-Item ../assets/rulesets.json "$assets/rulesets.json"
    $data=Get-Content $catalog -Raw | ConvertFrom-Json
    $seen=[Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($p in $data.printings) {
        if (!$p.artworkUrl -or !$seen.Add($p.artworkUrl)) {continue}
        $key=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($p.artworkUrl))).ToLowerInvariant()
        # Flat asset names avoid Windows separators inside aapt2 ZIP entries.
        $source="$PSScriptRoot/../local/artwork/$key"
        if ([IO.File]::Exists($source)) {[IO.File]::Copy($source,"$assets/$key")}
    }
    $targets=@{'arm64-v8a'='aarch64-linux-android'}
    if ($Emulator) {$targets['x86_64']='x86_64-linux-android'}
    foreach ($abi in $targets.Keys) {
        $target=$targets[$abi]
        $variable='CARGO_TARGET_'+$target.Replace('-','_').ToUpperInvariant()+'_LINKER'
        Set-Item "Env:$variable" "$llvm/$($target)26-clang.cmd"
        cargo build --manifest-path core/Cargo.toml --locked --release --target $target --target-dir core/target
        New-Item -ItemType Directory -Path "$run/lib/$abi" | Out-Null
        Copy-Item "core/target/$target/release/liblockon_mobile.so" "$run/lib/$abi/"
    }
    & "$bt/aapt2.exe" compile --dir "$run/res" -o "$run/resources.zip"
    $manifest='AndroidManifest.xml'
    $sources=(Get-ChildItem src -Filter *.java).FullName
    if ($TestProfile) {
        # Isolate test decks, pairing keys and provider grants. JNI uses the same class path.
        $manifest="$run/AndroidManifest.xml"
        (Get-Content AndroidManifest.xml -Raw).Replace('package="app.lockon.rustlab"','package="app.lockon.rustlab.qa"').Replace('android:name=".','android:name="app.lockon.rustlab.').Replace('rustlab.exchange','rustlab.qa.exchange').Replace('android:label="Lock On"','android:label="Lock On QA"') | Set-Content $manifest -Encoding utf8
        $sources=foreach($source in $sources){
            $copy=Join-Path $run (Split-Path $source -Leaf)
            (Get-Content $source -Raw -Encoding utf8).Replace('app.lockon.rustlab.exchange','app.lockon.rustlab.qa.exchange') | Set-Content $copy -Encoding utf8
            $copy
        }
    }
    & "$bt/aapt2.exe" link -I $jar -A $assets --manifest $manifest -o "$run/base.apk" "$run/resources.zip"
    javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$bt/core-lambda-stubs.jar;$jar" -d "$run/classes" @sources
    # Keep the D8 command below cmd.exe's limit even with many phone screen classes.
    jar cf "$run/ui.jar" -C "$run/classes" .
    & "$bt/d8.bat" --lib $jar --min-api 26 --output "$run/dex" "$run/ui.jar"
    jar uf "$run/base.apk" -C "$run/dex" classes.dex -C $run lib
    & "$bt/zipalign.exe" -f 4 "$run/base.apk" "$run/aligned.apk"
    $version=([xml](Get-Content AndroidManifest.xml -Raw)).manifest.versionName
    $apk="$PSScriptRoot/out/Lock-On-Lab-$version.apk"
    if ($TestProfile) {
        $apk="$PSScriptRoot/out/Lock-On-QA.apk"
        if (Test-Path -LiteralPath $apk) { $apk="$run/Lock-On-QA-$version.apk" }
    }
    if ($Release) {
        $apk="$PSScriptRoot/out/LockOn-$version-android.apk"
        if (Test-Path $apk) {throw 'Release file already exists. Choose a new version.'}
        $keys=Get-Content ../keystore.properties -Raw | ConvertFrom-StringData
        $env:LOCKON_RUST_PREV_STORE=$keys.previousStorePassword
        $env:LOCKON_RUST_PREV_KEY=$keys.previousKeyPassword
        $env:LOCKON_RUST_STORE=$keys.storePassword
        $env:LOCKON_RUST_KEY=$keys.keyPassword
        try {
            java -jar "$bt/lib/apksigner.jar" sign `
                --ks $keys.previousStoreFile --ks-key-alias $keys.previousKeyAlias --ks-pass env:LOCKON_RUST_PREV_STORE --key-pass env:LOCKON_RUST_PREV_KEY `
                --next-signer --ks $keys.storeFile --ks-key-alias $keys.keyAlias --ks-pass env:LOCKON_RUST_STORE --key-pass env:LOCKON_RUST_KEY `
                --lineage $keys.lineageFile --rotation-min-sdk-version 28 --out $apk "$run/aligned.apk"
        } finally {
            $env:LOCKON_RUST_PREV_STORE=$env:LOCKON_RUST_PREV_KEY=$env:LOCKON_RUST_STORE=$env:LOCKON_RUST_KEY=$null
        }
        & "$bt/apksigner.bat" verify --verbose $apk
        Get-Item $apk
        return
    }
    $ks="$HOME/.android/debug.keystore"
    if (!(Test-Path $ks)) {
        $ks="$PSScriptRoot/out/debug.keystore"
        if (!(Test-Path $ks)) {keytool -genkeypair -keystore $ks -storepass android -keypass android -alias androiddebugkey -keyalg RSA -validity 10000 -dname "CN=Android Debug"}
    }
    & "$bt/apksigner.bat" sign --ks $ks --ks-pass pass:android --ks-key-alias androiddebugkey --out $apk "$run/aligned.apk"
    & "$bt/apksigner.bat" verify --verbose $apk
    Get-Item $apk
} finally { Pop-Location }
