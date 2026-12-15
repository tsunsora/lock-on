# Embedded in Lock On. No part of the script comes from the release.
$ErrorActionPreference = 'Stop'
$root = $env:LOCKON_ROOT
$cache = [IO.Path]::Combine($root,'data','app-updates')
$file = [IO.Path]::Combine($cache,$env:LOCKON_ASSET)
$reopen = $env:LOCKON_REOPEN -eq '1'

function Install-LockOnPortable([IO.Stream]$source) {
    Add-Type -AssemblyName System.IO.Compression
    $stage = [IO.Path]::Combine($cache,[guid]::NewGuid().ToString('N'))
    $old = [IO.Path]::Combine($stage,'old')
    $new = [IO.Path]::Combine($stage,'new')
    $keep = $false
    $names = [Collections.Generic.List[string]]::new()
    $applied = [Collections.Generic.List[string]]::new()
    $null = [IO.Directory]::CreateDirectory($stage)
    try {
        # Never permit a junction in a destination directory. All allowed
        # subfolders are created by the original portable distribution.
        foreach ($dir in 'data','data/artwork','licenses') {
            if ([IO.File]::GetAttributes([IO.Path]::Combine($root,$dir)) -band [IO.FileAttributes]::ReparsePoint) {
                throw 'An application folder is a link. Update the portable copy manually.'
            }
            $null = [IO.Directory]::CreateDirectory([IO.Path]::Combine($new,$dir))
            $null = [IO.Directory]::CreateDirectory([IO.Path]::Combine($old,$dir))
        }
        $archive = [IO.Compression.ZipArchive]::new($source,[IO.Compression.ZipArchiveMode]::Read,$true)
        try {
            $size = 0L
            foreach ($entry in $archive.Entries) {
                $name = $entry.FullName
                if ($name -cnotmatch '\A(?:Lock On\.exe|Read me\.txt|RUST_MIGRATION\.md|WebP notices\.txt|data/catalog\.json|data/artwork/[0-9a-f]{64}|licenses/(?:Quicksand-OFL|Lucide-ISC|material-colors-MIT)\.txt)\z') {
                    throw 'Unexpected file in the portable update.'
                }
                $size += $entry.Length
                if ($size -gt 1GB -or $entry.Length -le 0 -or $names.Count -ge 20000) {
                    throw 'Invalid portable update size.'
                }
                # CreateNew rejects duplicates, including Windows case collisions.
                $output = [IO.File]::Open([IO.Path]::Combine($new,$name),[IO.FileMode]::CreateNew)
                try {
                    $inputStream = $entry.Open()
                    try { $inputStream.CopyTo($output) } finally { $inputStream.Dispose() }
                    if ($output.Length -ne $entry.Length) { throw 'Incomplete update file.' }
                } finally { $output.Dispose() }
                if ($name -cne 'Lock On.exe') { $names.Add($name) }
            }
            if (![IO.File]::Exists([IO.Path]::Combine($new,'Lock On.exe')) -or !$names.Contains('data/catalog.json')) {
                throw 'The portable update is incomplete.'
            }
            $names.Add('Lock On.exe')
        } finally { $archive.Dispose() }

        # Move the executable last. A blocked file rolls the other files
        # back in reverse order. Profiles are never part of this list.
        try {
            foreach ($name in $names) {
                $dest = [IO.Path]::Combine($root,$name)
                if ([IO.File]::Exists($dest)) {
                    [IO.File]::Move($dest,[IO.Path]::Combine($old,$name))
                }
                $applied.Add($name)
                [IO.File]::Move([IO.Path]::Combine($new,$name),$dest)
            }
        } catch {
            $keep = $true
            $applied.Reverse()
            foreach ($name in $applied) {
                $dest = [IO.Path]::Combine($root,$name)
                $backup = [IO.Path]::Combine($old,$name)
                $fresh = [IO.Path]::Combine($new,$name)
                if (![IO.File]::Exists($fresh)) { [IO.File]::Move($dest,$fresh) }
                if ([IO.File]::Exists($backup)) { [IO.File]::Move($backup,$dest) }
            }
            $keep = $false
            throw
        }
    } finally {
        # Only remove this attempt's private staging area. Preserve backups
        # for manual recovery if the rollback itself was interrupted.
        if (!$keep -and [IO.Path]::GetDirectoryName([IO.Path]::GetFullPath($stage)) -eq $cache -and
            [IO.Path]::GetFileName($stage) -cmatch '\A[0-9a-f]{32}\z') {
            Remove-Item -LiteralPath $stage -Recurse -Force -ErrorAction SilentlyContinue
        }
    }
}

try {
    $parent = Get-Process -Id ([int]$env:LOCKON_PARENT) -ErrorAction SilentlyContinue
    if ($parent -and !$parent.WaitForExit(60000)) { throw 'Lock On is still running.' }
    $lock = [IO.File]::Open([IO.Path]::Combine($root,'data','native-profile','app.lock'),[IO.FileMode]::Open,[IO.FileAccess]::Write,[IO.FileShare]::None)
    try {
        # The same read-only handle stays open while applying the package.
        $source = [IO.File]::OpenRead($file)
        try {
            $hash = [Security.Cryptography.SHA256]::Create()
            try { $actual = [BitConverter]::ToString($hash.ComputeHash($source)).Replace('-','') }
            finally { $hash.Dispose() }
            if ($actual -ne $env:LOCKON_DIGEST) { throw 'The download changed. Download the update again.' }
            $source.Position = 0
            if ([IO.Path]::GetExtension($file) -eq '.msi') {
                $installer = [Diagnostics.ProcessStartInfo]::new()
                $installer.FileName = [IO.Path]::Combine([Environment]::SystemDirectory,'msiexec.exe')
                $installer.UseShellExecute = $false
                $installer.Arguments = '/i "{0}" /passive /norestart' -f $file
                $process = [Diagnostics.Process]::Start($installer)
                $process.WaitForExit()
                if ($process.ExitCode -notin 0,3010) { throw ('Windows Installer returned ' + $process.ExitCode) }
            } else {
                Install-LockOnPortable $source
            }
        } finally { $source.Dispose() }
        [IO.File]::Delete([IO.Path]::Combine($cache,'install-failed.txt'))
    } finally { $lock.Dispose() }
    if ($reopen) {
        $app = [Diagnostics.ProcessStartInfo]::new()
        $app.FileName = [IO.Path]::Combine($root,'Lock On.exe')
        $app.WorkingDirectory = $root
        $app.UseShellExecute = $false
        $null = [Diagnostics.Process]::Start($app)
    }
} catch {
    if ($reopen) {
        $message = $_.Exception.Message
        Add-Type -AssemblyName System.Windows.Forms
        $null = [Windows.Forms.MessageBox]::Show($message,'Lock On update',0,48)
    }
    exit 1
}
