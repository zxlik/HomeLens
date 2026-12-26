@echo off
setlocal
pushd "%~dp0" || exit /b 1
set "MEDIA=%CD%\Win10"
if not "%~2"=="" set "MEDIA=%~f2"
set "FLAVOR=standard"
set "COMPAT=false"
if /i "%~1"=="win10" (
    set "FLAVOR=win10"
    set "COMPAT=true"
)
set "OUT=%CD%\publish\%FLAVOR%"
if not exist "%MEDIA%\tools\ffmpeg.exe" goto :missing
if not exist "%MEDIA%\tools\magick.exe" goto :missing
where dotnet.exe >nul 2>&1 || goto :sdk
dotnet --list-sdks | findstr /r "^10\. ^11\." >nul || goto :sdk
dotnet publish "Server\HomeLens.csproj" -c Release -r win-x64 -p:Win10Compat=%COMPAT% "-p:MediaRoot=%MEDIA%" -o "%OUT%"
if errorlevel 1 goto :fail
if not exist "%OUT%\HomeLens.exe" goto :fail
if not exist "%OUT%\tools\ffmpeg.exe" goto :missing
if not exist "%OUT%\tools\magick.exe" goto :missing
echo Published "%OUT%\HomeLens.exe"
popd
exit /b 0
:missing
echo Missing tools. Use the Dev archive or call build.cmd standard "D:\path\to\HomeLens-Windows"
goto :fail
:sdk
echo Install the .NET 10 SDK on the build computer.
:fail
popd
exit /b 1
