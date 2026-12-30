@echo off
setlocal
cd /d "%~dp0" || exit /b 1
chcp 65001 >nul
python.exe postgres_local.py check
set "RC=%ERRORLEVEL%"
pause
exit /b %RC%
