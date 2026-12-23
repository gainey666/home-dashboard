@echo off
rem Home Dashboard from the portable bundle on Windows (needs Java 17+ on PATH or HOME_DASHBOARD_JAVA).
setlocal
set "HERE=%~dp0"
if "%HOME_DASHBOARD_JAVA%"=="" set "HOME_DASHBOARD_JAVA=javaw"
set "OPTS=-Xms16m -Xmx256m -Xss512k -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=48m -XX:MaxMetaspaceSize=128m -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30 -Dfile.encoding=UTF-8"
start "" "%HOME_DASHBOARD_JAVA%" %OPTS% -cp "%HERE%lib\*" homedashboard.desktop.MainKt %*
endlocal
