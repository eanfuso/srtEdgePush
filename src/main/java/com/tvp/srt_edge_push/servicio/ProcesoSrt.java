package com.tvp.srt_edge_push.servicio;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tvp.srt_edge_push.dto.EstadoDestino;
import com.tvp.srt_edge_push.entidad.Destino;
import com.tvp.srt_edge_push.entidad.Fuente;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Un srt-live-transmit y su vigilancia: lo arranca con srt.sh, lee su salida y,
 * si termina solo, lo relanza con esperas crecientes (2, 4, 8, 16 y 30 s).
 */
class ProcesoSrt {

    private static final Logger LOG = LoggerFactory.getLogger(ProcesoSrt.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int LINEAS_LOG = 60;
    private static final int RECHAZOS_MAXIMOS = 20;
    /** Conectado pero sin estadísticas durante este tiempo: no llega nada del encoder. */
    private static final long SIN_DATOS_MS = 20_000;

    private final Fuente fuente;
    private final Destino destino;
    private final String script;
    private final ScheduledExecutorService reloj;

    private Process proceso;
    private ScheduledFuture<?> reintento;
    private boolean deseado;
    private boolean conectado;
    private int fallas;
    private int rechazos;
    private long inicioMs;
    private long conectadoMs;
    private long ultimoDatoMs;
    private long ultimoRechazoMs;
    private Double mbps;
    private Double rtt;
    private long perdidos;
    private long retransmitidos;
    private String problema;
    private long problemaMs;
    private final Deque<String> log = new ArrayDeque<>();

    ProcesoSrt(Fuente fuente, Destino destino, String script, ScheduledExecutorService reloj) {
        this.fuente = fuente;
        this.destino = destino;
        this.script = script;
        this.reloj = reloj;
    }

    synchronized void iniciar() {
        deseado = true;
        lanzar();
    }

    private synchronized void lanzar() {
        if (!deseado || (proceso != null && proceso.isAlive())) return;
        conectado = false;
        rechazos = 0;
        mbps = null;
        rtt = null;
        inicioMs = System.currentTimeMillis();

        ProcessBuilder pb = new ProcessBuilder(List.of("bash", script,
                fuente.grupo(), String.valueOf(fuente.puerto()),
                destino.escucha() ? "listener" : "caller",
                destino.escucha() ? "-" : destino.host(),
                String.valueOf(destino.puerto()),
                String.valueOf(destino.latencia()),
                vacioComoGuion(fuente.interfaz()),
                String.valueOf(destino.largoClave()),
                vacioComoGuion(destino.streamId())));
        pb.redirectErrorStream(true);
        pb.environment().remove("SRT_PASSPHRASE");
        if (destino.cifrado()) pb.environment().put("SRT_PASSPHRASE", destino.passphrase());

        try {
            Process p = pb.start();
            p.getOutputStream().close();
            proceso = p;
            anotar("Proceso iniciado (pid " + p.pid() + ")");
            Thread lector = new Thread(null, () -> leer(p), "srt-" + destino.id(), 256 * 1024);
            lector.setDaemon(true);
            lector.start();
        } catch (IOException e) {
            fallo("No se pudo ejecutar el script: " + e.getMessage());
            anotar(problema);
            programarReintento();
        }
    }

    private void leer(Process p) {
        try (BufferedReader r = p.inputReader()) {
            String linea;
            while ((linea = r.readLine()) != null) procesar(p, linea);
        } catch (IOException e) {
            // El flujo se cierra al matar el proceso: es el final normal.
        }
        int codigo;
        try {
            codigo = p.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        terminado(p, codigo);
    }

    private void procesar(Process p, String linea) {
        if (linea.startsWith("{")) {
            JsonNode n;
            try {
                n = JSON.readTree(linea);
            } catch (JsonProcessingException e) {
                return;
            }
            synchronized (this) {
                if (p != proceso) return;
                JsonNode envio = n.path("send");
                mbps = envio.path("mbitRate").asDouble();
                rtt = n.path("link").path("rtt").asDouble();
                perdidos += envio.path("packetsLost").asLong();
                retransmitidos += envio.path("packetsRetransmitted").asLong();
                ultimoDatoMs = System.currentTimeMillis();
            }
            return;
        }
        synchronized (this) {
            if (p != proceso || linea.isBlank()) return;
            if (linea.contains("SRT target connected") || linea.contains("Accepted SRT target connection")) {
                conectado = true;
                conectadoMs = ultimoDatoMs = System.currentTimeMillis();
                perdidos = retransmitidos = 0;
                rechazos = 0;
                fallas = 0;
                problema = null;
                anotar("Receptor conectado");
            } else if (linea.contains("SRT target disconnected")) {
                conectado = false;
                mbps = null;
                rtt = null;
                anotar("Receptor desconectado");
            } else if (linea.contains("BADSECRET") || linea.contains("UNSECURE") || linea.contains("REJECT")) {
                rechazado(linea);
            } else if (linea.startsWith("ERROR")) {
                fallo(traducir(linea));
                anotar(problema);
            } else if (!linea.contains("IPE:") && !linea.contains("remove_usock") && !linea.contains("bytes lost")) {
                anotar(linea);
            }
        }
    }

    /** La herramienta reintenta sin pausa cuando la rechazan: se resume en el log y, si insiste, se corta. */
    private void rechazado(String linea) {
        boolean clave = linea.contains("BADSECRET") || linea.contains("UNSECURE") || linea.contains("passphrase");
        if (clave) {
            fallo(destino.escucha()
                    ? "Un receptor intentó conectar con otra passphrase"
                    : "El destino rechazó la passphrase");
        } else if (problema == null) {
            fallo("Conexión rechazada por el otro extremo");
        }
        long ahora = System.currentTimeMillis();
        if (ahora - ultimoRechazoMs > 10_000) {
            anotar(problema);
            anotar(linea);
            ultimoRechazoMs = ahora;
        }
        if (!destino.escucha() && ++rechazos == RECHAZOS_MAXIMOS) proceso.destroy();
    }

    private synchronized void terminado(Process p, int codigo) {
        if (p != proceso) return;
        proceso = null;
        conectado = false;
        mbps = null;
        rtt = null;
        if (!deseado) return;
        if (problema == null || problemaMs < inicioMs) fallo("srt-live-transmit terminó con código " + codigo);
        if (System.currentTimeMillis() - inicioMs > 60_000) fallas = 0;
        anotar("Proceso terminado (código " + codigo + ")");
        // Si el problema sigue, el detalle queda en el registro del panel y no se repite en el log del sistema.
        if (fallas < 5) LOG.warn("{} terminó con código {}: {}", destino, codigo, problema);
        programarReintento();
    }

    private void fallo(String texto) {
        problema = texto;
        problemaMs = System.currentTimeMillis();
    }

    private void programarReintento() {
        long espera = Math.min(30, 2L << Math.min(fallas++, 5));
        anotar("Nuevo intento en " + espera + " s");
        reintento = reloj.schedule(this::lanzar, espera, TimeUnit.SECONDS);
    }

    /** Pide el fin del proceso sin esperar. */
    synchronized Process pedirFin() {
        deseado = false;
        if (reintento != null) reintento.cancel(false);
        Process p = proceso;
        proceso = null;
        conectado = false;
        if (p != null) p.destroy();
        return p;
    }

    /** Espera a que termine, para que el puerto quede libre antes de un nuevo arranque. */
    static void esperarFin(Process p) {
        if (p == null) return;
        try {
            if (!p.waitFor(3, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                p.waitFor(2, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }

    synchronized boolean transmitiendo() {
        return conectado && System.currentTimeMillis() - ultimoDatoMs < SIN_DATOS_MS;
    }

    synchronized EstadoDestino estado() {
        long ahora = System.currentTimeMillis();
        String nombre;
        String clase;
        // Un problema anterior a este arranque deja de mostrarse si el proceso se sostiene.
        boolean superado = proceso != null && problemaMs < inicioMs && ahora - inicioMs > 5_000;
        String detalle = superado ? null : problema;
        if (conectado && ahora - ultimoDatoMs < SIN_DATOS_MS) {
            nombre = "Transmitiendo";
            clase = "ok";
        } else if (conectado) {
            nombre = "Sin datos";
            clase = "error";
            detalle = "Receptor conectado, pero no llega multicast del encoder";
        } else if (proceso == null) {
            nombre = "Reintentando";
            clase = "error";
        } else if (rechazos > 0) {
            nombre = "Rechazado";
            clase = "error";
        } else if (destino.escucha()) {
            nombre = "Escuchando";
            clase = "espera";
        } else {
            nombre = "Conectando";
            clase = "espera";
        }
        return new EstadoDestino(destino.id(), nombre, clase, detalle, mbps, rtt, perdidos, retransmitidos,
                conectado ? (ahora - conectadoMs) / 1000 : null);
    }

    synchronized List<String> log() {
        return new ArrayList<>(log);
    }

    private void anotar(String texto) {
        if (destino.cifrado()) texto = texto.replace(destino.passphrase(), "•••");
        if (log.size() >= LINEAS_LOG) log.removeFirst();
        log.addLast(LocalTime.now().format(HORA) + "  " + texto);
    }

    private String traducir(String linea) {
        if (linea.contains("srt_bind") || linea.contains("Connection setup failure")) {
            return "No se pudo abrir el puerto " + destino.puerto() + ": probablemente ya está en uso";
        }
        return linea;
    }

    private static String vacioComoGuion(String s) {
        return s == null || s.isBlank() ? "-" : s;
    }
}
