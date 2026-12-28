#!/usr/bin/env bash
# Instala o actualiza SRT EdgePush en Ubuntu. Uso: sudo bash deploy/instalar.sh
set -euo pipefail
[ "$(id -u)" = 0 ] || { echo "Ejecutar con sudo"; exit 1; }
cd "$(dirname "$0")/.."
jar=target/srt_edge_push.jar
[ -f "$jar" ] || { echo "Falta $jar: compilar antes con  mvn package"; exit 1; }

apt-get update
apt-get install -y --no-install-recommends srt-tools ffmpeg openjdk-17-jre-headless openssl

id srtedge >/dev/null 2>&1 || useradd --system --no-create-home --shell /usr/sbin/nologin srtedge
install -d -m 755 /opt/srt-edge-push
install -d -m 750 -g srtedge /etc/srt-edge-push
install -m 644 "$jar" /opt/srt-edge-push/srt_edge_push.jar
install -m 755 scripts/srt.sh /opt/srt-edge-push/srt.sh

conf=/etc/srt-edge-push/edgepush.env
nueva=""
if [ ! -f "$conf" ]; then
    nueva=$(openssl rand -hex 8)
    (umask 077; cat > "$conf" <<EOF
EDGEPUSH_PUERTO=8080
EDGEPUSH_USUARIO=admin
EDGEPUSH_CLAVE=$nueva
# false apaga todas las miniaturas
EDGEPUSH_MINIATURAS=true
# Segundos entre capturas de una misma fuente
EDGEPUSH_MINIATURA_SEGUNDOS=15
EOF
)
fi

install -m 644 deploy/99-srt-edge-push.conf /etc/sysctl.d/99-srt-edge-push.conf
sysctl -q -p /etc/sysctl.d/99-srt-edge-push.conf || echo "Aviso: no se pudieron ajustar los buffers de red"
install -m 644 deploy/srt-edge-push.service /etc/systemd/system/srt-edge-push.service
systemctl daemon-reload
systemctl enable srt-edge-push
systemctl restart srt-edge-push

echo
echo "Panel: http://$(hostname -I | awk '{print $1}'):$(sed -n 's/^EDGEPUSH_PUERTO=//p' "$conf")"
[ -z "$nueva" ] || echo "Usuario: admin   Clave: $nueva   (se cambian en $conf)"
