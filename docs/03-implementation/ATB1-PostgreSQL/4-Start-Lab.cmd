@echo off
setlocal
cd /d "%~dp0" || exit /b 1
set "HOST=%~1"
if not defined HOST set "HOST=127.0.0.1"
set "PORT=%~2"
if not defined PORT set "PORT=5051"
set "DB=%~3"
if not defined DB set "DB=atb_lab"
chcp 65001 >nul
python.exe postgres_local.py lab "%HOST%" "%PORT%" "%DB%"
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" pause
exit /b %RC%
