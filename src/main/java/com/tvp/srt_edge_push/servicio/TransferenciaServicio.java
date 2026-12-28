package com.tvp.srt_edge_push.servicio;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tvp.srt_edge_push.dto.ArchivoConfiguracion;
import com.tvp.srt_edge_push.entidad.Destino;
import com.tvp.srt_edge_push.repositorio.ConfiguracionRepositorio;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

/** Convierte la configuración a JSON y viceversa. Las passphrases van en texto plano, como en config.json. */
@Service
public class TransferenciaServicio {

    private final ConfiguracionRepositorio repositorio;
    private final ObjectMapper json = new ObjectMapper()
            .setVisibility(PropertyAccessor.IS_GETTER, JsonAutoDetect.Visibility.NONE)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .configure(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, true);

    public TransferenciaServicio(ConfiguracionRepositorio repositorio) {
        this.repositorio = repositorio;
    }

    public byte[] exportarTodo() {
        ConfiguracionRepositorio.Contenido c = repositorio.contenido();
        return escribir(new ArchivoConfiguracion(ArchivoConfiguracion.GLOBAL, c.fuentes(), c.destinos()));
    }

    /** Lleva también su fuente, para poder recrearla en otro equipo. */
    public byte[] exportarDestino(Destino d) {
        return escribir(new ArchivoConfiguracion(ArchivoConfiguracion.DESTINO,
                repositorio.fuente(d.fuenteId()).stream().toList(), List.of(d)));
    }

    public ArchivoConfiguracion leer(byte[] contenido) {
        ArchivoConfiguracion a;
        try {
            a = json.readValue(contenido, ArchivoConfiguracion.class);
        } catch (IOException e) {
            throw new ValidacionException("El archivo no es un JSON de configuración válido.");
        }
        // Sin este control, un JSON ajeno importado con "reemplazar" borraría todo.
        if (a == null || a.fuentes() == null || a.destinos() == null
                || a.fuentes().contains(null) || a.destinos().contains(null)) {
            throw new ValidacionException("El archivo no contiene una configuración de SRT EdgePush.");
        }
        return a;
    }

    private byte[] escribir(ArchivoConfiguracion a) {
        try {
            return json.writerWithDefaultPrettyPrinter().writeValueAsBytes(a);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
