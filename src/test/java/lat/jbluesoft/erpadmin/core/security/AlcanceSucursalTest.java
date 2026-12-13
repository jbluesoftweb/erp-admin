package lat.jbluesoft.erpadmin.core.security;

import lat.jbluesoft.erpadmin.iam.model.RegistroSistema;
import lat.jbluesoft.erpadmin.iam.model.Rol;
import lat.jbluesoft.erpadmin.iam.model.Usuario;
import lat.jbluesoft.erpadmin.rrhh.model.Departamento;
import lat.jbluesoft.erpadmin.rrhh.model.Empresa;
import lat.jbluesoft.erpadmin.rrhh.model.Personal;
import lat.jbluesoft.erpadmin.rrhh.service.DepartamentoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Aislamiento por sucursal con dos sucursales ficticias, sin base de datos:
 * NORTE (departamentos N1, N2), SUR (S1) y SIN_EMPRESA (X).
 */
class AlcanceSucursalTest {

    private static final int ID_NORTE = 1;
    private static final int ID_SUR = 2;
    private static final int ID_SIN = 3;

    private static final int ID_N1 = 11;
    private static final int ID_N2 = 12;
    private static final int ID_S1 = 21;
    private static final int ID_X = 31;
    private static final int ID_INEXISTENTE = 99;

    private final Empresa norte = new Empresa(ID_NORTE, "NORTE", "Sucursal Norte");
    private final Empresa sur = new Empresa(ID_SUR, "SUR", "Sucursal Sur");
    private final Empresa sinEmpresa = new Empresa(ID_SIN, Empresa.SIN_EMPRESA, "Sin empresa");

    private final Departamento n1 = departamento(ID_N1, norte);
    private final Departamento n2 = departamento(ID_N2, norte);
    private final Departamento s1 = departamento(ID_S1, sur);
    private final Departamento x = departamento(ID_X, sinEmpresa);

    private final Personal pN1 = personal(101, n1);
    private final Personal pN2 = personal(102, n2);
    private final Personal pS1 = personal(201, s1);
    private final Personal pX = personal(301, x);

    private DepartamentoService departamentoService;
    private AlcanceSucursal alcance;

    private CustomUserDetails sysNorte;
    private CustomUserDetails appNorte;
    private CustomUserDetails dptoN1;
    private CustomUserDetails appSur;

    @BeforeEach
    void preparar() {
        departamentoService = mock(DepartamentoService.class);
        for (Departamento d : List.of(n1, n2, s1, x)) {
            when(departamentoService.buscarPorId(d.getIdDepartamento())).thenReturn(Optional.of(d));
        }
        // ID_INEXISTENTE no se configura: el mock devuelve Optional.empty().

        alcance = new AlcanceSucursal(departamentoService);

        sysNorte = actor(personal(1, n1), "ADMIN_SYS");
        appNorte = actor(personal(2, n1), "ADMIN_APP");
        dptoN1 = actor(personal(3, n1), "ADMIN_DPTO");
        appSur = actor(personal(4, s1), "ADMIN_APP");
    }

    // =============================================
    // Sucursal no determinable → se rechaza
    // =============================================

    @Nested
    class SinSucursalDeterminable {

        @Test
        void sinUsuarioAutenticado() {
            assertRechaza(null);
        }

        @Test
        void usuarioSinPersonal() {
            Usuario u = usuario(null);
            assertRechaza(new CustomUserDetails(u, registros(u, "ADMIN_APP")));
        }

        @Test
        void personalSinDepartamento() {
            assertRechaza(actor(personal(5, null), "ADMIN_APP"));
        }

        @Test
        void departamentoQueNoExiste() {
            assertRechaza(actor(personal(5, departamento(ID_INEXISTENTE, norte)), "ADMIN_APP"));
        }

        @Test
        void departamentoSinEmpresa() {
            Departamento huerfano = departamento(40, null);
            when(departamentoService.buscarPorId(40)).thenReturn(Optional.of(huerfano));
            assertRechaza(actor(personal(5, huerfano), "ADMIN_APP"));
        }

        @Test
        void actorEnSinEmpresa() {
            assertRechaza(actor(personal(5, x), "ADMIN_SYS"));
        }

        @Test
        void usuarioSinRolDeAlcance() {
            assertRechaza(actor(personal(5, n1)));
        }

        @Test
        void seUsaElDepartamentoActualDeLaBaseDeDatosYNoElDeLaSesion() {
            // En la sesión el departamento dice NORTE, pero en la BD ya no tiene empresa.
            Departamento enSesion = departamento(41, norte);
            when(departamentoService.buscarPorId(41)).thenReturn(Optional.of(departamento(41, null)));
            assertRechaza(actor(personal(5, enSesion), "ADMIN_APP"));
        }

        @Test
        void lasVariantesPuedeTambienRechazan() {
            CustomUserDetails sinRol = actor(personal(5, n1));
            assertThatThrownBy(() -> alcance.puedeDepartamento(sinRol, ID_N1))
                    .isInstanceOf(AccesoFueraDeSucursalException.class);
            assertThatThrownBy(() -> alcance.puedePersonal(sinRol, pN1))
                    .isInstanceOf(AccesoFueraDeSucursalException.class);
            assertThatThrownBy(() -> alcance.puedeUsuario(sinRol, usuario(pN1)))
                    .isInstanceOf(AccesoFueraDeSucursalException.class);
            assertThatThrownBy(() -> alcance.puedeIncorporar(sinRol, pX))
                    .isInstanceOf(AccesoFueraDeSucursalException.class);
        }

        private void assertRechaza(CustomUserDetails user) {
            assertThatThrownBy(() -> alcance.contexto(user))
                    .isInstanceOf(AccesoFueraDeSucursalException.class);
            assertThatThrownBy(() -> alcance.exigirDepartamento(user, ID_N1))
                    .isInstanceOf(AccesoFueraDeSucursalException.class);
        }
    }

    // =============================================
    // Contexto
    // =============================================

    @Test
    void contexto_resuelveSucursalDepartamentoYNivel() {
        assertThat(alcance.contexto(sysNorte))
                .isEqualTo(new AlcanceSucursal.Contexto(ID_NORTE, ID_N1, AlcanceSucursal.Nivel.SYS));
        assertThat(alcance.contexto(appSur))
                .isEqualTo(new AlcanceSucursal.Contexto(ID_SUR, ID_S1, AlcanceSucursal.Nivel.APP));
        assertThat(alcance.contexto(dptoN1).limitadoADepartamento()).isTrue();
        assertThat(alcance.idEmpresa(appNorte)).isEqualTo(ID_NORTE);
    }

    @Test
    void rolesCombinados_ganaElMasAltoYSinLimiteDeDepartamento() {
        CustomUserDetails dptoYApp = actor(personal(6, n1), "ADMIN_DPTO", "ADMIN_APP");

        assertThat(alcance.contexto(dptoYApp).nivel()).isEqualTo(AlcanceSucursal.Nivel.APP);
        assertThat(alcance.puedeDepartamento(dptoYApp, ID_N2)).isTrue();
        assertThat(alcance.puedeDepartamento(dptoYApp, ID_S1)).isFalse();
    }

    // =============================================
    // Departamento
    // =============================================

    @Test
    void departamento_sysYAppDeNorte_soloSuSucursal() {
        for (CustomUserDetails actor : List.of(sysNorte, appNorte)) {
            assertThat(alcance.puedeDepartamento(actor, ID_N1)).isTrue();
            assertThat(alcance.puedeDepartamento(actor, ID_N2)).isTrue();
            assertThat(alcance.puedeDepartamento(actor, ID_S1)).isFalse();
            assertThat(alcance.puedeDepartamento(actor, ID_X)).isFalse();
        }
    }

    @Test
    void departamento_adminSysNoTieneExcepcion() {
        assertThatThrownBy(() -> alcance.exigirDepartamento(sysNorte, ID_S1))
                .isInstanceOf(AccesoFueraDeSucursalException.class);
        assertThatThrownBy(() -> alcance.exigirDepartamento(sysNorte, s1))
                .isInstanceOf(AccesoFueraDeSucursalException.class);
    }

    @Test
    void departamento_dpto_soloSuPropioDepartamento() {
        assertThat(alcance.puedeDepartamento(dptoN1, ID_N1)).isTrue();
        assertThat(alcance.puedeDepartamento(dptoN1, ID_N2)).isFalse();
        assertThat(alcance.puedeDepartamento(dptoN1, ID_S1)).isFalse();
    }

    @Test
    void departamento_appDeSur_noVeNorte() {
        assertThat(alcance.puedeDepartamento(appSur, ID_S1)).isTrue();
        assertThat(alcance.puedeDepartamento(appSur, ID_N1)).isFalse();
    }

    @Test
    void departamento_inexistenteONulo_seRechaza() {
        assertThat(alcance.puedeDepartamento(sysNorte, ID_INEXISTENTE)).isFalse();
        assertThat(alcance.puedeDepartamento(sysNorte, (Integer) null)).isFalse();
        assertThat(alcance.puedeDepartamento(sysNorte, (Departamento) null)).isFalse();
        assertThat(alcance.puedeDepartamento(sysNorte, departamento(50, null))).isFalse();
    }

    @Test
    void departamento_exigirYPuedeCoinciden() {
        for (CustomUserDetails actor : List.of(sysNorte, appNorte, dptoN1, appSur)) {
            for (int id : List.of(ID_N1, ID_N2, ID_S1, ID_X, ID_INEXISTENTE)) {
                boolean puede = alcance.puedeDepartamento(actor, id);
                if (puede) {
                    assertThatCode(() -> alcance.exigirDepartamento(actor, id)).doesNotThrowAnyException();
                } else {
                    assertThatThrownBy(() -> alcance.exigirDepartamento(actor, id))
                            .isInstanceOf(AccesoFueraDeSucursalException.class);
                }
            }
        }
    }

    // =============================================
    // Personal
    // =============================================

    @Test
    void personal_deOtraSucursal_seRechazaInclusoParaSys() {
        assertThat(alcance.puedePersonal(sysNorte, pS1)).isFalse();
        assertThat(alcance.puedePersonal(appNorte, pS1)).isFalse();
        assertThatThrownBy(() -> alcance.exigirPersonal(sysNorte, pS1))
                .isInstanceOf(AccesoFueraDeSucursalException.class);
    }

    @Test
    void personal_deMiSucursal_seAcepta() {
        assertThatCode(() -> alcance.exigirPersonal(sysNorte, pN2)).doesNotThrowAnyException();
        assertThatCode(() -> alcance.exigirPersonal(appNorte, pN1)).doesNotThrowAnyException();
        assertThatCode(() -> alcance.exigirPersonal(appSur, pS1)).doesNotThrowAnyException();
    }

    @Test
    void personal_dpto_soloDeSuDepartamento() {
        assertThat(alcance.puedePersonal(dptoN1, pN1)).isTrue();
        assertThat(alcance.puedePersonal(dptoN1, pN2)).isFalse();
    }

    @Test
    void personal_enSinEmpresa_seRechazaParaTodos() {
        for (CustomUserDetails actor : List.of(sysNorte, appNorte, dptoN1, appSur)) {
            assertThatThrownBy(() -> alcance.exigirPersonal(actor, pX))
                    .isInstanceOf(AccesoFueraDeSucursalException.class);
        }
    }

    @Test
    void personal_nuloOSinDepartamento_seRechaza() {
        assertThat(alcance.puedePersonal(sysNorte, null)).isFalse();
        assertThat(alcance.puedePersonal(sysNorte, personal(7, null))).isFalse();
    }

    // =============================================
    // Usuario
    // =============================================

    @Test
    void usuario_deOtraSucursal_seRechazaInclusoParaSys() {
        Usuario deSur = usuario(pS1);
        assertThat(alcance.puedeUsuario(sysNorte, deSur)).isFalse();
        assertThatThrownBy(() -> alcance.exigirUsuario(sysNorte, deSur))
                .isInstanceOf(AccesoFueraDeSucursalException.class);
        assertThat(alcance.puedeUsuario(appSur, deSur)).isTrue();
    }

    @Test
    void usuario_sinPersonalONulo_seRechazaSiempre() {
        assertThat(alcance.puedeUsuario(sysNorte, usuario(null))).isFalse();
        assertThat(alcance.puedeUsuario(sysNorte, null)).isFalse();
    }

    @Test
    void usuario_dpto_soloDeSuDepartamento() {
        assertThat(alcance.puedeUsuario(dptoN1, usuario(pN1))).isTrue();
        assertThat(alcance.puedeUsuario(dptoN1, usuario(pN2))).isFalse();
    }

    // =============================================
    // Incorporación desde SIN_EMPRESA
    // =============================================

    @Test
    void incorporar_sysYApp_puedenTraerPersonalDeSinEmpresa() {
        assertThatCode(() -> alcance.exigirIncorporable(sysNorte, pX)).doesNotThrowAnyException();
        assertThatCode(() -> alcance.exigirIncorporable(appNorte, pX)).doesNotThrowAnyException();
        assertThatCode(() -> alcance.exigirIncorporable(appSur, pX)).doesNotThrowAnyException();
    }

    @Test
    void incorporar_dpto_noPuede() {
        assertThat(alcance.puedeIncorporar(dptoN1, pX)).isFalse();
        assertThatThrownBy(() -> alcance.exigirIncorporable(dptoN1, pX))
                .isInstanceOf(AccesoFueraDeSucursalException.class);
    }

    @Test
    void incorporar_personalDeUnaSucursal_noEsIncorporableNiParaSys() {
        assertThat(alcance.puedeIncorporar(sysNorte, pS1)).isFalse();
        assertThat(alcance.puedeIncorporar(sysNorte, pN2)).isFalse();
        assertThat(alcance.puedeIncorporar(sysNorte, null)).isFalse();
    }

    @Test
    void incorporar_personalDeshabilitadoOSinMarca_noEsIncorporable() {
        for (Boolean enabled : Arrays.asList(false, null)) {
            Personal xDeshabilitado = personal(302, x);
            xDeshabilitado.setEnabled(enabled);

            assertThat(alcance.puedeIncorporar(sysNorte, xDeshabilitado)).isFalse();
            assertThat(alcance.puedeIncorporar(appNorte, xDeshabilitado)).isFalse();
            assertThatThrownBy(() -> alcance.exigirIncorporable(appNorte, xDeshabilitado))
                    .isInstanceOf(AccesoFueraDeSucursalException.class);
        }
    }

    // =============================================
    // Quién puede tener usuario
    // =============================================

    @Test
    void puedeTenerUsuario_personalDeshabilitadoOSinMarca_noPuede() {
        for (Boolean enabled : Arrays.asList(false, null)) {
            Personal n1Deshabilitado = personal(103, n1);
            n1Deshabilitado.setEnabled(enabled);

            assertThat(alcance.puedeTenerUsuario(n1Deshabilitado)).isFalse();
            assertThatThrownBy(() -> alcance.exigirPuedeTenerUsuario(n1Deshabilitado))
                    .isInstanceOf(AccesoFueraDeSucursalException.class);
        }
    }

    @Test
    void puedePersonal_noDependeDeEnabled() {
        Personal n1Deshabilitado = personal(104, n1);
        n1Deshabilitado.setEnabled(false);
        Personal s1Deshabilitado = personal(204, s1);
        s1Deshabilitado.setEnabled(false);

        assertThat(alcance.puedePersonal(appNorte, n1Deshabilitado)).isTrue();
        assertThat(alcance.puedePersonal(appNorte, s1Deshabilitado)).isFalse();
    }

    @Test
    void puedeTenerUsuario_soloPersonalConSucursal() {
        assertThat(alcance.puedeTenerUsuario(pN1)).isTrue();
        assertThat(alcance.puedeTenerUsuario(pS1)).isTrue();
        assertThat(alcance.puedeTenerUsuario(pX)).isFalse();
        assertThat(alcance.puedeTenerUsuario(personal(8, null))).isFalse();
        assertThat(alcance.puedeTenerUsuario(personal(8, departamento(51, null)))).isFalse();
        assertThat(alcance.puedeTenerUsuario(null)).isFalse();

        assertThatThrownBy(() -> alcance.exigirPuedeTenerUsuario(pX))
                .isInstanceOf(AccesoFueraDeSucursalException.class);
        assertThatCode(() -> alcance.exigirPuedeTenerUsuario(pN1)).doesNotThrowAnyException();
    }

    // =============================================
    // Departamento efectivo
    // =============================================

    @Test
    void departamentoEfectivo_dptoIgnoraLoSolicitado() {
        assertThat(alcance.idDepartamentoEfectivo(dptoN1, ID_S1)).isEqualTo(ID_N1);
        assertThat(alcance.idDepartamentoEfectivo(dptoN1, ID_N2)).isEqualTo(ID_N1);
        assertThat(alcance.idDepartamentoEfectivo(dptoN1, null)).isEqualTo(ID_N1);
    }

    @Test
    void departamentoEfectivo_sysRecibeLoSolicitadoSoloEnSuSucursal() {
        assertThat(alcance.idDepartamentoEfectivo(sysNorte, ID_N2)).isEqualTo(ID_N2);
        assertThat(alcance.idDepartamentoEfectivo(sysNorte, null)).isEqualTo(ID_N1);
        assertThatThrownBy(() -> alcance.idDepartamentoEfectivo(sysNorte, ID_S1))
                .isInstanceOf(AccesoFueraDeSucursalException.class);
    }

    // =============================================
    // Rechazo
    // =============================================

    @Test
    void rechazo_esAccessDeniedConMensajeGenerico() {
        assertThatThrownBy(() -> alcance.exigirPersonal(sysNorte, pS1))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage(AccesoFueraDeSucursalException.MENSAJE)
                .message()
                .doesNotContain("SUR", pS1.getCodigo(), pS1.getApPat(), pS1.getNombres());
    }

    // =============================================
    // Datos ficticios
    // =============================================

    private static Departamento departamento(int id, Empresa empresa) {
        return new Departamento(id, "D" + id, "Departamento " + id, true, empresa);
    }

    private static Personal personal(int id, Departamento departamento) {
        Personal p = new Personal();
        p.setIdPersonal(id);
        p.setCodigo(String.format("9%08d", id));
        p.setApPat("Apellido" + id);
        p.setApMat("Materno" + id);
        p.setNombres("Nombre" + id);
        p.setDepartamento(departamento);
        p.setEnabled(true);
        return p;
    }

    private static Usuario usuario(Personal personal) {
        Usuario u = new Usuario();
        u.setIdUsuario(personal != null ? personal.getIdPersonal() : 0);
        u.setCodigo(personal != null ? personal.getCodigo() : "900000000");
        u.setEnabled(true);
        u.setPersonal(personal);
        return u;
    }

    private static CustomUserDetails actor(Personal personal, String... roles) {
        Usuario u = usuario(personal);
        return new CustomUserDetails(u, registros(u, roles));
    }

    private static List<RegistroSistema> registros(Usuario u, String... roles) {
        return Arrays.stream(roles)
                .map(codigo -> {
                    RegistroSistema r = new RegistroSistema();
                    r.setUsuario(u);
                    r.setRol(new Rol(null, codigo, codigo));
                    return r;
                })
                .toList();
    }
}
