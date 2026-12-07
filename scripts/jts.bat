@echo off
setlocal
REM Wrapper Batch della CLI con le opzioni JVM consigliate per Lucene.
REM Uso: scripts\jts.bat <comando> [opzioni]   (vedi: scripts\jts.bat help)
set "ROOT=%~dp0.."
set "JAR=%ROOT%\target\jts.jar"

if not exist "%JAR%" (
    pushd "%ROOT%"
    call mvn -q -DskipTests package
    if errorlevel 1 (
        popd
        exit /b %errorlevel%
    )
    popd
)

if "%JTS_JAVA_OPTS%"=="" set "JTS_JAVA_OPTS=-Xmx6g"
java %JTS_JAVA_OPTS% --enable-native-access=ALL-UNNAMED --add-modules jdk.incubator.vector -Djava.util.logging.config.file=NUL -jar "%JAR%" %*
exit /b %errorlevel%
