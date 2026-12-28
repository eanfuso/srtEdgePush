#!/usr/bin/env bash
# SRT EdgePush · dispara un srt-live-transmit (UDP multicast MPEG-TS -> SRT)
#
# Uso:
#   srt.sh GRUPO PUERTO_UDP MODO HOST PUERTO_SRT LATENCIA_MS [INTERFAZ] [LARGO_CLAVE] [STREAMID]
#
#   MODO         caller | listener
#   HOST         destino en modo caller; "-" en modo listener
#   INTERFAZ     IP local de la placa que recibe el multicast; "-" = ruta por defecto
#   LARGO_CLAVE  16 | 24 | 32 (AES-128/192/256); solo cuenta si hay passphrase
#   STREAMID     "-" = ninguno
#
# La passphrase va en la variable SRT_PASSPHRASE (10 a 79 caracteres, sin "&" ni espacios).
#
# Ejemplos:
#   ./srt.sh 239.10.10.1 5000 caller 200.1.2.3 9001 200
#   SRT_PASSPHRASE=claveSegura123 ./srt.sh 239.10.10.1 5000 listener - 9002 200 10.0.0.5 32
set -euo pipefail

falla() { echo "ERROR: $*" >&2; exit 64; }

[ $# -ge 6 ] || falla "faltan parámetros (ver la ayuda al inicio de srt.sh)"

grupo=$1; puerto_udp=$2; modo=$3; host=$4; puerto_srt=$5; latencia=$6
interfaz=${7:--}; largo=${8:-16}; streamid=${9:--}
clave=${SRT_PASSPHRASE:-}
unset SRT_PASSPHRASE

for n in "$puerto_udp" "$puerto_srt" "$latencia" "$largo"; do
    [[ $n =~ ^[0-9]+$ ]] || falla "valor numérico inválido: $n"
done
[[ $grupo =~ ^[0-9.]+$ ]] || falla "grupo multicast inválido: $grupo"
[[ $interfaz =~ ^(-|[0-9.]+)$ ]] || falla "interfaz inválida: $interfaz"
[[ $streamid != *"&"* ]] || falla "el streamid no puede llevar &"
[[ $clave != *"&"* ]] || falla "la passphrase no puede llevar &"

case $modo in
    caller)   [[ $host =~ ^[A-Za-z0-9.-]+$ && $host != - ]] || falla "host inválido: $host" ;;
    listener) host="" ;;
    *)        falla "modo inválido: $modo" ;;
esac

# rcvbuf: 4 MB de colchón para ráfagas UDP (el kernel lo limita con net.core.rmem_max)
entrada="udp://${grupo}:${puerto_udp}?rcvbuf=4194304"
[ "$interfaz" = - ] || entrada+="&adapter=${interfaz}"

salida="srt://${host}:${puerto_srt}?mode=${modo}&latency=${latencia}"
[ -z "$clave" ]     || salida+="&passphrase=${clave}&pbkeylen=${largo}"
[ "$streamid" = - ] || salida+="&streamid=${streamid}"

# exec: el proceso que ve Java es srt-live-transmit, sin un bash intermedio.
# -s/-pf: cada 500 paquetes imprime una línea JSON con bitrate, RTT y pérdidas.
exec "${SRT_LIVE_TRANSMIT:-srt-live-transmit}" -chunk:1316 -a:yes -s:500 -pf:json "$entrada" "$salida"
