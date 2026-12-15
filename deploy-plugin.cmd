@echo off
setlocal
cd /d "%~dp0"
title Build and Deploy Authenticator

set "JDK25=C:\Program Files\Eclipse Adoptium\jdk-25.0.5.10002-hotspot"
if exist "%JDK25%\bin\java.exe" (
    set "JAVA_HOME=%JDK25%"
    set "PATH=%JDK25%\bin;%PATH%"
)

echo Building and testing Authenticator...
cd /d "%~dp0Authenticator"
call gradlew.bat test shadowJar --no-daemon
if errorlevel 1 (
    echo [ERROR] Authenticator build or tests failed.
    pause
    exit /b 1
)

if not exist "%~dp0server\plugins" mkdir "%~dp0server\plugins"
copy /Y "%~dp0Authenticator\build\libs\Authenticator-1.0.0.jar" "%~dp0server\plugins\Authenticator-1.0.0.jar" >nul
if errorlevel 1 (
    echo [ERROR] Failed to copy Authenticator-1.0.0.jar to server\plugins\.
    pause
    exit /b 1
)

echo [OK] Authenticator-1.0.0.jar built and deployed to server\plugins\Authenticator-1.0.0.jar
pause
