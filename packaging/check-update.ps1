#Requires -Version 7.3
# Run the embedded helper with harmless stand-ins in new per-test folders.
# Nothing is installed, registered or run against the user's installation.
$ErrorActionPreference='Stop'
$repo=Split-Path $PSScriptRoot
$work=[IO.Path]::Combine($repo,'local',"update-check-$([guid]::NewGuid())")
$null=[IO.Directory]::CreateDirectory($work)
$scriptText=Get-Content -LiteralPath "$repo/src/update_install.ps1" -Raw
$stub="$work/probe.exe"
@'
using System;
using System.IO;
class Probe {
    static int Main(string[] args) {
        var root = Environment.GetEnvironmentVariable("LOCKON_ROOT");
        // Setup needs exclusive access to the profile. The ZIP path must also
        // have released the lock by the time the app starts again.
        using (File.Open(Path.Combine(root, "data", "native-profile", "app.lock"),
                         FileMode.Open, FileAccess.Write, FileShare.None)) {}
        if (args.Length == 0) {
            File.WriteAllText(Path.Combine(root, "reopened"), "ok");
            return 0;
        }
        File.WriteAllText(Path.Combine(root, "arguments"), string.Join(" ", args));
        return int.Parse(Environment.GetEnvironmentVariable("TEST_SETUP_EXIT"));
    }
}
'@ | Set-Content -LiteralPath "$work\probe.cs"
& "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe" /nologo /target:winexe "/out:$stub" "$work\probe.cs"
if ($LASTEXITCODE) { throw 'Could not build the update probe.' }

function Test-LockOnUpdate {
    param([string]$Case, [switch]$Reopen, [int]$Result=0, [switch]$Corrupt, [switch]$Zip,
          [string]$Name='LockOn-26.12.59-setup.exe', [switch]$Reject)
    $root="$work\$Case & Lock On's folder"
    $cache="$root\data\app-updates"
    $profile="$root\data\native-profile"
    foreach ($path in $cache,$profile,"$root\data\artwork","$root\licenses") {
        $null=[IO.Directory]::CreateDirectory($path)
    }
    [IO.File]::WriteAllText("$profile\app.lock",'')
    [IO.File]::WriteAllText("$profile\decks",'saved')
    if ($Zip) {
        $Name='LockOn-26.12.59-windows.zip'
        $payload="$work\source-$Case"
        $null=[IO.Directory]::CreateDirectory("$payload\data")
        [IO.File]::WriteAllText("$payload\data\catalog.json",'catalog')
        [IO.File]::Copy($stub,"$payload\Lock On.exe")
        [IO.Compression.ZipFile]::CreateFromDirectory($payload,"$cache\$Name")
    } else {
        [IO.File]::Copy($stub,"$cache\$Name")
        [IO.File]::Copy($stub,"$root\Lock On.exe")
    }

    $digest=(Get-FileHash -LiteralPath "$cache\$Name").Hash.ToLowerInvariant()
    if ($Corrupt) { [IO.File]::AppendAllText("$cache\$Name",'changed') }
    $marker="$cache\install-failed.txt"
    [IO.File]::WriteAllText($marker,$digest)
    $start=[Diagnostics.ProcessStartInfo]::new()
    $start.FileName="$env:WINDIR\System32\WindowsPowerShell\v1.0\powershell.exe"
    $start.UseShellExecute=$false
    $start.CreateNoWindow=$true
    foreach ($arg in '-NoProfile','-NonInteractive','-WindowStyle','Hidden','-Command',$scriptText) {
        $start.ArgumentList.Add($arg)
    }
    $start.Environment['LOCKON_PARENT']='2147483647'
    $start.Environment['LOCKON_ROOT']=$root
    $start.Environment['LOCKON_ASSET']=$Name
    $start.Environment['LOCKON_DIGEST']=$digest
    $start.Environment['LOCKON_REOPEN']=if($Reopen){'1'}else{'0'}
    $start.Environment['TEST_SETUP_EXIT']="$Result"
    $process=[Diagnostics.Process]::Start($start)
    if (!$process.WaitForExit(30000)) { throw "$Case timed out" }
    $failed=$Reject -or $Corrupt -or $Result -notin 0,1602,3010
    if ($failed -ne ($process.ExitCode -ne 0)) { throw "$Case returned $($process.ExitCode)" }
    if ([IO.File]::Exists($marker) -ne ($failed -or $Result -eq 1602)) { throw "$Case failure marker" }
    if ($Reject -or $Corrupt -or $Zip) {
        if ([IO.File]::Exists("$root\arguments")) { throw "$Case launched setup" }
    } else {
        $expected=if ($Reopen) {'--update'} else {'--update --silent'}
        if ([IO.File]::ReadAllText("$root\arguments") -cne $expected) { throw "$Case command mismatch" }
    }
    if ($Reopen) {
        for ($i=0; $i -lt 50 -and ![IO.File]::Exists("$root\reopened"); $i++) { Start-Sleep -Milliseconds 100 }
    }
    if ([IO.File]::Exists("$root\reopened") -ne [bool]$Reopen) { throw "$Case relaunch mismatch" }
    if ([IO.File]::ReadAllText("$profile\decks") -ne 'saved') { throw "$Case changed the profile" }
    if ($Zip -and [IO.File]::ReadAllText("$root\data\catalog.json") -ne 'catalog') { throw "$Case failed ZIP extraction" }
    "Passed $Case"
}

Test-LockOnUpdate manual -Reopen
Test-LockOnUpdate automatic
Test-LockOnUpdate canceled -Reopen -Result 1602
Test-LockOnUpdate failed -Result 1603
Test-LockOnUpdate restart-required -Result 3010
Test-LockOnUpdate changed -Corrupt
Test-LockOnUpdate legacy -Name 'LockOn-26.12.59-windows.msi' -Reject
Test-LockOnUpdate unrelated -Name 'other.exe' -Reject
Test-LockOnUpdate portable -Zip -Reopen
