// SRT EdgePush: refresco del panel y ayudas de los formularios.
(function () {
    const raiz = document.body.dataset.raiz || '/';
    const CADA_MS = 3000;

    // ---------- Confirmaciones ----------
    document.querySelectorAll('[data-confirmar]').forEach((b) => {
        b.addEventListener('click', (e) => { if (!window.confirm(b.dataset.confirmar)) e.preventDefault(); });
    });

    // ---------- Formulario de destino: campos según el modo ----------
    const form = document.getElementById('form-destino');
    if (form) {
        const ajustar = () => {
            const modo = form.elements.modo.value;
            form.querySelectorAll('[data-modo]').forEach((el) => { el.hidden = el.dataset.modo !== modo; });
            form.elements.host.required = modo === 'CALLER';
            form.elements.puerto.min = modo === 'CALLER' ? 1 : 1024;
        };
        form.querySelectorAll('[name=modo]').forEach((r) => r.addEventListener('change', ajustar));
        ajustar();
    }

    // ---------- Importación: qué trae el archivo, antes de enviarlo ----------
    const importar = document.getElementById('form-importar');
    if (importar) {
        const resumenArchivo = importar.querySelector('[data-resumen-archivo]');
        let tipo = null;

        const mostrarTipo = () => {
            importar.querySelectorAll('[data-tipo]').forEach((el) => { el.hidden = el.dataset.tipo !== tipo; });
        };
        importar.elements.archivo.addEventListener('change', async (e) => {
            const archivo = e.target.files[0];
            tipo = null;
            resumenArchivo.textContent = '';
            if (archivo) {
                try {
                    const c = JSON.parse(await archivo.text());
                    if (!Array.isArray(c.fuentes) || !Array.isArray(c.destinos)) throw new Error();
                    tipo = c.tipo === 'destino' ? 'destino' : 'global';
                    resumenArchivo.textContent = tipo === 'destino'
                        ? `Trae el destino “${c.destinos[0]?.nombre ?? 'sin nombre'}”.`
                        : `Trae toda la configuración: ${c.fuentes.length} fuentes y ${c.destinos.length} destinos.`;
                } catch (error) {
                    resumenArchivo.textContent = 'No parece una configuración de SRT EdgePush.';
                }
            }
            mostrarTipo();
        });
        importar.addEventListener('submit', (e) => {
            if (tipo === 'global' && importar.elements.modo.value === 'REEMPLAZAR'
                && !window.confirm('¿Reemplazar toda la configuración? Los destinos que no estén en el archivo se cortan y se borran.')) {
                e.preventDefault();
            }
        });
        mostrarTipo();
    }

    // ---------- Refresco ----------
    const conexion = document.getElementById('conexion');
    const registro = document.querySelector('[data-log]');
    const hayPanel = document.querySelector('[data-resumen]') !== null;

    const texto = (el, valor) => { if (el && el.textContent !== valor) el.textContent = valor; };
    const decimal = (n, d) => (n == null ? '–' : n.toLocaleString('es-AR', { minimumFractionDigits: d, maximumFractionDigits: d }));

    const duracion = (s) => {
        if (s == null) return '–';
        const p = (n) => String(n).padStart(2, '0');
        const dias = Math.floor(s / 86400);
        return (dias ? dias + 'd ' : '') + p(Math.floor(s / 3600) % 24) + ':' + p(Math.floor(s / 60) % 60) + ':' + p(s % 60);
    };

    const senal = (el, nombre, clase) => {
        if (!el) return;
        texto(el, nombre);
        el.className = 'senal senal--' + clase;
    };

    const resumen = (nombre, valor, alto) => {
        const el = document.querySelector(`[data-resumen="${nombre}"]`);
        texto(el, valor);
        el.parentElement.classList.toggle('dato--alto', Boolean(alto));
    };

    function pintar(e) {
        texto(conexion.querySelector('[data-hora]'), e.hora);
        resumen('transmitiendo', String(e.transmitiendo));
        resumen('activos', `${e.activos} de ${e.total}`);
        resumen('cpu', e.cpu == null ? '–' : e.cpu + ' %', e.cpu >= 85);
        resumen('memoria', e.memoria == null ? '–' : e.memoria + ' %', e.memoria >= 90);

        e.fuentes.forEach((f) => {
            const caja = document.querySelector(`[data-fuente="${f.id}"]`);
            if (!caja) return;
            senal(caja.querySelector('[data-senal]'), f.senal, f.clase);
            const img = caja.querySelector('[data-miniatura]');
            const version = String(f.captura);
            if (f.captura && img.dataset.version !== version) {
                img.dataset.version = version;
                img.src = `${raiz}fuentes/${f.id}/miniatura.jpg?v=${version}`;
            }
            img.hidden = !f.captura;
            caja.querySelector('[data-vacio]').hidden = Boolean(f.captura);
        });

        e.destinos.forEach((d) => {
            const fila = document.querySelector(`[data-destino="${d.id}"]`);
            if (!fila) return;
            senal(fila.querySelector('[data-estado]'), d.estado, d.clase);
            const detalle = fila.querySelector('[data-detalle]');
            texto(detalle, d.detalle || '');
            detalle.hidden = !d.detalle;
            const vivo = d.conectadoSegundos != null;
            texto(fila.querySelector('[data-mbps]'), decimal(d.mbps, 2));
            texto(fila.querySelector('[data-rtt]'), decimal(d.rtt, 1));
            texto(fila.querySelector('[data-perdidos]'), vivo ? decimal(d.perdidos, 0) : '–');
            fila.querySelector('[data-perdidos]').title = vivo ? `${decimal(d.retransmitidos, 0)} retransmitidos` : '';
            texto(fila.querySelector('[data-tiempo]'), duracion(d.conectadoSegundos));
        });
    }

    async function pedir(ruta) {
        const r = await fetch(raiz + ruta, { cache: 'no-store', signal: AbortSignal.timeout(8000) });
        if (!r.ok) throw new Error(r.status);
        return r.json();
    }

    async function refrescar() {
        if (!document.hidden) {
            try {
                if (hayPanel) pintar(await pedir('api/estado'));
                if (registro) {
                    const lineas = await pedir(`api/destinos/${registro.dataset.log}/log`);
                    const alFinal = registro.scrollTop + registro.clientHeight >= registro.scrollHeight - 20;
                    texto(registro, lineas.length ? lineas.join('\n') : 'El envío está detenido.');
                    if (alFinal) registro.scrollTop = registro.scrollHeight;
                }
                conexion.classList.remove('estado--error');
                texto(conexion.querySelector('[data-texto]'), 'En línea');
            } catch (e) {
                conexion.classList.add('estado--error');
                texto(conexion.querySelector('[data-texto]'), 'Sin conexión');
            }
        }
        setTimeout(refrescar, CADA_MS);
    }

    if (hayPanel || registro) refrescar();
})();
