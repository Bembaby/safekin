@echo off
echo SafeKin will rebuild and run the local verification suites.
echo The temporary family accounts, database and test sender will be reset.
echo A fresh set of fictional visit files will be saved under Local AppData.
echo Close the sender, accounts window and any SafeKin tabs before continuing.
echo This check uses separate phone and watch test profiles and the synthetic sender.
choice /M "Run the local verification and reset the temporary family trial"
if errorlevel 2 exit /b 0
if not errorlevel 1 exit /b 0
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0infra\local\Verify-All.ps1" -Reset
if errorlevel 1 (
    echo The verification stopped. Check the failed step above.
    pause
    exit /b 1
)
pause
