@echo off
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0infra\local\Check-Lab.ps1"
set "result=%errorlevel%"
pause
exit /b %result%
