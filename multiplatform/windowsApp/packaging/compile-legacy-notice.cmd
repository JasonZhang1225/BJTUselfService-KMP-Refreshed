@echo off
setlocal
set "VSROOT="
set "VSWHERE=%ProgramFiles(x86)%\Microsoft Visual Studio\Installer\vswhere.exe"
for /f "usebackq delims=" %%i in (`"%VSWHERE%" -latest -products * -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath`) do set "VSROOT=%%i"
if not defined VSROOT exit /b 1
call "%VSROOT%\VC\Auxiliary\Build\vcvars64.bat" >nul
if errorlevel 1 exit /b 1
cl /nologo /utf-8 /O2 /MT /LD "%~dp0LegacyInstallNotice.cpp" /Fe:LegacyInstallNotice.dll /link msi.lib wtsapi32.lib advapi32.lib
if errorlevel 1 exit /b 1
cl /nologo /utf-8 /O2 /MT "%~dp0LegacyInstallNoticeTest.cpp" /Fe:LegacyInstallNoticeTest.exe /link msi.lib wtsapi32.lib advapi32.lib
if errorlevel 1 exit /b 1
.\LegacyInstallNoticeTest.exe
exit /b %errorlevel%
