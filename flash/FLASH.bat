@echo off
setlocal EnableExtensions
cd /d "%~dp0"
title Infinity-X for Qin F25 - flasher
color 0B
echo.
echo  ==========================================================
echo     Infinity-X (Android 17) for Qin F25 - one click flasher
echo  ==========================================================
echo.

set "FB=fastboot.exe"
if not exist "%FB%" (
  where fastboot >nul 2>&1 && set "FB=fastboot"
)
if not exist "system.img" (
  echo  [!] system.img was not found next to this file.
  echo      Extract the .img.xz from the GitHub release here ^(7-Zip^) and name it system.img
  goto :fail
)

echo  Before you start:
echo   - The bootloader must be UNLOCKED.
echo   - Battery above 50%%.
echo   - Turn the phone OFF, then hold  Volume Down + Power  until FASTBOOT appears,
echo     and connect it to the computer with a USB cable.
echo.
pause

echo.
echo  [1/5] Looking for the phone...
set "SER="
for /f "tokens=1" %%a in ('%FB% devices 2^>nul') do set "SER=%%a"
if not defined SER (
  echo  [!] No phone in fastboot mode was found. Check the cable / driver and try again.
  goto :fail
)
echo        found: %SER%

echo.
echo  [2/5] Are you coming from the original (stock) firmware or a phone that never had a GSI?
choice /c YN /n /m "        Y = yes (also disable verification)   N = no, it already runs a GSI : "
if errorlevel 2 goto :skipvb
if not exist "vbmeta.img" (
  echo  [!] vbmeta.img is missing, cannot disable verification.
  goto :fail
)
%FB% --disable-verity --disable-verification flash vbmeta vbmeta.img || goto :fail
:skipvb

echo.
echo  [3/5] Switching to fastbootd (needed for the system partition)...
%FB% reboot fastboot
timeout /t 12 /nobreak >nul
%FB% devices

echo.
echo  [4/5] Flashing system.img (this takes a few minutes)...
%FB% flash system system.img || goto :fail

echo.
echo  [5/5] Erase all data?
echo        Needed when coming from stock or from a different ROM.
echo        NOT needed when updating Infinity-X (apps, photos and settings stay).
choice /c YN /n /m "        Y = erase everything   N = keep my data : "
if errorlevel 2 goto :keep
%FB% -w
:keep

echo.
echo  Done. Rebooting the phone...
%FB% reboot
echo.
echo  The first boot can take up to 5 minutes. Never choose "Factory data reset" if asked -
echo  turn the phone off instead and ask for help.
echo.
pause
exit /b 0

:fail
echo.
echo  Stopped. Nothing else was changed.
pause
exit /b 1
