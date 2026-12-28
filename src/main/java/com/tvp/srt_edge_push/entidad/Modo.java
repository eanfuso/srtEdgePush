package com.tvp.srt_edge_push.entidad;

/** Rol de este equipo en la conexión SRT. */
public enum Modo {
    /** Este equipo llama a host:puerto. */
    CALLER,
    /** Este equipo escucha en un puerto y el receptor se conecta. */
    LISTENER
}
