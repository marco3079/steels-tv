# Volta a tela inicial original da TV e remove o Steel's TV.
# Uso:  .\restaurar.ps1 -Ip 192.168.0.50
param([Parameter(Mandatory = $true)][string]$Ip)
$adb = Join-Path $env:LOCALAPPDATA "steels-tv-sdk\platform-tools\adb.exe"
if (-not (Test-Path $adb)) { $adb = "adb" }
& $adb connect "${Ip}:5555" | Out-Host
& $adb -s "${Ip}:5555" shell pm enable com.google.android.tvlauncher | Out-Host
& $adb -s "${Ip}:5555" shell pm uninstall br.steels.tv | Out-Host
& $adb -s "${Ip}:5555" shell input keyevent HOME
