#requires -Version 7
<#
.SYNOPSIS
Installs the LibreOffice engine for the module :exact into exact/payload (git-ignored).

.DESCRIPTION
Downloads the official F-Droid build of "LibreOffice Viewer" (org.documentfoundation.libreoffice, MPL-2.0), checks
it against the SHA-256 published in F-Droid's signed index, and takes out of it the native libraries and the data
LibreOfficeKit needs. The installed ABIs are exactly the requested ones.

That APK lacks the language tag data of liblangtag, without which LibreOffice refuses every tag such as «ru-RU» and
silently stays in English («$», a decimal point, month first). It is added from the source archive that LibreOffice
itself builds from, pinned to the SHA-256 in its download.lst.

.EXAMPLE
pwsh exact/fetch-payload.ps1
.EXAMPLE
pwsh exact/fetch-payload.ps1 -Abi arm64-v8a, x86_64
#>
param(
    # arm64-v8a (phones), x86_64 (emulator).
    [string[]] $Abi = @('arm64-v8a'),
    # Where the downloaded APKs are kept.
    [string] $CacheDir = (Join-Path $PSScriptRoot 'payload/.cache')
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

# `pwsh -File` passes "-Abi a,b" as one string.
$Abi = @($Abi | ForEach-Object { $_ -split ',' } | Select-Object -Unique)

$version = '26.2.7.3'
# Index of 2026-12-30: https://f-droid.org/repo/index-v2.json, itself named by the signed entry.jar.
$pins = @{
    'arm64-v8a' = @{ code = 135; sha256 = 'e921bfb14170824572eb1e33643538803681226427948c245084f5e6356c3775' }
    'x86_64'    = @{ code = 133; sha256 = '4c1162398ce8d96ff9dad91165945892f7f57428f3a59a08085d9dd39c125469' }
}
foreach ($name in $Abi) {
    if (-not $pins.ContainsKey($name)) { throw "unknown ABI $name, expected: $($pins.Keys -join ', ')" }
}
# Only the icons of LibreOffice's own interface; a conversion draws none.
$skip = @('assets/share/config/images_colibre.zip')

$payload = Join-Path $PSScriptRoot 'payload'
New-Item -ItemType Directory -Force $CacheDir | Out-Null

function Get-Apk([string] $abiName) {
    $pin = $pins[$abiName]
    $name = "org.documentfoundation.libreoffice_$($pin.code).apk"
    Get-Pinned $name "https://f-droid.org/repo/$name" $pin.sha256 'about 90 MB'
}

function Expand-Entry($entry, [string] $root, [string] $relative) {
    $target = [IO.Path]::GetFullPath((Join-Path $root $relative))
    if (-not $target.StartsWith([IO.Path]::GetFullPath($root))) { throw "unsafe path in the APK: $relative" }
    New-Item -ItemType Directory -Force (Split-Path $target) | Out-Null
    [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $target, $true)
}

# LANGTAG: LIBLANGTAG_TARBALL and LIBLANGTAG_SHA256SUM in download.lst of libreoffice-26.2.7.3.
$langtag = @{
    name = 'liblangtag-0.6.8'; sha256 = 'a96975b79ddd8fef6d9295c083fe3f1afa1a8898a57235d4069255ade44e5cf2'
}
# Where the engine on Android looks: <its data directory>/share/liblangtag.
$langtagFiles = @('language-subtag-registry.xml', 'common/bcp47/*.xml', 'common/supplemental/likelySubtags.xml',
    'common/supplemental/supplementalMetadata.xml')

# A file of the cache, downloaded unless it is there and whole.
function Get-Pinned([string] $name, [string] $url, [string] $sha256, [string] $size) {
    $file = Join-Path $CacheDir $name
    if (-not (Test-Path $file) -or (Get-FileHash $file -Algorithm SHA256).Hash -ne $sha256) {
        $part = "$file.part"
        Write-Host "Downloading $name ($size)"
        curl.exe -sSfL --retry 3 --speed-time 60 --speed-limit 10000 -o $part $url
        if ($LASTEXITCODE -ne 0) { throw "download of $name failed (curl $LASTEXITCODE)" }
        $actual = (Get-FileHash $part -Algorithm SHA256).Hash
        if ($actual -ne $sha256) {
            Remove-Item $part
            throw "SHA-256 of $name is $actual, expected $sha256"
        }
        Move-Item -Force $part $file
    }
    Write-Host "SHA-256 of $name is correct"
    $file
}

$apks = [ordered]@{}
foreach ($abiName in $Abi) { $apks[$abiName] = Get-Apk $abiName }
$langtagArchive = Get-Pinned "$($langtag.name).tar.bz2" "https://dev-www.libreoffice.org/src/$($langtag.name).tar.bz2" `
    $langtag.sha256 'about 1 MB'

$jni = Join-Path $payload 'jniLibs'
$assets = Join-Path $payload 'assets'
foreach ($old in $jni, $assets) { if (Test-Path $old) { Remove-Item -Recurse -Force $old } }

# The data is the same in every ABI's APK, so it is taken from the first one.
$unpack = [Collections.Generic.List[string]]::new()
$dataTaken = $false
foreach ($abiName in $apks.Keys) {
    $zip = [IO.Compression.ZipFile]::OpenRead($apks[$abiName])
    try {
        foreach ($entry in $zip.Entries) {
            $path = $entry.FullName
            if ($path.EndsWith('/')) { continue }
            if ($path.StartsWith("lib/$abiName/") -and $path.EndsWith('.so')) {
                Expand-Entry $entry $jni $path.Substring(4)
            }
            elseif (-not $dataTaken -and $path -match '^assets/(program|share|unpack)/' -and $path -notin $skip) {
                Expand-Entry $entry $assets $path.Substring(7)
                if ($path.StartsWith('assets/unpack/')) { $unpack.Add($path.Substring(14)) }
            }
        }
    }
    finally { $zip.Dispose() }
    $dataTaken = $true
    if (-not (Test-Path (Join-Path $jni "$abiName/liblo-native-code.so"))) {
        throw "no liblo-native-code.so for $abiName in the APK"
    }
}

# Copied into the engine's data directory with the rest of assets/unpack.
$extracted = Join-Path $CacheDir $langtag.name
if (Test-Path $extracted) { Remove-Item -Recurse -Force $extracted }
# Not the tar of Git Bash, which takes «C:» for the name of a computer.
& "$env:SystemRoot/System32/tar.exe" -xjf $langtagArchive -C $CacheDir
if ($LASTEXITCODE -ne 0) { throw "$($langtag.name).tar.bz2 was not unpacked (tar $LASTEXITCODE)" }
$data = Join-Path $extracted 'data'
foreach ($pattern in $langtagFiles) {
    $found = @(Get-ChildItem -File (Join-Path $data $pattern))
    if (-not $found) { throw "no $pattern in $($langtag.name)" }
    foreach ($file in $found) {
        $relative = 'share/liblangtag/' + [IO.Path]::GetRelativePath($data, $file.FullName).Replace('\', '/')
        $target = Join-Path $assets "unpack/$relative"
        New-Item -ItemType Directory -Force (Split-Path $target) | Out-Null
        Copy-Item $file.FullName $target
        $unpack.Add($relative)
    }
}
Remove-Item -Recurse -Force $extracted

# What the app reads at run time: the version, the ABIs present and the files to copy out of the APK.
$lines = @("version=$version") + @($apks.Keys | ForEach-Object { "abi=$_" }) +
    @($unpack | Sort-Object | ForEach-Object { "file=$_" })
[IO.File]::WriteAllText((Join-Path $assets 'exact-engine.txt'), ($lines -join "`n") + "`n")

$size = (Get-ChildItem -Recurse -File $jni, $assets | Measure-Object Length -Sum).Sum
Write-Host ("Installed LibreOffice $version ($($apks.Keys -join ', ')) into $payload, {0:N0} MB unpacked" -f ($size / 1MB))
