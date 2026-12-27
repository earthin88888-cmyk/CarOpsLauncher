# In the car, first visit. Reads what we need to know; changes no settings.
param([string]$Ip)
. "$PSScriptRoot\common.ps1"
Connect-Car $Ip
$dir = Join-Path $Backup (Get-Date -Format 'yyyyMMdd-HHmmss')
New-Item -ItemType Directory -Force $dir | Out-Null
$orig = Save-OriginalHome
if ($orig) { Good "จำหน้าหลักเดิมไว้แล้ว: $orig" } else { Warn 'อ่านหน้าหลักเดิมไม่ได้' }
$reads = [ordered]@{
    'props'     = "getprop | grep -viE 'serial|imei|meid|mac|iccid|imsi|phone'"
    'display'   = 'wm size; wm density; dumpsys window displays'
    'packages'  = 'pm list packages -f'
    'disabled'  = 'pm list packages -d'
    'launchers' = 'cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER'
    'homes'     = 'cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME'
    'features'  = 'pm list features'
    'windows'   = 'settings get global enable_freeform_support; settings get global force_resizable_activities; dumpsys activity activities'
    'audio'     = 'dumpsys audio'
    'media'     = 'dumpsys media_session'
    'bright'    = 'settings get system screen_brightness; settings get system screen_brightness_mode'
}
foreach ($k in $reads.Keys) { Invoke-Car $reads[$k] | Set-Content (Join-Path $dir "$k.txt") -Encoding UTF8 }
if ($orig) { Invoke-Car "dumpsys package '$(($orig -split '/')[0])'" | Set-Content (Join-Path $dir 'factory-home.txt') -Encoding UTF8 }
Good 'เก็บข้อมูลเครื่องและรายชื่อแอปแล้ว'
Invoke-Car 'input keyevent KEYCODE_HOME' | Out-Null; Start-Sleep 2
Save-Screen (Join-Path $dir 'home.png'); Good 'ถ่ายภาพหน้าหลักเดิมแล้ว'

# Can Google Maps open in a window on this unit? Opens it once, then goes back Home.
$maps = Invoke-Car 'cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER com.google.android.apps.maps' |
    Where-Object { $_ -match '^\S+/\S+$' } | Select-Object -Last 1
if ($maps) {
    Invoke-Car 'am force-stop com.google.android.apps.maps' | Out-Null # A running one keeps its old window.
    Invoke-Car "am start --windowingMode 5 -n '$maps'" | Set-Content (Join-Path $dir 'maps-start.txt') -Encoding UTF8
    Start-Sleep 4
    Invoke-Car 'dumpsys activity activities' | Set-Content (Join-Path $dir 'maps-window.txt') -Encoding UTF8
    Save-Screen (Join-Path $dir 'maps.png')
    Invoke-Car 'input keyevent KEYCODE_HOME' | Out-Null
    Good 'ลองเปิด Google Maps แบบหน้าต่างแล้ว'
} else { Warn 'ไม่เจอ Google Maps ในเครื่อง' }
Say "`nเสร็จแล้ว ถอดสายและดับรถได้เลย ข้อมูลอยู่ที่ $dir"
