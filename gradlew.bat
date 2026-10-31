@echo off
setlocal
set GRADLE_USER_HOME=C:\GradleCache
set JAVA_HOME=C:\Tools\jdk21
set "PATH=%JAVA_HOME%\bin;%PATH%"
set GRADLE_OPTS=-Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=12334 -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=12334
"%~dp0gradle-8.9\bin\gradle.bat" --no-daemon %*