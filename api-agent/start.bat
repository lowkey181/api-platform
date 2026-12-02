@echo off
setlocal

rem Keep the Windows console and Python's stdout on UTF-8, so Chinese logs display correctly.
chcp 65001 >nul
set "PYTHONUTF8=1"
set "PYTHONIOENCODING=utf-8"

cd /d "%~dp0"
"%~dp0.venv\Scripts\python.exe" -m uvicorn app.main:app --reload --port 9100

endlocal
