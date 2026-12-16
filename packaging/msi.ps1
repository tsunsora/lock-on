#Requires -Version 7.3
param(
    [Parameter(Mandatory)][string]$Zip,
    [Parameter(Mandatory)][string]$OutputPath,
    [string]$Wix="$PSScriptRoot/../build/wix311",
    [ValidatePattern('^[0-9a-fA-F]{40}$')][string]$SigningThumbprint,
    [ValidateSet('CurrentUser','LocalMachine')][string]$SigningStore='CurrentUser',
    [uri]$TimestampUrl='https://timestamp.digicert.com'
)
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$root=Split-Path $PSScriptRoot
$version=(Select-String '^version = "([0-9.]+)"' "$root/Cargo.toml" | Select-Object -First 1).Matches[0].Groups[1].Value
$output=$ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputPath)
if (Test-Path -LiteralPath $output) { throw "Output exists: $output" }
if ($PSBoundParameters.ContainsKey('SigningStore') -or $PSBoundParameters.ContainsKey('TimestampUrl') -or $PSBoundParameters.ContainsKey('SigningThumbprint')) {
    if (!$SigningThumbprint) { throw 'Supply -SigningThumbprint to use signing options.' }
    $cert=Get-ChildItem "Cert:\$SigningStore\My" -CodeSigningCert |
        Where-Object Thumbprint -eq $SigningThumbprint
    if (!$cert -or !$cert.HasPrivateKey -or $cert.NotBefore -gt (Get-Date) -or $cert.NotAfter -le (Get-Date)) {
        throw 'A current Windows code-signing certificate with its private key is required.'
    }
    if ($cert.Subject -eq $cert.Issuer -or !$cert.Verify()) {
        throw 'A trusted publisher certificate is required for the public MSI.'
    }
    if ($TimestampUrl.Scheme -ne 'https') { throw 'Use an HTTPS timestamp service.' }
    $tool=Get-Item "${env:ProgramFiles(x86)}\Windows Kits\10\bin\*\x64\signtool.exe" |
        Sort-Object { [version]$_.Directory.Parent.Name } -Descending | Select-Object -First 1
    if (!$tool) { throw 'Install Windows SDK SignTool.' }
}
function Set-LockOnPublisherSignature([string]$Path) {
    $storeArgs=@()
    if ($SigningStore -eq 'LocalMachine') { $storeArgs+='/sm' }
    & $tool.FullName sign @storeArgs /sha1 $SigningThumbprint /fd SHA256 /tr $TimestampUrl.AbsoluteUri /td SHA256 /d 'Lock On' $Path
    & $tool.FullName verify /pa /tw $Path
    $result=Get-AuthenticodeSignature -LiteralPath $Path
    if ($result.Status -ne 'Valid' -or !$result.TimeStamperCertificate -or $result.SignerCertificate.Thumbprint -ne $SigningThumbprint) {
        throw "Publisher or timestamp verification failed for $Path"
    }
}
$work=Join-Path $root "local/msi-$([guid]::NewGuid())"
$files=Join-Path $work 'files'
$icon=(Resolve-Path -LiteralPath "$root/assets/lock-on.ico").Path
$src=(Resolve-Path -LiteralPath $Zip).Path
[IO.Compression.ZipFile]::ExtractToDirectory($src,$files)
if ((Get-Content -LiteralPath "$files/Read me.txt" -First 1) -ne "Lock On $version for Windows") {
    throw 'The portable package version must match Cargo.toml.'
}
$exe=Join-Path $files 'Lock On.exe'
if ((Get-FileHash -LiteralPath $exe).Hash -ne (Get-FileHash -LiteralPath "$root/target/release/lock-on.exe").Hash) {
    throw 'The portable executable does not match the local release build.'
}
if ($SigningThumbprint) {
    # Only sign the staged copy of the locally built release binary.
    Set-LockOnPublisherSignature $exe
    $readme=Join-Path $files 'Read me.txt'
    (Get-Content $readme -Raw).Replace('This Windows build is unsigned.', 'This installer and its executable are digitally signed.') |
        Set-Content $readme -Encoding utf8
}
# Generate an explicit list of artwork files. Never harvest a running app directory.
$list=Join-Path $work 'artwork.wxi'
$art=Get-ChildItem -LiteralPath "$files/data/artwork" -File | Sort-Object Name
if (!$art.Count) { throw 'Missing offline artwork' }
$xml=[Xml.XmlWriter]::Create($list)
try {
    $xml.WriteStartElement('Include','http://schemas.microsoft.com/wix/2006/wi')
    foreach ($entry in $art) {
        if ($entry.Name -cnotmatch '^[0-9a-f]{64}$') { throw 'Unexpected artwork filename' }
        $xml.WriteStartElement('File')
        $xml.WriteAttributeString('Id',"Art_$($entry.Name)")
        $xml.WriteAttributeString('Source',$entry.FullName)
        $xml.WriteEndElement()
    }
    $xml.WriteEndElement()
} finally { $xml.Dispose() }
& "$PSScriptRoot/setup-art.ps1" -OutputDirectory $work
$obj=Join-Path $work 'windows.wixobj'
& "$Wix/candle.exe" -nologo -arch x64 "-dVersion=$version" "-dIcon=$icon" "-dBrand=$work" "-dFiles=$files" "-dArtList=$list" -out $obj "$PSScriptRoot/windows.wxs"
# This package is deliberately per-user. ICE91 otherwise warns for every artwork file.
& "$Wix/light.exe" -nologo -sice:ICE91 -ext "$Wix/WixUIExtension.dll" -cultures:en-us -loc "$PSScriptRoot/setup.wxl" -out "$work/LockOn.msi" $obj
if ($SigningThumbprint) { Set-LockOnPublisherSignature "$work/LockOn.msi" }
$null=[IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($output))
[IO.File]::Copy("$work/LockOn.msi",$output)
Get-FileHash -LiteralPath $output
