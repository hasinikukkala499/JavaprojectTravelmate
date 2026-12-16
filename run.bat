@echo off
cd /d "%~dp0"
set "SQLITE_JAR=lib\sqlite-jdbc-3.55.0.0.jar"
if not exist "%SQLITE_JAR%" (
  echo SQLite JDBC driver not found.
  echo Please place sqlite-jdbc-3.55.0.0.jar inside the lib folder.
  pause
  exit /b 1
)
where javac >nul 2>nul
if errorlevel 1 (
  echo Java JDK not found. Install a JDK 17 or newer and try again.
  pause
  exit /b 1
)
javac -cp ".;%SQLITE_JAR%" Main.java
if errorlevel 1 (
  echo Compilation failed. Please check the error above.
  pause
  exit /b 1
)
java -cp ".;%SQLITE_JAR%" Main
pause
