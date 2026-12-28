package com.tvp.srt_edge_push.controlador;

import com.tvp.srt_edge_push.configuracion.EdgePushPropiedades;
import com.tvp.srt_edge_push.dto.ArchivoConfiguracion;
import com.tvp.srt_edge_push.entidad.Destino;
import com.tvp.srt_edge_push.entidad.Fuente;
import com.tvp.srt_edge_push.repositorio.ConfiguracionRepositorio;
import com.tvp.srt_edge_push.servicio.EdgeServicio;
import com.tvp.srt_edge_push.servicio.TransferenciaServicio;
import com.tvp.srt_edge_push.servicio.ValidacionException;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Exporta la configuración al equipo de quien visita el panel, y la importa desde ahí. */
@Controller
public class ConfiguracionControlador {

    private static final DateTimeFormatter MARCA = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm");

    private final ConfiguracionRepositorio repositorio;
    private final TransferenciaServicio transferencia;
    private final EdgeServicio servicio;
    private final boolean panelAbierto;

    public ConfiguracionControlador(ConfiguracionRepositorio repositorio, TransferenciaServicio transferencia,
                                    EdgeServicio servicio, EdgePushPropiedades propiedades) {
        this.repositorio = repositorio;
        this.transferencia = transferencia;
        this.servicio = servicio;
        this.panelAbierto = !propiedades.requiereAcceso();
    }

    @GetMapping("/configuracion")
    public String pagina(Model m) {
        return mostrar(m, null);
    }

    /** Sin "destino" exporta todo. */
    @GetMapping("/configuracion/exportar")
    public ResponseEntity<byte[]> exportar(@RequestParam(defaultValue = "") String destino) {
        String marca = LocalDateTime.now().format(MARCA);
        if (destino.isEmpty()) {
            return descarga("srt_edge_push-global-" + marca + ".json", transferencia.exportarTodo());
        }
        Destino d = repositorio.destino(destino).orElse(null);
        if (d == null) return ResponseEntity.notFound().build();
        return descarga("srt_edge_push-destino-" + paraArchivo(d.nombre()) + "-" + marca + ".json",
                transferencia.exportarDestino(d));
    }

    @PostMapping("/configuracion/importar")
    public String importar(@RequestParam MultipartFile archivo,
                           @RequestParam(defaultValue = "COMBINAR") String modo,
                           @RequestParam(defaultValue = "") String fuente,
                           Model m, RedirectAttributes aviso) throws IOException {
        try {
            ArchivoConfiguracion a = transferencia.leer(archivo.getBytes());
            servicio.importar(a, "REEMPLAZAR".equals(modo), fuente);
            aviso.addFlashAttribute("importado", a.deUnDestino()
                    ? "Se importó el destino “" + a.destinos().get(0).nombre() + "”."
                    : "Se importó la configuración: " + a.fuentes().size() + " fuentes y "
                            + a.destinos().size() + " destinos.");
            return "redirect:/configuracion";
        } catch (ValidacionException e) {
            return mostrar(m, "No se importó nada. " + e.getMessage());
        }
    }

    /** Archivo de más de 1 MB o envío incompleto. */
    @ExceptionHandler(MultipartException.class)
    public String archivoInvalido(RedirectAttributes aviso) {
        aviso.addFlashAttribute("error", "No se importó nada. El archivo no se pudo recibir o supera 1 MB.");
        return "redirect:/configuracion";
    }

    private String mostrar(Model m, String error) {
        m.addAttribute("ahora", LocalDateTime.now());
        m.addAttribute("fuentes", repositorio.fuentes());
        Map<Fuente, List<Destino>> porFuente = new LinkedHashMap<>();
        repositorio.fuentes().forEach(f -> porFuente.put(f, repositorio.destinosDe(f.id())));
        m.addAttribute("porFuente", porFuente);
        m.addAttribute("panelAbierto", panelAbierto);
        if (error != null) m.addAttribute("error", error);
        return "edge/configuracion";
    }

    private static ResponseEntity<byte[]> descarga(String nombre, byte[] contenido) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(nombre).build().toString())
                .body(contenido);
    }

    private static String paraArchivo(String nombre) {
        String s = Normalizer.normalize(nombre, Normalizer.Form.NFD)
                .replaceAll("[^A-Za-z0-9 _-]", "").trim().replaceAll("[ _-]+", "-").toLowerCase();
        return s.isEmpty() ? "srt" : s;
    }
}
