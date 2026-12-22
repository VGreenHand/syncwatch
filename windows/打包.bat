@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"

set "VER=v1.0.3"

rem ============================================================
rem  打包成可分发压缩包：dist\一起看-windows-console-v1.0.3.zip
rem  对方解压后双击「启动观影.bat」即可，无需安装任何东西
rem
rem  ALWAYS rebuild before packaging. The old logic only compiled when
rem  syncwatch-win.exe was missing, so bumping AppVersion in ui.go and
rem  running this script shipped the previous binary.
rem  Keep added rem/echo lines ASCII-only: cmd.exe mis-parses UTF-8 text
rem  under chcp 65001 and can truncate the following line mid-character.
rem ============================================================

echo [1/3] 编译 syncwatch-win.exe ...
call build.bat <nul
if errorlevel 1 (
    echo ❌ 编译失败，无法打包（不会打旧二进制）
    pause
    exit /b 1
)
if not exist "syncwatch-win.exe" (
    echo ❌ 编译后仍未找到 syncwatch-win.exe，无法打包
    pause
    exit /b 1
)
if not exist "mpv\mpv.exe" (
    echo ❌ 未找到 mpv，先运行 fetch-mpv.ps1
    pause
    exit /b 1
)

set "DIST=%~dp0..\dist"
if not exist "%DIST%" mkdir "%DIST%"
set "ZIP=%DIST%\一起看-windows-console-%VER%.zip"
if exist "%ZIP%" del /q "%ZIP%"

echo [2/3] 收集文件到临时目录...
set "STAGE=%TEMP%\syncwatch-pkg"
if exist "%STAGE%" rmdir /s /q "%STAGE%"
mkdir "%STAGE%"
copy /y "syncwatch-win.exe" "%STAGE%" >nul
copy /y "启动观影.bat" "%STAGE%" >nul
copy /y "使用说明.txt" "%STAGE%" >nul
if exist "server.txt" (copy /y "server.txt" "%STAGE%" >nul) else (echo 警告：未找到 server.txt，分发包将使用内置地址)
xcopy "mpv" "%STAGE%\mpv\" /E /I /Y /Q >nul

echo [3/3] 压缩...
powershell -NoProfile -Command "Compress-Archive -Path '%STAGE%\*' -DestinationPath '%ZIP%' -Force"
if errorlevel 1 (
    echo ❌ 压缩失败
    pause
    exit /b 1
)
rmdir /s /q "%STAGE%"

echo.
for %%f in ("%ZIP%") do echo ✅ 打包完成：%%~ff  (%%~zf 字节)
echo.
echo 把该 zip 发给朋友，解压双击「启动观影.bat」即可。
pause
