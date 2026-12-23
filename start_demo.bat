@echo off
chcp 65001 >nul
cd /d "%~dp0"
set PYTHONUTF8=1
python -m backend.microsense_backend --open-browser
if errorlevel 1 pause

