@echo off
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0infra\staging\Start-Sender.ps1"
if errorlevel 1 pause
