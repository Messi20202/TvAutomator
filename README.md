# TV Automator (Android TV / Google TV)

Abre la app 1, manda teclas del control remoto (DOWN, OK, UP, DOWN x6-7 al azar, OK),
espera 3 s, abre la app 2 y fuerza el cierre de la app 1.

## Generar el APK con GitHub
1. Subí TODO el contenido de esta carpeta a un repositorio nuevo (público).
2. La carpeta oculta `.github` a veces no se sube al arrastrar. Si falta:
   Add file > Create new file > nombre `.github/workflows/build.yml` > pegá el contenido de `build.yml.txt`.
3. Pestaña Actions > esperá el tilde verde > Artifacts > TvAutomator-apk (adentro está app-debug.apk).
   También queda publicado en Releases como "TvAutomator APK".

## Instalar en la TV
Pendrive + explorador de archivos, o Downloader con:
https://github.com/Messi20202/TvAutomator/releases/download/latest/app-debug.apk

## Uso
Abrí la app > Configuración: elegí App 1 y App 2 > Guardar > Activar accesibilidad (una vez).
Después solo tocás EJECUTAR.
