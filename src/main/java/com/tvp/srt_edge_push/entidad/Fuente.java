package com.tvp.srt_edge_push.entidad;

/** Entrada UDP multicast con MPEG-TS. "interfaz" es la IP local de la placa, o vacío para la ruta por defecto. */
public record Fuente(String id, String nombre, String grupo, int puerto, String interfaz, boolean miniatura) {

    public String direccion() {
        return grupo + ":" + puerto;
    }
}
