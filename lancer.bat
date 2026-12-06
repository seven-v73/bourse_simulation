@echo off
rem ------------------------------------------------------------------------------
rem  Cotalis - simulation boursiere distribuee : lancement sous Windows
rem  (sous Linux et macOS : lancer.sh, memes commandes)
rem
rem    lancer.bat                        lanceur graphique (double-clic possible)
rem    lancer.bat --distant HOTE [PORT]  lanceur graphique relie a un serveur precis
rem    lancer.bat serveur [PORT] [HOTE ou auto] [PERIODE_MS] [PORT_WEB]   serveur seul
rem    lancer.bat local [DUREE_S] [PERIODE_MS] [CLIENTS]   simulation locale multi-activites
rem    lancer.bat reinitialiser          efface la base de donnees (donnees\)
rem    lancer.bat paquet                 application autonome, Java inclus (dist\)
rem
rem  Telephones, tablettes et navigateurs : http://adresse-du-serveur:8080
rem  Pas de blocs entre parentheses : un JAVA_HOME du type "C:\Program Files (x86)\..."
rem  les casserait. Le fichier doit garder des fins de ligne Windows (CRLF).
rem ------------------------------------------------------------------------------
setlocal
cd /d "%~dp0"
rem Console en UTF-8 : accents corrects dans les messages du serveur.
chcp 65001 >nul

rem Java : celui du PATH, sinon celui de JAVA_HOME.
set "JAVA=java"
set "JAVAW=javaw"
where java >nul 2>nul
if not errorlevel 1 goto java_ok
if not defined JAVA_HOME goto pas_de_java
if not exist "%JAVA_HOME%\bin\java.exe" goto pas_de_java
set "JAVA=%JAVA_HOME%\bin\java.exe"
set "JAVAW=%JAVA_HOME%\bin\javaw.exe"
goto java_ok

:pas_de_java
echo Erreur : Java introuvable. Installez un JDK 17 ou plus recent,
echo par exemple Eclipse Temurin : https://adoptium.net
echo Pendant l'installation, cochez "Set JAVA_HOME variable" et "Add to PATH".
pause
exit /b 1

:java_ok
set "OPTIONS=-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -Dsun.stdout.encoding=UTF-8 -Dsun.stderr.encoding=UTF-8"

if /i "%~1"=="reinitialiser" goto outil
if /i "%~1"=="paquet" goto outil
if /i "%~1"=="forcer" goto outil
if /i "%~1"=="aide" goto outil

"%JAVA%" %OPTIONS% outils\Construire.java
if errorlevel 1 goto echec

if /i "%~1"=="serveur" goto serveur
if /i "%~1"=="local" goto serveur

rem Interface graphique : sans fenetre de console.
start "Cotalis" "%JAVAW%" %OPTIONS% -jar bourse.jar %*
exit /b 0

:serveur
rem Serveur seul ou simulation locale : reste dans cette console (Ctrl+C pour arreter).
"%JAVA%" %OPTIONS% -jar bourse.jar %*
exit /b %errorlevel%

:outil
"%JAVA%" %OPTIONS% outils\Construire.java %*
if errorlevel 1 goto echec
if /i "%~1"=="paquet" pause
exit /b 0

:echec
echo.
echo La construction a echoue : voir les messages ci-dessus.
pause
exit /b 1
