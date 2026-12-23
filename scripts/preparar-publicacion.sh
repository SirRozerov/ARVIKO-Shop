#!/usr/bin/env bash
# Crea una copia LIMPIA del proyecto para subirla a un repositorio NUEVO (sin el historial
# local), sin análisis de grupos reales, registros de pruebas ni rutas de este equipo.
# No publica nada: solo genera la carpeta y avisa de lo que encuentre.
#
# Uso: ./scripts/preparar-publicacion.sh /ruta/de/destino
set -euo pipefail
RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DESTINO="${1:?Indica una carpeta de destino que no exista}"
[ -e "$DESTINO" ] && { echo "«$DESTINO» ya existe: elige otra carpeta." >&2; exit 1; }
mkdir -p "$DESTINO"
# Solo lo que está en Git (nunca bases de datos ni exportaciones sin seguimiento).
git -C "$RAIZ" archive HEAD | tar -x -C "$DESTINO"
# Fuera de la versión pública:
rm -rf "$DESTINO/docs/prueba-real"                          # análisis de un grupo real
rm -rf "$DESTINO/docs/auditoria-calidad/antes" "$DESTINO/docs/auditoria-calidad/despues"
rm -rf "$DESTINO/docs/correccion-x-y-variantes/antes" "$DESTINO/docs/correccion-x-y-variantes/despues"
rm -f "$DESTINO/CLAUDE.md" "$DESTINO/docs/PUBLICAR.md"          # instrucciones internas de trabajo
# Bocetos de mascota y logos: herramientas locales (rutas de este equipo); las imágenes sí se publican.
rm -f "$DESTINO"/docs/img/mascota-*.py "$DESTINO"/docs/img/logo-*.py "$DESTINO"/docs/img/icono-final.py "$DESTINO/docs/PENDIENTES-LUNES.md"
rm -rf "$DESTINO/docs/bocetos-rediseno"                     # bocetos de diseño con nombres de grupos de ejemplo
rm -rf "$DESTINO/docs/etapa-room"                           # registros con rutas de este equipo
# Documentos internos de trabajo (informes, auditorías, diseño previo): no son para el público.
rm -rf "$DESTINO/docs/INFORME-NOCTURNO.md" "$DESTINO/docs/AUDITORIA-BUSCADOR-COLON.md" "$DESTINO/docs/diseno" \
       "$DESTINO/docs/auditoria-calidad" "$DESTINO/docs/correccion-x-y-variantes" "$DESTINO/docs/HOJA-DE-RUTA.md"
echo "Copia creada en $DESTINO. Revisión automática:"
problemas=0
revisar() { # descripción, patrón
  if grep -rInE "$2" "$DESTINO" --exclude-dir=.git --exclude=preparar-publicacion.sh >/dev/null 2>&1; then
    echo "  ⚠ $1:"; grep -rInE "$2" "$DESTINO" --exclude-dir=.git --exclude=preparar-publicacion.sh | head -5 | cut -c1-160; problemas=1
  fi
}
revisar "rutas con nombre de usuario" "/home/[a-z]+"
revisar "nombre de equipo en informes" 'hostname="'
revisar "nombres personales en textos" "\\bRoz\\b"
revisar "referencias a un equipo concreto" "portátil|tu laptop"
revisar "posibles correos" "[A-Za-z0-9._%+-]+@(gmail|yahoo|hotmail|outlook|nauta)\.[a-z]+"
find "$DESTINO" \( -name '*.db' -o -name 'result.json' -o -name '*.sqlite' \) -print | sed 's/^/  ⚠ archivo de datos: /'
[ $problemas -eq 0 ] && echo "  ✓ sin rutas de usuario, nombres de equipo ni correos."
echo "Los números de teléfono que aparecen en las pruebas son ficticios (p. ej. 53123456)."
echo "Revisa la carpeta antes de crear el repositorio (mejor privado al principio)."
