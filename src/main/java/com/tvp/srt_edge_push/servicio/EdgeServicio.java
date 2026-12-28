package com.tvp.srt_edge_push.servicio;

import com.tvp.srt_edge_push.dto.ArchivoConfiguracion;
import com.tvp.srt_edge_push.dto.DestinoForm;
import com.tvp.srt_edge_push.dto.FuenteForm;
import com.tvp.srt_edge_push.entidad.Destino;
import com.tvp.srt_edge_push.entidad.Fuente;
import com.tvp.srt_edge_push.entidad.Modo;
import com.tvp.srt_edge_push.repositorio.ConfiguracionRepositorio;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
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
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9-]{1,40}");
    private static final Pattern STREAMID = Pattern.compile("[\\x21-\\x7E&&[^&]]{0,512}");

    private final ConfiguracionRepositorio repositorio;
    private final SupervisorSrt supervisor;

    public EdgeServicio(ConfiguracionRepositorio repositorio, SupervisorSrt supervisor) {
        this.repositorio = repositorio;
        this.supervisor = supervisor;
    }

    // ---------- Fuentes ----------

    public synchronized void guardarFuente(String id, FuenteForm f) {
        Fuente anterior = id == null ? null : repositorio.fuente(id).orElseThrow(EdgeServicio::noExiste);
        Fuente nueva = validarFuente(id == null ? nuevoId() : id, f, repositorio.fuentes(), repositorio.destinos());
        repositorio.guardarFuente(nueva);
        if (anterior != null && !mismaEntrada(anterior, nueva)) {
            repositorio.destinosDe(nueva.id()).forEach(supervisor::aplicar);
        }
    }

    private static Fuente validarFuente(String id, FuenteForm f, List<Fuente> fuentes, List<Destino> destinos) {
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
        for (Fuente otra : fuentes) {
            if (!otra.id().equals(id) && otra.grupo().equals(grupo) && otra.puerto() == puerto
                    && otra.interfaz().equals(interfaz)) {
                throw new ValidacionException("Esa dirección ya está cargada en la fuente “" + otra.nombre() + "”.");
            }
        }
        for (Destino d : destinos) {
            if (d.escucha() && d.puerto() == puerto) {
                throw new ValidacionException("El puerto " + puerto + " ya lo usa el destino “" + d.nombre()
                        + "” para escuchar.");
            }
        }
        return new Fuente(id, nombre, grupo, puerto, interfaz, Boolean.TRUE.equals(f.miniatura()));
    }

    /** Cambiar solo el nombre o la miniatura no corta los envíos. */
    private static boolean mismaEntrada(Fuente a, Fuente b) {
        return a.direccion().equals(b.direccion()) && a.interfaz().equals(b.interfaz());
    }

    public synchronized void borrarFuente(String id) {
        repositorio.destinosDe(id).forEach(d -> supervisor.detener(d.id()));
        repositorio.borrarFuente(id);
    }

    // ---------- Destinos ----------

    public synchronized void guardarDestino(String id, DestinoForm f) {
        Destino anterior = id == null ? null : repositorio.destino(id).orElseThrow(EdgeServicio::noExiste);
        Destino nuevo = validarDestino(id == null ? nuevoId() : id, f, anterior,
                repositorio.fuentes(), repositorio.destinos());
        repositorio.guardarDestino(nuevo);
        if (anterior == null || !soloCambiaNombre(anterior, nuevo)) supervisor.aplicar(nuevo);
    }

    private static Destino validarDestino(String id, DestinoForm f, Destino anterior,
                                          List<Fuente> fuentes, List<Destino> destinos) {
        String fuenteId = limpio(f.fuenteId());
        if (fuentes.stream().noneMatch(x -> x.id().equals(fuenteId))) {
            throw new ValidacionException("Elegí una fuente.");
        }
        String nombre = nombre(f.nombre());
        Modo modo = "LISTENER".equals(f.modo()) ? Modo.LISTENER : Modo.CALLER;

        String host = modo == Modo.CALLER ? limpio(f.host()) : "";
        if (modo == Modo.CALLER && (host.length() > 253 || !HOST.matcher(host).matches())) {
            throw new ValidacionException("En modo caller hace falta la IP o el nombre del destino.");
        }
        // Por debajo de 1024 haría falta root para escuchar.
        int puerto = numero(f.puerto(), "puerto SRT", modo == Modo.LISTENER ? 1024 : 1, 65535);
        if (modo == Modo.LISTENER) verificarPuertoLibre(id, puerto, fuentes, destinos);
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
        return new Destino(id, fuenteId, nombre, modo, host, puerto, latencia, clave, largo, streamId,
                anterior == null || anterior.activo());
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

    private static void verificarPuertoLibre(String id, int puerto,
                                             List<Fuente> fuentes, List<Destino> destinos) {
        for (Destino d : destinos) {
            if (!d.id().equals(id) && d.escucha() && d.puerto() == puerto) {
                throw new ValidacionException("El puerto " + puerto + " ya lo usa el destino “" + d.nombre() + "”.");
            }
        }
        for (Fuente f : fuentes) {
            if (f.puerto() == puerto) {
                throw new ValidacionException("El puerto " + puerto + " ya lo usa la fuente “" + f.nombre() + "”.");
            }
        }
    }

    private static boolean soloCambiaNombre(Destino a, Destino b) {
        return new Destino(a.id(), a.fuenteId(), b.nombre(), a.modo(), a.host(), a.puerto(), a.latencia(),
                a.passphrase(), a.largoClave(), a.streamId(), a.activo()).equals(b);
    }

    // ---------- Importación ----------

    /**
     * Todo o nada: arma la configuración resultante, la valida entera y recién entonces la guarda.
     * Los envíos que quedan iguales no se cortan.
     *
     * @param reemplazar   descarta lo que no está en el archivo (solo para archivos globales)
     * @param fuenteElegida fuente a la que se asigna un destino suelto; vacío usa la del archivo
     */
    public synchronized void importar(ArchivoConfiguracion archivo, boolean reemplazar, String fuenteElegida) {
        Map<String, Fuente> fuentes = new LinkedHashMap<>();
        Map<String, Destino> destinos = new LinkedHashMap<>();
        if (archivo.deUnDestino() || !reemplazar) {
            repositorio.fuentes().forEach(f -> fuentes.put(f.id(), f));
            repositorio.destinos().forEach(d -> destinos.put(d.id(), d));
        }
        if (archivo.deUnDestino()) {
            if (archivo.destinos().size() != 1) {
                throw new ValidacionException("El archivo debe traer un solo destino.");
            }
            Destino d = archivo.destinos().get(0);
            Fuente f = fuenteElegida.isEmpty() ? fuenteDelArchivo(archivo, d, fuentes)
                    : repositorio.fuente(fuenteElegida).orElseThrow(EdgeServicio::noExiste);
            fuentes.putIfAbsent(f.id(), f);
            destinos.put(d.id(), d.conFuente(f.id()));
        } else {
            sinRepetir(archivo.fuentes().stream().map(Fuente::id).toList());
            sinRepetir(archivo.destinos().stream().map(Destino::id).toList());
            archivo.fuentes().forEach(f -> fuentes.put(f.id(), f));
            archivo.destinos().forEach(d -> destinos.put(d.id(), d));
        }

        List<Fuente> fuentesOk = new ArrayList<>();
        for (Fuente f : fuentes.values()) {
            fuentesOk.add(conContexto("Fuente", f.nombre(), () -> {
                verificarId(f.id());
                return validarFuente(f.id(), FuenteForm.de(f), fuentesOk, List.of());
            }));
        }
        List<Destino> destinosOk = new ArrayList<>();
        for (Destino d : destinos.values()) {
            destinosOk.add(conContexto("Destino", d.nombre(), () -> {
                verificarId(d.id());
                if (d.modo() == null) throw new ValidacionException("Falta el modo, CALLER o LISTENER.");
                return validarDestino(d.id(), DestinoForm.conPassphrase(d), null, fuentesOk, destinosOk)
                        .conActivo(d.activo());
            }));
        }

        List<Destino> cambiados = destinosOk.stream().filter(d -> cambia(d, fuentesOk)).toList();
        List<String> anteriores = repositorio.destinos().stream().map(Destino::id).toList();
        repositorio.reemplazar(fuentesOk, destinosOk);

        // Primero se detiene todo lo que cambia, para liberar los puertos que pasan de un destino a otro.
        anteriores.stream()
                .filter(id -> destinosOk.stream().noneMatch(d -> d.id().equals(id))
                        || cambiados.stream().anyMatch(d -> d.id().equals(id)))
                .forEach(supervisor::detener);
        cambiados.forEach(supervisor::aplicar);
    }

    /** La fuente local con la misma dirección multicast; si no hay, la del archivo pasa a ser una nueva. */
    private static Fuente fuenteDelArchivo(ArchivoConfiguracion archivo, Destino d, Map<String, Fuente> locales) {
        Fuente original = archivo.fuentes().stream()
                .filter(f -> f.id() != null && f.id().equals(d.fuenteId())).findFirst()
                .orElseThrow(() -> new ValidacionException("El archivo no trae la fuente del destino: elegí una."));
        List<Fuente> iguales = locales.values().stream()
                .filter(f -> f.direccion().equals(original.direccion())).toList();
        if (!iguales.isEmpty()) {
            return iguales.stream().filter(f -> f.id().equals(original.id())).findFirst().orElse(iguales.get(0));
        }
        return !locales.containsKey(original.id()) ? original
                : new Fuente(nuevoId(), original.nombre(), original.grupo(), original.puerto(),
                        original.interfaz(), original.miniatura());
    }

    private boolean cambia(Destino nuevo, List<Fuente> fuentesNuevas) {
        Destino anterior = repositorio.destino(nuevo.id()).orElse(null);
        if (anterior == null || !soloCambiaNombre(anterior, nuevo)) return true;
        Fuente antes = repositorio.fuente(anterior.fuenteId()).orElse(null);
        return antes == null || fuentesNuevas.stream()
                .noneMatch(f -> f.id().equals(antes.id()) && mismaEntrada(antes, f));
    }

    private static <T> T conContexto(String tipo, String nombre, Supplier<T> validacion) {
        try {
            return validacion.get();
        } catch (ValidacionException e) {
            throw new ValidacionException(tipo + " “" + nombre + "”: " + e.getMessage());
        }
    }

    private static void verificarId(String id) {
        if (id == null || !ID.matcher(id).matches()) {
            throw new ValidacionException("El id lleva de 1 a 40 letras, números o guiones.");
        }
    }

    private static void sinRepetir(List<String> ids) {
        if (new HashSet<>(ids).size() != ids.size()) {
            throw new ValidacionException("El archivo tiene registros con el mismo id.");
        }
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
