# Puts the factory home screen back. -Uninstall also removes CarOps and its data.
param([string]$Ip, [switch]$Uninstall)
. "$PSScriptRoot\common.ps1"
Connect-Car $Ip
if (-not (Restore-Home)) { Stop-With 'สลับกลับไม่สำเร็จ บนจอให้เข้า ตั้งค่า > แอป > แอปเริ่มต้น > แอปหน้าหลัก แล้วเลือกของเดิม' }
Good 'กลับไปใช้หน้าหลักเดิมแล้ว'
if ($Uninstall) {
    $o = Invoke-Adb 'uninstall' $Pkg
    if ("$o" -match 'Success') { Good 'ถอนการติดตั้ง CarOps แล้ว' } else { Warn "ถอนการติดตั้งไม่ได้: $o" }
}
