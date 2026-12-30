@echo off
setlocal
cd /d "%~dp0" || exit /b 1
set "HOST=%~1"
if not defined HOST set "HOST=127.0.0.1"
set "PORT=%~2"
if not defined PORT set "PORT=5050"
chcp 65001 >nul
if not exist "build\atb-client.exe" goto missing_build
build\atb-client.exe "%HOST%" "%PORT%" --trace
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" pause
exit /b %RC%

:missing_build
echo atb-client.exe is missing. Extract the full ATB1-Project.zip first.
pause
exit /b 1
