package com.tvp.srt_edge_push.controlador;

import com.tvp.srt_edge_push.dto.EstadoDestino;
import com.tvp.srt_edge_push.dto.EstadoPanel;
import com.tvp.srt_edge_push.entidad.Destino;
import com.tvp.srt_edge_push.repositorio.ConfiguracionRepositorio;
import com.tvp.srt_edge_push.servicio.EquipoServicio;
import com.tvp.srt_edge_push.servicio.MiniaturaServicio;
import com.tvp.srt_edge_push.servicio.SupervisorSrt;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Lo que panel.js consulta para refrescar la pantalla sin recargarla. */
@RestController
public class EstadoControlador {

    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

    private final ConfiguracionRepositorio repositorio;
    private final SupervisorSrt supervisor;
    private final MiniaturaServicio miniaturas;
    private final EquipoServicio equipo;

    public EstadoControlador(ConfiguracionRepositorio repositorio, SupervisorSrt supervisor,
                             MiniaturaServicio miniaturas, EquipoServicio equipo) {
        this.repositorio = repositorio;
        this.supervisor = supervisor;
        this.miniaturas = miniaturas;
        this.equipo = equipo;
    }

    @GetMapping("/api/estado")
    public EstadoPanel estado() {
        miniaturas.panelVisto();
        List<Destino> destinos = repositorio.destinos();
        List<EstadoDestino> estados = destinos.stream().map(d -> supervisor.estado(d.id())).toList();
        return new EstadoPanel(
                LocalDateTime.now().format(HORA),
                (int) estados.stream().filter(e -> "ok".equals(e.clase())).count(),
                (int) destinos.stream().filter(Destino::activo).count(),
                destinos.size(),
                equipo.cpu(),
                equipo.memoria(),
                repositorio.fuentes().stream().map(miniaturas::estado).toList(),
                estados);
    }

    @GetMapping(value = "/api/destinos/{id}/log")
    public List<String> log(@PathVariable String id) {
        return supervisor.log(id);
    }

    /** La dirección lleva ?v=captura, así que cada versión se puede guardar en caché. */
    @GetMapping("/fuentes/{id}/miniatura.jpg")
    public ResponseEntity<byte[]> miniatura(@PathVariable String id) {
        byte[] jpg = miniaturas.imagen(id);
        if (jpg == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePrivate())
                .body(jpg);
    }
}
