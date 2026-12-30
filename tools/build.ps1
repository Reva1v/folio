# Runs one Gradle build at a time on this PC, whichever worktree it is for: the memory is enough for one.
# pwsh tools/build.ps1 <worktree> <gradle arguments>
param([Parameter(Mandatory)][string]$Folder, [Parameter(ValueFromRemainingArguments)][string[]]$Tasks)
$lock = [Threading.Mutex]::new($false, 'Global\folio-gradle')
while ($true) {
    try { if ($lock.WaitOne(20000)) { break } } catch [Threading.AbandonedMutexException] { break }
    Write-Output "waiting for another Folio build $(Get-Date -Format HH:mm:ss)"
}
try {
    Set-Location $Folder
    & .\gradlew.bat @Tasks --console=plain
    $code = $LASTEXITCODE
} finally { $lock.ReleaseMutex() }
exit $code
