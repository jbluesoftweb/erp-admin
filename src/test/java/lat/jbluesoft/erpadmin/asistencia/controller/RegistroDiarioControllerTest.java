package lat.jbluesoft.erpadmin.asistencia.controller;

import lat.jbluesoft.erpadmin.asistencia.dto.AsistenciaRegistroDTO;
import lat.jbluesoft.erpadmin.asistencia.dto.ConsolidadoRegistroDTO;
import lat.jbluesoft.erpadmin.asistencia.service.OcurrenciaService;
import lat.jbluesoft.erpadmin.asistencia.service.RegistroDiarioService;
import lat.jbluesoft.erpadmin.asistencia.util.PdfGeneratorService;
import lat.jbluesoft.erpadmin.core.config.PaginaErrorResolver;
import lat.jbluesoft.erpadmin.core.config.SecurityConfig;
import lat.jbluesoft.erpadmin.core.security.AlcanceSucursal;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetails;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetailsService;
import lat.jbluesoft.erpadmin.core.service.EtiquetaService;
import lat.jbluesoft.erpadmin.iam.model.RegistroSistema;
import lat.jbluesoft.erpadmin.iam.model.Rol;
import lat.jbluesoft.erpadmin.iam.model.Usuario;
import lat.jbluesoft.erpadmin.rrhh.model.Departamento;
import lat.jbluesoft.erpadmin.rrhh.model.Empresa;
import lat.jbluesoft.erpadmin.rrhh.model.Personal;
import lat.jbluesoft.erpadmin.rrhh.service.DepartamentoService;
import lat.jbluesoft.erpadmin.rrhh.service.PersonalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Aislamiento por sucursal del registro diario, sin base de datos: NORTE
 * (departamentos N1, N2), SUR (S1) y SIN_EMPRESA (SIN_DPTO). Se usa el
 * AlcanceSucursal real sobre un DepartamentoService simulado.
 *
 * - Rutas que reciben un idDepartamento: uno de otra sucursal o inexistente
 *   da 403; uno de la propia sucursal se atiende.
 * - Rutas que toman el departamento o la sucursal del contexto: no hay id
 *   ajeno que pedir; se comprueba que quien es de otra sucursal solo opera
 *   sobre la suya (aunque mande otro idDepartamento) y que quien actúa con un
 *   departamento inexistente o en SIN_EMPRESA recibe 403.
 */
@WebMvcTest(RegistroDiarioController.class)
@Import({SecurityConfig.class, AlcanceSucursal.class, PaginaErrorResolver.class})
class RegistroDiarioControllerTest {

    private static final String SYS = "ADMIN_SYS";
    private static final String APP = "ADMIN_APP";
    private static final String DPTO = "ADMIN_DPTO";

    private static final int ID_NORTE = 1;
    private static final int ID_SUR = 2;

    private static final int ID_N1 = 11;
    private static final int ID_N2 = 12;
    private static final int ID_S1 = 21;
    private static final int ID_SIN_DPTO = 31;
    private static final int ID_DPTO_INEXISTENTE = 99;

    private static final LocalDate HOY = LocalDate.now();
    private static final LocalDate AYER = HOY.minusDays(1);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean private RegistroDiarioService registroDiarioService;
    @MockitoBean private PersonalService personalService;
    @MockitoBean private OcurrenciaService ocurrenciaService;
    @MockitoBean private DepartamentoService departamentoService;
    @MockitoBean private PdfGeneratorService pdfGeneratorService;
    @MockitoBean private EtiquetaService etiquetaService;
    @MockitoBean private CustomUserDetailsService customUserDetailsService;

    private final Empresa norte = new Empresa(ID_NORTE, "NORTE", "Sucursal Norte");
    private final Empresa sur = new Empresa(ID_SUR, "SUR", "Sucursal Sur");
    private final Empresa sinEmpresa = new Empresa(3, Empresa.SIN_EMPRESA, "Sin empresa");

    private final Departamento n1 = departamento(ID_N1, "N1", norte);
    private final Departamento n2 = departamento(ID_N2, "N2", norte);
    private final Departamento s1 = departamento(ID_S1, "S1", sur);
    private final Departamento sinDpto = departamento(ID_SIN_DPTO, "SIN_DPTO", sinEmpresa);

    @BeforeEach
    void preparar() throws Exception {
        for (Departamento d : List.of(n1, n2, s1, sinDpto)) {
            when(departamentoService.buscarPorId(d.getIdDepartamento())).thenReturn(Optional.of(d));
        }
        when(departamentoService.buscarPorId(ID_DPTO_INEXISTENTE)).thenReturn(Optional.empty());
        when(departamentoService.listarPorEmpresa(ID_NORTE)).thenReturn(List.of(n1, n2));
        when(departamentoService.listarPorEmpresa(ID_SUR)).thenReturn(List.of(s1));

        when(registroDiarioService.puedeRegistrarAsistencia(anyInt(), any())).thenReturn(true);
        when(registroDiarioService.obtenerDiaHabilSiguiente(any())).thenReturn(HOY.plusDays(7));
        when(registroDiarioService.prepararRegistroDiario(anyInt(), any())).thenAnswer(inv ->
                new AsistenciaRegistroDTO(inv.getArgument(1), List.of(), List.of(), List.of(), 0, false, null));
        when(registroDiarioService.obtenerConsolidadoPorFecha(any(), anyInt()))
                .thenReturn(new ConsolidadoRegistroDTO());
        when(pdfGeneratorService.convertirHtmlAPdf(anyString())).thenReturn(new byte[]{1});
    }

    // =============================================
    // /admin (GET)
    // =============================================

    @ParameterizedTest(name = "{0}: departamento de otra sucursal da 403")
    @ValueSource(strings = {SYS, APP})
    void admin_departamentoDeOtraSucursal_403(String rol) throws Exception {
        mockMvc.perform(get("/asistencia/admin").with(user(actor(rol, ID_N1)))
                        .param("idDepartamento", String.valueOf(ID_S1))
                        .param("fecha", HOY.toString()))
                .andExpect(es403());

        verify(registroDiarioService, never()).listarPorDepartamentoYFechaAdmin(any(), any());
    }

    @Test
    void admin_departamentoInexistente_403() throws Exception {
        mockMvc.perform(get("/asistencia/admin").with(user(actor(APP, ID_N1)))
                        .param("idDepartamento", String.valueOf(ID_DPTO_INEXISTENTE))
                        .param("fecha", HOY.toString()))
                .andExpect(es403());

        verify(registroDiarioService, never()).listarPorDepartamentoYFechaAdmin(any(), any());
    }

    @ParameterizedTest(name = "{0}: departamento de su sucursal se lista")
    @ValueSource(strings = {SYS, APP})
    void admin_departamentoDeSuSucursal_ok(String rol) throws Exception {
        mockMvc.perform(get("/asistencia/admin").with(user(actor(rol, ID_N1)))
                        .param("idDepartamento", String.valueOf(ID_N2))
                        .param("fecha", HOY.toString()))
                .andExpect(status().isOk())
                .andExpect(view().name("asistencia/admin"))
                .andExpect(model().attribute("departamentos", List.of(n1, n2)))
                .andExpect(model().attribute("busquedaRealizada", true));

        verify(registroDiarioService).listarPorDepartamentoYFechaAdmin(ID_N2, HOY);
    }

    @Test
    void admin_sinFiltro_listaLosDepartamentosDeSuSucursal() throws Exception {
        mockMvc.perform(get("/asistencia/admin").with(user(actor(APP, ID_S1))))
                .andExpect(status().isOk())
                .andExpect(model().attribute("departamentos", List.of(s1)))
                .andExpect(model().attribute("departamentoUsuario", s1));
    }

    // =============================================
    // /admin/eliminar (POST)
    // =============================================

    @ParameterizedTest(name = "{0}: eliminar en otra sucursal da 403")
    @ValueSource(strings = {SYS, APP})
    void adminEliminar_departamentoDeOtraSucursal_403(String rol) throws Exception {
        mockMvc.perform(adminEliminar(rol, ID_N1, ID_S1, HOY))
                .andExpect(es403());

        verify(registroDiarioService, never()).eliminarRegistroPorDepartamentoYFecha(any(), any());
    }

    @Test
    void adminEliminar_departamentoInexistente_403() throws Exception {
        mockMvc.perform(adminEliminar(SYS, ID_N1, ID_DPTO_INEXISTENTE, HOY))
                .andExpect(es403());

        verify(registroDiarioService, never()).eliminarRegistroPorDepartamentoYFecha(any(), any());
    }

    @ParameterizedTest(name = "{0}: elimina el de hoy en su sucursal")
    @ValueSource(strings = {SYS, APP})
    void adminEliminar_departamentoDeSuSucursal_ok(String rol) throws Exception {
        mockMvc.perform(adminEliminar(rol, ID_N1, ID_N2, HOY))
                .andExpect(redirectedUrl("/asistencia/admin?idDepartamento=" + ID_N2 + "&fecha=" + HOY))
                .andExpect(flash().attributeExists("success"));

        verify(registroDiarioService).eliminarRegistroPorDepartamentoYFecha(ID_N2, HOY);
    }

    @Test
    void adminEliminar_adminAppNoBorraUnRegistroQueNoEsDeHoy() throws Exception {
        mockMvc.perform(adminEliminar(APP, ID_N1, ID_N2, AYER))
                .andExpect(redirectedUrl("/asistencia/admin?idDepartamento=" + ID_N2 + "&fecha=" + AYER))
                .andExpect(flash().attribute("error", startsWith(
                        "Como administrador de la aplicación, solo puedes eliminar el registro del día de hoy. ")));

        verify(registroDiarioService, never()).eliminarRegistroPorDepartamentoYFecha(any(), any());
    }

    @Test
    void adminEliminar_adminSysBorraUnRegistroAnterior() throws Exception {
        mockMvc.perform(adminEliminar(SYS, ID_N1, ID_N2, AYER))
                .andExpect(flash().attributeExists("success"));

        verify(registroDiarioService).eliminarRegistroPorDepartamentoYFecha(ID_N2, AYER);
    }

    // =============================================
    // /eliminar-ultimo (POST)
    // =============================================

    @Test
    void eliminarUltimo_adminSysDeOtraSucursal_403() throws Exception {
        mockMvc.perform(eliminarUltimo(SYS, ID_N1, ID_S1))
                .andExpect(es403());

        verify(registroDiarioService, never()).eliminarUltimoRegistro(any());
    }

    @Test
    void eliminarUltimo_adminSysDepartamentoInexistente_403() throws Exception {
        mockMvc.perform(eliminarUltimo(SYS, ID_N1, ID_DPTO_INEXISTENTE))
                .andExpect(es403());

        verify(registroDiarioService, never()).eliminarUltimoRegistro(any());
    }

    @Test
    void eliminarUltimo_adminSysDeSuSucursal_ok() throws Exception {
        when(registroDiarioService.obtenerFechaUltimoRegistro(ID_N2)).thenReturn(AYER);

        mockMvc.perform(eliminarUltimo(SYS, ID_N1, ID_N2))
                .andExpect(redirectedUrl("/asistencia/actualizar"))
                .andExpect(flash().attributeExists("success"));

        verify(registroDiarioService).eliminarUltimoRegistro(ID_N2);
    }

    @Test
    void eliminarUltimo_adminDptoQuedaForzadoASuDepartamento() throws Exception {
        when(registroDiarioService.obtenerFechaUltimoRegistro(ID_N1)).thenReturn(HOY.plusDays(1));

        mockMvc.perform(eliminarUltimo(DPTO, ID_N1, ID_S1))
                .andExpect(redirectedUrl("/asistencia/actualizar"))
                .andExpect(flash().attributeExists("success"));

        verify(registroDiarioService).eliminarUltimoRegistro(ID_N1);
        verify(registroDiarioService, never()).eliminarUltimoRegistro(ID_S1);
        verify(registroDiarioService, never()).obtenerFechaUltimoRegistro(ID_S1);
    }

    @Test
    void eliminarUltimo_adminDptoConDepartamentoInexistente_403() throws Exception {
        mockMvc.perform(eliminarUltimo(DPTO, ID_DPTO_INEXISTENTE, ID_N1))
                .andExpect(es403());

        verify(registroDiarioService, never()).eliminarUltimoRegistro(any());
    }

    // =============================================
    // /consolidado/departamento/{id}/vista
    // =============================================

    @ParameterizedTest(name = "{0}: vista de otra sucursal da 403")
    @ValueSource(strings = {SYS, APP})
    void vistaDepartamento_deOtraSucursal_403(String rol) throws Exception {
        mockMvc.perform(vista(rol, ID_N1, ID_S1))
                .andExpect(es403());

        verify(registroDiarioService, never()).existeRegistroPorDepartamentoYFecha(any(), any());
    }

    @Test
    void vistaDepartamento_inexistente_403() throws Exception {
        mockMvc.perform(vista(APP, ID_N1, ID_DPTO_INEXISTENTE))
                .andExpect(es403());

        verify(registroDiarioService, never()).existeRegistroPorDepartamentoYFecha(any(), any());
    }

    @ParameterizedTest(name = "{0}: vista de su sucursal se atiende")
    @ValueSource(strings = {SYS, APP})
    void vistaDepartamento_deSuSucursal_ok(String rol) throws Exception {
        mockMvc.perform(vista(rol, ID_N1, ID_N2))
                .andExpect(status().isOk())
                .andExpect(view().name("asistencia/registro-departamento"));

        verify(registroDiarioService).existeRegistroPorDepartamentoYFecha(ID_N2, HOY);
    }

    // =============================================
    // /consolidado, /consolidado/imprimir, /consolidado/pdf
    // =============================================

    @ParameterizedTest(name = "{0}: la sucursal sale del contexto")
    @ValueSource(strings = {"/asistencia/consolidado", "/asistencia/consolidado/imprimir"})
    void consolidado_adminDeOtraSucursalSoloVeLaSuya(String ruta) throws Exception {
        mockMvc.perform(get(ruta).with(user(actor(APP, ID_S1)))
                        .param("fecha", HOY.toString())
                        .param("idEmpresa", String.valueOf(ID_NORTE)))
                .andExpect(status().isOk());

        verify(registroDiarioService).obtenerConsolidadoPorFecha(HOY, ID_SUR);
        verify(registroDiarioService, never()).obtenerConsolidadoPorFecha(any(), eq(ID_NORTE));
    }

    @ParameterizedTest(name = "{0}: sucursal propia")
    @ValueSource(strings = {"/asistencia/consolidado", "/asistencia/consolidado/imprimir"})
    void consolidado_mismaSucursal_ok(String ruta) throws Exception {
        mockMvc.perform(get(ruta).with(user(actor(SYS, ID_N2))).param("fecha", HOY.toString()))
                .andExpect(status().isOk());

        verify(registroDiarioService).obtenerConsolidadoPorFecha(HOY, ID_NORTE);
    }

    /*
     * /consolidado/pdf arma su propio Context de Thymeleaf, que no pasa por
     * EtiquetaControllerAdvice. Los process() de TemplateEngine son final y
     * no se pueden espiar, así que se comprueba en el HTML que recibe el
     * generador de PDF: solo sale el texto de las etiquetas si el Context
     * las lleva.
     */

    @Test
    void consolidadoPdf_elContextLlevaLasEtiquetas() throws Exception {
        when(etiquetaService.getTodas()).thenReturn(Map.of(
                "rrhh.personal.grupo1", "Grupo Uno Prueba",
                "rrhh.personal.grupo2", "Grupo Dos Prueba",
                "rrhh.personal.nivel", "Nivel Prueba",
                "rrhh.personal.departamento", "Departamento Prueba"));

        mockMvc.perform(get("/asistencia/consolidado/pdf").with(user(actor(SYS, ID_N2)))
                        .param("fecha", HOY.toString()))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"));

        ArgumentCaptor<String> html = ArgumentCaptor.forClass(String.class);
        verify(pdfGeneratorService).convertirHtmlAPdf(html.capture());
        assertThat(html.getValue()).contains("GRUPO UNO PRUEBA", "GRUPO DOS PRUEBA");
    }

    @Test
    void consolidadoPdf_adminDeOtraSucursalSoloVeLaSuya() throws Exception {
        var r = mockMvc.perform(get("/asistencia/consolidado/pdf").with(user(actor(APP, ID_S1)))
                        .param("fecha", HOY.toString())
                        .param("idEmpresa", String.valueOf(ID_NORTE)))
                .andReturn();

        assertThat(r.getResponse().getStatus()).isNotEqualTo(403);
        verify(registroDiarioService).obtenerConsolidadoPorFecha(HOY, ID_SUR);
        verify(registroDiarioService, never()).obtenerConsolidadoPorFecha(any(), eq(ID_NORTE));
    }

    @Test
    void consolidadoPdf_mismaSucursal_consultaSuSucursal() throws Exception {
        var r = mockMvc.perform(get("/asistencia/consolidado/pdf").with(user(actor(SYS, ID_N2)))
                        .param("fecha", HOY.toString()))
                .andReturn();

        assertThat(r.getResponse().getStatus()).isNotEqualTo(403);
        verify(registroDiarioService).obtenerConsolidadoPorFecha(HOY, ID_NORTE);
    }

    @ParameterizedTest(name = "{0}: departamento de quien actúa inexistente da 403")
    @ValueSource(strings = {"/asistencia/consolidado", "/asistencia/consolidado/imprimir", "/asistencia/consolidado/pdf"})
    void consolidado_departamentoInexistente_403(String ruta) throws Exception {
        mockMvc.perform(get(ruta).with(user(actor(APP, ID_DPTO_INEXISTENTE))).param("fecha", HOY.toString()))
                .andExpect(es403());

        verify(registroDiarioService, never()).obtenerConsolidadoPorFecha(any(), any());
    }

    @Test
    void consolidado_quienActuaEnSinEmpresa_403() throws Exception {
        mockMvc.perform(get("/asistencia/consolidado").with(user(actor(APP, ID_SIN_DPTO))))
                .andExpect(es403());

        verify(registroDiarioService, never()).obtenerConsolidadoPorFecha(any(), any());
    }

    // =============================================
    // /registrar, /imprimir, /actualizar (GET)
    // =============================================

    @Test
    void registrar_adminDeOtraSucursalSoloOperaSobreSuDepartamento() throws Exception {
        mockMvc.perform(get("/asistencia/registrar").with(user(actor(SYS, ID_S1)))
                        .param("idDepartamento", String.valueOf(ID_N1)))
                .andExpect(status().isOk())
                .andExpect(view().name("asistencia/registrar"))
                .andExpect(model().attribute("departamento", s1));

        verify(registroDiarioService).prepararRegistroDiario(eq(ID_S1), any());
        verify(registroDiarioService, never()).prepararRegistroDiario(eq(ID_N1), any());
    }

    @Test
    void registrar_mismoDepartamento_ok() throws Exception {
        mockMvc.perform(get("/asistencia/registrar").with(user(actor(DPTO, ID_N1))))
                .andExpect(status().isOk())
                .andExpect(view().name("asistencia/registrar"))
                .andExpect(model().attribute("departamento", n1));

        verify(registroDiarioService).prepararRegistroDiario(ID_N1, HOY);
    }

    @ParameterizedTest(name = "{0}: departamento de quien actúa inexistente da 403")
    @ValueSource(strings = {"/asistencia/registrar", "/asistencia/imprimir", "/asistencia/actualizar"})
    void vistasDelDepartamento_departamentoInexistente_403(String ruta) throws Exception {
        mockMvc.perform(get(ruta).with(user(actor(DPTO, ID_DPTO_INEXISTENTE))))
                .andExpect(es403());
    }

    @ParameterizedTest(name = "{0}: quien actúa en SIN_EMPRESA da 403")
    @ValueSource(strings = {"/asistencia/registrar", "/asistencia/imprimir", "/asistencia/actualizar"})
    void vistasDelDepartamento_quienActuaEnSinEmpresa_403(String ruta) throws Exception {
        mockMvc.perform(get(ruta).with(user(actor(DPTO, ID_SIN_DPTO))))
                .andExpect(es403());
    }

    @Test
    void imprimir_adminDeOtraSucursalSoloOperaSobreSuDepartamento() throws Exception {
        mockMvc.perform(get("/asistencia/imprimir").with(user(actor(SYS, ID_S1)))
                        .param("fecha", HOY.toString())
                        .param("idDepartamento", String.valueOf(ID_N1)))
                .andExpect(status().isOk())
                .andExpect(view().name("asistencia/imprimir"))
                .andExpect(model().attribute("departamento", s1));

        verify(registroDiarioService).existeRegistroPorDepartamentoYFecha(ID_S1, HOY);
        verify(registroDiarioService, never()).existeRegistroPorDepartamentoYFecha(eq(ID_N1), any());
    }

    @Test
    void imprimir_mismoDepartamento_ok() throws Exception {
        mockMvc.perform(get("/asistencia/imprimir").with(user(actor(DPTO, ID_N1))).param("fecha", HOY.toString()))
                .andExpect(status().isOk())
                .andExpect(view().name("asistencia/imprimir"))
                .andExpect(model().attribute("departamento", n1));

        verify(registroDiarioService).existeRegistroPorDepartamentoYFecha(ID_N1, HOY);
    }

    @Test
    void actualizarGet_adminDeOtraSucursalSoloOperaSobreSuDepartamento() throws Exception {
        mockMvc.perform(get("/asistencia/actualizar").with(user(actor(SYS, ID_S1)))
                        .param("idDepartamento", String.valueOf(ID_N1)))
                .andExpect(status().isOk())
                .andExpect(view().name("asistencia/actualizar"))
                .andExpect(model().attribute("departamento", s1));

        verify(registroDiarioService).obtenerFechaUltimoRegistro(ID_S1);
        verify(registroDiarioService, never()).obtenerFechaUltimoRegistro(ID_N1);
    }

    @Test
    void actualizarGet_mismoDepartamento_ok() throws Exception {
        mockMvc.perform(get("/asistencia/actualizar").with(user(actor(DPTO, ID_N1))))
                .andExpect(status().isOk())
                .andExpect(view().name("asistencia/actualizar"))
                .andExpect(model().attribute("departamento", n1));

        verify(registroDiarioService).obtenerFechaUltimoRegistro(ID_N1);
    }

    // =============================================
    // /guardar-bloque y /actualizar (POST): el 403 ya no se convierte en redirección
    // =============================================

    @ParameterizedTest(name = "{0}: departamento de quien actúa inexistente da 403")
    @ValueSource(strings = {"/asistencia/guardar-bloque", "/asistencia/actualizar"})
    void postsDelDepartamento_departamentoInexistente_403(String ruta) throws Exception {
        mockMvc.perform(post(ruta).with(csrf()).with(user(actor(DPTO, ID_DPTO_INEXISTENTE)))
                        .param("fechaRegistro", HOY.toString()))
                .andExpect(es403());

        verify(registroDiarioService, never()).guardarRegistrosEnBloque(any(), any(), any(), any());
        verify(registroDiarioService, never()).actualizarRegistro(any(), any(), any());
    }

    @Test
    void guardarBloque_adminDeOtraSucursalSoloGuardaEnSuDepartamento() throws Exception {
        mockMvc.perform(post("/asistencia/guardar-bloque").with(csrf()).with(user(actor(SYS, ID_S1)))
                        .param("fechaRegistro", HOY.toString())
                        .param("idDepartamento", String.valueOf(ID_N1)))
                .andExpect(redirectedUrl("/asistencia/imprimir"));

        verify(registroDiarioService).guardarRegistrosEnBloque(eq(ID_S1), eq(HOY), any(), anyString());
        verify(registroDiarioService, never()).guardarRegistrosEnBloque(eq(ID_N1), any(), any(), any());
    }

    @Test
    void actualizarPost_mismoDepartamento_ok() throws Exception {
        when(registroDiarioService.obtenerFechaUltimoRegistro(ID_N1)).thenReturn(HOY);

        mockMvc.perform(post("/asistencia/actualizar").with(csrf()).with(user(actor(DPTO, ID_N1)))
                        .param("fechaRegistro", HOY.toString()))
                .andExpect(redirectedUrl("/asistencia/imprimir"));

        verify(registroDiarioService).actualizarRegistro(eq(ID_N1), eq(HOY), any());
    }

    // =============================================
    // ADMIN_APP en las pantallas del departamento: entra como ADMIN_DPTO,
    // siempre sobre su propio departamento (el de la petición se ignora)
    // =============================================

    @Test
    void registrar_adminAppAbreSuPropioDepartamento() throws Exception {
        mockMvc.perform(get("/asistencia/registrar").with(user(actor(APP, ID_N1)))
                        .param("idDepartamento", String.valueOf(ID_N2)))
                .andExpect(status().isOk())
                .andExpect(view().name("asistencia/registrar"))
                .andExpect(model().attribute("departamento", n1));

        verify(registroDiarioService).prepararRegistroDiario(ID_N1, HOY);
        verify(registroDiarioService, never()).prepararRegistroDiario(eq(ID_N2), any());
    }

    @Test
    void actualizarGet_adminAppAbreSuPropioDepartamento() throws Exception {
        mockMvc.perform(get("/asistencia/actualizar").with(user(actor(APP, ID_N1)))
                        .param("idDepartamento", String.valueOf(ID_N2)))
                .andExpect(status().isOk())
                .andExpect(view().name("asistencia/actualizar"))
                .andExpect(model().attribute("departamento", n1));

        verify(registroDiarioService).obtenerFechaUltimoRegistro(ID_N1);
        verify(registroDiarioService, never()).obtenerFechaUltimoRegistro(ID_N2);
    }

    @Test
    void imprimir_adminAppAbreSuPropioDepartamento() throws Exception {
        mockMvc.perform(get("/asistencia/imprimir").with(user(actor(APP, ID_N1)))
                        .param("fecha", HOY.toString())
                        .param("idDepartamento", String.valueOf(ID_N2)))
                .andExpect(status().isOk())
                .andExpect(view().name("asistencia/imprimir"))
                .andExpect(model().attribute("departamento", n1));

        verify(registroDiarioService).existeRegistroPorDepartamentoYFecha(ID_N1, HOY);
        verify(registroDiarioService, never()).existeRegistroPorDepartamentoYFecha(eq(ID_N2), any());
    }

    @Test
    void guardarBloque_adminAppGuardaEnSuPropioDepartamento() throws Exception {
        mockMvc.perform(post("/asistencia/guardar-bloque").with(csrf()).with(user(actor(APP, ID_N1)))
                        .param("fechaRegistro", HOY.toString())
                        .param("idDepartamento", String.valueOf(ID_N2)))
                .andExpect(redirectedUrl("/asistencia/imprimir"))
                .andExpect(flash().attributeExists("success"));

        verify(registroDiarioService).guardarRegistrosEnBloque(eq(ID_N1), eq(HOY), any(), anyString());
        verify(registroDiarioService, never()).guardarRegistrosEnBloque(eq(ID_N2), any(), any(), any());
    }

    @Test
    void guardarBloque_adminAppSigueLasReglasDeAdminDpto() throws Exception {
        // Como ADMIN_DPTO (y a diferencia de ADMIN_SYS), no puede saltarse un día pendiente
        when(registroDiarioService.puedeRegistrarAsistencia(ID_N1, HOY)).thenReturn(false);
        when(registroDiarioService.obtenerDiaHabilAnterior(HOY)).thenReturn(AYER);

        mockMvc.perform(post("/asistencia/guardar-bloque").with(csrf()).with(user(actor(APP, ID_N1)))
                        .param("fechaRegistro", HOY.toString()))
                .andExpect(redirectedUrl("/asistencia/registrar?fecha=" + AYER));

        verify(registroDiarioService, never()).guardarRegistrosEnBloque(any(), any(), any(), any());
    }

    @Test
    void actualizarPost_adminAppActualizaSuPropioDepartamento() throws Exception {
        when(registroDiarioService.obtenerFechaUltimoRegistro(ID_N1)).thenReturn(HOY);
        when(registroDiarioService.obtenerFechaUltimoRegistro(ID_N2)).thenReturn(HOY);

        mockMvc.perform(post("/asistencia/actualizar").with(csrf()).with(user(actor(APP, ID_N1)))
                        .param("fechaRegistro", HOY.toString())
                        .param("idDepartamento", String.valueOf(ID_N2)))
                .andExpect(redirectedUrl("/asistencia/imprimir"));

        verify(registroDiarioService).actualizarRegistro(eq(ID_N1), eq(HOY), any());
        verify(registroDiarioService, never()).actualizarRegistro(eq(ID_N2), any(), any());
        verify(registroDiarioService, never()).obtenerFechaUltimoRegistro(ID_N2);
    }

    @ParameterizedTest(name = "ADMIN_APP pide el departamento {0}: solo se toca el suyo")
    @ValueSource(ints = {ID_N2, ID_S1, ID_DPTO_INEXISTENTE})
    void eliminarUltimo_adminAppQuedaForzadoASuDepartamento(int idPedido) throws Exception {
        when(registroDiarioService.obtenerFechaUltimoRegistro(ID_N1)).thenReturn(HOY.plusDays(1));

        mockMvc.perform(eliminarUltimo(APP, ID_N1, idPedido))
                .andExpect(redirectedUrl("/asistencia/actualizar"))
                .andExpect(flash().attributeExists("success"));

        verify(registroDiarioService).eliminarUltimoRegistro(ID_N1);
        verify(registroDiarioService, never()).eliminarUltimoRegistro(idPedido);
        verify(registroDiarioService, never()).obtenerFechaUltimoRegistro(idPedido);
    }

    @Test
    void eliminarUltimo_adminAppNoBorraUnRegistroDeHoyNiAnterior() throws Exception {
        // Misma regla que ADMIN_DPTO: solo un registro adelantado
        when(registroDiarioService.obtenerFechaUltimoRegistro(ID_N1)).thenReturn(HOY);

        mockMvc.perform(eliminarUltimo(APP, ID_N1, ID_N2))
                .andExpect(redirectedUrl("/asistencia/actualizar"))
                .andExpect(flash().attributeExists("error"));

        verify(registroDiarioService, never()).eliminarUltimoRegistro(any());
        verify(registroDiarioService, never()).obtenerFechaUltimoRegistro(ID_N2);
    }

    @ParameterizedTest(name = "{0}: ADMIN_APP con departamento propio inexistente da 403")
    @ValueSource(strings = {"/asistencia/registrar", "/asistencia/imprimir", "/asistencia/actualizar"})
    void vistasDelDepartamento_adminAppConDepartamentoInexistente_403(String ruta) throws Exception {
        mockMvc.perform(get(ruta).with(user(actor(APP, ID_DPTO_INEXISTENTE))))
                .andExpect(es403());
    }

    // =============================================
    // Sin sesión: se va al login
    // =============================================

    @ParameterizedTest(name = "GET {0} sin sesión va al login")
    @ValueSource(strings = {"/asistencia/registrar", "/asistencia/imprimir", "/asistencia/actualizar"})
    void vistasDelDepartamento_sinSesion_vaAlLogin(String ruta) throws Exception {
        mockMvc.perform(get(ruta))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login"));

        verify(registroDiarioService, never()).prepararRegistroDiario(any(), any());
    }

    @ParameterizedTest(name = "POST {0} sin sesión va al login")
    @ValueSource(strings = {"/asistencia/guardar-bloque", "/asistencia/actualizar", "/asistencia/eliminar-ultimo"})
    void postsDelDepartamento_sinSesion_vaAlLogin(String ruta) throws Exception {
        mockMvc.perform(post(ruta).with(csrf())
                        .param("fechaRegistro", HOY.toString())
                        .param("idDepartamento", String.valueOf(ID_N1)))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login"));

        verify(registroDiarioService, never()).guardarRegistrosEnBloque(any(), any(), any(), any());
        verify(registroDiarioService, never()).actualizarRegistro(any(), any(), any());
        verify(registroDiarioService, never()).eliminarUltimoRegistro(any());
    }

    // =============================================
    // Auxiliares
    // =============================================

    private static ResultMatcher es403() {
        return r -> {
            assertThat(r.getResponse().getStatus()).isEqualTo(403);
            assertThat(r.getResponse().getHeader("Location")).isNull();
            assertThat(r.getFlashMap() == null || r.getFlashMap().isEmpty()).isTrue();
        };
    }

    private MockHttpServletRequestBuilder adminEliminar(String rol, int idDeptoActor, int idDepartamento, LocalDate fecha) {
        return post("/asistencia/admin/eliminar").with(csrf()).with(user(actor(rol, idDeptoActor)))
                .param("idDepartamento", String.valueOf(idDepartamento))
                .param("fecha", fecha.toString());
    }

    private MockHttpServletRequestBuilder eliminarUltimo(String rol, int idDeptoActor, int idDepartamento) {
        return post("/asistencia/eliminar-ultimo").with(csrf()).with(user(actor(rol, idDeptoActor)))
                .param("idDepartamento", String.valueOf(idDepartamento));
    }

    private MockHttpServletRequestBuilder vista(String rol, int idDeptoActor, int idDepartamento) {
        return get("/asistencia/consolidado/departamento/" + idDepartamento + "/vista")
                .with(user(actor(rol, idDeptoActor)))
                .param("fecha", HOY.toString());
    }

    private static Departamento departamento(int id, String nombre, Empresa empresa) {
        Departamento d = new Departamento();
        d.setIdDepartamento(id);
        d.setDescripcionCorta(nombre);
        d.setEmpresa(empresa);
        d.setEnabled(true);
        return d;
    }

    /** Usuario autenticado del departamento dado (puede no existir). */
    private static CustomUserDetails actor(String codigoRol, int idDepartamento) {
        Departamento dpto = new Departamento();
        dpto.setIdDepartamento(idDepartamento);
        Personal p = new Personal();
        p.setIdPersonal(1);
        p.setDepartamento(dpto);

        Usuario usuario = new Usuario();
        usuario.setIdUsuario(1);
        usuario.setCodigo("300000001");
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
