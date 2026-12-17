@echo off
setlocal
cd /d "%~dp0"
set "PY=%LOCALAPPDATA%\Programs\Python\Python311\python.exe"
if not exist "%PY%" set "PY=python"
if not defined AQUACONTROL_SERVICE_ACCOUNT (
  for %%F in ("%USERPROFILE%\Downloads\aquacontrol-7583a-firebase-adminsdk-*.json") do if exist "%%~fF" if not defined AQUACONTROL_SERVICE_ACCOUNT set "AQUACONTROL_SERVICE_ACCOUNT=%%~fF"
)
if not defined AQUACONTROL_SERVICE_ACCOUNT (
  echo Falta AQUACONTROL_SERVICE_ACCOUNT. Configura la ruta local al JSON de servicio; no lo copies al repositorio.
  pause
  exit /b 1
)
echo AQUACONTROL - SOLO SIMULACION ^| MODO M: TELEMETRIA Y CONTROL MANUAL
"%PY%" -u "%~dp0bridge_manual.py"
if errorlevel 1 pause
