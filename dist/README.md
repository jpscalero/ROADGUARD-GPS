# Artefacto APK de Pruebas (Debug)

El binario compilado localmente (`roadguard-gps-debug.apk`, ~82,4 MiB) no se almacena dentro del historial Git para mantener el repositorio ágil (está excluido por `.gitignore`), sino que se distribuye como adjunto en **GitHub Releases** o se genera directamente con:

```powershell
. .\scripts\roadguard-env.ps1
cd android
.\gradlew.bat :app:assembleDebug
```
