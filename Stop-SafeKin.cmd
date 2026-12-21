@echo off
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0SafeKin.ps1" -Stop
if errorlevel 1 (
    pause
    exit /b 1
)
