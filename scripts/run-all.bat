@echo off
REM Pipeline completa: download -> statistiche -> indice -> statistiche indice -> valutazione.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0run-all.ps1" %*
exit /b %errorlevel%
