package com.tvp.srt_edge_push.dto;

import com.tvp.srt_edge_push.entidad.Destino;

/** Campos del formulario de destinos. La passphrase guardada nunca vuelve al navegador. */
public record DestinoForm(
        String fuenteId,
        String nombre,
        String modo,
        String host,
        String puerto,
        String latencia,
        String passphrase,
        Boolean quitarPassphrase,
        String largoClave,
        String streamId) {

    public static DestinoForm nuevo(String fuenteId) {
        return new DestinoForm(fuenteId, "", "CALLER", "", "", "200", "", false, "16", "");
    }

    public static DestinoForm de(Destino d) {
        return new DestinoForm(d.fuenteId(), d.nombre(), d.modo().name(), d.host(), String.valueOf(d.puerto()),
                String.valueOf(d.latencia()), "", false, String.valueOf(d.largoClave()), d.streamId());
    }

    /** Solo para validar un archivo importado: nunca se manda a una página. */
    public static DestinoForm conPassphrase(Destino d) {
        return new DestinoForm(d.fuenteId(), d.nombre(), d.modo().name(), d.host(), String.valueOf(d.puerto()),
                String.valueOf(d.latencia()), d.passphrase(), false, String.valueOf(d.largoClave()), d.streamId());
    }
}
