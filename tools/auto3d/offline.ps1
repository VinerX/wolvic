param(
    [string]$Python = "python",
    [string]$Adb = "adb",
    [string]$Serial
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot/../..").Path
$folder = Join-Path $root 'Quest-Local'
$keyFile = Join-Path $folder 'cinema.key'
New-Item -ItemType Directory -Force -Path "$folder/Videos" | Out-Null
if (!(Test-Path -LiteralPath $keyFile)) {
    $bytes = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    [IO.File]::WriteAllText($keyFile, [BitConverter]::ToString($bytes).Replace('-', ''), [Text.Encoding]::ASCII)
}
$key = [IO.File]::ReadAllText($keyFile)
if ($key -notmatch '^[A-Fa-f0-9]{64}$') { throw 'Invalid pairing file' }
$device = @()
if ($Serial) { $device = @('-s', $Serial) }
$key | & $Adb @device shell "run-as com.igalia.wolvic.dev sh -c 'umask 077; mkdir -p files && cat > files/cinema.key'"
if ($LASTEXITCODE) { throw 'Install Wolvic Dev before pairing offline downloads.' }
$listener = Get-NetTCPConnection -LocalPort 49179 -LocalAddress 127.0.0.1 -State Listen -ErrorAction SilentlyContinue
if (!$listener) {
    $env:WOLVIC_ADB = (Get-Command $Adb).Source
    if (!$Serial) { $Serial = (& $Adb get-serialno).Trim() }
    $env:WOLVIC_SERIAL = $Serial
    $argsPy = '-I -u -c "import sys,runpy;sys.path.insert(0,''tools/auto3d'');runpy.run_path(''tools/auto3d/offline.py'',run_name=''__main__'')"'
    $proc = Start-Process -FilePath $Python -ArgumentList $argsPy -WorkingDirectory $root -WindowStyle Hidden -PassThru
    for ($i=0; $i -lt 20; $i++) {
        Start-Sleep -Milliseconds 250
        if ($proc.HasExited) { throw 'Queue failed to start' }
        $listener = Get-NetTCPConnection -LocalPort 49179 -LocalAddress 127.0.0.1 -State Listen -ErrorAction SilentlyContinue
        if ($listener) { break }
    }
}
if (!$listener) { throw 'Queue unavailable' }
$owner = Get-CimInstance Win32_Process -Filter ("ProcessId=" + $listener.OwningProcess)
if (!$owner.CommandLine.Contains('tools/auto3d/offline.py')) { throw 'Unexpected listener on 49179' }
& $Adb @device reverse localabstract:wolvic_offline tcp:49179
if ($LASTEXITCODE) { throw 'USB bridge unavailable' }
Write-Output "Offline queue ready. Output folder $folder\Videos"
