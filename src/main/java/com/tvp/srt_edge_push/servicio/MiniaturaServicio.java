package com.tvp.srt_edge_push.servicio;

import com.tvp.srt_edge_push.configuracion.EdgePushPropiedades;
import com.tvp.srt_edge_push.entidad.Destino;
import com.tvp.srt_edge_push.dto.EstadoFuente;
import com.tvp.srt_edge_push.entidad.Fuente;
import com.tvp.srt_edge_push.repositorio.ConfiguracionRepositorio;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Miniaturas de bajo costo: un ffmpeg que decodifica un solo cuadro clave y termina.
 * Nunca hay más de uno a la vez, corre con prioridad mínima y solo mientras el panel está abierto.
 */
@Service
public class MiniaturaServicio {

    private static final Logger LOG = LoggerFactory.getLogger(MiniaturaServicio.class);
    private static final long PANEL_ABIERTO_MS = 20_000;
    /** Código con el que "timeout" avisa que cortó: llegaban datos, pero no una imagen. */
    private static final int CORTADO = 124;

    private enum Resultado { IMAGEN, SIN_IMAGEN, SIN_SENAL }

    private record Captura(Fuente fuente, long momento, Resultado resultado, byte[] jpg, long version) { }

    private final EdgePushPropiedades propiedades;
    private final ConfiguracionRepositorio repositorio;
    private final SupervisorSrt supervisor;
    private final Map<String, Captura> capturas = new ConcurrentHashMap<>();
    private volatile long ultimaVista;
    private volatile boolean disponible;

    public MiniaturaServicio(EdgePushPropiedades propiedades, ConfiguracionRepositorio repositorio,
                             SupervisorSrt supervisor) {
        this.propiedades = propiedades;
        this.repositorio = repositorio;
        this.supervisor = supervisor;
        this.disponible = propiedades.miniaturas();
    }

    /** El panel avisa en cada consulta de estado que alguien lo está mirando. */
    public void panelVisto() {
        ultimaVista = System.currentTimeMillis();
    }

    public byte[] imagen(String fuenteId) {
        Captura c = capturas.get(fuenteId);
        return c == null ? null : c.jpg();
    }

    @Scheduled(fixedDelay = 1000)
    void capturarSiguiente() {
        long ahora = System.currentTimeMillis();
        if (!disponible || ahora - ultimaVista > PANEL_ABIERTO_MS) return;
        List<Fuente> fuentes = repositorio.fuentes();
        capturas.keySet().removeIf(id -> fuentes.stream().noneMatch(f -> f.id().equals(id)));
        fuentes.stream()
                .filter(Fuente::miniatura)
                .filter(f -> ahora - momento(f) >= propiedades.miniaturaSegundos() * 1000L)
                .min(Comparator.comparingLong(this::momento))
                .ifPresent(this::capturar);
    }

    /** Si la fuente cambió de dirección, la captura anterior ya no vale. */
    private long momento(Fuente f) {
        Captura c = capturas.get(f.id());
        return c == null || !c.fuente().equals(f) ? 0 : c.momento();
    }

    private void capturar(Fuente f) {
        String url = "udp://" + f.direccion() + "?reuse=1&fifo_size=20000&overrun_nonfatal=1&timeout=4000000"
                + (f.interfaz().isBlank() ? "" : "&localaddr=" + f.interfaz());
        ProcessBuilder pb = new ProcessBuilder("timeout", "-k", "1", "12", "nice", "-n", "19",
                propiedades.ffmpeg(), "-nostdin", "-loglevel", "quiet",
                "-threads", "1", "-skip_frame", "nokey", "-probesize", "2M", "-analyzeduration", "1500000",
                "-i", url, "-an", "-sn", "-dn", "-frames:v", "1",
                "-vf", "scale=" + propiedades.miniaturaAncho() + ":-2:flags=fast_bilinear",
                "-q:v", "6", "-threads", "1", "-f", "image2pipe", "-c:v", "mjpeg", "-");
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);
        Process p = null;
        try {
            p = pb.start();
            byte[] jpg = p.getInputStream().readAllBytes();
            int codigo = p.waitFor();
            if (codigo == 126 || codigo == 127) {
                LOG.warn("No se encontró ffmpeg: miniaturas desactivadas");
                disponible = false;
                return;
            }
            long ahora = System.currentTimeMillis();
            Captura previa = capturas.get(f.id());
            boolean ok = jpg.length > 0;
            capturas.put(f.id(), new Captura(f, ahora,
                    ok ? Resultado.IMAGEN : codigo == CORTADO ? Resultado.SIN_IMAGEN : Resultado.SIN_SENAL,
                    ok ? jpg : null, ok ? ahora : 0));
            if (previa == null || previa.jpg() == null == ok) {
                LOG.info("Fuente {} ({}): {}", f.nombre(), f.direccion(), ok ? "con señal" : "sin señal");
            }
        } catch (IOException e) {
            LOG.warn("No se pueden capturar miniaturas ({}): quedan desactivadas", e.getMessage());
            disponible = false;
        } catch (InterruptedException e) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }

    public EstadoFuente estado(Fuente f) {
        Captura c = capturas.get(f.id());
        if (c != null && !c.fuente().equals(f)) c = null;
        long version = c == null || !f.miniatura() ? 0 : c.version();
        // Un destino que está enviando prueba que hay señal, aunque la captura haya fallado.
        boolean enviando = repositorio.destinosDe(f.id()).stream().map(Destino::id)
                .anyMatch(supervisor::transmitiendo);
        if (enviando) return new EstadoFuente(f.id(), "Con señal", "ok", version);
        if (!disponible || !f.miniatura()) return new EstadoFuente(f.id(), "Sin control", "off", 0);
        if (c == null) return new EstadoFuente(f.id(), "Verificando", "espera", 0);
        return switch (c.resultado()) {
            case IMAGEN -> new EstadoFuente(f.id(), "Con señal", "ok", version);
            case SIN_IMAGEN -> new EstadoFuente(f.id(), "Sin imagen", "espera", 0);
            case SIN_SENAL -> new EstadoFuente(f.id(), "Sin señal", "error", 0);
        };
    }
}
