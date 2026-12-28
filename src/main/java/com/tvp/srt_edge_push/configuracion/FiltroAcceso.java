package com.tvp.srt_edge_push.configuracion;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

/**
 * Usuario y clave (HTTP Basic) opcionales y rechazo de formularios enviados desde otros sitios.
 * Reemplaza a Spring Security para no sumar memoria en una VM chica.
 */
@Component
public class FiltroAcceso extends OncePerRequestFilter {

    private static final Logger LOG = LoggerFactory.getLogger(FiltroAcceso.class);
    private final byte[] esperado;

    public FiltroAcceso(EdgePushPropiedades p) {
        esperado = p.requiereAcceso()
                ? (p.usuario() + ":" + p.clave()).getBytes(StandardCharsets.UTF_8) : null;
        if (esperado == null) {
            LOG.warn("Panel sin usuario ni clave: cualquiera en la red puede manejar los envíos "
                    + "(definir EDGEPUSH_USUARIO y EDGEPUSH_CLAVE)");
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain cadena)
            throws ServletException, IOException {
        if (esperado != null && !autorizado(req.getHeader("Authorization"))) {
            res.setHeader("WWW-Authenticate", "Basic realm=\"SRT EdgePush\", charset=\"UTF-8\"");
            res.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        if ("POST".equals(req.getMethod()) && !mismoSitio(req)) {
            res.sendError(HttpServletResponse.SC_FORBIDDEN, "Origen no permitido");
            return;
        }
        cadena.doFilter(req, res);
    }

    private boolean autorizado(String cabecera) {
        if (cabecera == null || !cabecera.regionMatches(true, 0, "Basic ", 0, 6)) return false;
        try {
            return MessageDigest.isEqual(esperado, Base64.getDecoder().decode(cabecera.substring(6).trim()));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Los navegadores siempre mandan Origin en un POST; sin Origin ni Referer es curl o un script. */
    private static boolean mismoSitio(HttpServletRequest req) {
        String origen = req.getHeader("Origin");
        if (origen == null) origen = req.getHeader("Referer");
        if (origen == null) return true;
        try {
            String host = URI.create(origen).getHost();
            return host != null && host.equalsIgnoreCase(req.getServerName());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
