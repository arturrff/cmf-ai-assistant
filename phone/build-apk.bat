@echo off
cd /d "%~dp0"
gradle assembleDebug
if errorlevel 1 (
  echo.
  echo Build failed. Check JDK 17, Android SDK Platform 35, and Gradle installation.
  pause
  exit /b 1
)
echo.
echo APK: app\build\outputs\apk\debug\app-debug.apk
pause
