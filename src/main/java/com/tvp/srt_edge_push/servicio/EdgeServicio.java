package com.tvp.srt_edge_push.servicio;

import com.tvp.srt_edge_push.dto.DestinoForm;
import com.tvp.srt_edge_push.dto.FuenteForm;
import com.tvp.srt_edge_push.entidad.Destino;
import com.tvp.srt_edge_push.entidad.Fuente;
import com.tvp.srt_edge_push.entidad.Modo;
import com.tvp.srt_edge_push.repositorio.ConfiguracionRepositorio;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.regex.Pattern;

/** Altas, cambios y bajas: valida, guarda y aplica el cambio sobre los procesos. */
@Service
public class EdgeServicio {

    private static final String OCTETO = "(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)";
    private static final Pattern IPV4 = Pattern.compile(OCTETO + "(\\." + OCTETO + "){3}");
    private static final Pattern MULTICAST = Pattern.compile("(22[4-9]|23\\d)(\\." + OCTETO + "){3}");
    private static final Pattern HOST = Pattern.compile(
            "[A-Za-z0-9]([A-Za-z0-9-]{0,62})(\\.[A-Za-z0-9]([A-Za-z0-9-]{0,62}))*");
    /** srt-live-transmit no decodifica %XX: "&" partiría la dirección y no hay forma de escaparlo. */
    private static final Pattern PASSPHRASE = Pattern.compile("[\\x21-\\x7E&&[^&]]{10,79}");
    private static final Pattern STREAMID = Pattern.compile("[\\x21-\\x7E&&[^&]]{0,512}");

    private final ConfiguracionRepositorio repositorio;
    private final SupervisorSrt supervisor;

    public EdgeServicio(ConfiguracionRepositorio repositorio, SupervisorSrt supervisor) {
        this.repositorio = repositorio;
        this.supervisor = supervisor;
    }

    // ---------- Fuentes ----------

    public synchronized void guardarFuente(String id, FuenteForm f) {
        String nombre = nombre(f.nombre());
        String grupo = limpio(f.grupo());
        if (!MULTICAST.matcher(grupo).matches()) {
            throw new ValidacionException("El grupo debe ser una IP multicast, entre 224.0.0.0 y 239.255.255.255.");
        }
        int puerto = numero(f.puerto(), "puerto UDP", 1, 65535);
        String interfaz = limpio(f.interfaz());
        if (!interfaz.isEmpty() && !IPV4.matcher(interfaz).matches()) {
            throw new ValidacionException("La interfaz se indica con la IP local de la placa, por ejemplo 10.0.0.5.");
        }
        for (Fuente otra : repositorio.fuentes()) {
            if (!otra.id().equals(id) && otra.grupo().equals(grupo) && otra.puerto() == puerto
                    && otra.interfaz().equals(interfaz)) {
                throw new ValidacionException("Esa dirección ya está cargada en la fuente “" + otra.nombre() + "”.");
            }
        }
        for (Destino d : repositorio.destinos()) {
            if (d.escucha() && d.puerto() == puerto) {
                throw new ValidacionException("El puerto " + puerto + " ya lo usa el destino “" + d.nombre()
                        + "” para escuchar.");
            }
        }
        Fuente anterior = id == null ? null : repositorio.fuente(id).orElseThrow(EdgeServicio::noExiste);
        Fuente nueva = new Fuente(id == null ? nuevoId() : id, nombre, grupo, puerto, interfaz,
                Boolean.TRUE.equals(f.miniatura()));
        repositorio.guardarFuente(nueva);
        // Cambiar solo el nombre o la miniatura no corta los envíos.
        if (anterior != null && !(anterior.direccion().equals(nueva.direccion())
                && anterior.interfaz().equals(nueva.interfaz()))) {
            repositorio.destinosDe(nueva.id()).forEach(supervisor::aplicar);
        }
    }

    public synchronized void borrarFuente(String id) {
        repositorio.destinosDe(id).forEach(d -> supervisor.detener(d.id()));
        repositorio.borrarFuente(id);
    }

    // ---------- Destinos ----------

    public synchronized void guardarDestino(String id, DestinoForm f) {
        Destino anterior = id == null ? null : repositorio.destino(id).orElseThrow(EdgeServicio::noExiste);
        Fuente fuente = repositorio.fuente(limpio(f.fuenteId()))
                .orElseThrow(() -> new ValidacionException("Elegí una fuente."));
        String nombre = nombre(f.nombre());
        Modo modo = "LISTENER".equals(f.modo()) ? Modo.LISTENER : Modo.CALLER;

        String host = modo == Modo.CALLER ? limpio(f.host()) : "";
        if (modo == Modo.CALLER && (host.length() > 253 || !HOST.matcher(host).matches())) {
            throw new ValidacionException("En modo caller hace falta la IP o el nombre del destino.");
        }
        // Por debajo de 1024 haría falta root para escuchar.
        int puerto = numero(f.puerto(), "puerto SRT", modo == Modo.LISTENER ? 1024 : 1, 65535);
        if (modo == Modo.LISTENER) verificarPuertoLibre(id, puerto);
        int latencia = numero(f.latencia(), "latencia", 20, 8000);

        String clave = f.passphrase() == null ? "" : f.passphrase();
        if (Boolean.TRUE.equals(f.quitarPassphrase())) {
            clave = "";
        } else if (clave.isEmpty() && anterior != null) {
            clave = anterior.passphrase();
        }
        if (!clave.isEmpty() && !PASSPHRASE.matcher(clave).matches()) {
            throw new ValidacionException("La passphrase lleva de 10 a 79 caracteres, sin espacios, acentos ni “&”.");
        }
        int largo = numero(f.largoClave(), "largo de clave", 16, 32);
        if (largo % 8 != 0) throw new ValidacionException("El largo de clave debe ser 16, 24 o 32.");
        String streamId = limpio(f.streamId());
        if (!STREAMID.matcher(streamId).matches()) {
            throw new ValidacionException("El stream ID lleva hasta 512 caracteres, sin espacios, acentos ni “&”.");
        }

        Destino nuevo = new Destino(id == null ? nuevoId() : id, fuente.id(), nombre, modo, host, puerto, latencia,
                clave, largo, streamId, anterior == null || anterior.activo());
        repositorio.guardarDestino(nuevo);
        if (anterior == null || !soloCambiaNombre(anterior, nuevo)) supervisor.aplicar(nuevo);
    }

    public synchronized void activar(String id, boolean activo) {
        Destino d = repositorio.destino(id).orElseThrow(EdgeServicio::noExiste).conActivo(activo);
        repositorio.guardarDestino(d);
        supervisor.aplicar(d);
    }

    public synchronized void borrarDestino(String id) {
        supervisor.detener(id);
        repositorio.borrarDestino(id);
    }

    private void verificarPuertoLibre(String id, int puerto) {
        for (Destino d : repositorio.destinos()) {
            if (!d.id().equals(id) && d.escucha() && d.puerto() == puerto) {
                throw new ValidacionException("El puerto " + puerto + " ya lo usa el destino “" + d.nombre() + "”.");
            }
        }
        for (Fuente f : repositorio.fuentes()) {
            if (f.puerto() == puerto) {
                throw new ValidacionException("El puerto " + puerto + " ya lo usa la fuente “" + f.nombre() + "”.");
            }
        }
    }

    private static boolean soloCambiaNombre(Destino a, Destino b) {
        return new Destino(a.id(), a.fuenteId(), b.nombre(), a.modo(), a.host(), a.puerto(), a.latencia(),
                a.passphrase(), a.largoClave(), a.streamId(), a.activo()).equals(b);
    }

    // ---------- Auxiliares ----------

    private static String nombre(String valor) {
        String n = limpio(valor);
        if (n.isEmpty() || n.length() > 60) throw new ValidacionException("El nombre lleva de 1 a 60 caracteres.");
        return n;
    }

    private static int numero(String valor, String campo, int min, int max) {
        try {
            int n = Integer.parseInt(limpio(valor));
            if (n >= min && n <= max) return n;
        } catch (NumberFormatException e) {
            // cae al mensaje común
        }
        throw new ValidacionException("El valor de " + campo + " debe estar entre " + min + " y " + max + ".");
    }

    private static String limpio(String s) {
        return s == null ? "" : s.trim();
    }

    private static String nuevoId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private static ValidacionException noExiste() {
        return new ValidacionException("Ese registro ya no existe.");
    }
}
