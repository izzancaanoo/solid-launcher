# Solid

Launcher para la AYN Thor: negro puro, sin dependencias y sin consumo mientras juegas.

## Descargar

**[solid.apk](https://github.com/izzancaanoo/solid-launcher/releases/latest/download/solid.apk)** (Android 11 o posterior)

Después se actualiza sola: mira si hay versión nueva como mucho cada 12 horas y la instala encima, sin perder nada.
La primera vez pide permiso para instalar aplicaciones. Se puede desactivar en Menú → Ajustes.

## Pantalla inferior

Muestra todas las aplicaciones y pregunta en qué pantalla abrir cada una. Al abrir un juego arriba se queda en negro;
un toque enseña el menú para abrir una app abajo y, si no se usa, a los 15 segundos vuelve a negro.
Se puede desactivar en Menú → Ajustes.

## Cerrar el juego

Con un juego abierto, toca la pantalla inferior y pulsa «Cerrar juego», o vuelve a Solid y ábrelo desde el Menú. Cierra
la app entera, con todos sus procesos. Usa el servicio de sistema de AYN (`PServerBinder`), al que solo se le pide
detener esa app y contar sus procesos; en otras consolas abre la pantalla de Android para forzar la detención.

## PC (GameNative)

La carpeta PC reúne los juegos instalados en GameNative y los abre directamente. Se conecta una vez: en GameNative,
Ajustes → Interfaz → Sincronización de frontend, elige `ROMs/windows` para cada tienda. Los de Steam traen su carátula sola.

## Switch (Peanuts Native)

Los juegos ya construidos en [Peanuts Native](https://github.com/igawa6/peanuts-native) salen en la carpeta Switch y se
abren directamente. Se conecta una vez: en Peanuts, Settings → Library → Add folder → Frontend, elige `ROMs/switch`.

## Desarrollo

- **Publicar una versión:** `tools/release.sh 1.2 "Qué cambia"`
- **Compilar:** `./gradlew assembleRelease` → `app/build/outputs/apk/release/app-release.apk`
- **Instalar:** `adb install -r app/build/outputs/apk/release/app-release.apk`
- **Pruebas:** `./gradlew testDebugUnitTest` (capturas en `app/build/shots/`)

## Carpetas

Usa la estructura de ES-DE: `ROMs/switch`, `ROMs/n3ds`, `ROMs/psp`… También reconoce alias (`3ds`, `ps1`, `vita`…).
No cuentan como juegos las carpetas `dlc`, `updates` y similares, los ficheros `[DLC]`/`[UPD]`, ni los de Switch
cuyo ID de título no es de juego base. Una carpeta con `noload.txt` se ignora.

## Emuladores

`app/src/main/assets/catalog.txt` se genera con `tools/gen_catalog.py` a partir de `es_systems.xml` y
`es_find_rules.xml` (Android) de [ES-DE](https://gitlab.com/es-de/emulationstation-de), con licencia MIT
(`LICENSE-ES-DE.txt`).
