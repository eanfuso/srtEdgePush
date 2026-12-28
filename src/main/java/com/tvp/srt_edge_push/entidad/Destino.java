package com.tvp.srt_edge_push.entidad;

/** Salida SRT de una fuente. "activo" es lo que pidió el operador, no el estado real del proceso. */
public record Destino(
        String id,
        String fuenteId,
        String nombre,
        Modo modo,
        String host,
        int puerto,
        int latencia,
        String passphrase,
        int largoClave,
        String streamId,
        boolean activo) {

    public boolean cifrado() {
        return passphrase != null && !passphrase.isEmpty();
    }

    public boolean escucha() {
        return modo == Modo.LISTENER;
    }

    public String direccion() {
        return (escucha() ? "" : host) + ":" + puerto;
    }

    public Destino conActivo(boolean valor) {
        return new Destino(id, fuenteId, nombre, modo, host, puerto, latencia, passphrase, largoClave, streamId, valor);
    }

    public Destino conFuente(String otra) {
        return new Destino(id, otra, nombre, modo, host, puerto, latencia, passphrase, largoClave, streamId, activo);
    }

    /** Sin la passphrase, para que nunca termine en un log. */
    @Override
    public String toString() {
        return "Destino[" + id + ", " + nombre + ", " + modo + " " + direccion() + "]";
    }
}
