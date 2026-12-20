/* Crear usuario: buscador de personal que rellena el campo Código.
   Es solo una ayuda: el código manual sigue funcionando y el servidor valida
   siempre al enviar. Los datos recibidos se muestran solo con textContent
   (nunca innerHTML), para que un nombre con HTML se vea como texto. */
(function () {
    'use strict';

    var ESPERA_MS = 300;
    var MIN_CARACTERES = 2;

    try {
        var fila = document.getElementById('filaBuscadorPersonal');
        var buscador = document.getElementById('buscarPersonal');
        var lista = document.getElementById('resultadosPersonal');
        var estado = document.getElementById('buscarPersonalEstado');
        var codigo = document.getElementById('codigo');
        var elegida = document.getElementById('personaElegida');
        if (!fila || !buscador || !lista || !estado || !codigo || !elegida) { return; }

        var url = buscador.getAttribute('data-url');
        if (!url || !window.fetch) { return; }

        var resultados = [];
        var activo = -1;
        var temporizador = null;
        var peticion = 0;
        var controlador = null;

        fila.hidden = false;

        // ---------- Lista de resultados ----------

        function cerrarLista() {
            lista.hidden = true;
            lista.textContent = '';
            resultados = [];
            activo = -1;
            buscador.setAttribute('aria-expanded', 'false');
            buscador.removeAttribute('aria-activedescendant');
        }

        function texto(etiqueta, clase, valor) {
            var el = document.createElement(etiqueta);
            el.className = clase;
            el.textContent = valor || '';
            return el;
        }

        function mostrarResultados(datos) {
            cerrarLista();
            resultados = datos;
            if (datos.length === 0) {
                estado.textContent = 'Sin resultados.';
                return;
            }

            datos.forEach(function (p, i) {
                var item = document.createElement('li');
                item.id = 'resultadoPersonal-' + i;
                item.className = 'buscador-opcion';
                item.setAttribute('role', 'option');
                item.setAttribute('aria-selected', 'false');

                item.appendChild(texto('span', 'buscador-nombre', p.nombreCompleto));
                var detalle = [p.codigo, p.nivelEspecialidad, p.departamento]
                    .filter(function (v) { return v; }).join(' · ');
                item.appendChild(texto('span', 'buscador-detalle', detalle));

                // mousedown para elegir antes de que el campo pierda el foco
                item.addEventListener('mousedown', function (e) {
                    e.preventDefault();
                    elegir(i);
                });
                lista.appendChild(item);
            });

            lista.hidden = false;
            buscador.setAttribute('aria-expanded', 'true');
            estado.textContent = datos.length === 1
                ? '1 resultado.'
                : datos.length + ' resultados.';
        }

        function marcar(indice) {
            var items = lista.children;
            if (activo >= 0 && items[activo]) {
                items[activo].classList.remove('activa');
                items[activo].setAttribute('aria-selected', 'false');
            }
            activo = indice;
            if (activo >= 0 && items[activo]) {
                items[activo].classList.add('activa');
                items[activo].setAttribute('aria-selected', 'true');
                buscador.setAttribute('aria-activedescendant', items[activo].id);
                items[activo].scrollIntoView({ block: 'nearest' });
            } else {
                buscador.removeAttribute('aria-activedescendant');
            }
        }

        function elegir(indice) {
            var p = resultados[indice];
            if (!p) { return; }
            codigo.value = p.codigo;
            elegida.textContent = '';
            elegida.appendChild(texto('span', 'persona-elegida-etiqueta', 'Elegido: '));
            elegida.appendChild(texto('strong', '', p.nombreCompleto));
            elegida.appendChild(document.createTextNode(' (' + p.codigo + ')'));
            elegida.hidden = false;
            buscador.value = '';
            estado.textContent = '';
            cerrarLista();
            codigo.focus();
        }

        // ---------- Búsqueda ----------

        function buscar(consulta) {
            var numero = ++peticion;
            if (controlador) { controlador.abort(); }
            controlador = window.AbortController ? new AbortController() : null;

            fetch(url + '?q=' + encodeURIComponent(consulta), {
                headers: { 'Accept': 'application/json' },
                credentials: 'same-origin',
                signal: controlador ? controlador.signal : undefined
            }).then(function (r) {
                var tipo = r.headers.get('Content-Type') || '';
                // Sesión vencida: el servidor redirige al login (HTML), no es JSON
                if (!r.ok || r.redirected || tipo.indexOf('application/json') === -1) {
                    throw new Error('respuesta no válida');
                }
                return r.json();
            }).then(function (datos) {
                if (numero !== peticion) { return; }
                mostrarResultados(Array.isArray(datos) ? datos : []);
            }).catch(function (e) {
                if (e && e.name === 'AbortError') { return; }
                if (numero !== peticion) { return; }
                cerrarLista();
                estado.textContent = 'No se pudo buscar. Recarga la página e inténtalo de nuevo.';
            });
        }

        buscador.addEventListener('input', function () {
            clearTimeout(temporizador);
            var consulta = buscador.value.trim();
            if (consulta.length < MIN_CARACTERES) {
                peticion++;
                if (controlador) { controlador.abort(); }
                cerrarLista();
                estado.textContent = '';
                return;
            }
            temporizador = setTimeout(function () { buscar(consulta); }, ESPERA_MS);
        });

        // ---------- Teclado ----------

        buscador.addEventListener('keydown', function (e) {
            var abierta = !lista.hidden && resultados.length > 0;
            switch (e.key) {
                case 'ArrowDown':
                    if (!abierta) { return; }
                    e.preventDefault();
                    marcar(activo < resultados.length - 1 ? activo + 1 : 0);
                    break;
                case 'ArrowUp':
                    if (!abierta) { return; }
                    e.preventDefault();
                    marcar(activo > 0 ? activo - 1 : resultados.length - 1);
                    break;
                case 'Enter':
                    // Enter en el buscador nunca envía el formulario
                    e.preventDefault();
                    if (abierta) { elegir(activo >= 0 ? activo : 0); }
                    break;
                case 'Escape':
                    if (abierta) {
                        e.preventDefault();
                        cerrarLista();
                        estado.textContent = '';
                    }
                    break;
                default:
                    break;
            }
        });

        buscador.addEventListener('blur', function () {
            cerrarLista();
        });

        // Si se cambia el código a mano, la persona elegida ya no corresponde
        codigo.addEventListener('input', function () {
            elegida.hidden = true;
            elegida.textContent = '';
        });
    } catch (e) {
        // Si algo falla, el campo Código sigue funcionando por sí solo.
        if (window.console && console.warn) { console.warn('Buscador de personal no disponible:', e); }
    }
})();
