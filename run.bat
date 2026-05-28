@echo off
setlocal

cd /d "%~dp0"

if not exist data mkdir data

set "JAR_FILE="

if exist mdm-vk-bot-1.0.0.jar (
    set "JAR_FILE=mdm-vk-bot-1.0.0.jar"
)

if not defined JAR_FILE if exist target\mdm-vk-bot-1.0.0.jar (
    set "JAR_FILE=target\mdm-vk-bot-1.0.0.jar"
)

if not defined JAR_FILE (
    echo Application file was not found.
    echo Expected:
    echo   mdm-vk-bot-1.0.0.jar
    echo or:
    echo   target\mdm-vk-bot-1.0.0.jar
    echo.
    echo Build the project first: mvn clean package
    echo You can also build it in IntelliJ IDEA: Maven - Lifecycle - package.
    echo.
    pause
    exit /b 1
)

where java >nul 2>nul
if not errorlevel 1 (
    set "JAVA_CMD=java"
)

if not defined JAVA_CMD if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" (
    set "JAVA_CMD=%JAVA_HOME%\bin\java.exe"
)

if not defined JAVA_CMD (
    for /d %%D in ("%USERPROFILE%\.jdks\*") do (
        if not defined JAVA_CMD if exist "%%D\bin\java.exe" (
            set "JAVA_CMD=%%D\bin\java.exe"
        )
    )
)

if not defined JAVA_CMD (
    for /d %%D in ("%ProgramFiles%\JetBrains\IntelliJ IDEA*") do (
        if not defined JAVA_CMD if exist "%%D\jbr\bin\java.exe" (
            set "JAVA_CMD=%%D\jbr\bin\java.exe"
        )
    )
)

if not defined JAVA_CMD (
    echo Java was not found.
    echo Install Java JDK 17 or add Java to PATH.
    echo.
    echo If the project runs only from IntelliJ IDEA, Java is probably not available for .bat files yet.
    echo.
    pause
    exit /b 1
)

echo Starting MDM VK Bot...
echo Jar: %JAR_FILE%
echo Java: %JAVA_CMD%
echo.

"%JAVA_CMD%" -jar "%JAR_FILE%"

echo.
echo Application stopped.
pause

endlocal
