@echo off
setlocal
REM Avvia la demo web interattiva (wrapper per scripts\web.ps1).
REM Uso: scripts\web.bat [-Index index] [-Port 8080]
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0web.ps1" %*
exit /b %errorlevel%
