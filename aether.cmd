@echo off
setlocal
set "JAR=%~dp0target\aether-0.2.1.jar"
if not exist "%JAR%" set "JAR=%~dp0distribution\aether-0.2.1.jar"
java -jar "%JAR%" %*
exit /b %ERRORLEVEL%
