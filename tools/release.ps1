# Publishes Folio X.Y.Z as a GitHub release, which the installed app offers as an update.
# pwsh tools/release.ps1 0.2.0 -Notes notes.md [-DryRun]
# The app shows the notes up to their first heading: begin them with a few lines in Russian, then «### …» in English.
# Run it from a clean, pushed main that has the engine payload. -DryRun builds and checks the APK and stops before
# the commit: nothing is committed, tagged, pushed or published.
param(
    [Parameter(Mandatory)][string]$Version,
    [Parameter(Mandatory)][string]$Notes,
    [switch]$DryRun
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false

$repository = 'Reva1v/folio'
$package = 'app.folio'
# SHA-256 of the certificate the published APKs are signed with. A release signed otherwise cannot update anybody.
$certificate = 'bc03280e5e8559957d553cefc9daa780ba36147ec0e56047f81e4a3797caade0'
$trailer = 'Co-Authored-By: Claude Opus 5.6 <noreply@anthropic.com>'

function Assert-Exit($what) { if ($LASTEXITCODE -ne 0) { throw "$what failed with exit code $LASTEXITCODE" } }

# The version and the tree

if ($Version -notmatch '^(\d{1,4})\.(\d{1,2})\.(\d{1,2})$') { throw "The version is X.Y.Z with Y and Z below 100, not '$Version'" }
$code = [int]$Matches[1] * 10000 + [int]$Matches[2] * 100 + [int]$Matches[3]
$tag = "v$Version"
$notesFile = (Resolve-Path -LiteralPath $Notes).Path
if (-not (Get-Content -LiteralPath $notesFile -Raw).Trim()) { throw "The notes file is empty: $notesFile" }

$root = Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $root

$branch = git rev-parse --abbrev-ref HEAD; Assert-Exit 'git rev-parse'
if ($branch -ne 'main') { throw "Releases are made from main, this is '$branch'" }
if (git status --porcelain) { throw 'The tree is not clean' }
git fetch --quiet --tags origin; Assert-Exit 'git fetch'
if ((git rev-parse HEAD) -ne (git rev-parse origin/main)) { throw 'main and origin/main differ: pull or push first' }
if (git tag --list $tag) { throw "The tag $tag exists" }
if (-not $DryRun) { gh auth status *> $null; Assert-Exit 'gh auth status' }
if (-not (Test-Path 'exact/payload/assets/unpack/share/liblangtag')) {
    throw 'The engine payload is without its language data: run exact/fetch-payload.ps1 again'
}
if (-not (Test-Path 'exact/payload/jniLibs/arm64-v8a/liblo-native-code.so')) {
    throw 'No engine payload in exact/payload: the APK would miss LibreOffice. Run exact/fetch-payload.ps1'
}

$gradle = 'app/build.gradle.kts'
$text = Get-Content -LiteralPath $gradle -Raw
if ($text -notmatch 'versionCode = (\d+)') { throw "No versionCode in $gradle" }
if ($code -le [int]$Matches[1]) { throw "versionCode $code of $Version is not above the current $($Matches[1])" }

$committed = $false
try {
    $text = $text -replace 'versionCode = \d+', "versionCode = $code" -replace 'versionName = "[^"]*"', "versionName = `"$Version`""
    Set-Content -LiteralPath $gradle -Value $text -NoNewline

    # Build (tools/build.ps1 holds the lock of the one Gradle build)

    pwsh -NoProfile -File tools/build.ps1 $root ':app:assembleRelease'; Assert-Exit 'The build'
    $apk = Join-Path $root 'app/build/outputs/apk/release/app-release.apk'

    # What was built

    $sdk = $env:ANDROID_HOME
    if (-not $sdk -and (Test-Path 'local.properties')) {
        $sdk = (Get-Content 'local.properties' | Where-Object { $_ -like 'sdk.dir=*' }) -replace '^sdk\.dir=', '' -replace '\\(.)', '$1'
    }
    $tools = Get-ChildItem -Directory (Join-Path $sdk 'build-tools') | Sort-Object { [version]($_.Name -replace '-.*') } | Select-Object -Last 1
    $apksigner = Join-Path $tools.FullName 'apksigner.bat'
    $aapt2 = Join-Path $tools.FullName 'aapt2.exe'

    $signed = & $apksigner verify --print-certs $apk; Assert-Exit 'apksigner verify'
    $signers = @($signed | Select-String 'certificate SHA-256 digest: ([0-9a-f]{64})' | ForEach-Object { $_.Matches[0].Groups[1].Value } | Sort-Object -Unique)
    if ($signers.Count -ne 1 -or $signers[0] -ne $certificate) { throw "Signed with another certificate: $($signers -join ', ')" }

    $badging = & $aapt2 dump badging $apk; Assert-Exit 'aapt2 dump badging'
    $head = "package: name='$package' versionCode='$code' versionName='$Version'"
    if (-not ($badging | Where-Object { $_.StartsWith($head) })) { throw "The APK is not $head but $($badging[0])" }
    if ($badging -contains 'application-debuggable') { throw 'The APK is debuggable' }

    # A process that <processes> does not name keeps INTERNET, so none may be missing
    $tree = & $aapt2 dump xmltree --file AndroidManifest.xml $apk; Assert-Exit 'aapt2 dump xmltree'
    $declared = @(); $used = @(); $allowed = @(); $inside = -1; $current = $null
    foreach ($line in $tree) {
        if ($line -match '^(\s*)E: (\S+)') {
            $depth = $Matches[1].Length
            $element = $Matches[2]
            if ($element -eq 'processes') { $inside = $depth }
            elseif ($inside -ge 0 -and $depth -le $inside) { $inside = -1 }
            if ($inside -ge 0 -and $element -eq 'allow-permission') { $allowed += $current }
        }
        elseif ($line -match 'android:process\(0x[0-9a-f]+\)="([^"]*)"') {
            if ($inside -ge 0) { $current = $Matches[1]; $declared += $current } else { $used += $Matches[1] }
        }
    }
    $missing = @(@($used) + $package | Where-Object { $declared -notcontains $_ } | Sort-Object -Unique)
    if ($missing) { throw "Processes missing from <processes>, they would have the network: $($missing -join ', ')" }
    if (($allowed -join ',') -ne ':update') { throw "Only :update may be allowed the network, the manifest allows: $($allowed -join ', ')" }

    $out = Join-Path $root 'app/build/release'
    New-Item -ItemType Directory -Force $out | Out-Null
    $asset = Join-Path $out "Folio-$Version.apk"
    Copy-Item -LiteralPath $apk -Destination $asset -Force
    $sha = (Get-FileHash -LiteralPath $asset -Algorithm SHA256).Hash.ToLowerInvariant()
    $size = (Get-Item -LiteralPath $asset).Length
    Write-Output "Checked: $asset, $size bytes, sha256 $sha, versionCode $code"
    $assets = @($asset)

    # The profile the installer compiles by (the app takes a release without it too). The build lists a .dm for each
    # range of Android versions; the app's minSdk is 31, so the one that reaches the newest serves every phone.
    $built = Split-Path -Parent $apk
    $listed = (Get-Content -LiteralPath (Join-Path $built 'output-metadata.json') -Raw | ConvertFrom-Json).baselineProfiles |
        Sort-Object maxApi | Select-Object -Last 1
    if ($listed) {
        $dm = Join-Path $out "Folio-$Version.dm"
        Copy-Item -LiteralPath (Join-Path $built $listed.baselineProfiles[0]) -Destination $dm -Force
        $assets += $dm
        Write-Output "With: $dm, $((Get-Item -LiteralPath $dm).Length) bytes"
    } else { Write-Warning 'The build made no .dm: the release goes without it' }

    if ($DryRun) {
        Write-Output 'Dry run: stopped before the commit, the version in the tree is put back'
        return
    }

    # Publishing

    git add -- $gradle; Assert-Exit 'git add'
    git commit --quiet -m "chore(release): $tag" -m $trailer; Assert-Exit 'git commit'
    $committed = $true
} finally {
    if (-not $committed) { git checkout --quiet -- $gradle }
}

git tag $tag; Assert-Exit 'git tag'
git push --atomic origin main $tag; Assert-Exit 'git push'
gh release create $tag @assets --repo $repository --title "Folio $Version" --notes-file $notesFile --latest --verify-tag
Assert-Exit 'gh release create'

# What the app will see: asked without a token, as the app asks
$seen = $null
foreach ($try in 1..12) {
    try {
        $latest = Invoke-RestMethod "https://api.github.com/repos/$repository/releases/latest" -Headers @{ 'User-Agent' = 'Folio-Android' }
        $seen = $latest.assets | Where-Object { $_.name -eq "Folio-$Version.apk" }
        if ($latest.tag_name -eq $tag -and $seen.digest -eq "sha256:$sha" -and $seen.size -eq $size) {
            Write-Output "Published: $($latest.html_url)"
            return
        }
    } catch { Write-Output "GitHub API: $($_.Exception.Message)" }
    Start-Sleep -Seconds 5
}
throw "The release is published, but the API does not show Folio-$Version.apk with the digest sha256:$sha (it shows '$($seen.digest)'). The app refuses such an update: look at the release."
