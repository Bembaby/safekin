@echo off
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0SafeKin.ps1" -Android
if errorlevel 1 (
    pause
    exit /b 1
)
