#!/bin/bash
# Publica una versión nueva en GitHub; las consolas se actualizan solas.
# Uso: tools/release.sh 1.2 "Qué cambia"
set -euo pipefail
cd "$(dirname "$0")/.."
version=${1:?Falta la versión, p. ej. 1.2}
notes=${2:?Faltan las notas}
[[ $version =~ ^[0-9]+(\.[0-9]+)+$ ]] || { echo "Versión no válida: $version" >&2; exit 1; }
[[ -z $(git status --porcelain) ]] || { echo "Hay cambios sin confirmar: haz commit antes" >&2; exit 1; }
! git rev-parse -q --verify "refs/tags/v$version" >/dev/null || { echo "v$version ya existe" >&2; exit 1; }

gradle=app/build.gradle
if ! grep -q "versionName '$version'" $gradle; then
    code=$(sed -nE 's/.*versionCode ([0-9]+)/\1/p' $gradle)
    sed -i -E "s/versionCode [0-9]+/versionCode $((code + 1))/; s/versionName '.*'/versionName '$version'/" $gradle
fi
./gradlew --no-daemon --console=plain -q testDebugUnitTest
./gradlew --no-daemon --console=plain -q assembleRelease

# Con otra firma, Android rechazaría la actualización y habría que desinstalar.
apk=app/build/outputs/apk/release/app-release.apk
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}
signer=$(ls -d "$sdk"/build-tools/* | tail -1)/apksigner
"$signer" verify --print-certs "$apk" | grep -q "$(cat tools/signing-cert.sha256)" ||
    { echo "El APK no está firmado con la clave de siempre" >&2; exit 1; }

cp "$apk" app/build/solid.apk
git diff --quiet || git commit -qam "Solid $version"
git tag "v$version"
git push -q origin HEAD "v$version"
gh release create "v$version" app/build/solid.apk --title "Solid $version" --notes "$notes"
