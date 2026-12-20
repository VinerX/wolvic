param(
    [string]$Python = "python",
    [string]$Adb = "adb",
    [string]$Serial
)
$ErrorActionPreference = 'Stop'
Push-Location (Resolve-Path "$PSScriptRoot/../..")
$device = @()
if ($Serial) { $device = @('-s', $Serial) }
try {
    & $Adb @device get-state
    if ($LASTEXITCODE) { throw 'Connect the Quest and allow USB debugging.' }
    if (!$Serial) {
        $Serial = (& $Adb get-serialno).Trim()
        if ($LASTEXITCODE -or !$Serial) { throw 'Quest serial unavailable.' }
        $device = @('-s', $Serial)
    }
    & $Adb @device reverse localabstract:wolvic_auto3d tcp:49178
    if ($LASTEXITCODE) { throw 'USB bridge unavailable.' }
    $client = [System.Net.Sockets.TcpClient]::new()
    try {
        try {
            $client.Connect('127.0.0.1', 49178)
        } catch [System.Net.Sockets.SocketException] {
            if ($_.Exception.SocketErrorCode -ne 'ConnectionRefused') { throw }
        }
        if ($client.Connected) {
            $stream = $client.GetStream()
            $stream.ReadTimeout = 1500
            $hello = [Text.Encoding]::ASCII.GetBytes('W3D2')
            $stream.Write($hello, 0, 4)
            foreach ($byte in $hello) {
                if ($stream.ReadByte() -ne $byte) { throw 'Unexpected server on port 49178.' }
            }
            Write-Output 'Auto 3D server already running. USB reconnected.'
            return
        }
    } finally {
        $client.Dispose()
    }
    try {
        $env:WOLVIC_ADB = (Get-Command $Adb).Source
        $env:WOLVIC_SERIAL = $Serial
        $env:HF_HUB_OFFLINE = '1'
        & $Python -u -c "import sys,runpy;sys.path.insert(0,'tools/auto3d');runpy.run_path('tools/auto3d/server.py',run_name='__main__')"
        if ($LASTEXITCODE) { throw 'Depth server exited.' }
    } finally {
        & $Adb @device reverse --remove localabstract:wolvic_auto3d
    }
} finally {
    Pop-Location
}
