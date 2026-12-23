@echo off
rem Builds Niyantra and installs it on the phone connected by USB
set GRADLE_USER_HOME=D:\Android\gradle-home
call "%~dp0gradlew.bat" -p "%~dp0." installDebug
