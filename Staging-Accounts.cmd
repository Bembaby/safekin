@echo off
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0infra\staging\Show-Accounts.ps1"
if errorlevel 1 pause
