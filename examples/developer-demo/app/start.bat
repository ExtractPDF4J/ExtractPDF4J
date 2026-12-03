@echo off
cd /d "%~dp0"
py -3 setup_engine.py
if errorlevel 1 (pause & exit /b 1)
py -3 server.py
pause
