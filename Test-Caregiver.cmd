@echo off
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0infra\local\Open-Caregiver.ps1"
if errorlevel 1 (
    pause
    exit /b 1
)
