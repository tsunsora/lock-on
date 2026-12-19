#Requires -Version 7.3
param(
    [Parameter(Mandatory)][string]$Msi,
    [Parameter(Mandatory)][string]$OutputPath,
    [string]$Wix="$PSScriptRoot/../build/wix311"
)
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$root=Split-Path $PSScriptRoot
$version=(Select-String '^version = "([0-9.]+)"' "$root/Cargo.toml" | Select-Object -First 1).Matches[0].Groups[1].Value
$output=$ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputPath)
if ([IO.Path]::GetExtension($output) -ne '.exe' -or (Test-Path -LiteralPath $output)) {
    throw 'Choose a new .exe filename for setup.'
}
$source=(Resolve-Path -LiteralPath $Msi).Path
Add-Type -Path "$Wix/Microsoft.Deployment.WindowsInstaller.dll"
$db=[Microsoft.Deployment.WindowsInstaller.Database]::new($source,[Microsoft.Deployment.WindowsInstaller.DatabaseOpenMode]::ReadOnly)
try {
    $required=@{ ProductName='Lock On'; ProductVersion=$version; UpgradeCode='{A01B66CC-35BB-4ED5-B8C7-A29930488CDB}' }
    foreach ($key in $required.Keys) {
        if ($db.ExecuteScalar("SELECT Value FROM Property WHERE Property='$key'") -ne $required[$key]) {
            throw "The MSI has an unexpected $key. Use the Lock On $version Windows package."
        }
    }
    $product=[guid]$db.ExecuteScalar("SELECT Value FROM Property WHERE Property='ProductCode'")
} finally { $db.Dispose() }

# Embed the original MSI so every install of this version uses the same ProductCode.
$hash=(Get-FileHash -LiteralPath $source -Algorithm SHA256).Hash
$publish=Join-Path $root "local/setup-$([guid]::NewGuid())"
dotnet publish "$PSScriptRoot/setup/LockOnSetup.csproj" -c Release -r win-x64 -o $publish `
    "-p:Version=$version" "-p:SetupMsi=$source" "-p:ProductCode=$product" "-p:MsiHash=$hash"
$exe=Get-Item "$publish/LockOnSetup.exe"
if (@(Get-ChildItem -LiteralPath $publish).Count -ne 1 -or $exe.VersionInfo.ProductVersion -ne $version) {
    throw 'Setup must be one self-contained executable matching the app version.'
}
$null=[IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($output))
[IO.File]::Copy($exe.FullName,$output)
Get-FileHash -LiteralPath $output
