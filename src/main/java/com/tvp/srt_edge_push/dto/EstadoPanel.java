package com.tvp.srt_edge_push.dto;

import java.util.List;

public record EstadoPanel(
        String hora,
        int transmitiendo,
        int activos,
        int total,
        Integer cpu,
        Integer memoria,
        List<EstadoFuente> fuentes,
        List<EstadoDestino> destinos) {
}
