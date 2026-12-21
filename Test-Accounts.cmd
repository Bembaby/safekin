@echo off
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0infra\local\Show-TestAccounts.ps1"
if errorlevel 1 pause
