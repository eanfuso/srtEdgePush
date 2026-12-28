package com.tvp.srt_edge_push.dto;

/** "captura" cambia con cada miniatura nueva; 0 significa que todavía no hay imagen. */
public record EstadoFuente(String id, String senal, String clase, long captura) {
}
