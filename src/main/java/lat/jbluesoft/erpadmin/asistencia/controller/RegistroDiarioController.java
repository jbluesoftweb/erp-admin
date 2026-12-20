package lat.jbluesoft.erpadmin.asistencia.controller;

import lat.jbluesoft.erpadmin.core.util.MensajesError;
import lat.jbluesoft.erpadmin.asistencia.dto.ConsolidadoRegistroDTO;
import lat.jbluesoft.erpadmin.asistencia.dto.AsistenciaBloqueDTO.RegistroIndividualDTO;
import lat.jbluesoft.erpadmin.asistencia.dto.AsistenciaRegistroDTO;
import lat.jbluesoft.erpadmin.asistencia.dto.ResumenRegistroDTO;
import lat.jbluesoft.erpadmin.core.security.AccesoFueraDeSucursalException;
import lat.jbluesoft.erpadmin.core.security.AlcanceSucursal;
import lat.jbluesoft.erpadmin.rrhh.model.Departamento;
import lat.jbluesoft.erpadmin.asistencia.model.Ocurrencia;
import lat.jbluesoft.erpadmin.asistencia.model.RegistroDiario;
import lat.jbluesoft.erpadmin.rrhh.model.Personal;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetails;
import lat.jbluesoft.erpadmin.core.service.EtiquetaService;
import lat.jbluesoft.erpadmin.rrhh.service.DepartamentoService;
import lat.jbluesoft.erpadmin.asistencia.service.OcurrenciaService;
import lat.jbluesoft.erpadmin.asistencia.service.RegistroDiarioService;
import lat.jbluesoft.erpadmin.rrhh.service.PersonalService;
import lat.jbluesoft.erpadmin.asistencia.util.PdfGeneratorService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Registro diario de asistencia, consolidado y administración de registros.
 *
 * Alcance, comprobado con {@link AlcanceSucursal}:
 * - registrar, imprimir y actualizar operan siempre sobre el departamento de
 *   quien actúa (AlcanceSucursal.contexto), nunca sobre uno de la petición.
 * - El consolidado usa la sucursal de quien actúa.
 * - Las rutas que reciben un idDepartamento (vista del consolidado,
 *   administración y eliminar-ultimo de ADMIN_SYS) exigen que sea de la
 *   sucursal de quien actúa.
 *
 * Un departamento ajeno o inexistente, o quien actúa sin sucursal válida,
 * dan el mismo 403 ({@link AccesoFueraDeSucursalException}). Por eso las
 * comprobaciones de alcance se hacen fuera de los try: ningún catch las
 * convierte en una página de error o en una redirección.
 */
@Slf4j
@Controller
@RequestMapping("/asistencia")
@RequiredArgsConstructor
public class RegistroDiarioController {

    private final RegistroDiarioService registroDiarioService;
    private final PersonalService personalService;
    private final OcurrenciaService ocurrenciaService;
    private final DepartamentoService departamentoService;
    private final SpringTemplateEngine templateEngine;
    private final PdfGeneratorService pdfGeneratorService;
    private final AlcanceSucursal alcanceSucursal;
    private final EtiquetaService etiquetaService;

    /**
     * Muestra la página de registro de asistencia
     * ACTUALIZADO: Usa prepararRegistroDiario() que compara efectivo vs último registro
     */
    @GetMapping("/registrar")
    @PreAuthorize("hasAnyRole('ADMIN_DPTO', 'ADMIN_APP', 'ADMIN_SYS')")
    public String mostrarRegistro(@AuthenticationPrincipal CustomUserDetails userDetails,
                                  @RequestParam(required = false) LocalDate fecha,
                                  Model model,
                                  RedirectAttributes redirectAttributes) {
        log.info("Mostrando formulario de registro de asistencia para usuario: {}", userDetails.getUsername());

        // El departamento sale del contexto de quien actúa, nunca de la petición
        Integer idDepartamento = alcanceSucursal.contexto(userDetails).idDepartamento();

        try {
            Departamento departamento = departamentoService.buscarPorId(idDepartamento)
                    .orElseThrow(() -> new RuntimeException("Departamento no encontrado"));

            // Si no se especifica fecha, usar la fecha actual
            LocalDate fechaRegistro = (fecha != null) ? fecha : LocalDate.now();

            if (!userDetails.hasRole("ADMIN_SYS")
                    && !registroDiarioService.puedeRegistrarAsistencia(idDepartamento, fechaRegistro)) {
                LocalDate diaHabilAnterior = registroDiarioService.obtenerDiaHabilAnterior(fechaRegistro);

                // Evitar bucle infinito: si ya estamos viendo el día que falta y aun así
                // no se puede registrar, algo más está pasando — no redirigir de nuevo.
                if (!fechaRegistro.equals(diaHabilAnterior)) {
                    redirectAttributes.addFlashAttribute("info",
                            "Tienes registros pendientes. Antes de registrar el "
                            + fechaRegistro + ", debes registrar la asistencia del "
                            + diaHabilAnterior + ".");
                    return "redirect:/asistencia/registrar?fecha=" + diaHabilAnterior;
                }
            }

            if (!userDetails.hasRole("ADMIN_SYS")) {
                LocalDate diaHabilSiguiente = registroDiarioService.obtenerDiaHabilSiguiente(LocalDate.now());
                if (fechaRegistro.isAfter(diaHabilSiguiente)) {
                    model.addAttribute("error",
                            "No puedes registrar asistencia con tanta anticipación. "
                            + "Como máximo puedes adelantar el registro del " + diaHabilSiguiente + ".");
                    return "error";
                }
            }

            // ========== NUEVO: Usar prepararRegistroDiario() ==========
            // Este método compara el efectivo actual vs el último registro
            // y separa en: Grupo 1, Grupo 2 y Ocurrencias
            AsistenciaRegistroDTO dto = registroDiarioService.prepararRegistroDiario(idDepartamento, fechaRegistro);

            // Obtener todas las ocurrencias disponibles para los selects
            List<Ocurrencia> ocurrencias = ocurrenciaService.listarTodas();

            // Datos para el modelo
            model.addAttribute("departamento", departamento);
            model.addAttribute("fechaRegistro", dto.getFechaRegistro());
            model.addAttribute("grupo1", dto.getGrupo1());
            model.addAttribute("grupo2", dto.getGrupo2());
            model.addAttribute("ocurrenciasPreLlenadas", dto.getOcurrencias()); // Pre-llenadas del último registro
            model.addAttribute("ocurrencias", ocurrencias); // Todas las ocurrencias disponibles
            model.addAttribute("totalPersonal", dto.getTotalEfectivo());
            model.addAttribute("existeRegistroAnterior", dto.getExisteRegistroAnterior());
            model.addAttribute("fechaUltimoRegistro", dto.getFechaUltimoRegistro());

            log.info("Personal cargado - Grupo 1: {}, Grupo 2: {}, Ocurrencias: {}",
                    dto.getGrupo1().size(),
                    dto.getGrupo2().size(),
                    dto.getOcurrencias().size());

            return "asistencia/registrar";

        } catch (Exception e) {
            log.error("Error al cargar formulario de registro: {}", e.getMessage(), e);
            model.addAttribute("error", MensajesError.GENERICO);
            return "error";
        }
    }

    /**
     * Guarda el registro de asistencia en bloque - recibe parámetros HTTP directamente
     */
    @PostMapping("/guardar-bloque")
    @PreAuthorize("hasAnyRole('ADMIN_DPTO', 'ADMIN_APP', 'ADMIN_SYS')")
    public String guardarRegistroBloque(HttpServletRequest request,
                                     @AuthenticationPrincipal CustomUserDetails userDetails,
                                     RedirectAttributes redirectAttributes) {

        // El departamento sale del contexto de quien actúa, nunca de la petición
        Integer idDepartamento = alcanceSucursal.contexto(userDetails).idDepartamento();

        try {
            // Extraer fecha del registro
            String fechaRegistroStr = request.getParameter("fechaRegistro");
            LocalDate fechaRegistro = LocalDate.parse(fechaRegistroStr);

            log.info("Iniciando guardado en bloque de registro de asistencia para fecha: {}", fechaRegistro);

            String codigoUsuario = userDetails.getUsername();

            if (!userDetails.hasRole("ADMIN_SYS")
                    && !registroDiarioService.puedeRegistrarAsistencia(idDepartamento, fechaRegistro)) {
                LocalDate diaHabilAnterior = registroDiarioService.obtenerDiaHabilAnterior(fechaRegistro);
                redirectAttributes.addFlashAttribute("info",
                        "Tienes registros pendientes. Antes de registrar el "
                        + fechaRegistro + ", debes registrar la asistencia del "
                        + diaHabilAnterior + ".");
                return "redirect:/asistencia/registrar?fecha=" + diaHabilAnterior;
            }

            if (!userDetails.hasRole("ADMIN_SYS")) {
                LocalDate diaHabilSiguiente = registroDiarioService.obtenerDiaHabilSiguiente(LocalDate.now());
                if (fechaRegistro.isAfter(diaHabilSiguiente)) {
                    redirectAttributes.addFlashAttribute("error",
                            "No puedes registrar asistencia con tanta anticipación. "
                            + "Como máximo puedes adelantar el registro del " + diaHabilSiguiente + ".");
                    return "redirect:/asistencia/registrar";
                }
            }

            // Verificar que no exista ya un registro para esta fecha
            boolean existeRegistro = registroDiarioService.existeRegistroPorDepartamentoYFecha(idDepartamento, fechaRegistro);

            if (existeRegistro) {
                log.warn("Ya existe un registro para la fecha: {}", fechaRegistro);
                redirectAttributes.addFlashAttribute("error",
                        "Ya existe un registro para la fecha " + fechaRegistro +
                                ". Use la opción ACTUALIZAR para modificarlo.");
                return "redirect:/asistencia/registrar";
            }

            List<RegistroIndividualDTO> filas = leerFilas(request);

            // Valida y guarda TODO en una sola transacción: si una fila falla, no se guarda nada
            log.info("Guardando {} registros de asistencia...", filas.size());
            List<RegistroDiario> guardados = registroDiarioService.guardarRegistrosEnBloque(
                    idDepartamento, fechaRegistro, filas, codigoUsuario);

            log.info("Registro de asistencia guardado exitosamente para la fecha: {}", fechaRegistro);
            redirectAttributes.addFlashAttribute("success",
                    "Registro de asistencia guardado exitosamente. Total registros: " + guardados.size());

            // Redirigir a la página de impresión
            return "redirect:/asistencia/imprimir";

        } catch (Exception e) {
            log.error("Error al guardar registro de asistencia en bloque: {}", e.getMessage(), e);
            redirectAttributes.addFlashAttribute("error",
                    MensajesError.GENERICO);
            return "redirect:/asistencia/registrar";
        }
    }

    /**
     * Muestra la página de impresión del registro de asistencia
     * Sin fecha pre-seleccionada - el usuario debe seleccionar
     */
    @GetMapping("/imprimir")
    @PreAuthorize("hasAnyRole('ADMIN_DPTO', 'ADMIN_APP', 'ADMIN_SYS')")
    public String mostrarImprimir(@AuthenticationPrincipal CustomUserDetails userDetails,
                                  @RequestParam(required = false) LocalDate fecha,
                                  Model model) {

        log.info("Mostrando página de impresión para usuario: {}", userDetails.getUsername());

        // El departamento sale del contexto de quien actúa, nunca de la petición
        Integer idDepartamento = alcanceSucursal.contexto(userDetails).idDepartamento();

        try {
            Departamento departamento = departamentoService.buscarPorId(idDepartamento)
                    .orElseThrow(() -> new RuntimeException("Departamento no encontrado"));

            // Obtener todas las ocurrencias disponibles (para referencia)
            List<Ocurrencia> ocurrencias = ocurrenciaService.listarTodas();

            // Si se proporciona una fecha, cargar los datos del registro
            if (fecha != null) {
                log.info("Cargando datos del registro para fecha: {}", fecha);
                cargarDatosRegistro(idDepartamento, fecha, model);
            }

            // Datos básicos para el modelo
            model.addAttribute("departamento", departamento);
            model.addAttribute("fechaSeleccionada", fecha);
            model.addAttribute("ocurrencias", ocurrencias);

            return "asistencia/imprimir";

        } catch (Exception e) {
            log.error("Error al cargar página de impresión: {}", e.getMessage(), e);
            model.addAttribute("error", MensajesError.GENERICO);
            return "error";
        }
    }

    /**
     * Muestra la página de actualización del último registro de asistencia
     * Solo se puede actualizar el último registro
     */
    @GetMapping("/actualizar")
    @PreAuthorize("hasAnyRole('ADMIN_DPTO', 'ADMIN_APP', 'ADMIN_SYS')")
    public String mostrarActualizar(@AuthenticationPrincipal CustomUserDetails userDetails,
                                    Model model) {

        log.info("Mostrando formulario de actualización de registro para usuario: {}", userDetails.getUsername());

        // El departamento sale del contexto de quien actúa, nunca de la petición
        Integer idDepartamento = alcanceSucursal.contexto(userDetails).idDepartamento();

        try {
            Departamento departamento = departamentoService.buscarPorId(idDepartamento)
                    .orElseThrow(() -> new RuntimeException("Departamento no encontrado"));

            // Obtener fecha del último registro
            LocalDate fechaUltimoRegistro = registroDiarioService.obtenerFechaUltimoRegistro(idDepartamento);

            if (fechaUltimoRegistro == null) {
                model.addAttribute("error", "No existe ningún registro para actualizar");
                model.addAttribute("departamento", departamento);
                return "asistencia/actualizar";
            }

            // Obtener registros del último registro
            List<RegistroDiario> registrosUltimo = registroDiarioService.listarPorDepartamentoYFecha(idDepartamento, fechaUltimoRegistro);

            // Separar en 3 grupos (IGUAL QUE REGISTRAR):

            // 1. Grupo 1 que ASISTIERON (código ASI)
            List<RegistroDiario> grupo1 = registrosUltimo.stream()
                    .filter(p -> p.getNivel() != null && p.getNivel().getTipoPersonal() != null)
                    .filter(p -> p.getNivel().getTipoPersonal().getIdTipoPersonal() == 1)
                    .filter(p -> p.getOcurrencia().esAsistencia())
                    .collect(Collectors.toList());

            // 2. Grupo 2 que ASISTIERON (código ASI)
            List<RegistroDiario> grupo2 = registrosUltimo.stream()
                    .filter(p -> p.getNivel() != null && p.getNivel().getTipoPersonal() != null)
                    .filter(p -> p.getNivel().getTipoPersonal().getIdTipoPersonal() == 2)
                    .filter(p -> p.getOcurrencia().esAsistencia())
                    .collect(Collectors.toList());

            // 3. Ocurrencias (TODOS los que NO asistieron, sin importar si son Grupo 1 o Grupo 2)
            List<RegistroDiario> ocurrenciasPreLlenadas = registrosUltimo.stream()
                    .filter(p -> !p.getOcurrencia().esAsistencia())
                    .collect(Collectors.toList());

            // Obtener todas las ocurrencias disponibles
            List<Ocurrencia> ocurrencias = ocurrenciaService.listarTodas();

            // Datos para el modelo
            model.addAttribute("departamento", departamento);
            model.addAttribute("fechaRegistro", fechaUltimoRegistro);
            model.addAttribute("grupo1", grupo1);
            model.addAttribute("grupo2", grupo2);
            model.addAttribute("ocurrenciasPreLlenadas", ocurrenciasPreLlenadas);
            model.addAttribute("ocurrencias", ocurrencias);
            model.addAttribute("totalPersonal", registrosUltimo.size());
            model.addAttribute("esActualizacion", true); // Flag para diferenciar de registrar

            log.info("Último registro cargado - Fecha: {}, Total: {}, Grupo 1: {}, Grupo 2: {}, Ocurrencias: {}",
                    fechaUltimoRegistro, registrosUltimo.size(), grupo1.size(), grupo2.size(), ocurrenciasPreLlenadas.size());

            return "asistencia/actualizar";

        } catch (Exception e) {
            log.error("Error al cargar formulario de actualización: {}", e.getMessage(), e);
            model.addAttribute("error", MensajesError.GENERICO);
            return "error";
        }
    }

    /**
     * Actualiza el último registro de asistencia
     * Elimina el registro anterior y guarda los nuevos datos
     */
    @PostMapping("/actualizar")
    @PreAuthorize("hasAnyRole('ADMIN_DPTO', 'ADMIN_APP', 'ADMIN_SYS')")
    public String actualizarRegistro(HttpServletRequest request,
                                  @AuthenticationPrincipal CustomUserDetails userDetails,
                                  RedirectAttributes redirectAttributes) {

        // El departamento sale del contexto de quien actúa, nunca de la petición
        Integer idDepartamento = alcanceSucursal.contexto(userDetails).idDepartamento();

        try {
            // Extraer fecha del registro
            String fechaRegistroStr = request.getParameter("fechaRegistro");
            LocalDate fechaRegistro = LocalDate.parse(fechaRegistroStr);

            log.info("Iniciando actualización de registro de asistencia para fecha: {}", fechaRegistro);

            // VALIDACIÓN: Verificar que sea el último registro
            LocalDate fechaUltimoRegistro = registroDiarioService.obtenerFechaUltimoRegistro(idDepartamento);

            if (fechaUltimoRegistro == null) {
                redirectAttributes.addFlashAttribute("error", "No existe ningún registro");
                return "redirect:/asistencia/actualizar";
            }

            if (!fechaRegistro.equals(fechaUltimoRegistro)) {
                log.warn("Intento de actualizar registro que no es el último. Fecha: {}, Último: {}",
                        fechaRegistro, fechaUltimoRegistro);
                redirectAttributes.addFlashAttribute("error",
                        "Solo se puede actualizar el último registro. Último registro: " + fechaUltimoRegistro);
                return "redirect:/asistencia/actualizar";
            }

            List<RegistroIndividualDTO> filas = leerFilas(request);

            // Valida contra el registro guardado y actualiza en una sola transacción
            log.info("Actualizando registro con {} registros...", filas.size());
            registroDiarioService.actualizarRegistro(idDepartamento, fechaRegistro, filas);

            log.info("Registro actualizado exitosamente para la fecha: {}", fechaRegistro);
            redirectAttributes.addFlashAttribute("success",
                    "Registro actualizado exitosamente. Total registros: " + filas.size());

            // Redirigir a la página de impresión (sin fecha)
            return "redirect:/asistencia/imprimir";

        } catch (Exception e) {
            log.error("Error al actualizar registro de asistencia: {}", e.getMessage(), e);
            redirectAttributes.addFlashAttribute("error",
                    MensajesError.GENERICO);
            return "redirect:/asistencia/actualizar";
        }
    }

    /**
     * Lee las filas registros[N].* del formulario. Solo convierte texto a
     * tipos; la validación (persona, departamento, repetidos, ocurrencia)
     * la hace el servicio. Se omiten los índices sin persona u ocurrencia.
     */
    private static List<RegistroIndividualDTO> leerFilas(HttpServletRequest request) {
        int maxIndex = -1;
        for (String key : request.getParameterMap().keySet()) {
            if (key.startsWith("registros[") && key.contains("].idPersonal")) {
                String indexStr = key.substring(key.indexOf('[') + 1, key.indexOf(']'));
                maxIndex = Math.max(maxIndex, Integer.parseInt(indexStr));
            }
        }

        log.info("Total registros detectados: {}", maxIndex + 1);

        List<RegistroIndividualDTO> filas = new ArrayList<>();
        for (int i = 0; i <= maxIndex; i++) {
            String prefijo = "registros[" + i + "].";
            String idPersonalStr = request.getParameter(prefijo + "idPersonal");
            String idOcurrenciaStr = request.getParameter(prefijo + "idOcurrencia");

            if (idPersonalStr == null || idOcurrenciaStr == null) {
                continue; // Saltar si no hay datos
            }

            filas.add(new RegistroIndividualDTO(
                    Integer.parseInt(idPersonalStr),
                    Integer.parseInt(idOcurrenciaStr),
                    fechaOpcional(request.getParameter(prefijo + "fechaInicio")),
                    fechaOpcional(request.getParameter(prefijo + "fechaTermino")),
                    request.getParameter(prefijo + "detalle")));
        }
        return filas;
    }

    private static LocalDate fechaOpcional(String valor) {
        return (valor == null || valor.isEmpty()) ? null : LocalDate.parse(valor);
    }

    /**
     * Carga los datos del registro en el modelo para imprimir
     * Método privado de apoyo
     */
    private void cargarDatosRegistro(Integer idDepartamento, LocalDate fecha, Model model) {

        // Verificar que existe el registro
        boolean existeRegistro = registroDiarioService.existeRegistroPorDepartamentoYFecha(idDepartamento, fecha);

        if (!existeRegistro) {
            model.addAttribute("error", "No existe registro para la fecha " + fecha);
            return;
        }

        // 1. Obtener resumen (cuadro de efectivos/descuentos/disponibles)
        ResumenRegistroDTO resumen = registroDiarioService.obtenerResumenRegistro(idDepartamento, fecha);
        model.addAttribute("resumen", resumen);

        // 2. Obtener ocurrencias agrupadas por tipo - GRUPO 1
        Map<String, List<RegistroDiario>> ocurrenciasGrupo1 =
                registroDiarioService.obtenerOcurrenciasAgrupadasPorTipo(idDepartamento, fecha, 1);
        model.addAttribute("ocurrenciasGrupo1", ocurrenciasGrupo1);

        // 3. Obtener ocurrencias agrupadas por tipo - GRUPO 2
        Map<String, List<RegistroDiario>> ocurrenciasGrupo2 =
                registroDiarioService.obtenerOcurrenciasAgrupadasPorTipo(idDepartamento, fecha, 2);
        model.addAttribute("ocurrenciasGrupo2", ocurrenciasGrupo2);

        // 4. Obtener personal presente (mezclados, ordenados por antigüedad)
        List<RegistroDiario> personalPresente =
                registroDiarioService.obtenerPersonalPresenteRegistro(idDepartamento, fecha);
        model.addAttribute("personalPresente", personalPresente);

        log.info("Datos del registro cargados - Efectivos: {}, Descuentos: {}, Presentes: {}",
                resumen.getEfectivosTotal(),
                resumen.getDescuentosTotal(),
                personalPresente.size());
    }

    // ========== ENDPOINTS PARA CONSOLIDADO (ADMIN_APP) ==========

    /**
     * Muestra el consolidado general de asistencia (ADMIN_APP)
     * Vista principal con datepicker y botón para imprimir
     */
    @GetMapping("/consolidado")
    @PreAuthorize("hasAnyRole('ADMIN_APP', 'ADMIN_SYS')")
    public String mostrarConsolidado(@AuthenticationPrincipal CustomUserDetails userDetails,
                                     @RequestParam(required = false) LocalDate fecha,
                                     Model model) {

        LocalDate fechaConsulta = (fecha != null) ? fecha : LocalDate.now();

        log.info("Mostrando consolidado del registro para fecha: {}", fechaConsulta);

        // La sucursal sale del contexto de quien actúa
        Integer idEmpresa = alcanceSucursal.idEmpresa(userDetails);

        try {
            // Obtener consolidado del registro FILTRADO por empresa
            ConsolidadoRegistroDTO consolidado = registroDiarioService.obtenerConsolidadoPorFecha(fechaConsulta, idEmpresa);

            model.addAttribute("consolidado", consolidado);
            model.addAttribute("fechaSeleccionada", fechaConsulta);

            log.info("Consolidado cargado - Total efectivos: {}, Total descuentos: {}, Total disponibles: {}",
                    consolidado.getTotalEfectivosGeneral(),
                    consolidado.getTotalDescuentosGeneral(),
                    consolidado.getTotalDisponiblesGeneral());

            return "asistencia/consolidado";

        } catch (Exception e) {
            log.error("Error al cargar consolidado: {}", e.getMessage(), e);
            model.addAttribute("error", MensajesError.GENERICO);
            return "error";
        }
    }

    /**
     * Vista previa vertical del registro de un departamento específico,
     * para ser cargada dentro de un iframe desde el consolidado.
     * Un departamento de otra sucursal o inexistente da 403.
     */
    @GetMapping("/consolidado/departamento/{idDepartamento}/vista")
    @PreAuthorize("hasAnyRole('ADMIN_APP', 'ADMIN_SYS')")
    public String verRegistroDepartamentoVertical(@AuthenticationPrincipal CustomUserDetails userDetails,
                                            @PathVariable Integer idDepartamento,
                                            @RequestParam LocalDate fecha,
                                            Model model) {

        log.info("Vista previa de registro de departamento {} para modal, fecha {}", idDepartamento, fecha);

        alcanceSucursal.exigirDepartamento(userDetails, idDepartamento);

        try {
            cargarDatosRegistro(idDepartamento, fecha, model);

            return "asistencia/registro-departamento";

        } catch (Exception e) {
            log.error("Error al cargar vista previa de departamento: {}", e.getMessage(), e);
            model.addAttribute("error", "No se pudo cargar el registro de este departamento");
            return "asistencia/registro-departamento";
        }
    }

    /**
     * Página de impresión del consolidado general
     * Se abre automáticamente con window.print()
     */
    @GetMapping("/consolidado/imprimir")
    @PreAuthorize("hasAnyRole('ADMIN_APP', 'ADMIN_SYS')")
    public String imprimirConsolidado(@AuthenticationPrincipal CustomUserDetails userDetails,
                                      @RequestParam LocalDate fecha,
                                      Model model) {

        log.info("Generando impresión del consolidado para fecha: {}", fecha);

        // La sucursal sale del contexto de quien actúa
        Integer idEmpresa = alcanceSucursal.idEmpresa(userDetails);

        try {
            // Obtener consolidado del registro FILTRADO por empresa
            ConsolidadoRegistroDTO consolidado = registroDiarioService.obtenerConsolidadoPorFecha(fecha, idEmpresa);

            model.addAttribute("consolidado", consolidado);
            model.addAttribute("fechaSeleccionada", fecha);

            return "asistencia/consolidado-imprimir";

        } catch (Exception e) {
            log.error("Error al generar impresión del consolidado: {}", e.getMessage(), e);
            model.addAttribute("error", MensajesError.GENERICO);
            return "error";
        }
    }

    /**
     * Descarga el consolidado general en PDF (mismo contenido que consolidado-imprimir.html)
     * Generado 100% en servidor con openhtmltopdf, sin depender del diálogo de impresión.
     */
    @GetMapping("/consolidado/pdf")
    @PreAuthorize("hasAnyRole('ADMIN_APP', 'ADMIN_SYS')")
    public void descargarConsolidadoPdf(@AuthenticationPrincipal CustomUserDetails userDetails,
                                         @RequestParam LocalDate fecha,
                                         HttpServletResponse response) throws IOException {

        log.info("Generando PDF del consolidado para fecha: {}", fecha);

        // La sucursal sale del contexto de quien actúa
        Integer idEmpresa = alcanceSucursal.idEmpresa(userDetails);

        try {
            ConsolidadoRegistroDTO consolidado = registroDiarioService.obtenerConsolidadoPorFecha(fecha, idEmpresa);

            Context context = new Context();
            context.setVariable("consolidado", consolidado);
            context.setVariable("fechaSeleccionada", fecha);
            // Este Context no pasa por EtiquetaControllerAdvice: las etiquetas se añaden aquí
            context.setVariable("etiquetas", etiquetaService.getTodas());

            String html = templateEngine.process("asistencia/consolidado-imprimir", context);

            byte[] pdfBytes = pdfGeneratorService.convertirHtmlAPdf(html);

            String nombreArchivo = "consolidado_" + fecha.toString() + ".pdf";

            response.setContentType("application/pdf");
            response.setHeader("Content-Disposition", "attachment; filename=\"" + nombreArchivo + "\"");
            response.setContentLength(pdfBytes.length);
            response.getOutputStream().write(pdfBytes);
            response.getOutputStream().flush();

        } catch (Exception e) {
            log.error("Error al generar PDF del consolidado: {}", e.getMessage(), e);
            response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "No se pudo generar el PDF");
        }
    }

    /**
     * Elimina el último registro de un departamento. Entran tres roles:
     * - ADMIN_SYS: el último registro de cualquier departamento de su
     *   sucursal (operación de emergencia). Un departamento de otra sucursal
     *   o inexistente da 403.
     * - ADMIN_DPTO y ADMIN_APP (sin ADMIN_SYS): solo el de su propio departamento, que
     *   sale del contexto (el idDepartamento de la petición se ignora), y
     *   solo si es un registro adelantado (fecha posterior a hoy).
     *
     * Sin @Transactional (como el resto de este controlador): cada llamada al
     * servicio usa la suya. Si el controlador abriera una, un rechazo del
     * servicio atrapado abajo la dejaría marcada para rollback y confirmarla
     * daría UnexpectedRollbackException en vez del mensaje.
     */
    @PostMapping("/eliminar-ultimo")
    @PreAuthorize("hasAnyRole('ADMIN_SYS', 'ADMIN_APP', 'ADMIN_DPTO')")
    public String eliminarUltimoRegistro(@RequestParam Integer idDepartamento,
                                      @AuthenticationPrincipal CustomUserDetails userDetails,
                                      RedirectAttributes redirectAttributes) {

        log.info("Usuario {} solicitó eliminar último registro de departamento ID: {}",
                userDetails.getUsername(), idDepartamento);

        AlcanceSucursal.Contexto ctx = alcanceSucursal.contexto(userDetails);
        boolean esAdminSys = ctx.nivel() == AlcanceSucursal.Nivel.SYS;
        if (esAdminSys) {
            alcanceSucursal.exigirDepartamento(userDetails, idDepartamento);
        } else {
            // No SYS (ADMIN_DPTO o ADMIN_APP): forzar su propio departamento, ignorar el de la petición
            idDepartamento = ctx.idDepartamento();
        }

        try {
            // Obtener fecha del último registro antes de eliminar (para el mensaje)
            LocalDate fechaUltimo = registroDiarioService.obtenerFechaUltimoRegistro(idDepartamento);

            if (!esAdminSys) {
                if (fechaUltimo == null) {
                    redirectAttributes.addFlashAttribute("error",
                            "No existe ningún registro para tu departamento.");
                    return "redirect:/asistencia/actualizar";
                }

                if (!fechaUltimo.isAfter(LocalDate.now())) {
                    redirectAttributes.addFlashAttribute("error",
                            "Solo puedes eliminar un registro que hayas registrado por adelantado "
                            + "(una fecha futura). No puedes eliminar el registro de hoy ni de fechas pasadas.");
                    return "redirect:/asistencia/actualizar";
                }
            }

            if (fechaUltimo == null) {
                redirectAttributes.addFlashAttribute("error",
                        "No existe ningún registro para este departamento.");
                return "redirect:/asistencia/actualizar";
            }

            registroDiarioService.eliminarUltimoRegistro(idDepartamento);

            redirectAttributes.addFlashAttribute("success",
                    "Registro del " + fechaUltimo + " eliminado correctamente. " +
                            "Ahora puede realizar los cambios necesarios.");

            log.warn("REGISTRO ELIMINADO — Departamento: {} | Fecha: {} | Por: {}",
                    idDepartamento, fechaUltimo, userDetails.getUsername());

            return "redirect:/asistencia/actualizar";

        } catch (IllegalArgumentException e) {
            log.warn("Error al eliminar registro: {}", e.getMessage());
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/asistencia/actualizar";
        } catch (Exception e) {
            log.error("Error inesperado al eliminar registro: {}", e.getMessage(), e);
            redirectAttributes.addFlashAttribute("error",
                    MensajesError.GENERICO);
            return "redirect:/asistencia/actualizar";
        }
    }

    /**
     * Vista de administración de registros — ADMIN_APP y ADMIN_SYS, solo
     * departamentos de su sucursal. Permite buscar y eliminar registros por
     * departamento y fecha. Un idDepartamento de otra sucursal o inexistente
     * da 403.
     */
    @GetMapping("/admin")
    @PreAuthorize("hasAnyRole('ADMIN_APP', 'ADMIN_SYS')")
    public String vistaAdmin(@AuthenticationPrincipal CustomUserDetails userDetails,
                             @RequestParam(required = false) Integer idDepartamento,
                             @RequestParam(required = false) LocalDate fecha,
                             Model model) {

        log.info("Vista admin registros — usuario: {}", userDetails.getUsername());

        AlcanceSucursal.Contexto ctx = alcanceSucursal.contexto(userDetails);
        if (idDepartamento != null) {
            alcanceSucursal.exigirDepartamento(userDetails, idDepartamento);
        }

        try {
            List<Departamento> departamentos = departamentoService.listarPorEmpresa(ctx.idEmpresa());
            Departamento departamentoUsuario = departamentos.stream()
                    .filter(d -> ctx.idDepartamento().equals(d.getIdDepartamento()))
                    .findFirst()
                    .orElse(null);

            List<RegistroDiario> registros = null;
            boolean busquedaRealizada = false;

            if (idDepartamento != null && fecha != null) {
                registros = registroDiarioService.listarPorDepartamentoYFechaAdmin(idDepartamento, fecha);
                busquedaRealizada = true;
            }

            model.addAttribute("departamentos",         departamentos);
            model.addAttribute("departamentoUsuario",   departamentoUsuario);
            model.addAttribute("idDepartamento",        idDepartamento);
            model.addAttribute("fecha",             fecha);
            model.addAttribute("registros",            registros);
            model.addAttribute("busquedaRealizada", busquedaRealizada);
            model.addAttribute("pageTitle",         "Administración de Registros");
            model.addAttribute("headerTitle",       "Administración de Registros");

            return "asistencia/admin";

        } catch (Exception e) {
            log.error("Error en vista admin: {}", e.getMessage(), e);
            model.addAttribute("error", MensajesError.GENERICO);
            return "error";
        }
    }

    /**
     * Eliminar registro por departamento y fecha — ADMIN_APP y ADMIN_SYS,
     * solo departamentos de su sucursal (otro o inexistente da 403).
     * ADMIN_APP solo puede eliminar el registro de hoy; ADMIN_SYS, cualquiera.
     */
    @PostMapping("/admin/eliminar")
    @PreAuthorize("hasAnyRole('ADMIN_APP', 'ADMIN_SYS')")
    public String eliminarRegistro(@RequestParam Integer idDepartamento,
                                @RequestParam LocalDate fecha,
                                @AuthenticationPrincipal CustomUserDetails userDetails,
                                RedirectAttributes redirectAttributes) {

        log.warn("Usuario {} eliminando registro Departamento: {} fecha: {}",
                userDetails.getUsername(), idDepartamento, fecha);

        alcanceSucursal.exigirDepartamento(userDetails, idDepartamento);

        boolean esAdminSys = userDetails.hasRole("ADMIN_SYS");
        if (!esAdminSys && !fecha.equals(LocalDate.now())) {
            redirectAttributes.addFlashAttribute("error",
                    "Como administrador de la aplicación, solo puedes eliminar el registro del día de hoy. "
                    + "Para eliminar registros de fechas anteriores, contacta a Sistemas (ADMIN_SYS).");
            return "redirect:/asistencia/admin?idDepartamento=" + idDepartamento +
                    "&fecha=" + fecha;
        }

        try {
            registroDiarioService.eliminarRegistroPorDepartamentoYFecha(idDepartamento, fecha);

            redirectAttributes.addFlashAttribute("success",
                    "Registro del " + fecha + " eliminado correctamente. "
                    + "Si existían registros posteriores, también fueron eliminados "
                    + "para mantener la consistencia de los datos.");

        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        } catch (Exception e) {
            log.error("Error al eliminar registro: {}", e.getMessage(), e);
            redirectAttributes.addFlashAttribute("error",
                    MensajesError.GENERICO);
        }

        return "redirect:/asistencia/admin?idDepartamento=" + idDepartamento +
                "&fecha=" + fecha;
    }


}