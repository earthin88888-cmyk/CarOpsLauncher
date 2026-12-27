@echo off
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\release.ps1" %*
pause
