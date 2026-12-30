@echo off
setlocal
set "HOST=%~1"
if not defined HOST set "HOST=127.0.0.1"
set "PORT=%~2"
if not defined PORT set "PORT=5051"
set "SLOT=%~3"
if not defined SLOT set "SLOT=a"
if /i "%SLOT%"=="a" goto slot_ok
if /i "%SLOT%"=="b" goto slot_ok
echo Choose session a or b as the third argument.
pause
exit /b 1

:slot_ok
set "WORK=%~dp0data\lab-client-%SLOT%"
if not exist "%WORK%" mkdir "%WORK%"
cd /d "%WORK%" || exit /b 1
set "CLIENT=%~dp0build\atb-client.exe"
if exist "%~dp0lab\atb-client.exe" set "CLIENT=%~dp0lab\atb-client.exe"
chcp 65001 >nul
"%CLIENT%" "%HOST%" "%PORT%" --trace
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" pause
exit /b %RC%
