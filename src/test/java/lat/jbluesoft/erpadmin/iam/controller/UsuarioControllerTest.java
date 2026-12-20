package lat.jbluesoft.erpadmin.iam.controller;

import jakarta.servlet.RequestDispatcher;
import lat.jbluesoft.erpadmin.core.config.PaginaErrorResolver;
import lat.jbluesoft.erpadmin.core.config.SecurityConfig;
import lat.jbluesoft.erpadmin.core.security.AccesoFueraDeSucursalException;
import lat.jbluesoft.erpadmin.core.security.AlcanceSucursal;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetails;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetailsService;
import lat.jbluesoft.erpadmin.core.security.GeneradorPasswordTemporal;
import lat.jbluesoft.erpadmin.core.service.EtiquetaService;
import lat.jbluesoft.erpadmin.iam.model.RegistroSistema;
import lat.jbluesoft.erpadmin.iam.model.Rol;
import lat.jbluesoft.erpadmin.iam.model.Usuario;
import lat.jbluesoft.erpadmin.iam.repository.RolRepository;
import lat.jbluesoft.erpadmin.iam.service.CredencialTemporal;
import lat.jbluesoft.erpadmin.iam.service.UsuarioService;
import lat.jbluesoft.erpadmin.rrhh.model.Departamento;
import lat.jbluesoft.erpadmin.rrhh.model.Empresa;
import lat.jbluesoft.erpadmin.rrhh.model.Especialidad;
import lat.jbluesoft.erpadmin.rrhh.model.Nivel;
import lat.jbluesoft.erpadmin.rrhh.model.Personal;
import lat.jbluesoft.erpadmin.rrhh.service.DepartamentoService;
import lat.jbluesoft.erpadmin.rrhh.service.PersonalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.HtmlUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Gestión de usuarios con dos sucursales ficticias, sin base de datos:
 * NORTE (departamentos N1, N2), SUR (S1) y SIN_EMPRESA (X). Se usa el
 * AlcanceSucursal real sobre un DepartamentoService simulado.
 *
 * En cada sucursal hay un usuario ADMIN_SYS, uno ADMIN_APP y uno ADMIN_DPTO.
 * Quien actúa está en N1 (o en S1, para comprobar la simetría).
 *
 * También: la clave temporal se muestra una sola vez en la respuesta (sin
 * redirigir, sin caché, sin logs) y todos los POST exigen el token CSRF.
 */
@WebMvcTest(UsuarioController.class)
@Import({SecurityConfig.class, AlcanceSucursal.class, PaginaErrorResolver.class})
@ExtendWith(OutputCaptureExtension.class)
class UsuarioControllerTest {

    private static final String BASE = "/asistencia/usuarios";

    // ---------- Sucursales y departamentos ----------

    private static final Empresa NORTE = new Empresa(1, "NORTE", "Sucursal Norte");
    private static final Empresa SUR = new Empresa(2, "SUR", "Sucursal Sur");
    private static final Empresa SIN = new Empresa(3, Empresa.SIN_EMPRESA, "Sin empresa");

    private static final Departamento N1 = departamento(11, "N1", NORTE);
    private static final Departamento N2 = departamento(12, "N2", NORTE);
    private static final Departamento S1 = departamento(21, "S1", SUR);
    private static final Departamento X = departamento(31, "X", SIN);

    // ---------- Roles ----------

    private static final int ID_ROL_SYS = 1;
    private static final int ID_ROL_APP = 2;
    private static final int ID_ROL_DPTO = 3;
    private static final int ID_ROL_INEXISTENTE = 99;

    private static final Rol ROL_SYS = new Rol(ID_ROL_SYS, "ADMIN_SYS", "Administrador del Sistema");
    private static final Rol ROL_APP = new Rol(ID_ROL_APP, "ADMIN_APP", "Administrador de Aplicación");
    private static final Rol ROL_DPTO = new Rol(ID_ROL_DPTO, "ADMIN_DPTO", "Administrador de Departamento");

    // ---------- Usuarios objetivo (id -> sucursal, rol) ----------

    private static final int NORTE_SYS = 51;
    private static final int NORTE_APP = 52;
    private static final int NORTE_DPTO = 53;
    private static final int SUR_SYS = 61;
    private static final int SUR_APP = 62;
    private static final int SUR_DPTO = 63;
    private static final int ID_INEXISTENTE = 999;

    // ---------- Personal para crear usuarios ----------

    private static final String COD_NORTE = "300000009";
    private static final String COD_NORTE_DESHABILITADO = "300000008";
    private static final String COD_SUR = "400000009";
    private static final String COD_SIN_EMPRESA = "500000009";
    private static final String COD_INEXISTENTE = "999999999";

    private static final String CODIGO_ADMIN = "300000001";

    private final GeneradorPasswordTemporal generador = new GeneradorPasswordTemporal();

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean private UsuarioService usuarioService;
    @MockitoBean private RolRepository rolRepository;
    @MockitoBean private PersonalService personalService;
    @MockitoBean private DepartamentoService departamentoService;
    @MockitoBean private EtiquetaService etiquetaService;
    @MockitoBean private CustomUserDetailsService customUserDetailsService;

    private final Map<Integer, Usuario> usuarios = new HashMap<>();
    private final Map<String, Personal> personal = new HashMap<>();

    @BeforeEach
    void preparar() {
        for (Departamento d : List.of(N1, N2, S1, X)) {
            when(departamentoService.buscarPorId(d.getIdDepartamento())).thenReturn(Optional.of(d));
        }

        when(rolRepository.findAll()).thenReturn(List.of(ROL_SYS, ROL_APP, ROL_DPTO));
        for (Rol r : List.of(ROL_SYS, ROL_APP, ROL_DPTO)) {
            when(rolRepository.findById(r.getIdRol())).thenReturn(Optional.of(r));
        }

        objetivo(NORTE_SYS, "300000051", N1, ROL_SYS);
        objetivo(NORTE_APP, "300000052", N2, ROL_APP);
        objetivo(NORTE_DPTO, "300000053", N2, ROL_DPTO);
        objetivo(SUR_SYS, "400000061", S1, ROL_SYS);
        objetivo(SUR_APP, "400000062", S1, ROL_APP);
        objetivo(SUR_DPTO, "400000063", S1, ROL_DPTO);
        when(usuarioService.listarTodos()).thenReturn(new ArrayList<>(usuarios.values()));

        candidato(COD_NORTE, N2, true);
        candidato(COD_NORTE_DESHABILITADO, N2, false);
        candidato(COD_SUR, S1, true);
        candidato(COD_SIN_EMPRESA, X, true);
    }

    // =============================================
    // Acciones sobre un usuario por id
    // =============================================

    enum Accion {
        VER_EDITAR(id -> get(BASE + "/editar/{id}", id)),
        EDITAR_EMAIL(id -> post(BASE + "/editar/{id}/email", id).param("email", "nuevo@correo.test")),
        EDITAR_ROL(id -> post(BASE + "/editar/{id}/rol", id).param("idRol", String.valueOf(ID_ROL_DPTO))),
        VER_RESETEAR(id -> get(BASE + "/resetear-password/{id}", id)),
        RESETEAR(id -> post(BASE + "/resetear-password/{id}", id)),
        DESHABILITAR(id -> post(BASE + "/deshabilitar/{id}", id)),
        REACTIVAR(id -> post(BASE + "/reactivar/{id}", id));

        private final Function<Integer, MockHttpServletRequestBuilder> peticion;

        Accion(Function<Integer, MockHttpServletRequestBuilder> peticion) {
            this.peticion = peticion;
        }

        MockHttpServletRequestBuilder sobre(int id) {
            return peticion.apply(id).with(csrf());
        }
    }

    // ---------- Sucursal ajena: 403 para todos los roles, incluido ADMIN_SYS ----------

    static Stream<Arguments> ajenos() {
        List<Arguments> casos = new ArrayList<>();
        for (Accion a : Accion.values()) {
            // Desde NORTE hacia SUR
            casos.add(Arguments.of("ADMIN_SYS", N1, a, SUR_SYS));
            casos.add(Arguments.of("ADMIN_SYS", N1, a, SUR_APP));
            casos.add(Arguments.of("ADMIN_SYS", N1, a, SUR_DPTO));
            casos.add(Arguments.of("ADMIN_APP", N1, a, SUR_DPTO));
            // Desde SUR hacia NORTE
            casos.add(Arguments.of("ADMIN_SYS", S1, a, NORTE_SYS));
            casos.add(Arguments.of("ADMIN_SYS", S1, a, NORTE_DPTO));
            casos.add(Arguments.of("ADMIN_APP", S1, a, NORTE_DPTO));
        }
        return casos.stream();
    }

    @ParameterizedTest(name = "{0} de {1} -> {2} sobre {3}: 403")
    @MethodSource("ajenos")
    void usuarioDeOtraSucursal_403SinDatosNiCambios(String rol, Departamento dpto, Accion accion, int id) throws Exception {
        Usuario objetivo = usuarios.get(id);

        mockMvc.perform(accion.sobre(id).with(user(actor(rol, dpto))))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Location", nullValue()))
                .andExpect(flash().attributeCount(0))
                .andExpect(content().string(not(containsString(objetivo.getCodigo()))))
                .andExpect(content().string(not(containsString(objetivo.getPersonal().getNombres()))));

        verificarSinCambios();
        verify(usuarioService, never()).obtenerRegistros(id);
    }

    // ---------- Inexistente: igual que ajeno ----------

    @ParameterizedTest(name = "{0}: id inexistente responde igual que uno ajeno")
    @EnumSource(Accion.class)
    void idInexistente_respondeIgualQueAjeno(Accion accion) throws Exception {
        for (String rol : List.of("ADMIN_SYS", "ADMIN_APP")) {
            MvcResult ajeno = mockMvc.perform(accion.sobre(SUR_DPTO).with(user(actor(rol, N1)))).andReturn();
            MvcResult inexistente = mockMvc.perform(accion.sobre(ID_INEXISTENTE).with(user(actor(rol, N1)))).andReturn();

            assertMismaRespuesta(inexistente, ajeno);
            assertThat(inexistente.getResponse().getStatus()).isEqualTo(403);
        }
        verificarSinCambios();
    }

    // ---------- Roles dentro de la propia sucursal ----------

    static Stream<Arguments> rolesNoGestionables() {
        List<Arguments> casos = new ArrayList<>();
        for (Accion a : Accion.values()) {
            casos.add(Arguments.of("ADMIN_APP", a, NORTE_SYS));
            casos.add(Arguments.of("ADMIN_APP", a, NORTE_APP));
            casos.add(Arguments.of("ADMIN_DPTO", a, NORTE_DPTO));
            casos.add(Arguments.of("ADMIN_DPTO", a, NORTE_APP));
        }
        return casos.stream();
    }

    @ParameterizedTest(name = "{0} -> {1} sobre {2} de su sucursal: 403")
    @MethodSource("rolesNoGestionables")
    void rolNoGestionable_enSuSucursal_403(String rol, Accion accion, int id) throws Exception {
        mockMvc.perform(accion.sobre(id).with(user(actor(rol, N1))))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Location", nullValue()));

        verificarSinCambios();
    }

    static Stream<Arguments> gestionables() {
        List<Arguments> casos = new ArrayList<>();
        for (Accion a : Accion.values()) {
            casos.add(Arguments.of("ADMIN_SYS", N1, a, NORTE_SYS));
            casos.add(Arguments.of("ADMIN_SYS", N1, a, NORTE_APP));
            casos.add(Arguments.of("ADMIN_SYS", N1, a, NORTE_DPTO));
            casos.add(Arguments.of("ADMIN_APP", N1, a, NORTE_DPTO));
            casos.add(Arguments.of("ADMIN_SYS", S1, a, SUR_APP));
            casos.add(Arguments.of("ADMIN_APP", S1, a, SUR_DPTO));
        }
        return casos.stream();
    }

    @ParameterizedTest(name = "{0} de {1} -> {2} sobre {3}: permitido")
    @MethodSource("gestionables")
    void rolGestionable_enSuSucursal_permitido(String rol, Departamento dpto, Accion accion, int id) throws Exception {
        when(usuarioService.resetearPassword(id))
                .thenReturn(new CredencialTemporal(usuarios.get(id), generador.generar()));

        MvcResult resultado = mockMvc.perform(accion.sobre(id).with(user(actor(rol, dpto)))).andReturn();

        assertThat(resultado.getResponse().getStatus()).isIn(200, 302);
        switch (accion) {
            case EDITAR_EMAIL -> verify(usuarioService).actualizarEmail(id, "nuevo@correo.test");
            case EDITAR_ROL   -> verify(usuarioService).cambiarRol(id, ID_ROL_DPTO, CODIGO_ADMIN);
            case RESETEAR     -> verify(usuarioService).resetearPassword(id);
            case DESHABILITAR -> verify(usuarioService).deshabilitar(eq(id), anyInt());
            case REACTIVAR    -> verify(usuarioService).reactivar(id);
            default           -> assertThat(resultado.getModelAndView().getModel().get("usuario"))
                                        .isSameAs(usuarios.get(id));
        }
    }

    // ---------- Rol que se asigna al editar ----------

    @ParameterizedTest(name = "ADMIN_APP no asigna el rol {0}")
    @ValueSource(ints = {ID_ROL_SYS, ID_ROL_APP, ID_ROL_INEXISTENTE})
    void cambiarRol_adminAppConRolNoPermitido_403(int idRol) throws Exception {
        mockMvc.perform(post(BASE + "/editar/{id}/rol", NORTE_DPTO).with(csrf())
                        .with(user(actor("ADMIN_APP", N1)))
                        .param("idRol", String.valueOf(idRol)))
                .andExpect(status().isForbidden());

        verify(usuarioService, never()).cambiarRol(anyInt(), anyInt(), anyString());
    }

    @ParameterizedTest(name = "ADMIN_SYS asigna el rol {0}")
    @ValueSource(ints = {ID_ROL_SYS, ID_ROL_APP, ID_ROL_DPTO})
    void cambiarRol_adminSysEnSuSucursal_asignaLosTresRoles(int idRol) throws Exception {
        mockMvc.perform(post(BASE + "/editar/{id}/rol", NORTE_DPTO).with(csrf())
                        .with(user(actor("ADMIN_SYS", N1)))
                        .param("idRol", String.valueOf(idRol)))
                .andExpect(redirectedUrl(BASE + "/editar/" + NORTE_DPTO));

        verify(usuarioService).cambiarRol(NORTE_DPTO, idRol, CODIGO_ADMIN);
    }

    @Test
    void cambiarRol_adminSysConRolInexistente_403() throws Exception {
        mockMvc.perform(post(BASE + "/editar/{id}/rol", NORTE_DPTO).with(csrf())
                        .with(user(actor("ADMIN_SYS", N1)))
                        .param("idRol", String.valueOf(ID_ROL_INEXISTENTE)))
                .andExpect(status().isForbidden());

        verify(usuarioService, never()).cambiarRol(anyInt(), anyInt(), anyString());
    }

    // ---------- Formulario de edición: solo roles asignables ----------

    @Test
    void verEditar_adminSys_ofreceLosTresRoles() throws Exception {
        mockMvc.perform(get(BASE + "/editar/{id}", NORTE_DPTO).with(user(actor("ADMIN_SYS", N1))))
                .andExpect(status().isOk())
                .andExpect(model().attribute("roles", List.of(ROL_SYS, ROL_APP, ROL_DPTO)));
    }

    @Test
    void verEditar_adminApp_ofreceSoloAdminDpto() throws Exception {
        mockMvc.perform(get(BASE + "/editar/{id}", NORTE_DPTO).with(user(actor("ADMIN_APP", N1))))
                .andExpect(status().isOk())
                .andExpect(model().attribute("roles", List.of(ROL_DPTO)));
    }

    // =============================================
    // Listar
    // =============================================

    @Test
    void listar_adminSys_veLosTresRolesSoloDeSuSucursal() throws Exception {
        assertListado(actor("ADMIN_SYS", N1), NORTE_SYS, NORTE_APP, NORTE_DPTO);
        assertListado(actor("ADMIN_SYS", S1), SUR_SYS, SUR_APP, SUR_DPTO);
    }

    @Test
    void listar_adminApp_veSoloAdminDptoDeSuSucursal() throws Exception {
        assertListado(actor("ADMIN_APP", N1), NORTE_DPTO);
        assertListado(actor("ADMIN_APP", S1), SUR_DPTO);
    }

    @Test
    void listar_noMuestraDatosDeOtraSucursal() throws Exception {
        mockMvc.perform(get(BASE).with(user(actor("ADMIN_SYS", N1))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(usuarios.get(NORTE_DPTO).getCodigo())))
                .andExpect(content().string(not(containsString(usuarios.get(SUR_DPTO).getCodigo()))))
                .andExpect(content().string(not(containsString(usuarios.get(SUR_SYS).getCodigo()))));
    }

    @Test
    void listar_adminDpto_403() throws Exception {
        mockMvc.perform(get(BASE).with(user(actor("ADMIN_DPTO", N1))))
                .andExpect(status().isForbidden());
        verify(usuarioService, never()).listarTodos();
    }

    @Test
    void listar_actorEnSinEmpresa_403() throws Exception {
        mockMvc.perform(get(BASE).with(user(actor("ADMIN_SYS", X))))
                .andExpect(status().isForbidden());
    }

    // =============================================
    // Crear
    // =============================================

    @Test
    void verCrear_adminSys_ofreceLosTresRoles() throws Exception {
        mockMvc.perform(get(BASE + "/crear").with(user(actor("ADMIN_SYS", N1))))
                .andExpect(status().isOk())
                .andExpect(model().attribute("roles", List.of(ROL_SYS, ROL_APP, ROL_DPTO)));
    }

    @Test
    void verCrear_adminApp_ofreceSoloAdminDpto() throws Exception {
        mockMvc.perform(get(BASE + "/crear").with(user(actor("ADMIN_APP", N1))))
                .andExpect(status().isOk())
                .andExpect(model().attribute("roles", List.of(ROL_DPTO)));
    }

    @Test
    void verCrear_adminDpto_403() throws Exception {
        mockMvc.perform(get(BASE + "/crear").with(user(actor("ADMIN_DPTO", N1))))
                .andExpect(status().isForbidden());
    }

    static Stream<Arguments> creacionesPermitidas() {
        return Stream.of(
                Arguments.of("ADMIN_SYS", ID_ROL_SYS),
                Arguments.of("ADMIN_SYS", ID_ROL_APP),
                Arguments.of("ADMIN_SYS", ID_ROL_DPTO),
                Arguments.of("ADMIN_APP", ID_ROL_DPTO));
    }

    @ParameterizedTest(name = "{0} crea con rol {1} en su sucursal")
    @MethodSource("creacionesPermitidas")
    void crear_enSuSucursalConRolPermitido_creaYMuestraLaClave(String rol, int idRol) throws Exception {
        String clave = generador.generar();
        when(usuarioService.crear(eq(COD_NORTE), isNull(), eq(idRol), eq(CODIGO_ADMIN)))
                .thenReturn(new CredencialTemporal(usuarioNuevo(), clave));

        mockMvc.perform(crearCon(actor(rol, N1), COD_NORTE, idRol))
                .andExpect(status().isOk())
                .andExpect(view().name("usuarios/password-temporal"))
                .andExpect(model().attribute("passwordTemporal", clave));
    }

    static Stream<Arguments> codigosNoDisponibles() {
        return Stream.of(
                // Personal de otra sucursal, también para ADMIN_SYS
                Arguments.of("ADMIN_SYS", COD_SUR, ID_ROL_DPTO),
                Arguments.of("ADMIN_SYS", COD_SUR, ID_ROL_SYS),
                Arguments.of("ADMIN_APP", COD_SUR, ID_ROL_DPTO),
                // Código inexistente
                Arguments.of("ADMIN_SYS", COD_INEXISTENTE, ID_ROL_DPTO),
                Arguments.of("ADMIN_APP", COD_INEXISTENTE, ID_ROL_DPTO),
                // No puede tener usuario: SIN_EMPRESA o deshabilitado
                Arguments.of("ADMIN_SYS", COD_SIN_EMPRESA, ID_ROL_DPTO),
                Arguments.of("ADMIN_APP", COD_SIN_EMPRESA, ID_ROL_DPTO),
                Arguments.of("ADMIN_SYS", COD_NORTE_DESHABILITADO, ID_ROL_DPTO),
                Arguments.of("ADMIN_APP", COD_NORTE_DESHABILITADO, ID_ROL_DPTO));
    }

    @ParameterizedTest(name = "{0} crea {1} con rol {2}: vuelve al formulario")
    @MethodSource("codigosNoDisponibles")
    void crear_codigoNoDisponible_vuelveAlFormularioSinCrear(String rol, String codigo, int idRol) throws Exception {
        mockMvc.perform(crearCon(actor(rol, N1), codigo, idRol))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(BASE + "/crear"))
                .andExpect(flash().attributeCount(1))
                .andExpect(flash().attribute("error", "Ese código no está disponible para crear usuario."));

        verify(usuarioService, never()).crear(anyString(), any(), anyInt(), anyString());
    }

    @Test
    void crear_codigoInexistenteAjenoONoPuedeTenerUsuario_respuestaIdentica() throws Exception {
        for (String rol : List.of("ADMIN_SYS", "ADMIN_APP")) {
            MvcResult ajeno = mockMvc.perform(crearCon(actor(rol, N1), COD_SUR, ID_ROL_DPTO)).andReturn();
            MvcResult inexistente = mockMvc.perform(crearCon(actor(rol, N1), COD_INEXISTENTE, ID_ROL_DPTO)).andReturn();
            MvcResult sinEmpresa = mockMvc.perform(crearCon(actor(rol, N1), COD_SIN_EMPRESA, ID_ROL_DPTO)).andReturn();
            MvcResult deshabilitado = mockMvc.perform(crearCon(actor(rol, N1), COD_NORTE_DESHABILITADO, ID_ROL_DPTO)).andReturn();

            assertMismaRespuesta(inexistente, ajeno);
            assertMismaRespuesta(sinEmpresa, ajeno);
            assertMismaRespuesta(deshabilitado, ajeno);
            assertThat(ajeno.getResponse().getStatus()).isEqualTo(302);
        }
    }

    static Stream<Arguments> creacionesRechazadas() {
        return Stream.of(
                // ADMIN_APP solo crea ADMIN_DPTO
                Arguments.of("ADMIN_APP", COD_NORTE, ID_ROL_SYS),
                Arguments.of("ADMIN_APP", COD_NORTE, ID_ROL_APP),
                // Rol inexistente
                Arguments.of("ADMIN_SYS", COD_NORTE, ID_ROL_INEXISTENTE),
                Arguments.of("ADMIN_APP", COD_NORTE, ID_ROL_INEXISTENTE),
                // El rol se comprueba antes que el código: rol no permitido
                // con un código no disponible sigue siendo 403
                Arguments.of("ADMIN_APP", COD_SUR, ID_ROL_SYS),
                Arguments.of("ADMIN_APP", COD_INEXISTENTE, ID_ROL_APP),
                Arguments.of("ADMIN_SYS", COD_SIN_EMPRESA, ID_ROL_INEXISTENTE),
                // ADMIN_DPTO no gestiona usuarios
                Arguments.of("ADMIN_DPTO", COD_NORTE, ID_ROL_DPTO),
                Arguments.of("ADMIN_DPTO", COD_SUR, ID_ROL_DPTO));
    }

    @ParameterizedTest(name = "{0} crea {1} con rol {2}: 403")
    @MethodSource("creacionesRechazadas")
    void crear_rechazado_403SinCrear(String rol, String codigo, int idRol) throws Exception {
        mockMvc.perform(crearCon(actor(rol, N1), codigo, idRol))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Location", nullValue()))
                .andExpect(sinFlash());

        verify(usuarioService, never()).crear(anyString(), any(), anyInt(), anyString());
    }

    @Test
    void crear_actorEnSinEmpresa_403() throws Exception {
        mockMvc.perform(crearCon(actor("ADMIN_SYS", X), COD_NORTE, ID_ROL_DPTO))
                .andExpect(status().isForbidden())
                .andExpect(sinFlash());

        verify(usuarioService, never()).crear(anyString(), any(), anyInt(), anyString());
    }

    @Test
    void crear_errorDeNegocio_sigueMostrandoseEnElFormulario() throws Exception {
        when(usuarioService.crear(anyString(), any(), anyInt(), anyString()))
                .thenThrow(new IllegalArgumentException("El código ya tiene un usuario registrado."));

        mockMvc.perform(crearCon(actor("ADMIN_APP", N1), COD_NORTE, ID_ROL_DPTO))
                .andExpect(redirectedUrl(BASE + "/crear"))
                .andExpect(flash().attribute("error", "El código ya tiene un usuario registrado."));
    }

    // ---------- Ningún catch se traga el rechazo ----------

    @Test
    void crear_rechazoLanzadoDentroDelTry_noSeTraga() throws Exception {
        when(usuarioService.crear(anyString(), any(), anyInt(), anyString()))
                .thenThrow(new AccesoFueraDeSucursalException());

        mockMvc.perform(crearCon(actor("ADMIN_SYS", N1), COD_NORTE, ID_ROL_DPTO))
                .andExpect(status().isForbidden())
                .andExpect(flash().attributeCount(0));
    }

    @Test
    void resetear_rechazoLanzadoDentroDelTry_noSeTraga() throws Exception {
        when(usuarioService.resetearPassword(NORTE_DPTO)).thenThrow(new AccesoFueraDeSucursalException());

        mockMvc.perform(Accion.RESETEAR.sobre(NORTE_DPTO).with(user(actor("ADMIN_SYS", N1))))
                .andExpect(status().isForbidden())
                .andExpect(flash().attributeCount(0));
    }

    // =============================================
    // Buscador de personal (GET /crear/buscar)
    // =============================================

    private static final String BUSCAR = BASE + "/crear/buscar";

    /** Personal de NORTE que devuelve la consulta por empresa, más casos que el filtro debe descartar. */
    private void personalDeNorteParaBuscar() {
        Personal libre = conNombre(personal(101, "300000101", N2, true), "Peña", "Quispe", "José Luis");
        Personal conUsuario = conNombre(personal(102, "300000102", N1, true), "Peña", "Rojas", "Ana");
        Personal deshabilitado = conNombre(personal(103, "300000103", N2, false), "Peña", "Soto", "Carlos");
        Personal sinEmpresa = conNombre(personal(104, "500000104", X, true), "Peña", "Torres", "Luz");
        Personal deOtraSucursal = conNombre(personal(105, "400000105", S1, true), "Peña", "Vargas", "Rosa");
        Personal otroNombre = conNombre(personal(106, "300000106", N1, true), "Huamán", "Lima", "Pedro");

        // Aunque la consulta por empresa devolviera de más, el servidor filtra igual.
        when(personalService.listarPorEmpresaOrdenadoAntiguedad(NORTE.getIdEmpresa())).thenReturn(List.of(
                libre, conUsuario, deshabilitado, sinEmpresa, deOtraSucursal, otroNombre));
        when(personalService.listarPorEmpresaOrdenadoAntiguedad(SUR.getIdEmpresa())).thenReturn(List.of(
                conNombre(personal(107, "400000107", S1, true), "Peña", "Zapata", "Iris")));
        when(usuarioService.codigosConUsuario()).thenReturn(java.util.Set.of("300000102"));
    }

    private MockHttpServletRequestBuilder buscar(CustomUserDetails actor, String q) {
        return get(BUSCAR).param("q", q).with(user(actor)).accept(MediaType.APPLICATION_JSON);
    }

    @ParameterizedTest(name = "{0} busca y solo ve personal disponible de su sucursal")
    @ValueSource(strings = {"ADMIN_SYS", "ADMIN_APP"})
    void buscar_soloPersonalDisponibleDeSuSucursal(String rol) throws Exception {
        personalDeNorteParaBuscar();

        mockMvc.perform(buscar(actor(rol, N1), "peña"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].codigo").value("300000101"))
                .andExpect(jsonPath("$[0].nombreCompleto").value("Peña Quispe José Luis"))
                .andExpect(jsonPath("$[0].nivelEspecialidad").value("NIV ESP"))
                .andExpect(jsonPath("$[0].departamento").value("N2"))
                // ya tiene usuario, deshabilitado, SIN_EMPRESA y otra sucursal
                .andExpect(content().string(not(containsString("300000102"))))
                .andExpect(content().string(not(containsString("300000103"))))
                .andExpect(content().string(not(containsString("500000104"))))
                .andExpect(content().string(not(containsString("400000105"))))
                .andExpect(content().string(not(containsString("400000107"))));

        verify(personalService).listarPorEmpresaOrdenadoAntiguedad(NORTE.getIdEmpresa());
        verify(personalService, never()).listarPorEmpresaOrdenadoAntiguedad(SUR.getIdEmpresa());
    }

    @Test
    void buscar_desdeOtraSucursal_noVePersonalDeNorte() throws Exception {
        personalDeNorteParaBuscar();

        mockMvc.perform(buscar(actor("ADMIN_SYS", S1), "peña"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].codigo").value("400000107"))
                .andExpect(content().string(not(containsString("300000101"))));
    }

    @ParameterizedTest(name = "\"{0}\" encuentra a Peña Quispe José Luis")
    @ValueSource(strings = {"pena", "PEÑA", "Peña", "jose", "JOSÉ", "quispe pena", "luis peña", "300000101", "00101"})
    void buscar_sinDistinguirMayusculasNiTildes(String q) throws Exception {
        personalDeNorteParaBuscar();

        mockMvc.perform(buscar(actor("ADMIN_SYS", N1), q))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].codigo").value("300000101"));
    }

    @Test
    void buscar_conTildeEnLaConsulta_encuentraNombreSinTilde() throws Exception {
        personalDeNorteParaBuscar();

        // "Huamán" guardado con tilde; "huaman" y "HUAMÁN" lo encuentran.
        for (String q : List.of("huaman", "HUAMÁN")) {
            mockMvc.perform(buscar(actor("ADMIN_SYS", N1), q))
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].codigo").value("300000106"));
        }
    }

    @ParameterizedTest(name = "q=\"{0}\": lista vacía sin consultar")
    @ValueSource(strings = {"", " ", "p", "  p  ", "ñ"})
    void buscar_consultaCorta_listaVacia(String q) throws Exception {
        personalDeNorteParaBuscar();

        mockMvc.perform(buscar(actor("ADMIN_SYS", N1), q))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));

        verify(personalService, never()).listarPorEmpresaOrdenadoAntiguedad(any());
    }

    @Test
    void buscar_sinParametro_listaVacia() throws Exception {
        mockMvc.perform(get(BUSCAR).with(user(actor("ADMIN_SYS", N1))))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
    }

    @Test
    void buscar_devuelveComoMaximoDiez() throws Exception {
        List<Personal> muchos = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            muchos.add(conNombre(personal(200 + i, "3000002" + String.format("%02d", i), N1, true),
                    "García", "Mendoza", "Persona " + i));
        }
        when(personalService.listarPorEmpresaOrdenadoAntiguedad(NORTE.getIdEmpresa())).thenReturn(muchos);

        mockMvc.perform(buscar(actor("ADMIN_APP", N1), "garcia"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(10))
                // conserva el orden de la consulta (antigüedad)
                .andExpect(jsonPath("$[0].codigo").value("300000200"))
                .andExpect(jsonPath("$[9].codigo").value("300000209"));
    }

    @Test
    void buscar_respuestaSoloConLosCamposNecesarios() throws Exception {
        personalDeNorteParaBuscar();
        Personal libre = personalService.listarPorEmpresaOrdenadoAntiguedad(NORTE.getIdEmpresa()).get(0);
        libre.setDni("44556677");
        libre.setCargo("Cargo secreto");

        mockMvc.perform(buscar(actor("ADMIN_SYS", N1), "quispe"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].*", org.hamcrest.Matchers.hasSize(4)))
                .andExpect(jsonPath("$[0].codigo").exists())
                .andExpect(jsonPath("$[0].nombreCompleto").exists())
                .andExpect(jsonPath("$[0].nivelEspecialidad").exists())
                .andExpect(jsonPath("$[0].departamento").exists())
                .andExpect(content().string(not(containsString("44556677"))))
                .andExpect(content().string(not(containsString("Cargo secreto"))))
                .andExpect(content().string(not(containsString("dni"))))
                .andExpect(content().string(not(containsString("email"))))
                .andExpect(content().string(not(containsString("idPersonal"))))
                .andExpect(content().string(not(containsString("enabled"))))
                .andExpect(content().string(not(containsString("Sucursal Norte"))));
    }

    @Test
    void buscar_noRegistraLaConsultaNiLosResultados(CapturedOutput salida) throws Exception {
        personalDeNorteParaBuscar();

        mockMvc.perform(buscar(actor("ADMIN_SYS", N1), "quispe"))
                .andExpect(jsonPath("$.length()").value(1));

        assertThat(salida.getAll())
                .doesNotContain("quispe")
                .doesNotContain("Quispe")
                .doesNotContain("300000101");
    }

    @Test
    void buscar_adminDpto_403() throws Exception {
        personalDeNorteParaBuscar();

        mockMvc.perform(buscar(actor("ADMIN_DPTO", N1), "peña"))
                .andExpect(status().isForbidden())
                .andExpect(content().string(not(containsString("300000101"))));

        verify(personalService, never()).listarPorEmpresaOrdenadoAntiguedad(any());
    }

    @Test
    void buscar_actorEnSinEmpresa_403() throws Exception {
        personalDeNorteParaBuscar();

        mockMvc.perform(buscar(actor("ADMIN_SYS", X), "peña"))
                .andExpect(status().isForbidden());

        verify(personalService, never()).listarPorEmpresaOrdenadoAntiguedad(any());
    }

    @Test
    void buscar_sinSesion_vaAlLogin() throws Exception {
        personalDeNorteParaBuscar();

        mockMvc.perform(get(BUSCAR).param("q", "peña"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login"))
                .andExpect(content().string(not(containsString("300000101"))));

        verify(personalService, never()).listarPorEmpresaOrdenadoAntiguedad(any());
    }

    // ---------- Plantilla: el JS del buscador es un archivo externo ----------

    @Test
    void mostrarCrear_cargaElBuscadorComoArchivoExterno() throws Exception {
        String html = mockMvc.perform(get(BASE + "/crear").with(user(actor("ADMIN_SYS", N1))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(html)
                .contains("<script src=\"/js/usuarios-crear.js\"></script>")
                .contains("id=\"buscarPersonal\"")
                .contains("data-url=\"/asistencia/usuarios/crear/buscar\"")
                .contains("aria-live=\"polite\"")
                // el código sigue siendo el campo que se envía
                .contains("name=\"codigo\"")
                // la lógica del buscador no está en línea
                .doesNotContain("fetch(")
                .doesNotContain("textContent");

        // El buscador no tiene name: no se envía con el formulario
        assertThat(html).doesNotContainPattern("id=\"buscarPersonal\"[^>]*\\sname=");
        assertThat(new org.springframework.core.io.ClassPathResource("static/js/usuarios-crear.js").exists()).isTrue();
    }

    // =============================================
    // Página de error
    // =============================================

    @Test
    void recursoAjeno_seMuestraLaPagina403SinDatosDelRecurso() throws Exception {
        Usuario objetivo = usuarios.get(SUR_DPTO);
        String ruta = BASE + "/editar/" + SUR_DPTO;

        MvcResult rechazo = mockMvc.perform(get(ruta).with(user(actor("ADMIN_SYS", N1))))
                .andExpect(status().isForbidden())
                .andReturn();

        // MockMvc no reenvía a /error: se simula el reenvío del contenedor
        // con lo que quedó en la respuesta rechazada.
        mockMvc.perform(get("/error").with(user(actor("ADMIN_SYS", N1)))
                        .accept(MediaType.TEXT_HTML)
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, rechazo.getResponse().getStatus())
                        .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, ruta)
                        .requestAttr(RequestDispatcher.ERROR_MESSAGE, rechazo.getResponse().getErrorMessage())
                        .requestAttr(RequestDispatcher.ERROR_EXCEPTION, new AccesoFueraDeSucursalException()))
                .andExpect(status().isForbidden())
                .andExpect(view().name("error/403"))
                .andExpect(content().string(containsString("No tienes permiso para entrar aquí")))
                .andExpect(content().string(containsString(">403<")))
                .andExpect(content().string(not(containsString(objetivo.getCodigo()))))
                .andExpect(content().string(not(containsString(objetivo.getPersonal().getNombres()))))
                .andExpect(content().string(not(containsString("Sucursal Sur"))))
                .andExpect(content().string(not(containsString("Exception"))));
    }

    // =============================================
    // Clave temporal (alta y reinicio)
    // =============================================

    @Test
    void crear_conAdminSys_muestraLaClaveUnaVezSinRedirigirNiCachear(CapturedOutput salida) throws Exception {
        String clave = generador.generar();
        when(usuarioService.crear(eq(COD_NORTE), isNull(), eq(ID_ROL_DPTO), eq(CODIGO_ADMIN)))
                .thenReturn(new CredencialTemporal(usuarioNuevo(), clave));

        mockMvc.perform(crearCon(actor("ADMIN_SYS", N1), COD_NORTE, ID_ROL_DPTO))
                .andExpect(status().isOk())
                .andExpect(view().name("usuarios/password-temporal"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(model().attribute("passwordTemporal", clave))
                .andExpect(model().attribute("codigoUsuario", COD_NORTE))
                .andExpect(flash().attributeCount(0))
                .andExpect(content().string(containsString(HtmlUtils.htmlEscape(clave))))
                .andExpect(content().string(containsString("no se volverá a mostrar")));

        assertThat(salida.getAll()).doesNotContain(clave);
    }

    @Test
    void mostrarCrear_anunciaClaveTemporalYLlevaTokenCsrf() throws Exception {
        mockMvc.perform(get(BASE + "/crear").with(user(actor("ADMIN_SYS", N1))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("contraseña temporal aleatoria")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
    }

    @Test
    void resetear_conAdminSys_muestraLaClaveUnaVezSinRedirigirNiCachear(CapturedOutput salida) throws Exception {
        String clave = generador.generar();
        when(usuarioService.resetearPassword(NORTE_DPTO))
                .thenReturn(new CredencialTemporal(usuarios.get(NORTE_DPTO), clave));

        mockMvc.perform(post(BASE + "/resetear-password/{id}", NORTE_DPTO).with(csrf())
                        .with(user(actor("ADMIN_SYS", N1))))
                .andExpect(status().isOk())
                .andExpect(view().name("usuarios/password-temporal"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(model().attribute("passwordTemporal", clave))
                .andExpect(flash().attributeCount(0))
                .andExpect(content().string(containsString(HtmlUtils.htmlEscape(clave))));

        assertThat(salida.getAll()).doesNotContain(clave);
    }

    @Test
    void resetear_ignoraUnaClaveEnviadaPorElFormulario() throws Exception {
        String clave = generador.generar();
        String enviada = generador.generar();
        when(usuarioService.resetearPassword(NORTE_DPTO))
                .thenReturn(new CredencialTemporal(usuarios.get(NORTE_DPTO), clave));

        mockMvc.perform(post(BASE + "/resetear-password/{id}", NORTE_DPTO).with(csrf())
                        .with(user(actor("ADMIN_SYS", N1)))
                        .param("nuevaPassword", enviada)
                        .param("confirmarPassword", enviada))
                .andExpect(status().isOk())
                .andExpect(model().attribute("passwordTemporal", clave))
                .andExpect(content().string(not(containsString(HtmlUtils.htmlEscape(enviada)))));

        verify(usuarioService).resetearPassword(NORTE_DPTO);
    }

    @Test
    void mostrarResetear_sinCamposDeClaveYConTokenCsrf() throws Exception {
        mockMvc.perform(get(BASE + "/resetear-password/{id}", NORTE_DPTO)
                        .with(user(actor("ADMIN_SYS", N1))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"_csrf\"")))
                .andExpect(content().string(not(containsString("name=\"nuevaPassword\""))))
                .andExpect(content().string(containsString("Generar contraseña temporal")));
    }

    // =============================================
    // Cambio de la propia contraseña (sin cambios)
    // =============================================

    @Test
    void mostrarMiPassword_conClaveTemporal_muestraAvisoYTokenCsrf() throws Exception {
        CustomUserDetails conTemporal = actor("ADMIN_DPTO", N1);
        conTemporal.getUsuario().setDebeCambiarPassword(true);

        mockMvc.perform(get(BASE + "/mi-password").with(user(conTemporal)))
                .andExpect(status().isOk())
                .andExpect(model().attribute("debeCambiar", true))
                .andExpect(content().string(containsString("Tienes una contraseña temporal")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
    }

    // =============================================
    // CSRF: sin token, 403 y el servicio no se llama
    // =============================================

    @Test
    void crear_sinTokenCsrf_devuelve403() throws Exception {
        mockMvc.perform(post(BASE + "/crear")
                        .with(user(actor("ADMIN_SYS", N1)))
                        .param("codigo", COD_NORTE)
                        .param("idRol", String.valueOf(ID_ROL_DPTO)))
                .andExpect(status().isForbidden());

        verify(usuarioService, never()).crear(anyString(), any(), anyInt(), anyString());
    }

    @Test
    void resetear_sinTokenCsrf_devuelve403() throws Exception {
        mockMvc.perform(post(BASE + "/resetear-password/{id}", NORTE_DPTO)
                        .with(user(actor("ADMIN_SYS", N1))))
                .andExpect(status().isForbidden());

        verify(usuarioService, never()).resetearPassword(anyInt());
    }

    @Test
    void miPassword_sinTokenCsrf_devuelve403() throws Exception {
        String nueva = generador.generar();

        mockMvc.perform(post(BASE + "/mi-password")
                        .with(user(actor("ADMIN_DPTO", N1)))
                        .param("passwordActual", generador.generar())
                        .param("nuevaPassword", nueva)
                        .param("confirmarPassword", nueva))
                .andExpect(status().isForbidden());

        verify(usuarioService, never()).cambiarPassword(anyInt(), anyString(), anyString());
    }

    // =============================================
    // Auxiliares
    // =============================================

    private void assertListado(CustomUserDetails actor, Integer... idsEsperados) throws Exception {
        MvcResult resultado = mockMvc.perform(get(BASE).with(user(actor)))
                .andExpect(status().isOk())
                .andReturn();

        @SuppressWarnings("unchecked")
        List<Usuario> listados = (List<Usuario>) resultado.getModelAndView().getModel().get("usuarios");
        assertThat(listados).extracting(Usuario::getIdUsuario).containsExactlyInAnyOrder(idsEsperados);

        @SuppressWarnings("unchecked")
        Map<Integer, String> rolesMap = (Map<Integer, String>) resultado.getModelAndView().getModel().get("rolesMap");
        assertThat(rolesMap.keySet()).containsExactlyInAnyOrder(idsEsperados);

    }

    private static void assertMismaRespuesta(MvcResult a, MvcResult b) throws Exception {
        assertThat(a.getResponse().getStatus()).isEqualTo(b.getResponse().getStatus());
        assertThat(a.getResponse().getErrorMessage()).isEqualTo(b.getResponse().getErrorMessage());
        assertThat(a.getResponse().getContentAsString()).isEqualTo(b.getResponse().getContentAsString());
        assertThat(a.getResponse().getHeader("Location")).isEqualTo(b.getResponse().getHeader("Location"));
        assertThat((Object) a.getFlashMap()).isEqualTo(b.getFlashMap());
    }

    /** Sin mensajes flash, también si el filtro de seguridad cortó antes del controlador. */
    private static org.springframework.test.web.servlet.ResultMatcher sinFlash() {
        return r -> assertThat(r.getFlashMap() == null || r.getFlashMap().isEmpty()).isTrue();
    }

    private void verificarSinCambios() {
        verify(usuarioService, never()).actualizarEmail(anyInt(), any());
        verify(usuarioService, never()).cambiarRol(anyInt(), anyInt(), anyString());
        verify(usuarioService, never()).resetearPassword(anyInt());
        verify(usuarioService, never()).deshabilitar(anyInt(), anyInt());
        verify(usuarioService, never()).reactivar(anyInt());
        verify(usuarioService, never()).crear(anyString(), any(), anyInt(), anyString());
    }

    private MockHttpServletRequestBuilder crearCon(CustomUserDetails actor, String codigo, int idRol) {
        return post(BASE + "/crear").with(csrf())
                .with(user(actor))
                .param("codigo", codigo)
                .param("idRol", String.valueOf(idRol));
    }

    private void objetivo(int id, String codigo, Departamento dpto, Rol rol) {
        Usuario u = new Usuario();
        u.setIdUsuario(id);
        u.setCodigo(codigo);
        u.setEnabled(true);
        u.setDebeCambiarPassword(false);
        u.setPersonal(personal(id, codigo, dpto, true));
        usuarios.put(id, u);

        RegistroSistema registro = new RegistroSistema();
        registro.setUsuario(u);
        registro.setRol(rol);
        when(usuarioService.buscarPorId(id)).thenReturn(Optional.of(u));
        when(usuarioService.obtenerRegistros(id)).thenReturn(List.of(registro));
    }

    private void candidato(String codigo, Departamento dpto, boolean habilitado) {
        Personal p = personal(Integer.parseInt(codigo.substring(6)), codigo, dpto, habilitado);
        personal.put(codigo, p);
        when(personalService.buscarPorCodigoConRelaciones(codigo)).thenReturn(Optional.of(p));
    }

    private Usuario usuarioNuevo() {
        Usuario u = new Usuario();
        u.setIdUsuario(77);
        u.setCodigo(COD_NORTE);
        u.setPersonal(personal.get(COD_NORTE));
        return u;
    }

    private static Personal personal(int id, String codigo, Departamento dpto, boolean habilitado) {
        Nivel nivel = new Nivel();
        nivel.setDescripcionCorta("NIV");
        Especialidad especialidad = new Especialidad();
        especialidad.setDescripcionCorta("ESP");

        Personal p = new Personal();
        p.setIdPersonal(id);
        p.setCodigo(codigo);
        p.setApPat("Apellido" + id);
        p.setApMat("Materno" + id);
        p.setNombres("Nombre" + codigo);
        p.setNivel(nivel);
        p.setEspecialidad(especialidad);
        p.setDepartamento(dpto);
        p.setEnabled(habilitado);
        return p;
    }

    private static Personal conNombre(Personal p, String apPat, String apMat, String nombres) {
        p.setApPat(apPat);
        p.setApMat(apMat);
        p.setNombres(nombres);
        return p;
    }

    private static Departamento departamento(int id, String nombre, Empresa empresa) {
        Departamento d = new Departamento();
        d.setIdDepartamento(id);
        d.setDescripcionCorta(nombre);
        d.setEmpresa(empresa);
        return d;
    }

    /** Usuario autenticado del departamento dado, sin contraseña temporal. */
    private static CustomUserDetails actor(String codigoRol, Departamento dpto) {
        Usuario usuario = new Usuario();
        usuario.setIdUsuario(1);
        usuario.setCodigo(CODIGO_ADMIN);
        usuario.setEnabled(true);
        usuario.setDebeCambiarPassword(false);
        usuario.setPersonal(personal(1, CODIGO_ADMIN, dpto, true));
        Rol rol = new Rol();
        rol.setCodigo(codigoRol);
        RegistroSistema registro = new RegistroSistema();
        registro.setRol(rol);
        return new CustomUserDetails(usuario, List.of(registro));
    }
}
