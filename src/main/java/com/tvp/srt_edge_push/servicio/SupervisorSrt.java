package com.tvp.srt_edge_push.servicio;

import com.tvp.srt_edge_push.configuracion.EdgePushPropiedades;
import com.tvp.srt_edge_push.dto.EstadoDestino;
import com.tvp.srt_edge_push.entidad.Destino;
import com.tvp.srt_edge_push.entidad.Fuente;
import com.tvp.srt_edge_push.repositorio.ConfiguracionRepositorio;
import jakarta.annotation.PreDestroy;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

/** Un proceso por destino activo. */
@Service
public class SupervisorSrt {

    private final ConfiguracionRepositorio repositorio;
    private final String script;
    private final Map<String, ProcesoSrt> procesos = new ConcurrentHashMap<>();
    private final ScheduledExecutorService reloj = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "srt-reintentos");
        t.setDaemon(true);
        return t;
    });

    public SupervisorSrt(ConfiguracionRepositorio repositorio, EdgePushPropiedades p) {
        this.repositorio = repositorio;
        this.script = Path.of(p.script()).toAbsolutePath().toString();
    }

    /** Tras un reinicio del servicio o de la VM vuelven a salir los destinos que estaban activos. */
    @EventListener(ApplicationReadyEvent.class)
    public void restaurar() {
        repositorio.destinos().forEach(this::aplicar);
    }

    /** Detiene lo que hubiera y arranca de nuevo si el destino está activo. */
    public synchronized void aplicar(Destino d) {
        detener(d.id());
        Fuente f = repositorio.fuente(d.fuenteId()).orElse(null);
        if (!d.activo() || f == null) return;
        ProcesoSrt p = new ProcesoSrt(f, d, script, reloj);
        procesos.put(d.id(), p);
        p.iniciar();
    }

    public synchronized void detener(String destinoId) {
        ProcesoSrt p = procesos.remove(destinoId);
        if (p != null) ProcesoSrt.esperarFin(p.pedirFin());
    }

    public EstadoDestino estado(String destinoId) {
        ProcesoSrt p = procesos.get(destinoId);
        return p != null ? p.estado()
                : new EstadoDestino(destinoId, "Detenido", "off", null, null, null, 0, 0, null);
    }

    public boolean transmitiendo(String destinoId) {
        ProcesoSrt p = procesos.get(destinoId);
        return p != null && p.transmitiendo();
    }

    public List<String> log(String destinoId) {
        ProcesoSrt p = procesos.get(destinoId);
        return p == null ? List.of() : p.log();
    }

    @PreDestroy
    public synchronized void cerrar() {
        List<Process> fin = procesos.values().stream().map(ProcesoSrt::pedirFin)
                .filter(Objects::nonNull).toList();
        reloj.shutdownNow();
        fin.forEach(ProcesoSrt::esperarFin);
        procesos.clear();
    }
}
