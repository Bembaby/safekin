@echo off
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0infra\local\Open-Family.ps1" -Android -HealthSender -Reset
if errorlevel 1 (
    pause
    exit /b 1
)
