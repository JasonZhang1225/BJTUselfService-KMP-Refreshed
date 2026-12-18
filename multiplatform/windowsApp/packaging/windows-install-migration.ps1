param(
    [Parameter(Mandatory = $true)][string]$InstallDir
)
# Launched asynchronously by the per-user MSI right after InstallFinalize so the
# installing msiexec has released the installer mutex before any cleanup runs.
# The installed application performs the actual detection/backup/one-UAC cleanup
# as the current standard user; this script never elevates by itself.
$ErrorActionPreference = 'Stop'
try {
    # Wait for the installing parent msiexec to release Global\_MSIExecute so
    # an elevated legacy uninstall never races into ERROR_INSTALL_ALREADY_RUNNING (1618).
    $deadline = [DateTime]::UtcNow.AddSeconds(15)
    while ([DateTime]::UtcNow -lt $deadline) {
        $busy = $false
        $mutex = $null
        try {
            if ([System.Threading.Mutex]::TryOpenExisting('Global\_MSIExecute', [ref]$mutex)) {
                $busy = $true
            }
        } catch [System.UnauthorizedAccessException] {
            # Mutex exists and is owned by Windows Installer / SYSTEM.
            $busy = $true
        } catch {
            $busy = $false
        } finally {
            if ($null -ne $mutex) { $mutex.Dispose() }
        }
        if (-not $busy) { break }
        Start-Sleep -Milliseconds 300
    }
    Start-Sleep -Milliseconds 300
    if (-not (Test-Path -LiteralPath $InstallDir -PathType Container)) { exit 0 }
    $exe = Get-ChildItem -LiteralPath $InstallDir -File -Filter '*.exe' | Select-Object -First 1
    if (-not $exe) { exit 0 }
    $process = Start-Process -FilePath $exe.FullName -ArgumentList '--bjtu-migrate-install','--retry' -WorkingDirectory $InstallDir -Wait -PassThru
    exit $process.ExitCode
} catch {
    exit 1
}
