@echo off
echo This resets the local family trial. Close the sender and any test accounts windows first.
echo Each check uses new fictional accounts and a disposable database.
choice /M "Run the full desktop family check"
if errorlevel 2 exit /b 0
if not errorlevel 1 exit /b 0
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0infra\local\Verify-Family.ps1" -Reset
if errorlevel 1 (
    pause
    exit /b 1
)
pause
