package com.tvp.srt_edge_push.servicio;

/** Dato rechazado; el mensaje se muestra tal cual en el formulario. */
public class ValidacionException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ValidacionException(String mensaje) {
        super(mensaje);
    }
}
