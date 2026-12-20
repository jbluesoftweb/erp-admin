package lat.jbluesoft.erpadmin.rrhh.controller;

import lat.jbluesoft.erpadmin.core.security.AccesoFueraDeSucursalException;
import lat.jbluesoft.erpadmin.core.security.AlcanceSucursal;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetails;
import lat.jbluesoft.erpadmin.core.util.MensajesError;
import lat.jbluesoft.erpadmin.rrhh.model.*;
import lat.jbluesoft.erpadmin.rrhh.service.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/**
 * Gestión de personal.
 *
 * Alcance (todos los roles, incluido ADMIN_SYS), comprobado con
 * {@link AlcanceSucursal}:
 * - ADMIN_SYS y ADMIN_APP: personal y departamentos de su sucursal; además
 *   incorporan personal habilitado de SIN_EMPRESA.
 * - ADMIN_DPTO: solo su departamento, y solo edita el cargo.
 *
 * Una persona, un departamento o un id ajeno o inexistente dan el mismo 403
 * ({@link AccesoFueraDeSucursalException}); ningún catch lo captura. Los
 * únicos mensajes de error que se muestran son los propios del controlador y
 * el aviso de registros de asistencia ({@link PersonalConRegistrosException});
 * cualquier otro error se muestra con el mensaje genérico.
 */
@Slf4j
@Controller
@RequestMapping("/personal")
@RequiredArgsConstructor
public class PersonalController {

    static final String PERSONA_NO_DISPONIBLE = "Esa persona no está disponible para incorporar.";
    static final String CODIGO_YA_REGISTRADO =
            "El código ya está registrado. Si la persona está en SIN_EMPRESA, incorpórela con la opción Agregar.";
    static final String DNI_YA_REGISTRADO =
            "El DNI ya está registrado. Si la persona está en SIN_EMPRESA, incorpórela con la opción Agregar.";

    private final PersonalService     personalService;
    private final DepartamentoService departamentoService;
    private final NivelService        nivelService;
    private final EspecialidadService especialidadService;
    private final AlcanceSucursal     alcanceSucursal;

    // =============================================
    // LISTAR PERSONAL
    // =============================================

    /**
     * ADMIN_DPTO : solo su departamento; el filtro de departamento se ignora.
     * ADMIN_APP / ADMIN_SYS : toda su sucursal, con filtro por departamento
     * (un departamento ajeno o inexistente da 403).
     */
    @GetMapping("/listar")
    @PreAuthorize("hasAnyRole('ADMIN_DPTO', 'ADMIN_APP', 'ADMIN_SYS')")
    @Transactional(readOnly = true)
    public String listarPersonal(@AuthenticationPrincipal CustomUserDetails userDetails,
                                 @RequestParam(required = false) Integer idDepartamento,
                                 @RequestParam(required = false) String buscar,
                                 Model model) {

        log.info("Listando personal - usuario: {}", userDetails.getUsername());

        AlcanceSucursal.Contexto ctx = alcanceSucursal.contexto(userDetails);
        Departamento departamentoUsuario = departamentoPropio(ctx);
        boolean esAdminDepto = ctx.limitadoADepartamento();
        boolean hayBusqueda  = buscar != null && !buscar.trim().isEmpty();

        List<Departamento> departamentos;
        List<Personal> listaPersonal;
        String headerTitle;

        if (esAdminDepto) {
            // ADMIN_DPTO: solo ve su departamento, sin filtro dropdown
            departamentos = List.of(departamentoUsuario);
            headerTitle = "Personal de la " + departamentoUsuario.getDescripcionCorta();

            if (hayBusqueda) {
                listaPersonal = personalService.buscarPorCodigoONombreEnEmpresa(buscar.trim(), ctx.idEmpresa())
                        .stream()
                        .filter(p -> p.getDepartamento() != null
                                && ctx.idDepartamento().equals(p.getDepartamento().getIdDepartamento()))
                        .toList();
            } else {
                listaPersonal = personalService.listarPorDepartamentoConRelaciones(ctx.idDepartamento());
            }

        } else {
            // ADMIN_APP / ADMIN_SYS: toda su sucursal con filtro por departamento
            if (idDepartamento != null) {
                alcanceSucursal.exigirDepartamento(userDetails, idDepartamento);
            }
            departamentos = departamentoService.listarPorEmpresa(ctx.idEmpresa());
            headerTitle = "Personal de la Empresa";

            if (hayBusqueda) {
                listaPersonal = personalService.buscarPorCodigoONombreEnEmpresa(buscar.trim(), ctx.idEmpresa());
            } else if (idDepartamento != null) {
                listaPersonal = personalService.listarPorDepartamentoConRelaciones(idDepartamento);
            } else {
                // Sin filtro: toda la sucursal por antigüedad global
                listaPersonal = personalService.listarPorEmpresaOrdenadoAntiguedad(ctx.idEmpresa());
            }
        }

        model.addAttribute("listaPersonal",              listaPersonal);
        model.addAttribute("departamentos",              departamentos);
        model.addAttribute("idDepartamentoSeleccionada", esAdminDepto ? null : idDepartamento);
        model.addAttribute("buscar",                     buscar);
        model.addAttribute("departamento",               departamentoUsuario);
        model.addAttribute("headerTitle",                headerTitle);
        model.addAttribute("pageTitle",                  "Listar Personal");
        model.addAttribute("esAdminSys",                 ctx.nivel() == AlcanceSucursal.Nivel.SYS);
        model.addAttribute("esAdminApp",                 ctx.nivel() == AlcanceSucursal.Nivel.APP);
        model.addAttribute("esAdminDepto",               esAdminDepto);

        log.info("Personal cargado: {} registros", listaPersonal.size());
        return "personal/listar-personal";
    }

    // =============================================
    // AGREGAR / BUSCAR EN SIN_EMPRESA (ADMIN_APP y ADMIN_SYS)
    // =============================================

    /**
     * Muestra el formulario de búsqueda, con los departamentos de la
     * sucursal como destino.
     */
    @GetMapping("/agregar")
    @PreAuthorize("hasAnyRole('ADMIN_APP', 'ADMIN_SYS')")
    @Transactional(readOnly = true)
    public String mostrarAgregar(@AuthenticationPrincipal CustomUserDetails userDetails,
                                 Model model) {

        log.info("Mostrando página agregar personal - usuario: {}", userDetails.getUsername());

        AlcanceSucursal.Contexto ctx = contextoAdmin(userDetails);
        prepararAgregar(ctx, userDetails, model);
        return "personal/registrar-persona";
    }

    /**
     * Busca personal incorporable (habilitado, en SIN_EMPRESA) por código o
     * apellidos/nombres.
     */
    @PostMapping("/buscar")
    @PreAuthorize("hasAnyRole('ADMIN_APP', 'ADMIN_SYS')")
    @Transactional(readOnly = true)
    public String buscarPersonal(@AuthenticationPrincipal CustomUserDetails userDetails,
                                 @RequestParam String query,
                                 Model model) {

        log.info("Buscando personal en SIN_EMPRESA");

        AlcanceSucursal.Contexto ctx = contextoAdmin(userDetails);

        // Buscar SOLO en SIN_EMPRESA
        List<Personal> resultados = personalService.buscarEnSinEmpresa(query.trim()).stream()
                .filter(p -> alcanceSucursal.puedeIncorporar(userDetails, p))
                .toList();

        prepararAgregar(ctx, userDetails, model);
        model.addAttribute("resultados",        resultados);
        model.addAttribute("query",             query);
        model.addAttribute("busquedaRealizada", true);
        return "personal/registrar-persona";
    }

    /**
     * Incorpora personal de SIN_EMPRESA a un departamento de la sucursal.
     * Destino ajeno o inexistente: 403. Persona inexistente, que no está en
     * SIN_EMPRESA o deshabilitada: el mismo mensaje en todos los casos.
     *
     * Sin @Transactional: actualizar() compara con el departamento guardado
     * (para validar registros y eliminar el usuario) y su aviso debe llegar
     * al usuario sin dejar la transacción marcada para rollback.
     */
    @PostMapping("/asignar")
    @PreAuthorize("hasAnyRole('ADMIN_APP', 'ADMIN_SYS')")
    public String asignarPersonal(@RequestParam Integer idPersonal,
                                  @RequestParam Integer idDepartamento,
                                  @AuthenticationPrincipal CustomUserDetails userDetails,
                                  RedirectAttributes redirectAttributes) {

        log.info("Asignando personal ID: {} a departamento ID: {}", idPersonal, idDepartamento);

        contextoAdmin(userDetails);
        Departamento destino = destinoPropio(userDetails, idDepartamento);

        Personal personal = personalService.obtenerPorId(idPersonal).orElse(null);
        if (personal == null || !alcanceSucursal.puedeIncorporar(userDetails, personal)) {
            log.warn("Incorporación rechazada: persona no disponible");
            redirectAttributes.addFlashAttribute("error", PERSONA_NO_DISPONIBLE);
            return "redirect:/personal/agregar";
        }

        try {
            personal.setDepartamento(destino);
            personalService.actualizar(personal);

            redirectAttributes.addFlashAttribute("success",
                    personal.getFullName() + " incorporado correctamente a "
                            + destino.getDescripcionCorta());
            return "redirect:/personal/listar";

        } catch (AccessDeniedException e) {
            throw e;
        } catch (PersonalConRegistrosException e) {
            log.warn("Bloqueo por registro activo al incorporar personal ID {}", idPersonal);
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/personal/agregar";
        } catch (Exception e) {
            log.error("Error al asignar personal: {}", e.getMessage(), e);
            redirectAttributes.addFlashAttribute("error", MensajesError.GENERICO);
            return "redirect:/personal/agregar";
        }
    }

    // =============================================
    // REGISTRAR NUEVO PERSONAL (ADMIN_APP y ADMIN_SYS)
    // =============================================

    @GetMapping("/registrar")
    @PreAuthorize("hasAnyRole('ADMIN_APP', 'ADMIN_SYS')")
    @Transactional(readOnly = true)
    public String mostrarRegistrar(@AuthenticationPrincipal CustomUserDetails userDetails,
                                   Model model) {

        log.info("Mostrando formulario registrar nuevo personal - usuario: {}", userDetails.getUsername());

        AlcanceSucursal.Contexto ctx = contextoAdmin(userDetails);

        model.addAttribute("departamento",   departamentoPropio(ctx));
        model.addAttribute("departamentos",  departamentoService.listarPorEmpresa(ctx.idEmpresa()));
        model.addAttribute("tipoPersonales", nivelService.listarTipoPersonales());
        model.addAttribute("niveles",        nivelService.listarTodos());
        model.addAttribute("especialidades", especialidadService.listarTodas());
        model.addAttribute("headerTitle",    "Registrar Personal");
        model.addAttribute("pageTitle",      "Registrar Personal");
        return "personal/registrar-nuevo";
    }

    /**
     * Guarda nuevo personal en un departamento de la sucursal (ajeno o
     * inexistente: 403). Si el código o el DNI ya existen, se avisa sin
     * revelar a quién pertenecen ni en qué sucursal están.
     *
     * Sin @Transactional, como asignar: guardar() tiene la suya. Si el
     * controlador abriera otra, un rechazo de guardar() (por ejemplo un
     * código repetido entre la comprobación de arriba y el alta) la dejaría
     * marcada para rollback y, pese al catch, confirmarla daría
     * UnexpectedRollbackException en vez del mensaje.
     */
    @PostMapping("/registrar")
    @PreAuthorize("hasAnyRole('ADMIN_APP', 'ADMIN_SYS')")
    public String guardarPersonal(@RequestParam String codigo,
                                  @RequestParam String dni,
                                  @RequestParam String apPat,
                                  @RequestParam String apMat,
                                  @RequestParam String nombres,
                                  @RequestParam Integer idNivel,
                                  @RequestParam Integer idEspecialidad,
                                  @RequestParam Integer idDepartamento,
                                  @RequestParam Integer antiguedad,
                                  @RequestParam(required = false) String cargo,
                                  @AuthenticationPrincipal CustomUserDetails userDetails,
                                  RedirectAttributes redirectAttributes) {

        log.info("Guardando nuevo personal - usuario: {}", userDetails.getUsername());

        contextoAdmin(userDetails);
        Departamento departamento = destinoPropio(userDetails, idDepartamento);

        if (personalService.buscarPorCodigo(codigo.trim()).isPresent()) {
            redirectAttributes.addFlashAttribute("error", CODIGO_YA_REGISTRADO);
            return "redirect:/personal/registrar";
        }
        if (personalService.buscarPorDni(dni.trim()).isPresent()) {
            redirectAttributes.addFlashAttribute("error", DNI_YA_REGISTRADO);
            return "redirect:/personal/registrar";
        }

        try {
            Nivel nivel = nivelService.buscarPorId(idNivel)
                    .orElseThrow(() -> new IllegalStateException("Nivel no encontrado"));
            Especialidad especialidad = especialidadService.buscarPorId(idEspecialidad)
                    .orElseThrow(() -> new IllegalStateException("Especialidad no encontrada"));

            // Validar coherencia nivel/especialidad (mismo tipo de personal)
            if (!nivel.getTipoPersonal().getIdTipoPersonal()
                    .equals(especialidad.getTipoPersonal().getIdTipoPersonal())) {
                redirectAttributes.addFlashAttribute("error",
                        "El nivel y la especialidad no corresponden al mismo tipo de personal.");
                return "redirect:/personal/registrar";
            }

            Personal personal = new Personal();
            personal.setCodigo(codigo.trim());
            personal.setDni(dni.trim());
            personal.setApPat(apPat.trim().toUpperCase());
            personal.setApMat(apMat.trim().toUpperCase());
            personal.setNombres(nombres.trim().toUpperCase());
            personal.setNivel(nivel);
            personal.setEspecialidad(especialidad);
            personal.setDepartamento(departamento);
            personal.setAntiguedad(antiguedad);
            personal.setCargo(cargo != null ? cargo.trim() : null);
            personal.setEnabled(true);
            personal.setCreatedBy(userDetails.getUsername());

            personalService.guardar(personal);

            redirectAttributes.addFlashAttribute("success",
                    "Personal registrado correctamente: " + personal.getFullName());
            return "redirect:/personal/listar";

        } catch (AccessDeniedException e) {
            throw e;
        } catch (Exception e) {
            log.error("Error al guardar personal: {}", e.getMessage(), e);
            redirectAttributes.addFlashAttribute("error", MensajesError.GENERICO);
            return "redirect:/personal/registrar";
        }
    }

    // =============================================
    // EDITAR PERSONAL
    // =============================================

    /**
     * ADMIN_DPTO : solo cargo, y solo personal de su departamento.
     * ADMIN_APP / ADMIN_SYS : todos los campos, personal de su sucursal.
     */
    @GetMapping("/editar/{id}")
    @PreAuthorize("hasAnyRole('ADMIN_DPTO', 'ADMIN_APP', 'ADMIN_SYS')")
    @Transactional(readOnly = true)
    public String mostrarEditar(@PathVariable Integer id,
                                @AuthenticationPrincipal CustomUserDetails userDetails,
                                Model model) {

        log.info("Mostrando edición de personal ID: {} - usuario: {}", id, userDetails.getUsername());

        AlcanceSucursal.Contexto ctx = alcanceSucursal.contexto(userDetails);
        Personal personal = personalPropio(userDetails, id);

        model.addAttribute("personal",       personal);
        model.addAttribute("departamento",   departamentoPropio(ctx));
        model.addAttribute("departamentos",  departamentoService.listarPorEmpresa(ctx.idEmpresa()));
        model.addAttribute("tipoPersonales", nivelService.listarTipoPersonales());
        model.addAttribute("niveles",        nivelService.listarTodos());
        model.addAttribute("especialidades", especialidadService.listarTodas());
        model.addAttribute("headerTitle",    "Editar Personal");
        model.addAttribute("pageTitle",      "Editar Personal");
        model.addAttribute("esAdminSys",     ctx.nivel() == AlcanceSucursal.Nivel.SYS);
        model.addAttribute("esAdminApp",     ctx.nivel() == AlcanceSucursal.Nivel.APP);
        model.addAttribute("esAdminDepto",   ctx.limitadoADepartamento());
        model.addAttribute("rolActual",      userDetails.getAuthorities().iterator().next()
                .getAuthority().replace("ROLE_", ""));

        return "personal/editar-persona";
    }

    @PostMapping("/editar/{id}")
    @PreAuthorize("hasAnyRole('ADMIN_DPTO', 'ADMIN_APP', 'ADMIN_SYS')")
    public String actualizarPersonal(@PathVariable Integer id,
                                     @RequestParam(required = false) Integer idNivel,
                                     @RequestParam(required = false) Integer idEspecialidad,
                                     @RequestParam(required = false) Integer idDepartamento,
                                     @RequestParam(required = false) Integer antiguedad,
                                     @RequestParam(required = false) String cargo,
                                     @AuthenticationPrincipal CustomUserDetails userDetails,
                                     RedirectAttributes redirectAttributes) {

        log.info("Actualizando personal ID: {} - usuario: {}", id, userDetails.getUsername());

        AlcanceSucursal.Contexto ctx = alcanceSucursal.contexto(userDetails);
        Personal personal = personalPropio(userDetails, id);

        // ADMIN_APP / ADMIN_SYS: el destino también debe ser de su sucursal
        Departamento destino = (!ctx.limitadoADepartamento() && idDepartamento != null)
                ? destinoPropio(userDetails, idDepartamento)
                : null;

        try {
            // ADMIN_DPTO: solo puede actualizar el cargo
            if (ctx.limitadoADepartamento()) {
                if (cargo != null) {
                    personal.setCargo(cargo.trim());
                }
                personalService.actualizar(personal);
                redirectAttributes.addFlashAttribute("success",
                        "Cargo actualizado correctamente: " + personal.getFullName());
                return "redirect:/personal/listar";
            }

            // ADMIN_APP / ADMIN_SYS: pueden editar todos los campos
            if (idNivel != null && idEspecialidad != null) {
                Nivel nivel = nivelService.buscarPorId(idNivel)
                        .orElseThrow(() -> new IllegalStateException("Nivel no encontrado"));
                Especialidad especialidad = especialidadService.buscarPorId(idEspecialidad)
                        .orElseThrow(() -> new IllegalStateException("Especialidad no encontrada"));

                // Validar coherencia nivel/especialidad
                if (!nivel.getTipoPersonal().getIdTipoPersonal()
                        .equals(especialidad.getTipoPersonal().getIdTipoPersonal())) {
                    redirectAttributes.addFlashAttribute("error",
                            "El nivel y la especialidad no corresponden al mismo tipo de personal.");
                    return "redirect:/personal/editar/" + id;
                }
                personal.setNivel(nivel);
                personal.setEspecialidad(especialidad);
            }

            if (destino != null) {
                personal.setDepartamento(destino);
            }
            if (antiguedad != null) {
                personal.setAntiguedad(antiguedad);
            }
            if (cargo != null) {
                personal.setCargo(cargo.trim());
            }

            personalService.actualizar(personal);
            redirectAttributes.addFlashAttribute("success",
                    "Personal actualizado correctamente: " + personal.getFullName());
            return "redirect:/personal/listar";

        } catch (AccessDeniedException e) {
            throw e;
        } catch (PersonalConRegistrosException e) {
            log.warn("Bloqueo por registro activo al actualizar personal ID {}", id);
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/personal/editar/" + id;
        } catch (Exception e) {
            log.error("Error al actualizar personal: {}", e.getMessage(), e);
            redirectAttributes.addFlashAttribute("error", MensajesError.GENERICO);
            return "redirect:/personal/editar/" + id;
        }
    }

    // =============================================
    // MOVER A SIN_EMPRESA (ADMIN_APP y ADMIN_SYS)
    // =============================================

    /**
     * Mueve personal de la sucursal a SIN_DPTO / SIN_EMPRESA, para que otra
     * sucursal pueda incorporarlo. El servicio elimina su usuario.
     *
     * Sin @Transactional, por la misma razón que asignar: el aviso de
     * registros debe llegar al usuario.
     */
    @PostMapping("/mover-sin-unidad/{id}")
    @PreAuthorize("hasAnyRole('ADMIN_SYS', 'ADMIN_APP')")
    public String moverASinEmpresa(@PathVariable Integer id,
                                   @AuthenticationPrincipal CustomUserDetails userDetails,
                                   RedirectAttributes redirectAttributes) {

        log.info("Moviendo personal ID: {} a SIN_EMPRESA - usuario: {}", id, userDetails.getUsername());

        contextoAdmin(userDetails);
        Personal personal = personalPropio(userDetails, id);

        try {
            Departamento sinDepartamento = departamentoService.buscarPorDescripcionCorta("SIN_DPTO")
                    .orElseThrow(() -> new IllegalStateException(
                            "No existe el departamento SIN_DPTO en el sistema."));

            String nombre = personal.getFullName();
            personalService.moverASinEmpresa(id, sinDepartamento.getIdDepartamento());

            redirectAttributes.addFlashAttribute("success",
                    nombre + " movido a SIN_EMPRESA correctamente. "
                            + "Ahora puede ser incorporado por otra unidad.");
            return "redirect:/personal/listar";

        } catch (AccessDeniedException e) {
            throw e;
        } catch (PersonalConRegistrosException e) {
            log.warn("Bloqueo por registro activo al mover a SIN_EMPRESA personal ID {}", id);
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/personal/listar";
        } catch (Exception e) {
            log.error("Error al mover personal a SIN_EMPRESA: {}", e.getMessage(), e);
            redirectAttributes.addFlashAttribute("error", MensajesError.GENERICO);
            return "redirect:/personal/listar";
        }
    }

    // =============================================
    // SEGURIDAD: SUCURSAL (AlcanceSucursal)
    // =============================================

    /** Contexto de ADMIN_APP o ADMIN_SYS; ADMIN_DPTO se rechaza. */
    private AlcanceSucursal.Contexto contextoAdmin(CustomUserDetails userDetails) {
        AlcanceSucursal.Contexto ctx = alcanceSucursal.contexto(userDetails);
        if (ctx.limitadoADepartamento()) {
            throw rechazo("ADMIN_DPTO en una acción de administración de personal");
        }
        return ctx;
    }

    /** Persona existente y dentro del alcance de quien actúa; si no, 403. */
    private Personal personalPropio(CustomUserDetails userDetails, Integer id) {
        Personal personal = personalService.obtenerPorId(id)
                .orElseThrow(() -> rechazo("personal inexistente"));
        alcanceSucursal.exigirPersonal(userDetails, personal);
        return personal;
    }

    /** Departamento destino existente y de la sucursal; si no, 403. */
    private Departamento destinoPropio(CustomUserDetails userDetails, Integer idDepartamento) {
        alcanceSucursal.exigirDepartamento(userDetails, idDepartamento);
        return departamentoService.buscarPorId(idDepartamento)
                .orElseThrow(() -> rechazo("departamento inexistente"));
    }

    private Departamento departamentoPropio(AlcanceSucursal.Contexto ctx) {
        return departamentoService.buscarPorId(ctx.idDepartamento())
                .orElseThrow(() -> rechazo("departamento de quien actúa no encontrado"));
    }

    private void prepararAgregar(AlcanceSucursal.Contexto ctx, CustomUserDetails userDetails, Model model) {
        model.addAttribute("departamento",  departamentoPropio(ctx));
        model.addAttribute("departamentos", departamentoService.listarPorEmpresa(ctx.idEmpresa()));
        model.addAttribute("headerTitle",   "Agregar Personal");
        model.addAttribute("pageTitle",     "Agregar Personal");
        model.addAttribute("esAdminSys",    ctx.nivel() == AlcanceSucursal.Nivel.SYS);
        model.addAttribute("rolActual",     userDetails.getAuthorities().iterator().next()
                .getAuthority().replace("ROLE_", ""));
    }

    /** Registra el motivo (sin datos del recurso) y devuelve el rechazo genérico. */
    private static AccesoFueraDeSucursalException rechazo(String motivo) {
        log.warn("Gestión de personal rechazada: {}", motivo);
        return new AccesoFueraDeSucursalException();
    }
}
