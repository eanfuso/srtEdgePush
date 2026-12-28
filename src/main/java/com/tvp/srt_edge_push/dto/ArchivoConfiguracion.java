package com.tvp.srt_edge_push.dto;

import com.tvp.srt_edge_push.entidad.Destino;
import com.tvp.srt_edge_push.entidad.Fuente;

import java.util.List;

/**
 * JSON que se exporta e importa: el mismo formato que config.json más el campo "tipo".
 * Un config.json copiado del servidor, sin "tipo", vale como global.
 */
public record ArchivoConfiguracion(String tipo, List<Fuente> fuentes, List<Destino> destinos) {

    public static final String GLOBAL = "global";
    public static final String DESTINO = "destino";

    public boolean deUnDestino() {
        return DESTINO.equals(tipo);
    }
}
