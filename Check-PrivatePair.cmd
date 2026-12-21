@echo off
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0android\Verify-PrivateApk.ps1" -LocalFile -Pair
if errorlevel 1 (
    pause
    exit /b 1
)
pause
