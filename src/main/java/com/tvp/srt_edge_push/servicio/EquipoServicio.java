package com.tvp.srt_edge_push.servicio;

import com.sun.management.OperatingSystemMXBean;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;

/** Uso de CPU y memoria de toda la VM, en porcentaje. */
@Service
public class EquipoServicio {

    private final OperatingSystemMXBean so =
            (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();

    public Integer cpu() {
        double carga = so.getCpuLoad();
        return carga < 0 || Double.isNaN(carga) ? null : (int) Math.round(carga * 100);
    }

    /** MemAvailable descuenta la caché de disco, que Linux libera cuando hace falta. */
    public Integer memoria() {
        long total = 0;
        long libre = 0;
        try {
            for (String l : Files.readAllLines(Path.of("/proc/meminfo"))) {
                if (l.startsWith("MemTotal:")) total = kb(l);
                if (l.startsWith("MemAvailable:")) libre = kb(l);
            }
        } catch (IOException e) {
            return null;
        }
        return total == 0 ? null : (int) Math.round(100.0 * (total - libre) / total);
    }

    private static long kb(String linea) {
        return Long.parseLong(linea.replaceAll("\\D", ""));
    }
}
