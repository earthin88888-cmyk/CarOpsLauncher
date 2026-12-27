# Run once on the computer. Downloads the build tools into .tools; nothing is installed system-wide.
. "$PSScriptRoot\common.ps1"
$ProgressPreference = 'SilentlyContinue'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
New-Item -ItemType Directory -Force $Tools | Out-Null

function Get-Zip($url, $name, $dest) {
    $zip = Join-Path $Tools "$name.zip"; $tmp = Join-Path $Tools "$name.tmp"
    if (Test-Path $tmp) { Remove-Item $tmp -Recurse -Force }
    Say "กำลังดาวน์โหลด $name ..."
    Invoke-WebRequest $url -OutFile $zip -UseBasicParsing
    Expand-Archive $zip $tmp -Force
    New-Item -ItemType Directory -Force (Split-Path $dest -Parent) | Out-Null
    Move-Item (Get-ChildItem $tmp -Directory | Select-Object -First 1).FullName $dest
    Remove-Item $zip, $tmp -Recurse -Force
    Good $name
}
if (-not (Test-Path "$Jdk\bin\javac.exe")) {
    Get-Zip 'https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse' 'jdk' $Jdk
}
$mgr = "$Sdk\cmdline-tools\latest\bin\sdkmanager.bat"
if (-not (Test-Path $mgr)) {
    Get-Zip 'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip' 'android-tools' "$Sdk\cmdline-tools\latest"
}
$env:JAVA_HOME = $Jdk
Say "`nGoogle จะแสดงเงื่อนไขการใช้งาน Android SDK อ่านแล้วพิมพ์ y ถ้ายอมรับ`n"
& $mgr "--sdk_root=$Sdk" --licenses
& $mgr "--sdk_root=$Sdk" 'platform-tools' 'platforms;android-34' 'build-tools;34.0.0'
foreach ($f in "$Sdk\platform-tools\adb.exe", "$Sdk\platforms\android-34\android.jar", "$Sdk\build-tools\34.0.0\aapt2.exe") {
    if (-not (Test-Path $f)) { Stop-With "ยังขาด $f อาจยังไม่ได้ยอมรับเงื่อนไข ให้รันใหม่อีกครั้ง" }
}
Good 'พร้อมแล้ว ไม่ต้องรันไฟล์นี้อีก'
