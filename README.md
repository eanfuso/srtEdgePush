# SRT EdgePush

Panel para repartir señales UDP multicast (MPEG-TS) hacia destinos SRT con `srt-live-transmit` de Haivision.
Java 17, Spring Boot 3.2.5 y Thymeleaf, sobre Ubuntu. Paquete `com.tvp.srt_edge_push`.

## Instalar en la VM

```bash
sudo apt install git maven openjdk-17-jdk-headless
git clone URL_DEL_REPOSITORIO srt_edge_push && cd srt_edge_push
mvn package                      # deja target/srt_edge_push.jar
sudo bash deploy/instalar.sh
```

El script instala `srt-tools`, `ffmpeg` y Java 17, crea el servicio `srt-edge-push` y muestra la dirección, el usuario y la clave. Para actualizar: `git pull`, `mvn package` y correrlo de nuevo; conserva la configuración.

También se puede compilar en otra máquina y copiar la carpeta con `target/srt_edge_push.jar` a la VM.

## Primeros pasos

1. En **Fuentes**, corregir la dirección multicast de Encoder 1 a 4. Las que vienen (`239.10.10.1` a `.4`, puerto 5000) son de ejemplo.
2. En **Envíos**, *Agregar destino*. El envío arranca al guardar y vuelve solo tras un reinicio.

| Modo | Quién llama | Qué se carga |
|---|---|---|
| Caller | Esta VM llama al receptor | IP o nombre, y puerto remoto |
| Listener | El receptor llama a esta VM | Puerto de escucha (1024 o más) |

En modo listener, `srt-live-transmit` admite **un receptor por puerto**. Para varios, un destino por cada uno.

## Estados

| Estado | Significa |
|---|---|
| Transmitiendo | Hay receptor y pasan datos |
| Escuchando / Conectando | El proceso corre y espera al otro extremo |
| Sin datos | Hay receptor, pero hace 20 s que no llega nada del encoder |
| Rechazado | El otro extremo no acepta la conexión, casi siempre por la passphrase |
| Reintentando | El proceso terminó; se relanza a los 2, 4, 8, 16 y luego cada 30 s |

El detalle de cada proceso está en *Editar*, abajo.

## Exportar e importar

En la pestaña **Configuración**. El archivo se descarga en la computadora de quien visita el panel, y se importa desde ahí.

- **Exportar:** toda la configuración o un solo destino, que lleva también su fuente. Cada destino tiene además su botón *Exportar* en la pantalla de edición.
- **Importar todo:** *Combinar* agrega lo nuevo y actualiza lo que tenga el mismo id; *Reemplazar* deja solo lo que trae el archivo.
- **Importar un destino:** se asigna a la fuente con la misma dirección multicast. Si no existe, se crea; también se puede elegir otra. Si ya hay un destino con el mismo id, se actualiza.
- Es todo o nada: ante cualquier dato inválido no se modifica nada. Los envíos que no cambian siguen sin cortes y los destinos activos del archivo arrancan al importar.
- La configuración anterior queda en `config.json.anterior`, junto a `config.json`.

El formato es el de `config.json`, que también se puede importar directamente. **Las passphrases van en texto plano.**

## Cómo funciona

```
Navegador ── Thymeleaf ── Spring Boot ── srt.sh ── srt-live-transmit   (uno por destino)
                               └── ffmpeg de un cuadro   (uno por vez)
```

- `scripts/srt.sh` termina en `exec`, así Java vigila directamente a `srt-live-transmit`, sin un bash en el medio. También sirve a mano:
  `SRT_PASSPHRASE=claveSegura123 bash scripts/srt.sh 239.10.10.1 5000 caller 200.1.2.3 9001 200`
- La configuración es un JSON en `/var/lib/srt-edge-push/config.json`, en lugar de una base de datos, para ahorrar memoria. **Contiene las passphrases**: respaldarlo con cuidado.
- Reiniciar el servicio corta los envíos unos segundos.

## Consumo

Medido en un contenedor Ubuntu 24.04 de 2 núcleos con señales de prueba H.264 720p de 4 Mbps. Son una referencia: en la VM dependen del procesador y del bitrate.

| Componente | CPU (de un núcleo) | Memoria |
|---|---|---|
| Cada destino | cerca de 1 % | 8 MB |
| Panel Java, sin nadie mirando | 0,2 % | 125 MB |
| Miniaturas de 4 fuentes, panel abierto | cerca de 2 % | un ffmpeg por vez |

No se recodifica nada: el video pasa tal cual. El límite real suele ser la **red**, porque cada destino suma una copia completa del bitrate de salida.

Las miniaturas se capturan solo con el panel abierto, de a una y con prioridad mínima. Con video 1080i o HEVC cada captura cuesta más. Se apagan por fuente desde el panel, o todas con `EDGEPUSH_MINIATURAS=false`.

## Proxmox

- **CPU de la VM en `host`**, para que el cifrado AES use la aceleración del procesador. Red en VirtIO.
- **Multicast que se corta a los pocos minutos:** el bridge de Proxmox filtra multicast (IGMP snooping) y, sin un *querier* en la red, deja de reenviarlo. Lo correcto es activar el querier en el switch. Alternativa en el host, que hace llegar el multicast a todas las VM del bridge:
  `echo 0 > /sys/class/net/vmbr0/bridge/multicast_snooping`
- **VM con dos redes:** cargar en la fuente la *IP de la placa* que recibe el multicast. Si aun así no entra, revisar `net.ipv4.conf.all.rp_filter` (probar con 2).
- **Firewall:** abrir por UDP los puertos de los destinos listener.

Comprobar que el multicast llega a la VM, sin pasar por el panel:
`ffprobe "udp://239.10.10.1:5000?localaddr=IP_DE_LA_PLACA"`

## Seguridad

- La exportación incluye las passphrases. Sin usuario y clave configurados, cualquiera en la red puede descargarla.
- El usuario y la clave viajan sin cifrar por HTTP. Usarlo en la red interna o detrás de un proxy con HTTPS.
- `srt-live-transmit` recibe la passphrase por línea de comandos: quien tenga una sesión en la VM la puede ver con `ps`. En el panel y en los registros aparece oculta.
- La passphrase no admite `&` ni espacios, porque la herramienta no tiene forma de escaparlos.

## Operación

```bash
systemctl status srt-edge-push
journalctl -u srt-edge-push -f
sudo nano /etc/srt-edge-push/edgepush.env && sudo systemctl restart srt-edge-push
```
