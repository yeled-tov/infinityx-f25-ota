# Builds the program with the compiler that every Windows has. usage: build.ps1 OUT_DIR
param([string]$Out = 'out')
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
New-Item -ItemType Directory -Force $Out | Out-Null
$fw = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319'
$refs = 'System.dll', 'System.Core.dll', 'System.Management.dll', 'System.Xaml.dll', 'System.Windows.Forms.dll', 'System.IO.Compression.dll', 'System.IO.Compression.FileSystem.dll', 'WPF\PresentationCore.dll', 'WPF\PresentationFramework.dll', 'WPF\WindowsBase.dll' | ForEach-Object { '/r:' + (Join-Path $fw $_) }
$src = Get-ChildItem (Join-Path $here 'src\*.cs') | ForEach-Object { $_.FullName }
$data = "/resource:$here\src\Look.xaml,Look.xaml", "/resource:$here\data\vbmeta.gz,vbmeta.gz", "/resource:$here\data\fresh.gz,fresh.gz", "/resource:$here\data\back.apk,back.apk", "/resource:$here\phone\back.sh,back.sh"
$common = '/nologo', '/optimize+', '/platform:anycpu', '/warn:4', '/codepage:65001'
& "$fw\csc.exe" $common /target:winexe "/out:$Out\F25Flasher.exe" "/win32icon:$here\data\icon.ico" "/win32manifest:$here\data\app.manifest" /main:F25Flasher.Start $refs $data $src
if ($LASTEXITCODE) { exit 1 }
# the same program with its tests, and the stand-ins for Google's tools
$tests = Get-ChildItem (Join-Path $here 'tests\Tests*.cs') | ForEach-Object { $_.FullName }
& "$fw\csc.exe" $common /target:exe "/out:$Out\Tests.exe" "/win32manifest:$here\data\app.manifest" /main:F25Flasher.Tests $refs $data $src $tests
if ($LASTEXITCODE) { exit 1 }
New-Item -ItemType Directory -Force "$Out\fake" | Out-Null
& "$fw\csc.exe" $common /target:exe "/out:$Out\fake\adb.exe" $refs "$here\tests\Fake.cs"
if ($LASTEXITCODE) { exit 1 }
Copy-Item "$Out\fake\adb.exe" "$Out\fake\fastboot.exe" -Force
New-Item -ItemType Directory -Force "$Out\fake\sp" | Out-Null
& "$fw\csc.exe" $common /target:exe "/out:$Out\fake\sp\flash_tool.exe" "$here\tests\FakeTool.cs"
if ($LASTEXITCODE) { exit 1 }
foreach ($f in 'MTK_AllInOne_DA.bin', 'console_mode.xsd') { Set-Content "$Out\fake\sp\$f" 'a stand-in' }
