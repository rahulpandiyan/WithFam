@echo off
cd /d "%~dp0"
if not exist "build\firebase-tools\node_modules\.bin\firebase.cmd" call npm.cmd install --prefix build\firebase-tools firebase-tools --no-audit --no-fund
call build\firebase-tools\node_modules\.bin\firebase.cmd login
call build\firebase-tools\node_modules\.bin\firebase.cmd login:list
pause
