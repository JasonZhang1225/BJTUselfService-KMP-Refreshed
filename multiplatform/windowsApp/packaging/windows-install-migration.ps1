param(
    [Parameter(Mandatory = $true)][string]$InstallDir
)
# Launched asynchronously by the per-user MSI right after InstallFinalize so the
# installing msiexec has released the installer mutex before any cleanup runs.
# The installed application performs the actual detection/backup/one-UAC cleanup
# as the current standard user; this script never elevates by itself.
$ErrorActionPreference = 'Stop'
try {
    Start-Sleep -Milliseconds 400
    if (-not (Test-Path -LiteralPath $InstallDir -PathType Container)) { exit 0 }
    $exe = Get-ChildItem -LiteralPath $InstallDir -File -Filter '*.exe' | Select-Object -First 1
    if (-not $exe) { exit 0 }
    $process = Start-Process -FilePath $exe.FullName -ArgumentList '--bjtu-migrate-install','--retry' -WorkingDirectory $InstallDir -Wait -PassThru
    exit $process.ExitCode
} catch {
    exit 1
}
