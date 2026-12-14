# Instala o Steel's TV numa Android TV / Google TV pela rede e define como tela inicial.
# Uso:  .\instalar.ps1 -Ip 192.168.0.50
# Antes: na TV, ative Opções do desenvolvedor > Depuração USB (veja o README).
param(
    [Parameter(Mandatory = $true)][string]$Ip,
    [string]$Repo = "marco3079/steels-tv",
    [switch]$ManterTelaOriginal   # não desativa a tela inicial do Google
)
$ErrorActionPreference = "Stop"
$pasta = Join-Path $env:LOCALAPPDATA "steels-tv-sdk"
$adb = Join-Path $pasta "platform-tools\adb.exe"
if (-not (Test-Path $adb)) {
    $g = Get-Command adb -ErrorAction SilentlyContinue
    if ($g) { $adb = $g.Source }
    else {
        Write-Host "Baixando o ADB (ferramenta oficial do Google)..."
        New-Item -ItemType Directory -Force $pasta | Out-Null
        $zip = Join-Path $pasta "platform-tools.zip"
        Invoke-WebRequest "https://dl.google.com/android/repository/platform-tools-latest-windows.zip" -OutFile $zip
        Expand-Archive $zip -DestinationPath $pasta -Force
        Remove-Item $zip
    }
}
$apk = Join-Path $env:TEMP "SteelsTV.apk"
Write-Host "Baixando a última versão do Steel's TV..."
Invoke-WebRequest "https://github.com/$Repo/releases/download/latest/SteelsTV.apk" -OutFile $apk

& $adb connect "${Ip}:5555" | Out-Host
Write-Host "Se aparecer um aviso na TV, marque 'Sempre permitir' e confirme."
& $adb -s "${Ip}:5555" wait-for-device
& $adb -s "${Ip}:5555" install -r $apk | Out-Host
# permite que o próprio launcher instale as atualizações que baixar do GitHub
& $adb -s "${Ip}:5555" shell appops set br.steels.tv REQUEST_INSTALL_PACKAGES allow
& $adb -s "${Ip}:5555" shell cmd package set-home-activity br.steels.tv/.Home | Out-Null
if (-not $ManterTelaOriginal) {
    # a maioria das TVs ignora a troca enquanto a tela inicial do Google está ativa
    & $adb -s "${Ip}:5555" shell pm disable-user --user 0 com.google.android.tvlauncher | Out-Host
}
& $adb -s "${Ip}:5555" shell input keyevent HOME
Write-Host "Pronto. Para desfazer: .\restaurar.ps1 -Ip $Ip"
