@echo off
REM Scarica il dataset "tables" del progetto Mentor (delegando a download-dataset.ps1).
REM Uso: scripts\download-dataset.bat [cartella-destinazione]
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0download-dataset.ps1" %*
exit /b %errorlevel%
