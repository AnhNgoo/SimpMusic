@echo off
REM Offline upstream-identity MSIX installer (NOT the personal AG Player installer). Install the verified signer certificate separately if required.
REM Never uninstall another package, downgrade, or force-close the running player.
setlocal EnableExtensions DisableDelayedExpansion
set "AG_INSTALL_DIR=%~dp0"

powershell.exe -NoProfile -Command "$ErrorActionPreference = 'Stop'; try { $files = @(Get-ChildItem -LiteralPath $env:AG_INSTALL_DIR -Filter 'simpmusic-*.msix' -File); if ($files.Count -ne 1) { throw 'Keep exactly one intended MSIX in the installer folder.' }; Write-Host ('Package: ' + $files[0].FullName); Add-AppxPackage -Path $files[0].FullName -ErrorAction Stop; Write-Host 'Installation succeeded. Open the app from Start.'; exit 0 } catch { Write-Host ('Installation failed without uninstalling any existing package: ' + $_.Exception.Message); Write-Host 'Check the expected publisher/signing certificate, app version, and close the app before retrying.'; exit 1 }"
set "INSTALL_EXIT=%ERRORLEVEL%"
pause
exit /b %INSTALL_EXIT%
