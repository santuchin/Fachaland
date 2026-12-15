@echo off
setlocal
cd /d "%~dp0"
title Fachaland - Paper 26.3

REM ==========================================
REM Server RAM configuration
REM Adjust these values based on your PC's RAM
REM ==========================================
set "MIN_RAM=2G"
set "MAX_RAM=4G"

REM ==========================================
REM Locate Java 25 (Eclipse Temurin) or PATH
REM ==========================================
set "JAVA_EXE=C:\Program Files\Eclipse Adoptium\jdk-25.0.5.10002-hotspot\bin\java.exe"
if not exist "%JAVA_EXE%" (
    where java >nul 2>&1
    if errorlevel 1 (
        echo [ERROR] Java 25 was not found at "%JAVA_EXE%" or on the system PATH.
        echo Install Eclipse Temurin JDK 25 to run the Paper 26.3 server.
        pause
        exit /b 1
    )
    set "JAVA_EXE=java"
)

echo Starting Fachaland (Paper 26.3) with %MIN_RAM% - %MAX_RAM% RAM...
"%JAVA_EXE%" -Xms%MIN_RAM% -Xmx%MAX_RAM% --enable-native-access=ALL-UNNAMED -XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=200 -XX:+UnlockExperimentalVMOptions -XX:+DisableExplicitGC -XX:G1NewSizePercent=30 -XX:G1MaxNewSizePercent=40 -XX:G1HeapRegionSize=8M -XX:G1ReservePercent=20 -XX:G1HeapWastePercent=5 -XX:G1MixedGCCountTarget=4 -XX:InitiatingHeapOccupancyPercent=15 -XX:G1MixedGCLiveThresholdPercent=90 -XX:G1RSetUpdatingPauseTimePercent=5 -XX:SurvivorRatio=32 -XX:+PerfDisableSharedMem -XX:MaxTenuringThreshold=1 -Dusing.aikars.flags=https://mcflags.emc.gs -Daikars.new.flags=true -jar paper.jar --nogui

echo.
echo Server stopped.
pause
