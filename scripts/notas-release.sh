#!/usr/bin/env bash
# Escribe en la salida las notas completas de una versión para GitHub, en Markdown con secciones:
# título, presentación, «Qué cambió» (lo que escribiste tú), «Instalación» (con la huella SHA-256)
# y el aviso sobre Telegram. Lo usan subir-version.sh y, a mano, para corregir una versión ya publicada.
#
# Uso: notas-release.sh <versión> <archivo de cambios .md> <apk>
#   El archivo de cambios lleva solo la lista de novedades (ver docs/notas-versiones/PLANTILLA.md).
#
# Importante: la línea «**SHA-256:** `…`» la muestra «Descargar la versión nueva» dentro de la app. No la quites.
set -euo pipefail
VERSION="${1:?Indica la versión, p. ej. 0.18.1}"
CAMBIOS="${2:?Indica el archivo con los cambios}"
APK="${3:?Indica el APK}"
[ -f "$CAMBIOS" ] || { echo "No encuentro $CAMBIOS" >&2; exit 1; }
[ -f "$APK" ] || { echo "No encuentro $APK" >&2; exit 1; }
SHA="$(sha256sum "$APK" | cut -d' ' -f1)"
MB="$(( ($(stat -c %s "$APK") + 524288) / 1048576 ))"
REPO="SirRozerov/ARVIKO-Shop"

cat <<EOF
# ARVIKO Shop $VERSION

ARVIKO Shop busca y compara precios en los grupos de compraventa de Telegram que tú eliges. Todo se guarda solo en tu teléfono. Esta versión se instala **encima de la anterior sin perder nada**: tus grupos, tu lista, tus favoritos y tus ajustes se conservan.

## Qué cambió

$(sed -e 's/[[:space:]]*$//' "$CAMBIOS")

## Instalación

1. Descarga **ARVIKO-Shop-$VERSION.apk** ($MB MB) aquí abajo, en *Assets*.
2. Ábrelo en el teléfono y toca **Instalar**. Si Android lo pide, permite instalar desde esa fuente.
   Si Google Play Protect avisa de que puede ser dañina, toca **Más detalles** → **Instalar de todos modos** (pasa con muchas apps que no vienen de Play Store).
3. Si ya tienes ARVIKO 0.18 o posterior, también puedes usar **Ajustes → Buscar actualizaciones**: te lleva directo al archivo.

Necesita Android 7 o posterior. Funciona en teléfonos de 32 y de 64 bits.

**SHA-256:** \`$SHA\`

Sirve para comprobar que el archivo es el original. ARVIKO la muestra para copiarla al descargar.

## Aviso

ARVIKO Shop usa la API de Telegram, pero es una app independiente: no es de Telegram ni está afiliada ni respaldada por Telegram. Solo lee los grupos que eliges y nunca escribe en ellos.

[Código fuente](https://github.com/$REPO) · [Todas las versiones](https://github.com/$REPO/releases)
EOF
