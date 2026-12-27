# On the computer, for the repo owner. Builds, pushes, and publishes a GitHub release. Every car with the app must then update.
param([string]$Notes = '')
. "$PSScriptRoot\common.ps1"
Set-Location $Root
if (-not (Test-Path (Join-Path $Root 'keys\alpha-home.jks'))) { Stop-With 'ไม่มีกุญแจใน keys จอรถจะไม่รับอัปเดตที่เซ็นด้วยกุญแจอื่น' }
if (Invoke-Native 'git' @('status', '--porcelain')) { Stop-With 'ยังมีไฟล์ที่ไม่ได้ commit ให้ commit ก่อน' }
& "$PSScriptRoot\build.ps1"
if ($LASTEXITCODE) { exit 1 }
$info = "$(Invoke-Native "$Sdk\build-tools\34.0.0\aapt2.exe" @('dump', 'badging', $Apk))"
if ($info -notmatch "versionName='([\d.]+)'") { Stop-With 'อ่านเลขเวอร์ชันไม่ได้' }
$tag = "v$($Matches[1])"
$o = Invoke-Native 'git' @('push', 'origin', 'HEAD'); if ($script:Code) { Stop-With "push ไม่สำเร็จ: $o" }
$file = Join-Path $Root 'build\notes.txt'; [IO.File]::WriteAllText($file, $Notes)
$sha = "$(Invoke-Native 'git' @('rev-parse', 'HEAD'))".Trim()
$o = Invoke-Native 'gh' @('release', 'create', $tag, $Apk, '--title', $tag, '--notes-file', $file, '--target', $sha)
if ($script:Code) { Stop-With "สร้าง release ไม่สำเร็จ: $o" }
Good "เผยแพร่ $tag แล้ว: $o"
