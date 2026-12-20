package lat.jbluesoft.erpadmin.core.controller;

import lat.jbluesoft.erpadmin.core.config.SecurityConfig;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetails;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetailsService;
import lat.jbluesoft.erpadmin.core.service.EtiquetaService;
import lat.jbluesoft.erpadmin.iam.model.RegistroSistema;
import lat.jbluesoft.erpadmin.iam.model.Rol;
import lat.jbluesoft.erpadmin.iam.model.Usuario;
import lat.jbluesoft.erpadmin.rrhh.model.Departamento;
import lat.jbluesoft.erpadmin.rrhh.model.Personal;
import lat.jbluesoft.erpadmin.rrhh.service.DepartamentoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Dashboard: las tarjetas "Registrar Asistencia" y "Ver Registros" se muestran
 * a ADMIN_DPTO, ADMIN_APP y ADMIN_SYS.
 */
@WebMvcTest(HomeController.class)
@Import(SecurityConfig.class)
class HomeControllerTest {

    private static final int ID_DPTO = 11;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DepartamentoService departamentoService;

    @MockitoBean
    private EtiquetaService etiquetaService;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @BeforeEach
    void setUp() {
        Departamento dpto = new Departamento();
        dpto.setIdDepartamento(ID_DPTO);
        dpto.setDescripcionCorta("Depto Prueba");
        when(departamentoService.buscarPorId(any())).thenReturn(Optional.of(dpto));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN_DPTO", "ADMIN_APP", "ADMIN_SYS"})
    void dashboard_muestraTarjetasDeAsistenciaAlRol(String codigoRol) throws Exception {
        mockMvc.perform(get("/dashboard").with(user(actor(codigoRol))))
                .andExpect(status().isOk())
                .andExpect(view().name("dashboard/index"))
                .andExpect(content().string(allOf(
                        // Marcas propias de las tarjetas (los enlaces también están en el menú lateral)
                        containsString("dashboard-card green"),
                        containsString("<div class=\"dashboard-card-title\">Registrar Asistencia</div>"),
                        containsString("dashboard-card blue"),
                        containsString("<div class=\"dashboard-card-title\">Ver Registros</div>"))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN_DPTO", "ADMIN_APP", "ADMIN_SYS"})
    void dashboard_noMuestraInformacionDelSistemaEscritaAMano(String codigoRol) throws Exception {
        String html = renderDashboard(codigoRol);

        assertThat(html).doesNotContain("Información del Sistema", "PostgreSQL", "Spring Boot", "Hibernate");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN_DPTO", "ADMIN_APP", "ADMIN_SYS"})
    void dashboard_pieSinVersion(String codigoRol) throws Exception {
        String html = renderDashboard(codigoRol);

        assertThat(html).contains("© 2026 erpadmin · JBlueSoft");
        assertThat(html).doesNotContain("v1.0.0");
    }

    @Test
    void dashboard_tarjetaConsolidado_noUsaElNombreAdminApp() throws Exception {
        String html = renderDashboard("ADMIN_APP");

        assertThat(html).contains("Vista consolidada de la sucursal");
        assertThat(html).doesNotContain("Admin App");
    }

    // ===== Menú lateral por rol (se busca por títulos de grupo y textos de opción,
    // no por enlaces, que también aparecen en las tarjetas del dashboard) =====

    private static final List<String> MI_DEPARTAMENTO = List.of(
            "MI DEPARTAMENTO", "REGISTRAR ASISTENCIA", "ACTUALIZAR ASISTENCIA",
            "IMPRIMIR ASISTENCIA", "ALMUERZO");
    private static final List<String> ASISTENCIA_SUCURSAL = List.of(
            "ASISTENCIA DE LA SUCURSAL", "CONSOLIDADO", "ADMINISTRAR REGISTROS");
    private static final List<String> PERSONAL_GESTION = List.of(
            "INCORPORAR PERSONAL", "REGISTRAR PERSONAL NUEVO");
    private static final List<String> USUARIOS = List.of(
            "USUARIOS", "LISTAR USUARIOS", "CREAR USUARIO");
    private static final List<String> CONFIGURACION = List.of(
            "CONFIGURACIÓN", "ADMINISTRAR ETIQUETAS", "REFRESCAR ETIQUETAS", "ADMINISTRAR OCURRENCIAS");

    @Test
    void menu_adminDpto_veMiDepartamentoYSoloListarPersonal() throws Exception {
        String html = renderDashboard("ADMIN_DPTO");

        assertPresentes(html, MI_DEPARTAMENTO);
        assertPresentes(html, List.of("PERSONAL", "LISTAR PERSONAL"));
        assertAusentes(html, PERSONAL_GESTION);
        assertAusentes(html, ASISTENCIA_SUCURSAL);
        assertAusentes(html, USUARIOS);
        assertAusentes(html, CONFIGURACION);
    }

    @Test
    void menu_adminApp_veTodoMenosConfiguracion() throws Exception {
        String html = renderDashboard("ADMIN_APP");

        assertPresentes(html, MI_DEPARTAMENTO);
        assertPresentes(html, ASISTENCIA_SUCURSAL);
        assertPresentes(html, List.of("PERSONAL", "LISTAR PERSONAL"));
        assertPresentes(html, PERSONAL_GESTION);
        assertPresentes(html, USUARIOS);
        assertAusentes(html, CONFIGURACION);
    }

    @Test
    void menu_adminSys_veTodo() throws Exception {
        String html = renderDashboard("ADMIN_SYS");

        assertPresentes(html, MI_DEPARTAMENTO);
        assertPresentes(html, ASISTENCIA_SUCURSAL);
        assertPresentes(html, List.of("PERSONAL", "LISTAR PERSONAL"));
        assertPresentes(html, PERSONAL_GESTION);
        assertPresentes(html, USUARIOS);
        assertPresentes(html, CONFIGURACION);
    }

    @Test
    void menu_tituloMiDepartamento_esFijoYNoUsaElNombreDelDepartamento() throws Exception {
        String html = renderDashboard("ADMIN_DPTO");

        assertThat(html).doesNotContain("ADMIN - ");
        assertThat(html).doesNotContain(etiqueta("Depto Prueba"));
    }

    @Test
    void menu_tituloMiDepartamento_usaLaEtiquetaAdministrable() throws Exception {
        when(etiquetaService.getTodas()).thenReturn(Map.of("rrhh.personal.departamento", "Compañía"));

        String html = renderDashboard("ADMIN_DPTO");

        assertThat(html).contains(etiqueta("MI COMPAÑÍA"));
        assertThat(html).doesNotContain(etiqueta("MI DEPARTAMENTO"));
    }

    private String renderDashboard(String codigoRol) throws Exception {
        return mockMvc.perform(get("/dashboard").with(user(actor(codigoRol))))
                .andExpect(status().isOk())
                .andExpect(view().name("dashboard/index"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static String etiqueta(String texto) {
        return "<span class=\"menu-label\">" + texto + "</span>";
    }

    private static void assertPresentes(String html, List<String> textos) {
        textos.forEach(t -> assertThat(html).as("menú debe mostrar %s", t).contains(etiqueta(t)));
    }

    private static void assertAusentes(String html, List<String> textos) {
        textos.forEach(t -> assertThat(html).as("menú no debe mostrar %s", t).doesNotContain(etiqueta(t)));
    }

    private static CustomUserDetails actor(String codigoRol) {
        Departamento dpto = new Departamento();
        dpto.setIdDepartamento(ID_DPTO);
        Personal p = new Personal();
        p.setIdPersonal(1);
        p.setDepartamento(dpto);

        Usuario usuario = new Usuario();
        usuario.setIdUsuario(1);
        usuario.setCodigo("12345");
        usuario.setEnabled(true);
        usuario.setDebeCambiarPassword(false);
        usuario.setPersonal(p);

        Rol rol = new Rol();
        rol.setCodigo(codigoRol);
        RegistroSistema registro = new RegistroSistema();
        registro.setRol(rol);
        return new CustomUserDetails(usuario, List.of(registro));
    }
}
