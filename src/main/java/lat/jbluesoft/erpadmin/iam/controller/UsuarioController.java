package lat.jbluesoft.erpadmin.iam.controller;

import lat.jbluesoft.erpadmin.core.security.AccesoFueraDeSucursalException;
import lat.jbluesoft.erpadmin.core.security.AlcanceSucursal;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetails;
import lat.jbluesoft.erpadmin.core.util.MensajesError;
import lat.jbluesoft.erpadmin.core.util.TextoBusqueda;
import lat.jbluesoft.erpadmin.iam.dto.PersonalBusquedaDTO;
import lat.jbluesoft.erpadmin.iam.model.RegistroSistema;
import lat.jbluesoft.erpadmin.iam.model.Rol;
import lat.jbluesoft.erpadmin.iam.model.Usuario;
import lat.jbluesoft.erpadmin.iam.repository.RolRepository;
import lat.jbluesoft.erpadmin.iam.service.CredencialTemporal;
import lat.jbluesoft.erpadmin.iam.service.UsuarioService;
import lat.jbluesoft.erpadmin.rrhh.model.Personal;
import lat.jbluesoft.erpadmin.rrhh.service.PersonalService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static lat.jbluesoft.erpadmin.core.security.AlcanceSucursal.ROL_APP;
import static lat.jbluesoft.erpadmin.core.security.AlcanceSucursal.ROL_DPTO;
import static lat.jbluesoft.erpadmin.core.security.AlcanceSucursal.ROL_SYS;

/**
 * Gestión de usuarios de ERP Admin.
 *
 * Alcance (todos los roles, incluido ADMIN_SYS): solo usuarios y personal de
 * la sucursal de quien actúa, comprobado con {@link AlcanceSucursal}.
 *
 * Roles:
 * - ADMIN_SYS gestiona ADMIN_SYS, ADMIN_APP y ADMIN_DPTO.
 * - ADMIN_APP gestiona solo ADMIN_DPTO.
 * - ADMIN_DPTO no gestiona usuarios.
 *
 * Todo rechazo (sucursal ajena, rol no gestionable, id o rol inexistente)
 * lanza {@link AccesoFueraDeSucursalException}: la misma respuesta 403
 * genérica, sin revelar si el recurso existe. Ningún catch de este
 * controlador la captura.
 *
 * Única excepción, en POST /crear: si el código no existe, es de otra
 * sucursal o no puede tener usuario, se vuelve al formulario con el mismo
 * mensaje ({@link #CODIGO_NO_DISPONIBLE}) en los tres casos. El rol se
 * comprueba antes, así que un rol no permitido sigue dando 403.
 */
@Slf4j
@Controller
@RequestMapping("/asistencia/usuarios")
@RequiredArgsConstructor
public class UsuarioController {

    static final String CODIGO_NO_DISPONIBLE = "Ese código no está disponible para crear usuario.";

    static final int MIN_CARACTERES_BUSQUEDA = 2;
    static final int MAX_CARACTERES_BUSQUEDA = 100;
    static final int MAX_RESULTADOS_BUSQUEDA = 10;

    private final UsuarioService  usuarioService;
    private final RolRepository   rolRepository;
    private final PersonalService personalService;
    private final AlcanceSucursal alcanceSucursal;

    // =============================================
    // LISTAR
    // =============================================
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN_SYS', 'ADMIN_APP')")
    public String listar(@AuthenticationPrincipal CustomUserDetails userDetails, Model model) {
        log.info("Listando usuarios");

        AlcanceSucursal.Contexto ctx = contextoGestor(userDetails);

        // Solo los de su sucursal y con un rol que puede gestionar.
        // Rol de cada usuario en un Map<idUsuario, codigoRol>
        List<Usuario> usuarios = new ArrayList<>();
        Map<Integer, String> rolesMap = new HashMap<>();
        for (Usuario u : usuarioService.listarTodos()) {
            if (!alcanceSucursal.puedeUsuario(userDetails, u)) {
                continue;
            }
            List<String> roles = rolesDe(u);
            if (!esGestionable(ctx, roles)) {
                continue;
            }
            usuarios.add(u);
            rolesMap.put(u.getIdUsuario(), roles.get(0));
        }

        model.addAttribute("usuarios",    usuarios);
        model.addAttribute("rolesMap",    rolesMap);
        model.addAttribute("pageTitle",   "Gestión de Usuarios");
        model.addAttribute("headerTitle", "Gestión de Usuarios");
        return "usuarios/listar";
    }

    // =============================================
    // CREAR
    // =============================================

    @GetMapping("/crear")
    @PreAuthorize("hasAnyRole('ADMIN_SYS', 'ADMIN_APP')")
    public String mostrarCrear(@AuthenticationPrincipal CustomUserDetails userDetails, Model model) {
        AlcanceSucursal.Contexto ctx = contextoGestor(userDetails);

        model.addAttribute("roles",       rolesAsignables(ctx));
        model.addAttribute("pageTitle",   "Crear Usuario");
        model.addAttribute("headerTitle", "Crear Usuario");
        return "usuarios/crear";
    }

    /**
     * Buscador de personal para el formulario de alta. Es solo una ayuda: la
     * autoridad sigue siendo la validación de POST /crear.
     *
     * Devuelve como máximo {@link #MAX_RESULTADOS_BUSQUEDA} personas que hoy
     * podrían recibir usuario: de la sucursal de quien busca, habilitadas, sin
     * usuario y fuera de SIN_EMPRESA. Compara apellidos, nombres y código sin
     * distinguir mayúsculas ni tildes, en Java, sobre el personal ya limitado
     * a la sucursal. Ni el texto buscado ni los resultados van al log.
     */
    @GetMapping(value = "/crear/buscar", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('ADMIN_SYS', 'ADMIN_APP')")
    @ResponseBody
    public List<PersonalBusquedaDTO> buscarPersonal(@RequestParam(name = "q", required = false) String q,
                                                    @AuthenticationPrincipal CustomUserDetails userDetails) {
        AlcanceSucursal.Contexto ctx = contextoGestor(userDetails);

        String consulta = TextoBusqueda.normalizar(q);
        if (consulta.length() < MIN_CARACTERES_BUSQUEDA || consulta.length() > MAX_CARACTERES_BUSQUEDA) {
            return List.of();
        }

        Set<String> conUsuario = usuarioService.codigosConUsuario();
        return personalService.listarPorEmpresaOrdenadoAntiguedad(ctx.idEmpresa()).stream()
                .filter(p -> TextoBusqueda.contieneTodas(textoBuscable(p), consulta))
                .filter(alcanceSucursal::puedeTenerUsuario)
                .filter(p -> !conUsuario.contains(p.getCodigo().trim()))
                .filter(p -> alcanceSucursal.puedePersonal(userDetails, p))
                .limit(MAX_RESULTADOS_BUSQUEDA)
                .map(UsuarioController::aResultadoBusqueda)
                .toList();
    }

    /**
     * Sin @Transactional: la transacción es la de usuarioService.crear. Si
     * el controlador abriera una y el servicio rechazara el alta con
     * IllegalArgumentException, la transacción compartida quedaría marcada
     * para rollback y, aunque el catch convierta el rechazo en un mensaje,
     * confirmarla al salir daría UnexpectedRollbackException (500).
     * Por eso el personal se busca con sus relaciones ya cargadas.
     */
    @PostMapping("/crear")
    @PreAuthorize("hasAnyRole('ADMIN_SYS', 'ADMIN_APP')")
    public String crear(@RequestParam String codigo,
                        @RequestParam(required = false) String email,
                        @RequestParam Integer idRol,
                        @AuthenticationPrincipal CustomUserDetails userDetails,
                        Model model,
                        HttpServletResponse response,
                        RedirectAttributes redirectAttributes) {

        AlcanceSucursal.Contexto ctx = contextoGestor(userDetails);
        exigirRolAsignable(ctx, idRol);

        // Código inexistente, de otra sucursal o que no puede tener usuario:
        // la misma respuesta en los tres casos, sin decir cuál fue.
        if (!personalDisponibleParaUsuario(userDetails, codigo.trim())) {
            redirectAttributes.addFlashAttribute("error", CODIGO_NO_DISPONIBLE);
            return "redirect:/asistencia/usuarios/crear";
        }

        try {
            CredencialTemporal credencial = usuarioService.crear(
                    codigo.trim(), email, idRol, userDetails.getUsername());
            return mostrarPasswordTemporal(credencial,
                    "Usuario creado correctamente.", model, response);

        } catch (AccessDeniedException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            // El mensaje del servicio lleva código o email: al log va solo el motivo
            log.warn("Creación de usuario rechazada: {}", motivoRechazoAlta(e));
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/asistencia/usuarios/crear";
        } catch (Exception e) {
            log.error("Error al crear usuario: {}", e.getMessage(), e);
            redirectAttributes.addFlashAttribute("error",
                    MensajesError.GENERICO);
            return "redirect:/asistencia/usuarios/crear";
        }
    }

    // =============================================
    // EDITAR (email + rol)
    // =============================================

    @GetMapping("/editar/{id}")
    @PreAuthorize("hasAnyRole('ADMIN_SYS', 'ADMIN_APP')")
    public String mostrarEditar(@PathVariable Integer id,
                                @AuthenticationPrincipal CustomUserDetails userDetails,
                                Model model) {

        AlcanceSucursal.Contexto ctx = contextoGestor(userDetails);
        Usuario usuario = usuarioGestionable(userDetails, ctx, id);

        model.addAttribute("usuario",     usuario);
        model.addAttribute("registros",   usuarioService.obtenerRegistros(id));
        model.addAttribute("roles",       rolesAsignables(ctx));
        model.addAttribute("pageTitle",   "Editar Usuario");
        model.addAttribute("headerTitle", "Editar Usuario");
        return "usuarios/editar";
    }

    @PostMapping("/editar/{id}/email")
    @PreAuthorize("hasAnyRole('ADMIN_SYS', 'ADMIN_APP')")
    public String actualizarEmail(@PathVariable Integer id,
                                  @RequestParam(required = false) String email,
                                  @AuthenticationPrincipal CustomUserDetails userDetails,
                                  RedirectAttributes redirectAttributes) {
        AlcanceSucursal.Contexto ctx = contextoGestor(userDetails);
        usuarioGestionable(userDetails, ctx, id);

        try {
            usuarioService.actualizarEmail(id, email);
            redirectAttributes.addFlashAttribute("success",
                    "Email actualizado correctamente.");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/asistencia/usuarios/editar/" + id;
    }

    @PostMapping("/editar/{id}/rol")
    @PreAuthorize("hasAnyRole('ADMIN_SYS', 'ADMIN_APP')")
    public String cambiarRol(@PathVariable Integer id,
                             @RequestParam Integer idRol,
                             @AuthenticationPrincipal CustomUserDetails userDetails,
                             RedirectAttributes redirectAttributes) {
        AlcanceSucursal.Contexto ctx = contextoGestor(userDetails);
        usuarioGestionable(userDetails, ctx, id);
        exigirRolAsignable(ctx, idRol);

        try {
            usuarioService.cambiarRol(id, idRol, userDetails.getUsername());
            redirectAttributes.addFlashAttribute("success",
                    "Rol actualizado correctamente.");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/asistencia/usuarios/editar/" + id;
    }

    // =============================================
    // RESET PASSWORD
    // =============================================

    @GetMapping("/resetear-password/{id}")
    @PreAuthorize("hasAnyRole('ADMIN_SYS', 'ADMIN_APP')")
    public String mostrarResetPassword(@PathVariable Integer id,
                                       @AuthenticationPrincipal CustomUserDetails userDetails,
                                       Model model) {

        AlcanceSucursal.Contexto ctx = contextoGestor(userDetails);
        Usuario usuario = usuarioGestionable(userDetails, ctx, id);

        model.addAttribute("usuario",     usuario);
        model.addAttribute("pageTitle",   "Resetear Contraseña");
        model.addAttribute("headerTitle", "Resetear Contraseña");
        return "usuarios/resetear-password";
    }

    @PostMapping("/resetear-password/{id}")
    @PreAuthorize("hasAnyRole('ADMIN_SYS', 'ADMIN_APP')")
    public String resetearPassword(@PathVariable Integer id,
                                   @AuthenticationPrincipal CustomUserDetails userDetails,
                                   Model model,
                                   HttpServletResponse response,
                                   RedirectAttributes redirectAttributes) {

        AlcanceSucursal.Contexto ctx = contextoGestor(userDetails);
        usuarioGestionable(userDetails, ctx, id);

        try {
            CredencialTemporal credencial = usuarioService.resetearPassword(id);
            return mostrarPasswordTemporal(credencial,
                    "Contraseña reiniciada correctamente. La anterior ya no sirve.",
                    model, response);

        } catch (AccessDeniedException e) {
            throw e;
        } catch (Exception e) {
            log.error("Error al resetear password del usuario ID {}: {}", id, e.getMessage(), e);
            redirectAttributes.addFlashAttribute("error",
                    MensajesError.GENERICO);
            return "redirect:/asistencia/usuarios/resetear-password/" + id;
        }
    }

    // =============================================
    // CAMBIAR PROPIA PASSWORD (cualquier usuario)
    // =============================================

    @GetMapping("/mi-password")
    public String mostrarCambiarPassword(@AuthenticationPrincipal CustomUserDetails userDetails,
                                         Model model) {
        model.addAttribute("debeCambiar", userDetails != null
                && Boolean.TRUE.equals(userDetails.getUsuario().getDebeCambiarPassword()));
        model.addAttribute("pageTitle",   "Cambiar Contraseña");
        model.addAttribute("headerTitle", "Cambiar Contraseña");
        return "usuarios/mi-password";
    }

    @PostMapping("/mi-password")
    public String cambiarPassword(@RequestParam String passwordActual,
                                  @RequestParam String nuevaPassword,
                                  @RequestParam String confirmarPassword,
                                  @AuthenticationPrincipal CustomUserDetails userDetails,
                                  RedirectAttributes redirectAttributes,
                                  HttpServletRequest request) throws ServletException {

        if (!nuevaPassword.equals(confirmarPassword)) {
            redirectAttributes.addFlashAttribute("error",
                    "Las contraseñas no coinciden.");
            return "redirect:/asistencia/usuarios/mi-password";
        }

        try {
            lat.jbluesoft.erpadmin.core.util.PasswordValidator.validar(nuevaPassword);
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/asistencia/usuarios/mi-password";
        }

        try {
            usuarioService.cambiarPassword(
                    userDetails.getUsuario().getIdUsuario(),
                    passwordActual, nuevaPassword);

            request.logout();

            return "redirect:/login?passwordCambiada=true";

        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/asistencia/usuarios/mi-password";
        }
    }

    // =============================================
    // DESHABILITAR / REACTIVAR
    // =============================================

    @PostMapping("/deshabilitar/{id}")
    @PreAuthorize("hasAnyRole('ADMIN_SYS', 'ADMIN_APP')")
    public String deshabilitar(@PathVariable Integer id,
                               @AuthenticationPrincipal CustomUserDetails userDetails,
                               RedirectAttributes redirectAttributes) {
        AlcanceSucursal.Contexto ctx = contextoGestor(userDetails);
        usuarioGestionable(userDetails, ctx, id);

        try {
            usuarioService.deshabilitar(
                    id, userDetails.getUsuario().getIdUsuario());
            redirectAttributes.addFlashAttribute("success",
                    "Usuario deshabilitado correctamente.");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/asistencia/usuarios";
    }

    @PostMapping("/reactivar/{id}")
    @PreAuthorize("hasAnyRole('ADMIN_SYS', 'ADMIN_APP')")
    public String reactivar(@PathVariable Integer id,
                            @AuthenticationPrincipal CustomUserDetails userDetails,
                            RedirectAttributes redirectAttributes) {
        AlcanceSucursal.Contexto ctx = contextoGestor(userDetails);
        usuarioGestionable(userDetails, ctx, id);

        try {
            usuarioService.reactivar(id);
            redirectAttributes.addFlashAttribute("success",
                    "Usuario reactivado correctamente.");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/asistencia/usuarios";
    }

    // =============================================
    // CONTRASEÑA TEMPORAL (se muestra una sola vez)
    // =============================================

    /**
     * Muestra la contraseña temporal directamente en la respuesta del POST:
     * sin redirección ni atributos flash, para que no pase por la sesión, y
     * con no-store para que el navegador no la guarde en caché. Nunca se
     * registra en logs.
     */
    private String mostrarPasswordTemporal(CredencialTemporal credencial, String mensaje,
                                           Model model, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Pragma", "no-cache");

        Usuario usuario = credencial.usuario();
        model.addAttribute("success",          mensaje);
        model.addAttribute("codigoUsuario",    usuario.getCodigo());
        model.addAttribute("nombreUsuario",
                usuario.getPersonal() != null ? usuario.getPersonal().getFullName() : null);
        model.addAttribute("passwordTemporal", credencial.password());
        model.addAttribute("pageTitle",        "Contraseña Temporal");
        model.addAttribute("headerTitle",      "Contraseña Temporal");
        return "usuarios/password-temporal";
    }

    // =============================================
    // SEGURIDAD: SUCURSAL (AlcanceSucursal) Y ROLES
    // =============================================

    /** Roles que cada nivel puede crear, asignar y gestionar. */
    private static Set<String> rolesGestionables(AlcanceSucursal.Contexto ctx) {
        return switch (ctx.nivel()) {
            case SYS  -> Set.of(ROL_SYS, ROL_APP, ROL_DPTO);
            case APP  -> Set.of(ROL_DPTO);
            case DPTO -> Set.of();
        };
    }

    /**
     * Contexto de quien actúa; rechaza si su sucursal no se puede determinar
     * o si su rol no gestiona usuarios (ADMIN_DPTO).
     */
    private AlcanceSucursal.Contexto contextoGestor(CustomUserDetails userDetails) {
        AlcanceSucursal.Contexto ctx = alcanceSucursal.contexto(userDetails);
        if (rolesGestionables(ctx).isEmpty()) {
            throw rechazo("rol sin gestión de usuarios");
        }
        return ctx;
    }

    /**
     * Usuario objetivo, si existe, es de la sucursal de quien actúa y todos
     * sus roles son gestionables por él. Si no, el mismo rechazo en los tres
     * casos.
     */
    private Usuario usuarioGestionable(CustomUserDetails userDetails,
                                       AlcanceSucursal.Contexto ctx, Integer id) {
        Usuario usuario = usuarioService.buscarPorId(id)
                .orElseThrow(() -> rechazo("usuario inexistente"));
        alcanceSucursal.exigirUsuario(userDetails, usuario);
        if (!esGestionable(ctx, rolesDe(usuario))) {
            throw rechazo("rol del usuario no gestionable");
        }
        return usuario;
    }

    /**
     * Personal al que se le crea usuario: debe existir, ser de la sucursal de
     * quien actúa y poder tener usuario (habilitado, no SIN_EMPRESA).
     * Devuelve false en los tres casos sin distinguirlos.
     */
    private boolean personalDisponibleParaUsuario(CustomUserDetails userDetails, String codigo) {
        // Con relaciones: sin transacción aquí, el departamento (LAZY) y su
        // empresa deben llegar cargados para comprobar la sucursal.
        Personal personal = personalService.buscarPorCodigoConRelaciones(codigo).orElse(null);
        boolean disponible = personal != null
                && alcanceSucursal.puedePersonal(userDetails, personal)
                && alcanceSucursal.puedeTenerUsuario(personal);
        if (!disponible) {
            log.warn("Creación de usuario rechazada: código no disponible");
        }
        return disponible;
    }

    /**
     * Motivo de un rechazo de usuarioService.crear, sin datos personales:
     * el mensaje original (que se muestra al usuario) incluye el código o el
     * email y no debe ir al log.
     */
    static String motivoRechazoAlta(IllegalArgumentException e) {
        String mensaje = e.getMessage() == null ? "" : e.getMessage();
        if (mensaje.contains("ya está en uso"))      return "email en uso";
        if (mensaje.contains("ya tiene un usuario")) return "el código ya tiene usuario";
        if (mensaje.startsWith("No existe personal")) return "personal inexistente";
        if (mensaje.startsWith("Rol no encontrado"))  return "rol inexistente";
        return "dato no válido";
    }

    /** Código, apellidos y nombres, normalizados para comparar. */
    private static String textoBuscable(Personal p) {
        return TextoBusqueda.normalizar(String.join(" ",
                nulo(p.getCodigo()), nulo(p.getApPat()), nulo(p.getApMat()), nulo(p.getNombres())));
    }

    private static PersonalBusquedaDTO aResultadoBusqueda(Personal p) {
        String nivel = p.getNivel() != null ? nulo(p.getNivel().getDescripcionCorta()) : "";
        String especialidad = p.getEspecialidad() != null ? nulo(p.getEspecialidad().getDescripcionCorta()) : "";
        String departamento = p.getDepartamento() != null ? nulo(p.getDepartamento().getDescripcionCorta()) : "";
        return new PersonalBusquedaDTO(
                p.getCodigo().trim(),
                (nulo(p.getApPat()) + " " + nulo(p.getApMat()) + " " + nulo(p.getNombres())).trim(),
                (nivel + " " + especialidad).trim(),
                departamento.trim());
    }

    private static String nulo(String s) {
        return s == null ? "" : s.trim();
    }

    /** El rol solicitado debe existir y ser gestionable por quien actúa. */
    private void exigirRolAsignable(AlcanceSucursal.Contexto ctx, Integer idRol) {
        Rol rol = idRol == null ? null : rolRepository.findById(idRol).orElse(null);
        if (rol == null || !rolesGestionables(ctx).contains(rol.getCodigo())) {
            throw rechazo("rol no asignable");
        }
    }

    private List<Rol> rolesAsignables(AlcanceSucursal.Contexto ctx) {
        Set<String> gestionables = rolesGestionables(ctx);
        return rolRepository.findAll().stream()
                .filter(r -> gestionables.contains(r.getCodigo()))
                .toList();
    }

    private List<String> rolesDe(Usuario usuario) {
        return usuarioService.obtenerRegistros(usuario.getIdUsuario()).stream()
                .map(RegistroSistema::getRol)
                .map(Rol::getCodigo)
                .toList();
    }

    /** Un usuario sin rol, o con algún rol fuera de lo gestionable, no lo es. */
    private static boolean esGestionable(AlcanceSucursal.Contexto ctx, Collection<String> roles) {
        return !roles.isEmpty() && rolesGestionables(ctx).containsAll(roles);
    }

    /** Registra el motivo (sin datos del recurso) y devuelve el rechazo genérico. */
    private static AccesoFueraDeSucursalException rechazo(String motivo) {
        log.warn("Gestión de usuarios rechazada: {}", motivo);
        return new AccesoFueraDeSucursalException();
    }
}
