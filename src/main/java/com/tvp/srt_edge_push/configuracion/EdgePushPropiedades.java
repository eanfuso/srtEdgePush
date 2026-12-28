package com.tvp.srt_edge_push.configuracion;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("edgepush")
public record EdgePushPropiedades(
        String datos,
        String script,
        String usuario,
        String clave,
        boolean miniaturas,
        int miniaturaSegundos,
        int miniaturaAncho,
        String ffmpeg) {

    public boolean requiereAcceso() {
        return usuario != null && !usuario.isBlank() && clave != null && !clave.isBlank();
    }
}
