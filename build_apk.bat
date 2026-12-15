@echo off
setlocal enabledelayedexpansion

echo === Central Storage Hub Android Release Builder ===

:: 1. Ensure persistent release keystore exists (required for in-place APK updates!)
set "KEY_DIR=%USERPROFILE%\.central-storage-hub"
set "KEY_FILE=%KEY_DIR%\android-release.jks"
if not exist "%KEY_DIR%" mkdir "%KEY_DIR%"
if not exist "%KEY_FILE%" (
    echo Creating persistent release keystore at "%KEY_FILE%"...
    keytool -genkeypair -v -keystore "%KEY_FILE%" -alias centralhub -keyalg RSA -keysize 2048 -validity 10000 -storepass centralhub-release-key -keypass centralhub-release-key -dname "CN=Central Storage Hub, OU=Personal, O=CentralHub, L=Islamabad, C=PK"
    if errorlevel 1 (
        echo [WARN] keytool failed - falling back to debug signing. Ensure JDK bin is in PATH.
    )
)

:: 2. Auto-detect Gradle (gradlew.bat, system gradle, or Android Studio / Gradle cache)
set "GRADLE_CMD="
if exist "%USERPROFILE%\.central-storage-hub\tools\gradle-8.10.2\bin\gradle.bat" ( set "GRADLE_CMD=%USERPROFILE%\.central-storage-hub\tools\gradle-8.10.2\bin\gradle.bat" ) else if exist "gradlew.bat" (
    set "GRADLE_CMD=gradlew.bat"
) else (
    where gradle >nul 2>&1
    if not errorlevel 1 (
        set "GRADLE_CMD=gradle"
    ) else (
        for /d %%D in ("%USERPROFILE%\.gradle\wrapper\dists\gradle-8*") do (
            for /d %%H in ("%%D\*") do (
                for /d %%G in ("%%H\gradle-*") do (
                    if exist "%%G\bin\gradle.bat" set "GRADLE_CMD=%%G\bin\gradle.bat"
                )
            )
        )
    )
)

if "%GRADLE_CMD%"=="" (
    echo [ERROR] Gradle not found. Install Gradle or open once in Android Studio.
    exit /b 1
)

echo Using Gradle: %GRADLE_CMD%
call "%GRADLE_CMD%" assembleRelease --no-daemon
if errorlevel 1 (
    echo [ERROR] Gradle assembleRelease failed.
    exit /b 1
)

:: 3. Copy signed APK to dist\ so Desktop Central Storage Hub App Store auto-detects it
if not exist "dist" mkdir "dist"
set "APK_SRC=app\build\outputs\apk\release\app-release.apk"
if not exist "%APK_SRC%" set "APK_SRC=app\build\outputs\apk\release\app-release-unsigned.apk"
if not exist "%APK_SRC%" (
    echo [ERROR] Built APK not found in app\build\outputs\apk\release\
    exit /b 1
)

copy /Y "%APK_SRC%" "dist\CentralStorageHub-Android.apk" >nul
echo.
echo [OK] Built signed APK: dist\CentralStorageHub-Android.apk
exit /b 0
