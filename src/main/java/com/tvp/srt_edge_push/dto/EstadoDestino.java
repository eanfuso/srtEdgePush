package com.tvp.srt_edge_push.dto;

/** Foto del proceso de un destino. Los números van en null mientras no hay conexión. */
public record EstadoDestino(
        String id,
        String estado,
        String clase,
        String detalle,
        Double mbps,
        Double rtt,
        long perdidos,
        long retransmitidos,
        Long conectadoSegundos) {
}
