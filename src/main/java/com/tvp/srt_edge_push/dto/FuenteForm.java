package com.tvp.srt_edge_push.dto;

import com.tvp.srt_edge_push.entidad.Fuente;

/** Campos del formulario de fuentes. Una casilla sin tildar no se envía: llega en null. */
public record FuenteForm(String nombre, String grupo, String puerto, String interfaz, Boolean miniatura) {

    public static FuenteForm nueva() {
        return new FuenteForm("", "", "", "", true);
    }

    public static FuenteForm de(Fuente f) {
        return new FuenteForm(f.nombre(), f.grupo(), String.valueOf(f.puerto()), f.interfaz(), f.miniatura());
    }
}
