package com.tvp.srt_edge_push.controlador;

import com.tvp.srt_edge_push.dto.DestinoForm;
import com.tvp.srt_edge_push.dto.FuenteForm;
import com.tvp.srt_edge_push.entidad.Destino;
import com.tvp.srt_edge_push.entidad.Fuente;
import com.tvp.srt_edge_push.repositorio.ConfiguracionRepositorio;
import com.tvp.srt_edge_push.servicio.EdgeServicio;
import com.tvp.srt_edge_push.servicio.SupervisorSrt;
import com.tvp.srt_edge_push.servicio.ValidacionException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Páginas del panel. */
@Controller
public class PanelControlador {

    private final ConfiguracionRepositorio repositorio;
    private final EdgeServicio servicio;
    private final SupervisorSrt supervisor;

    public PanelControlador(ConfiguracionRepositorio repositorio, EdgeServicio servicio, SupervisorSrt supervisor) {
        this.repositorio = repositorio;
        this.servicio = servicio;
        this.supervisor = supervisor;
    }

    @ModelAttribute("ahora")
    LocalDateTime ahora() {
        return LocalDateTime.now();
    }

    // ---------- Envíos ----------

    @GetMapping("/")
    public String panel(Model m) {
        Map<Fuente, List<Destino>> filas = new LinkedHashMap<>();
        repositorio.fuentes().forEach(f -> filas.put(f, repositorio.destinosDe(f.id())));
        m.addAttribute("filas", filas);
        return "edge/panel";
    }

    @GetMapping("/destinos/nuevo")
    public String nuevoDestino(@RequestParam(defaultValue = "") String fuente, Model m) {
        return formDestino(m, null, DestinoForm.nuevo(fuente), null);
    }

    @GetMapping("/destinos/{id}")
    public String editarDestino(@PathVariable String id, Model m) {
        return repositorio.destino(id)
                .map(d -> formDestino(m, d, DestinoForm.de(d), null))
                .orElse("redirect:/");
    }

    @PostMapping("/destinos")
    public String crearDestino(DestinoForm form, Model m) {
        try {
            servicio.guardarDestino(null, form);
            return "redirect:/";
        } catch (ValidacionException e) {
            return formDestino(m, null, form, e.getMessage());
        }
    }

    @PostMapping("/destinos/{id}")
    public String guardarDestino(@PathVariable String id, DestinoForm form, Model m) {
        try {
            servicio.guardarDestino(id, form);
            return "redirect:/";
        } catch (ValidacionException e) {
            return formDestino(m, repositorio.destino(id).orElse(null), form, e.getMessage());
        }
    }

    @PostMapping("/destinos/{id}/iniciar")
    public String iniciar(@PathVariable String id) {
        servicio.activar(id, true);
        return "redirect:/";
    }

    @PostMapping("/destinos/{id}/detener")
    public String detener(@PathVariable String id) {
        servicio.activar(id, false);
        return "redirect:/";
    }

    @PostMapping("/destinos/{id}/borrar")
    public String borrarDestino(@PathVariable String id) {
        servicio.borrarDestino(id);
        return "redirect:/";
    }

    private String formDestino(Model m, Destino actual, DestinoForm form, String error) {
        m.addAttribute("fuentes", repositorio.fuentes());
        m.addAttribute("actual", actual);
        m.addAttribute("form", form);
        m.addAttribute("error", error);
        m.addAttribute("log", actual == null ? List.of() : supervisor.log(actual.id()));
        return "edge/destino";
    }

    // ---------- Fuentes ----------

    @GetMapping("/fuentes")
    public String fuentes(Model m) {
        return formFuente(m, null, FuenteForm.nueva(), null);
    }

    @GetMapping("/fuentes/{id}")
    public String editarFuente(@PathVariable String id, Model m) {
        return repositorio.fuente(id)
                .map(f -> formFuente(m, f, FuenteForm.de(f), null))
                .orElse("redirect:/fuentes");
    }

    @PostMapping("/fuentes")
    public String crearFuente(FuenteForm form, Model m) {
        return guardar(null, form, m);
    }

    @PostMapping("/fuentes/{id}")
    public String guardarFuente(@PathVariable String id, FuenteForm form, Model m) {
        return guardar(id, form, m);
    }

    @PostMapping("/fuentes/{id}/borrar")
    public String borrarFuente(@PathVariable String id) {
        servicio.borrarFuente(id);
        return "redirect:/fuentes";
    }

    private String guardar(String id, FuenteForm form, Model m) {
        try {
            servicio.guardarFuente(id, form);
            return "redirect:/fuentes";
        } catch (ValidacionException e) {
            return formFuente(m, id == null ? null : repositorio.fuente(id).orElse(null), form, e.getMessage());
        }
    }

    private String formFuente(Model m, Fuente actual, FuenteForm form, String error) {
        Map<Fuente, Integer> lista = new LinkedHashMap<>();
        repositorio.fuentes().forEach(f -> lista.put(f, repositorio.destinosDe(f.id()).size()));
        m.addAttribute("lista", lista);
        m.addAttribute("actual", actual);
        m.addAttribute("form", form);
        m.addAttribute("error", error);
        return "edge/fuentes";
    }

    /** Acción sobre algo que otro operador ya borró: se vuelve al panel actualizado. */
    @ExceptionHandler(ValidacionException.class)
    public String yaNoExiste() {
        return "redirect:/";
    }
}
