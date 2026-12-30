@echo off
setlocal EnableExtensions DisableDelayedExpansion
cd /d "%~dp0app" || exit /b 1
chcp 65001 >nul
set "PYTHONDONTWRITEBYTECODE=1"
set "PYTHONOPTIMIZE="
set "host=127.0.0.1"
set "port=5051"
set "slot=a"
set "db="
set "mode=%~1"
if defined mode goto direct
title ATB - Flight booking
echo.
echo    ATB    /    FLIGHT BOOKING
echo.
echo    1    Server
echo    2    Client - GUI
echo    3    Client - Terminal
echo    4    Server log
echo.
echo    T    Tools
echo    X    Exit
echo.
choice /c 1234TX /n /m "    Select: "
if errorlevel 6 exit /b 0
if errorlevel 5 goto tools
if errorlevel 4 goto log
if errorlevel 3 goto terminal
if errorlevel 2 goto gui
set "mode=server"
choice /c YN /m "Send real email via SMTP? N saves local .eml only"
if errorlevel 2 goto address
set "mode=mail"
goto address
:terminal
set "mode=cli"
goto address
:gui
set "mode=gui"
:address
set /p "host=Server IPv4 [Enter for 127.0.0.1]: "
set host | findstr /r /i /x "host=[0-9.][0-9.]*" >nul || goto invalid
if "%mode%"=="server" goto server
if "%mode%"=="mail" goto mail
choice /c AB /m "Client window A or B"
if errorlevel 2 set "slot=b"
goto run
:tools
echo 1  Follow raw server log
echo 2  Follow terminal client A log
echo 3  Follow terminal client B log
echo 4  Automated booking demo on localhost
echo 5  Build from source
echo 6  Run tests
choice /c 123456 /n /m "Select: "
if errorlevel 6 goto test
if errorlevel 5 goto build
if errorlevel 4 goto demo
if errorlevel 3 goto clientb
if errorlevel 2 goto clientlog
goto raw
:direct
if not "%~2"=="" set "host=%~2"
if not "%~3"=="" set "port=%~3"
if not "%~4"=="" set "slot=%~4"
set "db=%~4"
:run
for %%M in (server mail cli gui log raw clientlog demo build test) do if /i "%mode%"=="%%M" goto %%M
:invalid
echo Invalid option or IPv4 address.
goto fail
:server
title ATB SERVER - Flight commands
if not defined db set "db=atb_lab"
python.exe postgres_local.py lab "%host%" "%port%" "%db%"
goto done
:mail
title ATB SERVER - Flight commands and email
if not defined db set "db=mail_demo"
python.exe mail_server.py lab "%host%" "%port%" "%db%"
goto done
:cli
title ATB CLIENT - Terminal
if /i not "%slot%"=="a" if /i not "%slot%"=="b" goto invalid
if not exist "data\lab-client-%slot%" mkdir "data\lab-client-%slot%"
cd /d "data\lab-client-%slot%" || goto fail
"..\..\build\atb-client.exe" "%host%" "%port%" --log
goto done
:gui
title ATB CLIENT - GUI
java -Xms16m -Xmx256m --module-path fx --add-modules javafx.controls -cp "build;lib/*" Flights "%host%" "%port%" "%slot%"
goto done
:log
title ATB SERVER LOG - Read only
java -Xms16m -Xmx256m --module-path fx --add-modules javafx.controls -cp "build;lib/*" TraceView
goto done
:clientb
set "slot=b"
:clientlog
set "LOG=data\lab-client-%slot%\client.log"
goto watch
:raw
set "LOG=data\server.log"
:watch
echo Following %LOG% - demo credentials only. Press Ctrl+C to stop.
powershell.exe -NoProfile -Command "[Console]::OutputEncoding=[Text.Encoding]::UTF8; while (-not (Test-Path -LiteralPath $env:LOG)) { Start-Sleep -Milliseconds 300 }; Get-Content -LiteralPath $env:LOG -Encoding UTF8 -Wait"
goto done
:demo
if not exist data\demo mkdir data\demo
cd data\demo || goto fail
"..\..\build\atb-client.exe" "%host%" "%port%" --log --demo
goto result
:build
if not exist build mkdir build
javac -encoding UTF-8 -cp "lib/*" -d build server\*.java || goto fail
gcc -std=c11 -O2 -Wall -Wextra -static -D_WIN32_WINNT=0x0601 client\client.c client\vendor\cJSON.c -o build\atb-client.exe -lws2_32 -lole32 -lgdi32 -luser32 -lcomdlg32 || goto fail
javac -encoding UTF-8 --module-path fx --add-modules javafx.controls -cp "lib/*" -d build gui\*.java || goto fail
echo Build OK
goto result
:test
python.exe postgres_local.py check || goto fail
python.exe tests\launch_check.py || goto fail
python.exe tests\gui_check.py || goto fail
echo ALL CHECKS PASSED
:result
if errorlevel 1 goto fail
if "%~1"=="" pause
exit /b 0
:done
if not errorlevel 1 exit /b 0
:fail
echo ATB could not complete the operation. Check the message above.
if "%~1"=="" pause
exit /b 1
