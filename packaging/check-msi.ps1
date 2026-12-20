# Exercise actual MSI searches, conditions and component selection without
# installing anything. WiX 3 ships the DTF assembly beside candle.exe.
param(
    [Parameter(Mandatory)][string]$Msi,
    [string]$Wix
)
$ErrorActionPreference='Stop'
if (!$Wix) { $Wix=Join-Path $PSScriptRoot "../build/wix311" }
Add-Type -Path "$Wix/Microsoft.Deployment.WindowsInstaller.dll"
$package=(Resolve-Path -LiteralPath $Msi).Path
$scratch=Join-Path (Split-Path $PSScriptRoot) "local/msi-check-$([guid]::NewGuid())"

function Test-LockOnSetup {
    param(
        [string]$Case, [string]$Prior, [string]$Link,
        [switch]$UseDefault, [switch]$Registered, [switch]$Owned, [switch]$Kotlin,
        [switch]$Check, [switch]$Uncheck, [switch]$ExpectDesktop
    )
    $desktop=(New-Item -ItemType Directory -Path "$scratch/$Case").FullName
    if ($Link) { [IO.File]::WriteAllText("$desktop/$Link.lnk",'fixture') }
    $custom="$scratch\Custom path\Lock On\"
    # Ignore machine state. Never run the installation sequence.
    $session=[Microsoft.Deployment.WindowsInstaller.Installer]::OpenPackage($package,$true)
    try {
        $session['DesktopFolder']="$desktop\"
        $session.DoAction('AppSearch')
        # Substitute only the registry results and related products. Leave
        # the two real FileSearch results from the scratch desktop intact.
        foreach ($name in 'OLDNORMAL','OLDSIDEBYSIDE','OLDDESKTOP','OLDSIDEDESKTOP','PREVIOUSFOLDER') {
            $session[$name]=''
        }
        if ($Kotlin) { $session['KOTLIN_INSTALLED']='1' }
        if ($Prior) {
            $session['WIX_UPGRADE_DETECTED']=[guid]::NewGuid().ToString('B')
            $side=$Prior -eq 'side'
            $startMarker=if ($side) {'OLDSIDEBYSIDE'} else {'OLDNORMAL'}
            $desktopMarker=if ($side) {'OLDSIDEDESKTOP'} else {'OLDDESKTOP'}
            $session[$startMarker]='#1'
            if ($Registered) { $session['PREVIOUSFOLDER']=$custom }
            if ($Owned) { $session[$desktopMarker]='#1' }
        } elseif (!$UseDefault) {
            $session['INSTALLDIR']=$custom
        }
        foreach ($action in 'KeepDesktop','SetINSTALLDIR','UseLegacyFolder') {
            $condition=$session.Database.ExecuteScalar("SELECT ``Condition`` FROM InstallExecuteSequence WHERE Action='$action'")
            if (!$condition -or $session.Database.ExecuteScalar("SELECT ``Condition`` FROM InstallUISequence WHERE Action='$action'") -ne $condition) {
                throw "Inconsistent setup rule for $action"
            }
            if ($session.EvaluateCondition($condition)) { $session.DoAction($action) }
        }
        if ($session.Database.ExecuteScalar("SELECT Type FROM CustomAction WHERE Action='KeepDesktop'") -ne 307) {
            throw 'Shortcut initialization must run only once across UI and execution.'
        }
        if ($Check) { $session['DESKTOPSHORTCUT']='1' }
        if ($Uncheck) { $session['DESKTOPSHORTCUT']='' }
        foreach ($action in 'CostInitialize','FileCost','CostFinalize') { $session.DoAction($action) }
        $path=$session.GetTargetPath('INSTALLDIR')
        if ($UseDefault) {
            if (!$path.EndsWith('\Programs\Lock On\')) { throw "$Case changed the default folder" }
        } elseif ($Prior -and !$Registered) {
            if (!$path.EndsWith('\Programs\Lock On Native\')) { throw "$Case changed the legacy folder" }
        } elseif ($path -ne $custom) { throw "$Case lost the selected folder" }
        $expected=@('App', $(if ($Kotlin) {'SideBySideShortcuts'} else {'Shortcuts'}))
        if ($ExpectDesktop) { $expected+=$(if ($Kotlin) {'SideDesktopLink'} else {'DesktopLink'}) }
        foreach ($id in 'App','Shortcuts','SideBySideShortcuts','DesktopLink','SideDesktopLink') {
            $selected=$session.Components[$id].RequestState -eq 'Local'
            if ($selected -ne ($expected -contains $id)) { throw "$Case selected the wrong state for $id" }
        }
        "Passed $Case"
    } finally { $session.Dispose() }
}

Test-LockOnSetup fresh -UseDefault
Test-LockOnSetup custom
Test-LockOnSetup opt-in -Check -ExpectDesktop
Test-LockOnSetup legacy -Prior normal -Link 'Lock On' -ExpectDesktop
Test-LockOnSetup deleted -Prior normal
Test-LockOnSetup uncheck -Prior normal -Link 'Lock On' -Uncheck
Test-LockOnSetup opted-out -Prior normal -Registered -Link 'Lock On'
Test-LockOnSetup retained -Prior normal -Registered -Owned -Link 'Lock On' -ExpectDesktop
Test-LockOnSetup removed -Prior normal -Registered -Owned
Test-LockOnSetup kotlin-only -Prior side -Kotlin -Link 'Lock On'
Test-LockOnSetup side-by-side -Prior side -Kotlin -Link 'Lock On (Rust)' -ExpectDesktop
Test-LockOnSetup kotlin-removed -Prior side -Registered -Owned -Link 'Lock On (Rust)' -ExpectDesktop
Test-LockOnSetup kotlin-added -Prior normal -Registered -Owned -Kotlin -Link 'Lock On' -ExpectDesktop
