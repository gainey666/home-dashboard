# Adds Start Menu + Desktop shortcuts for Home Dashboard (Windows 10/11).
# Run from either:
#   - the packaged app folder (contains HomeDashboard.exe, bundles its own Java runtime), or
#   - the portable folder (contains lib\ and run_home_dashboard.bat; needs Java 17+ installed).
#   powershell -ExecutionPolicy Bypass -File install_windows.ps1 [-AppDir <folder>] [-Install]
#   -Install  copies the folder to %LOCALAPPDATA%\Programs\HomeDashboard first.
# Wall/TV use: tick "Kiosk mode" in Settings (or press F11) - it is remembered in config.json.
param([string]$AppDir = $PSScriptRoot, [switch]$Install)
$ErrorActionPreference = "Stop"
$src = (Resolve-Path $AppDir).Path
$dest = $src
if ($Install) {
    $dest = Join-Path $env:LOCALAPPDATA "Programs\HomeDashboard"
    New-Item -ItemType Directory -Force $dest | Out-Null
    Copy-Item -Path (Join-Path $src "*") -Destination $dest -Recurse -Force
}
$exe = Join-Path $dest "HomeDashboard.exe"
$icon = Join-Path $dest "home-dashboard.ico"
if (Test-Path $exe) {
    $target = $exe; $arguments = ""; if (-not (Test-Path $icon)) { $icon = $exe }
} else {
    $lib = Join-Path $dest "lib"
    if (-not (Test-Path $lib)) { throw "Neither HomeDashboard.exe nor lib\ found in $dest" }
    $javaw = $env:HOME_DASHBOARD_JAVA
    if (-not $javaw) {
        $cmd = Get-Command javaw.exe -ErrorAction SilentlyContinue
        if ($cmd) { $javaw = $cmd.Source }
        else {
            $jdk = Get-ChildItem (Join-Path $env:ProgramFiles "Eclipse Adoptium") -Directory -ErrorAction SilentlyContinue | Sort-Object Name -Descending |
                Where-Object { Test-Path (Join-Path $_.FullName "bin\javaw.exe") } | Select-Object -First 1
            if ($jdk) { $javaw = Join-Path $jdk.FullName "bin\javaw.exe" }
        }
    }
    if (-not $javaw) { throw "Java 17+ (javaw.exe) not found. Install Temurin 17/21 or set HOME_DASHBOARD_JAVA." }
    $target = $javaw
    $arguments = "-Xms16m -Xmx256m -Xss512k -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=48m -XX:MaxMetaspaceSize=128m -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30 -Dfile.encoding=UTF-8 -cp `"$lib\*`" homedashboard.desktop.MainKt"
    if (-not (Test-Path $icon)) { $icon = $javaw }
}
$shell = New-Object -ComObject WScript.Shell
$places = @((Join-Path ([Environment]::GetFolderPath("Programs")) "Home Dashboard.lnk"),
            (Join-Path ([Environment]::GetFolderPath("Desktop")) "Home Dashboard.lnk"))
foreach ($lnkPath in $places) {
    $lnk = $shell.CreateShortcut($lnkPath)
    $lnk.TargetPath = $target
    $lnk.Arguments = $arguments
    $lnk.WorkingDirectory = $dest
    $lnk.IconLocation = $icon
    $lnk.Description = "Home info dashboard: clock, weather, alerts, tropics, news"
    $lnk.Save()
    Write-Output "shortcut: $lnkPath"
}
