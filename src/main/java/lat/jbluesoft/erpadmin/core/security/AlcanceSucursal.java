package lat.jbluesoft.erpadmin.core.security;

import lat.jbluesoft.erpadmin.iam.model.Usuario;
import lat.jbluesoft.erpadmin.rrhh.model.Departamento;
import lat.jbluesoft.erpadmin.rrhh.model.Empresa;
import lat.jbluesoft.erpadmin.rrhh.model.Personal;
import lat.jbluesoft.erpadmin.rrhh.service.DepartamentoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Comprobación central de aislamiento por sucursal (rrhh.empresa).
 *
 * Reglas:
 * - ADMIN_SYS, ADMIN_APP y ADMIN_DPTO actúan solo en su sucursal.
 * - ADMIN_DPTO (sin un rol superior) queda además limitado a su departamento.
 * - SIN_EMPRESA no es una sucursal: su personal no puede tener usuarios y
 *   solo lo incorporan ADMIN_APP y ADMIN_SYS.
 *
 * El id de departamento de quien actúa viene de la sesión
 * (CustomUserDetails, cargado al iniciar sesión). En cada comprobación solo
 * se relee ese departamento y su empresa; el usuario, su personal y sus
 * roles no se vuelven a consultar. Si la sucursal no se puede determinar, se
 * rechaza el acceso: tanto los métodos exigir… como los puede… lanzan
 * {@link AccesoFueraDeSucursalException}. Cuando quien actúa es válido,
 * los métodos puede… devuelven false en lugar de lanzar, para filtrar listas.
 *
 * Este componente decide solo el alcance. Las reglas de rol (por ejemplo,
 * qué roles puede asignar ADMIN_APP) y las de fechas siguen en cada flujo.
 *
 * PENDIENTE: cerrar las sesiones de los usuarios movidos de departamento,
 * eliminados o deshabilitados. Mientras tanto, una sesión abierta conserva
 * el id de departamento y los roles que tenía al iniciar sesión.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AlcanceSucursal {

    public static final String ROL_SYS  = "ADMIN_SYS";
    public static final String ROL_APP  = "ADMIN_APP";
    public static final String ROL_DPTO = "ADMIN_DPTO";

    /** Nivel efectivo de quien actúa: gana el rol más alto. */
    public enum Nivel { SYS, APP, DPTO }

    /** Sucursal, departamento y nivel de quien actúa, ya validados. */
    public record Contexto(Integer idEmpresa, Integer idDepartamento, Nivel nivel) {
        public boolean limitadoADepartamento() {
            return nivel == Nivel.DPTO;
        }
    }

    private final DepartamentoService departamentoService;

    // =============================================
    // QUIEN ACTÚA
    // =============================================

    /**
     * Resuelve el contexto de quien actúa o rechaza el acceso si falta el
     * usuario, su personal, su departamento o su empresa; si la empresa es
     * SIN_EMPRESA, o si no tiene ninguno de los tres roles.
     */
    public Contexto contexto(CustomUserDetails user) {
        if (user == null) {
            throw rechazo("sin usuario autenticado");
        }

        Nivel nivel = nivelDe(user);
        if (nivel == null) {
            throw rechazo("usuario sin rol de alcance");
        }

        Integer idDepartamento = user.getIdDepartamento();
        if (idDepartamento == null) {
            throw rechazo("usuario sin personal o sin departamento");
        }

        Departamento departamento = departamentoService.buscarPorId(idDepartamento).orElse(null);
        if (departamento == null) {
            throw rechazo("departamento del usuario no encontrado");
        }

        Empresa empresa = departamento.getEmpresa();
        if (empresa == null || empresa.getIdEmpresa() == null) {
            throw rechazo("departamento del usuario sin empresa");
        }
        if (esSinEmpresa(empresa)) {
            throw rechazo("usuario en SIN_EMPRESA");
        }

        return new Contexto(empresa.getIdEmpresa(), departamento.getIdDepartamento(), nivel);
    }

    /** Id de la sucursal de quien actúa, para acotar consultas. */
    public Integer idEmpresa(CustomUserDetails user) {
        return contexto(user).idEmpresa();
    }

    /**
     * Departamento sobre el que debe operarse. ADMIN_DPTO siempre recibe el
     * suyo, ignorando el solicitado. ADMIN_SYS y ADMIN_APP reciben el
     * solicitado si es de su sucursal (si no, se rechaza), o el suyo propio
     * si no solicitan ninguno.
     */
    public Integer idDepartamentoEfectivo(CustomUserDetails user, Integer idSolicitado) {
        Contexto ctx = contexto(user);
        if (ctx.limitadoADepartamento() || idSolicitado == null) {
            return ctx.idDepartamento();
        }
        exigirDepartamento(user, idSolicitado);
        return idSolicitado;
    }

    // =============================================
    // DEPARTAMENTO
    // =============================================

    public boolean puedeDepartamento(CustomUserDetails user, Integer idDepartamento) {
        Contexto ctx = contexto(user);
        if (idDepartamento == null) {
            return false;
        }
        return departamentoService.buscarPorId(idDepartamento)
                .map(d -> dentroDeAlcance(ctx, d))
                .orElse(false);
    }

    public boolean puedeDepartamento(CustomUserDetails user, Departamento departamento) {
        return dentroDeAlcance(contexto(user), departamento);
    }

    public void exigirDepartamento(CustomUserDetails user, Integer idDepartamento) {
        if (!puedeDepartamento(user, idDepartamento)) {
            throw rechazo("departamento fuera de alcance");
        }
    }

    public void exigirDepartamento(CustomUserDetails user, Departamento departamento) {
        if (!puedeDepartamento(user, departamento)) {
            throw rechazo("departamento fuera de alcance");
        }
    }

    // =============================================
    // PERSONAL
    // =============================================

    public boolean puedePersonal(CustomUserDetails user, Personal personal) {
        Contexto ctx = contexto(user);
        return personal != null && dentroDeAlcance(ctx, personal.getDepartamento());
    }

    public void exigirPersonal(CustomUserDetails user, Personal personal) {
        if (!puedePersonal(user, personal)) {
            throw rechazo("personal fuera de alcance");
        }
    }

    // =============================================
    // USUARIO
    // =============================================

    public boolean puedeUsuario(CustomUserDetails user, Usuario usuario) {
        Contexto ctx = contexto(user);
        return usuario != null
                && usuario.getPersonal() != null
                && dentroDeAlcance(ctx, usuario.getPersonal().getDepartamento());
    }

    public void exigirUsuario(CustomUserDetails user, Usuario usuario) {
        if (!puedeUsuario(user, usuario)) {
            throw rechazo("usuario fuera de alcance");
        }
    }

    // =============================================
    // SIN_EMPRESA
    // =============================================

    /**
     * Única excepción al aislamiento: ADMIN_SYS y ADMIN_APP pueden incorporar
     * personal habilitado que está en SIN_EMPRESA. El destino se valida
     * aparte con exigirDepartamento.
     */
    public boolean puedeIncorporar(CustomUserDetails user, Personal personal) {
        Contexto ctx = contexto(user);
        return !ctx.limitadoADepartamento()
                && personal != null
                && Boolean.TRUE.equals(personal.getEnabled())
                && personal.getDepartamento() != null
                && esSinEmpresa(personal.getDepartamento().getEmpresa());
    }

    public void exigirIncorporable(CustomUserDetails user, Personal personal) {
        if (!puedeIncorporar(user, personal)) {
            throw rechazo("personal no incorporable");
        }
    }

    /**
     * Solo el personal habilitado y con sucursal puede tener usuario: no el
     * deshabilitado, el de SIN_EMPRESA ni el que no tiene departamento o empresa.
     */
    public boolean puedeTenerUsuario(Personal personal) {
        return personal != null
                && Boolean.TRUE.equals(personal.getEnabled())
                && personal.getDepartamento() != null
                && personal.getDepartamento().getEmpresa() != null
                && personal.getDepartamento().getEmpresa().getIdEmpresa() != null
                && !esSinEmpresa(personal.getDepartamento().getEmpresa());
    }

    public void exigirPuedeTenerUsuario(Personal personal) {
        if (!puedeTenerUsuario(personal)) {
            throw rechazo("personal deshabilitado o sin sucursal no puede tener usuario");
        }
    }

    public static boolean esSinEmpresa(Empresa empresa) {
        return empresa != null && Empresa.SIN_EMPRESA.equals(empresa.getDescripcionCorta());
    }

    // =============================================
    // INTERNOS
    // =============================================

    private static Nivel nivelDe(CustomUserDetails user) {
        if (user.hasRole(ROL_SYS))  return Nivel.SYS;
        if (user.hasRole(ROL_APP))  return Nivel.APP;
        if (user.hasRole(ROL_DPTO)) return Nivel.DPTO;
        return null;
    }

    private static boolean dentroDeAlcance(Contexto ctx, Departamento departamento) {
        if (departamento == null
                || departamento.getIdDepartamento() == null
                || departamento.getEmpresa() == null
                || departamento.getEmpresa().getIdEmpresa() == null) {
            return false;
        }
        if (!ctx.idEmpresa().equals(departamento.getEmpresa().getIdEmpresa())) {
            return false;
        }
        return !ctx.limitadoADepartamento()
                || ctx.idDepartamento().equals(departamento.getIdDepartamento());
    }

    /** Registra el motivo (sin datos personales) y devuelve el rechazo genérico. */
    private static AccesoFueraDeSucursalException rechazo(String motivo) {
        log.warn("Acceso rechazado por alcance de sucursal: {}", motivo);
        return new AccesoFueraDeSucursalException();
    }
}
