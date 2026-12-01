@echo off
cd /d "%~dp0signal-worker"
echo Deploying the Wayfire friends server to Cloudflare. A browser window opens the first time: log in and press Allow.
call npx wrangler deploy
if errorlevel 1 (
  echo.
  echo DEPLOY FAILED. Copy the error text above and send it to Claude.
  pause
  exit /b 1
)
echo.
echo Done. Copy the address ending in workers.dev from the lines above into config.json as "signalServer".
pause
