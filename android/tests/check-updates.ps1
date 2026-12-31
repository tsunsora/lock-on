#Requires -Version 7.3
param([string]$JsonJar)
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$work=New-Item -ItemType Directory -Force -Path "$PSScriptRoot/../out/update-tests"
# Android supplies org.json at runtime. The JVM tests share this pinned build.
if (!$JsonJar) {
    $JsonJar=Join-Path $work 'json-20250107.jar'
    if (!(Test-Path -LiteralPath $JsonJar)) {
        Invoke-WebRequest 'https://repo.maven.apache.org/maven2/org/json/json/20250107/json-20250107.jar' -OutFile $JsonJar
    }
    if ((Get-FileHash -LiteralPath $JsonJar -Algorithm SHA256).Hash -ne '85D4C1AB192D3117FD02C7FFF1EC0FE63ADE45CF56DEF7FE950EF060CF06E99F') {
        throw 'JSON test library failed verification'
    }
}
$java=if ($env:JAVA_HOME) {Join-Path $env:JAVA_HOME 'bin/java'} else {'java'}
$javac=if ($env:JAVA_HOME) {Join-Path $env:JAVA_HOME 'bin/javac'} else {'javac'}
$tests='UpdateRelease','SyncMerge','SyncTransport','CatalogPages','DeckDrafts'
$sources=foreach ($test in $tests) {
    "$PSScriptRoot/../src/$test.java"
    "$PSScriptRoot/${test}Test.java"
}
& $javac --release 8 -encoding UTF-8 -cp $JsonJar -d $work.FullName @sources
foreach ($test in $tests) {
    & $java -cp ($work.FullName+[IO.Path]::PathSeparator+$JsonJar) "app.lockon.rustlab.${test}Test"
}
