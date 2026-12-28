package com.tvp.srt_edge_push.repositorio;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.tvp.srt_edge_push.configuracion.EdgePushPropiedades;
import com.tvp.srt_edge_push.entidad.Destino;
import com.tvp.srt_edge_push.entidad.Fuente;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Fuentes y destinos en memoria, guardados en un único JSON que se reemplaza de forma atómica. */
@Repository
public class ConfiguracionRepositorio {

    public record Contenido(List<Fuente> fuentes, List<Destino> destinos) { }

    private final Path archivo;
    private final ObjectMapper json = new ObjectMapper()
            .setVisibility(PropertyAccessor.IS_GETTER, JsonAutoDetect.Visibility.NONE)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private Contenido actual;

    public ConfiguracionRepositorio(EdgePushPropiedades p) throws IOException {
        archivo = Path.of(p.datos()).toAbsolutePath();
        if (Files.exists(archivo)) {
            // Un JSON dañado detiene el arranque: mejor eso que pisar la configuración con una vacía.
            Contenido leido = json.readValue(archivo.toFile(), Contenido.class);
            actual = new Contenido(
                    leido.fuentes() == null ? List.of() : List.copyOf(leido.fuentes()),
                    leido.destinos() == null ? List.of() : List.copyOf(leido.destinos()));
        } else {
            List<Fuente> ejemplo = new ArrayList<>();
            for (int i = 1; i <= 4; i++) {
                ejemplo.add(new Fuente("encoder" + i, "Encoder " + i, "239.10.10." + i, 5000, "", true));
            }
            guardar(new Contenido(List.copyOf(ejemplo), List.of()));
        }
    }

    public synchronized Contenido contenido() { return actual; }

    public synchronized List<Fuente> fuentes() { return actual.fuentes(); }

    public synchronized List<Destino> destinos() { return actual.destinos(); }

    public Optional<Fuente> fuente(String id) {
        return fuentes().stream().filter(f -> f.id().equals(id)).findFirst();
    }

    public Optional<Destino> destino(String id) {
        return destinos().stream().filter(d -> d.id().equals(id)).findFirst();
    }

    public List<Destino> destinosDe(String fuenteId) {
        return destinos().stream().filter(d -> d.fuenteId().equals(fuenteId)).toList();
    }

    public synchronized void guardarFuente(Fuente f) {
        List<Fuente> lista = new ArrayList<>(actual.fuentes());
        int i = 0;
        while (i < lista.size() && !lista.get(i).id().equals(f.id())) i++;
        if (i < lista.size()) lista.set(i, f); else lista.add(f);
        guardar(new Contenido(List.copyOf(lista), actual.destinos()));
    }

    public synchronized void guardarDestino(Destino d) {
        List<Destino> lista = new ArrayList<>(actual.destinos());
        int i = 0;
        while (i < lista.size() && !lista.get(i).id().equals(d.id())) i++;
        if (i < lista.size()) lista.set(i, d); else lista.add(d);
        guardar(new Contenido(actual.fuentes(), List.copyOf(lista)));
    }

    public synchronized void borrarFuente(String id) {
        guardar(new Contenido(
                actual.fuentes().stream().filter(f -> !f.id().equals(id)).toList(),
                actual.destinos().stream().filter(d -> !d.fuenteId().equals(id)).toList()));
    }

    public synchronized void borrarDestino(String id) {
        guardar(new Contenido(actual.fuentes(),
                actual.destinos().stream().filter(d -> !d.id().equals(id)).toList()));
    }

    /** Cambia todo de una vez. Lo anterior queda al lado, en config.json.anterior. */
    public synchronized void reemplazar(List<Fuente> fuentes, List<Destino> destinos) {
        try {
            Files.copy(archivo, archivo.resolveSibling(archivo.getFileName() + ".anterior"),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo respaldar " + archivo, e);
        }
        guardar(new Contenido(List.copyOf(fuentes), List.copyOf(destinos)));
    }

    private void guardar(Contenido nuevo) {
        try {
            Files.createDirectories(archivo.getParent());
            Path temporal = archivo.resolveSibling(archivo.getFileName() + ".tmp");
            Files.deleteIfExists(temporal);
            if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
                Files.createFile(temporal, PosixFilePermissions.asFileAttribute(
                        PosixFilePermissions.fromString("rw-------")));
            }
            Files.write(temporal, json.writerWithDefaultPrettyPrinter().writeValueAsBytes(nuevo));
            Files.move(temporal, archivo, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            actual = nuevo;
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo guardar " + archivo, e);
        }
    }
}
