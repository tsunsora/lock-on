#Requires -Version 7.3
param([Parameter(Mandatory)][string]$OutputPath)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$zip = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputPath)
if (Test-Path -LiteralPath $zip) { throw "Output exists: $zip" }

$version = (Select-String '^version = "([0-9.]+)"' "$root/Cargo.toml" | Select-Object -First 1).Matches[0].Groups[1].Value
$exe = Get-Item -LiteralPath "$root/target/release/lock-on.exe"
if ($exe.VersionInfo.ProductName -ne 'Lock On' -or $exe.VersionInfo.ProductVersion -ne $version) {
    throw "Rebuild the Lock On $version Windows executable before packaging."
}

# Include only release resources. The local directory can also contain decks and pairing keys.
$files = [ordered]@{
    'Lock On.exe'                    = $exe.FullName
    'data/catalog.json'              = "$root/local/catalog.json"
    'RUST_MIGRATION.md'              = "$root/docs/RUST_MIGRATION.md"
    'WebP notices.txt'               = "$root/licenses/libwebp-LICENSE.txt"
    'licenses/Quicksand-OFL.txt'     = "$root/licenses/Quicksand-OFL.txt"
    'licenses/Lucide-ISC.txt'        = "$root/licenses/Lucide-ISC.txt"
    'licenses/material-colors-MIT.txt' = "$root/licenses/material-colors-MIT.txt"
}
$catalog = Get-Content -LiteralPath $files['data/catalog.json'] -Raw | ConvertFrom-Json
if (!$catalog.cards.Count -or !$catalog.printings.Count) { throw 'Missing offline catalog entries.' }
foreach ($printing in $catalog.printings) {
    if (!$printing.artworkUrl) { continue }
    $url = [Text.Encoding]::UTF8.GetBytes($printing.artworkUrl)
    $key = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($url)).ToLowerInvariant()
    $files["data/artwork/$key"] = "$root/local/artwork/$key"
}
if (!($files.Keys -like 'data/artwork/*')) { throw 'No artwork URLs in the catalog.' }
foreach ($path in $files.Values) {
    $file = Get-Item -LiteralPath $path
    if (!$file.Length -or ($file.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw "Expected a nonempty regular file: $path"
    }
}

$note = @"
Lock On $version for Windows
Extract the entire folder into a writable location and open Lock On.exe.
Start with an empty library. Use Settings > Data & updates > Restore backups as copies > Import for a Lock On backup. See RUST_MIGRATION.md for private archives.
Lock On stores edits and pairing credentials inside data/native-profile.
Keep that folder private. Back up both libraries before syncing. Mirroring can replace an entire library.
Open Settings > Data & updates > App updates to check for new releases. Automatic installation on exit is optional.
This Windows build is unsigned.

Contains data from gcg-api (https://gcgapi.com), made available under the Open Database License (ODbL) v1.0.
Not affiliated with Bandai. Gundam, card text and card images are copyright Bandai.
"@

$null = [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($zip))
$archive = [IO.Compression.ZipFile]::Open($zip, [IO.Compression.ZipArchiveMode]::Create)
try {
    foreach ($entry in $files.GetEnumerator()) {
        $level = if ($entry.Key.StartsWith('data/artwork/')) {
            [IO.Compression.CompressionLevel]::NoCompression
        } else {
            [IO.Compression.CompressionLevel]::Optimal
        }
        $null = [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $entry.Value, $entry.Key, $level)
    }
    $writer = [IO.StreamWriter]::new($archive.CreateEntry("Read me.txt").Open())
    try { $writer.WriteLine($note) } finally { $writer.Dispose() }
} finally {
    $archive.Dispose()
}
Get-FileHash -LiteralPath $zip
