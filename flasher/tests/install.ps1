# As a person does: install, open, update while it is open, remove. usage: install.ps1 F25-Setup.exe [PICTURES]
param([string]$Setup, [string]$Shots)
$ErrorActionPreference = 'Stop'; $script:bad = 0
$Setup = (Resolve-Path $Setup).Path
function Test-That($what, $ok, $more = '') { if ($ok) { "ok   $what" } else { "FAIL $what $more"; $script:bad++ } }
function Save-Screen($name) {
    if (-not $Shots) { return }
    New-Item -ItemType Directory -Force $Shots | Out-Null
    Add-Type -AssemblyName System.Windows.Forms, System.Drawing
    $b = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds; $i = New-Object System.Drawing.Bitmap $b.Width, $b.Height
    $g = [System.Drawing.Graphics]::FromImage($i)
    try { $g.CopyFromScreen($b.Location, [System.Drawing.Point]::Empty, $b.Size); $i.Save((Join-Path (Resolve-Path $Shots).Path "$name.png")) } catch { "no picture: $_" }
}
$app = "$env:LOCALAPPDATA\Programs\F25Flasher\F25Flasher.exe"; $data = "$env:LOCALAPPDATA\F25Flasher"
# the wizard itself, seen once
$p = Start-Process $Setup -PassThru; Start-Sleep 6; Save-Screen '1-setup'
Get-Process | Where-Object { $_.ProcessName -like 'F25-Setup*' } | Stop-Process -Force; Start-Sleep 1
$p = Start-Process $Setup '/VERYSILENT /SUPPRESSMSGBOXES /NORESTART' -PassThru -Wait
Test-That 'it installs' ($p.ExitCode -eq 0 -and (Test-Path $app)) $p.ExitCode
$name = -join ([char[]](0x46, 0x32, 0x35, 0x20, 0x5E6, 0x5D5, 0x5E8, 0x5D1))             # its name (this file is read as ANSI)
Test-That 'its icon is on the desktop and in the menu' ((Test-Path "$([Environment]::GetFolderPath('Desktop'))\$name.lnk") -and (Test-Path "$([Environment]::GetFolderPath('Programs'))\$name.lnk"))
$run = Start-Process $app -PassThru; Start-Sleep 8; Save-Screen '2-open'
$run.Refresh()
Test-That 'it opens and stays open' (-not $run.HasExited -and $run.MainWindowHandle -ne 0)
Test-That 'without a crash' (-not (Select-String -Path "$data\logs\*" -Pattern 'crash' -Quiet))
Get-Content "$data\logs\*" | Select-Object -Last 12
$two = Start-Process $app -PassThru; $two.WaitForExit(15000) | Out-Null
Test-That 'a second one only brings the first to the front' ($two.HasExited -and -not $run.HasExited)
# (-Wait would wait for the program too, which the installer opens again)
$p = Start-Process $Setup '/SILENT /SUPPRESSMSGBOXES /NORESTART /again=1' -PassThru; $null = $p.Handle; $p.WaitForExit(90000) | Out-Null; Start-Sleep 6; Save-Screen '3-updated'
$run.Refresh(); $now = @(Get-Process F25Flasher -ErrorAction SilentlyContinue)
Test-That 'an update closes it, and it opens again by itself' ($p.ExitCode -eq 0 -and $run.HasExited -and $now.Count -eq 1) "$($p.ExitCode) $($run.HasExited) $($now.Count)"
$now | Stop-Process -Force; Start-Sleep 1
New-Item -ItemType Directory -Force "$data\versions\23" | Out-Null; Set-Content "$data\versions\23\x.img" 'x'
$u = Get-ChildItem "$env:LOCALAPPDATA\Programs\F25Flasher\unins*.exe" | Select-Object -First 1
Start-Process $u.FullName '/VERYSILENT /SUPPRESSMSGBOXES /NORESTART' -Wait; Start-Sleep 4
Test-That 'it is removed with everything it downloaded' (-not (Test-Path $app) -and -not (Test-Path $data)) "$(Test-Path $app) $(Test-Path $data)"
"$script:bad failed"; exit $script:bad
