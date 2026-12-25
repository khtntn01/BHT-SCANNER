@echo off
cd /d "%~dp0\.."
"C:\Program Files\Android\Android Studio\jbr\bin\java.exe" tools\BhtKeyTool.java %*
if "%~1"=="" pause
