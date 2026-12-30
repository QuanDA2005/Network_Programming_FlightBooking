@echo off
setlocal
cd /d "%~dp0" || exit /b 1
set "HOST=%~1"
if not defined HOST set "HOST=127.0.0.1"
set "PORT=%~2"
if not defined PORT set "PORT=5050"
chcp 65001 >nul
build\atb-client.exe "%HOST%" "%PORT%" --trace --demo
set "RC=%ERRORLEVEL%"
pause
exit /b %RC%
