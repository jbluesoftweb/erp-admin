package lat.jbluesoft.erpadmin.asistencia.controller;

import lat.jbluesoft.erpadmin.asistencia.dto.AlmuerzoDTO;
import lat.jbluesoft.erpadmin.asistencia.service.AlmuerzoService;
import lat.jbluesoft.erpadmin.core.config.PaginaErrorResolver;
import lat.jbluesoft.erpadmin.core.config.SecurityConfig;
import lat.jbluesoft.erpadmin.core.security.AlcanceSucursal;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetails;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetailsService;
import lat.jbluesoft.erpadmin.core.service.EtiquetaService;
import lat.jbluesoft.erpadmin.core.util.MensajesError;
import lat.jbluesoft.erpadmin.iam.model.RegistroSistema;
import lat.jbluesoft.erpadmin.iam.model.Rol;
import lat.jbluesoft.erpadmin.iam.model.Usuario;
import lat.jbluesoft.erpadmin.rrhh.model.Departamento;
import lat.jbluesoft.erpadmin.rrhh.model.Empresa;
import lat.jbluesoft.erpadmin.rrhh.model.Personal;
import lat.jbluesoft.erpadmin.rrhh.service.DepartamentoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Almuerzo: el departamento sale del contexto de quien actúa
 * (AlcanceSucursal real sobre un DepartamentoService simulado), y ante un
 * error inesperado se muestra un mensaje genérico sin el detalle técnico.
 *
 * Las rutas no reciben un departamento: quien es de otra sucursal solo ve el
 * suyo aunque mande otro idDepartamento, y quien actúa con un departamento
 * inexistente o en SIN_EMPRESA recibe 403.
 */
@WebMvcTest(AlmuerzoController.class)
@Import({SecurityConfig.class, AlcanceSucursal.class, PaginaErrorResolver.class})
class AlmuerzoControllerTest {

    private static final int ID_N1 = 11;
    private static final int ID_N2 = 12;
    private static final int ID_S1 = 21;
    private static final int ID_SIN_DPTO = 31;
    private static final int ID_DPTO_INEXISTENTE = 99;

    private static final LocalDate HOY = LocalDate.now();

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AlmuerzoService almuerzoService;

    @MockitoBean
    private DepartamentoService departamentoService;

    @MockitoBean
    private EtiquetaService etiquetaService;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    private final Empresa norte = new Empresa(1, "NORTE", "Sucursal Norte");
    private final Departamento n1 = departamento(ID_N1, "N1", norte);
    private final Departamento n2 = departamento(ID_N2, "N2", norte);
    private final Departamento s1 = departamento(ID_S1, "S1", new Empresa(2, "SUR", "Sucursal Sur"));
    private final Departamento sinDpto = departamento(ID_SIN_DPTO, "SIN_DPTO",
            new Empresa(3, Empresa.SIN_EMPRESA, "Sin empresa"));

    @BeforeEach
    void preparar() {
        for (Departamento d : List.of(n1, n2, s1, sinDpto)) {
            when(departamentoService.buscarPorId(d.getIdDepartamento())).thenReturn(Optional.of(d));
        }
        when(departamentoService.buscarPorId(ID_DPTO_INEXISTENTE)).thenReturn(Optional.empty());
        when(almuerzoService.obtenerAlmuerzoPorDepartamento(any(), anyInt())).thenReturn(new AlmuerzoDTO());
    }

    @Test
    void mostrarAlmuerzo_conErrorInesperado_noMuestraDetalleTecnico() throws Exception {
        when(almuerzoService.obtenerAlmuerzoPorDepartamento(any(), any()))
                .thenThrow(new RuntimeException("detalle técnico secreto: tabla iam.usuario"));

        mockMvc.perform(get("/almuerzo").with(user(actor("ADMIN_DPTO", ID_N1))))
                .andExpect(view().name("error"))
                .andExpect(model().attribute("error", allOf(
                        containsString(MensajesError.GENERICO),
                        not(containsString("detalle técnico secreto")))));
    }

    @ParameterizedTest(name = "{0}: mismo departamento")
    @ValueSource(strings = {"/almuerzo", "/almuerzo/imprimir"})
    void almuerzo_mismoDepartamento_ok(String ruta) throws Exception {
        mockMvc.perform(get(ruta).with(user(actor("ADMIN_DPTO", ID_N1))).param("fecha", HOY.toString()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("departamento", n1));

        verify(almuerzoService).obtenerAlmuerzoPorDepartamento(HOY, ID_N1);
    }

    @ParameterizedTest(name = "{0}: otra sucursal solo ve la suya")
    @ValueSource(strings = {"/almuerzo", "/almuerzo/imprimir"})
    void almuerzo_adminDeOtraSucursalSoloVeSuDepartamento(String ruta) throws Exception {
        mockMvc.perform(get(ruta).with(user(actor("ADMIN_SYS", ID_S1)))
                        .param("fecha", HOY.toString())
                        .param("idDepartamento", String.valueOf(ID_N1)))
                .andExpect(status().isOk())
                .andExpect(model().attribute("departamento", s1));

        verify(almuerzoService).obtenerAlmuerzoPorDepartamento(HOY, ID_S1);
        verify(almuerzoService, never()).obtenerAlmuerzoPorDepartamento(any(), eq(ID_N1));
    }

    @ParameterizedTest(name = "{0}: departamento de quien actúa inexistente da 403")
    @ValueSource(strings = {"/almuerzo", "/almuerzo/imprimir"})
    void almuerzo_departamentoInexistente_403(String ruta) throws Exception {
        var resultado = mockMvc.perform(get(ruta).with(user(actor("ADMIN_DPTO", ID_DPTO_INEXISTENTE)))
                        .param("fecha", HOY.toString()))
                .andExpect(status().isForbidden())
                .andReturn();

        assertThat(resultado.getResponse().getHeader("Location")).isNull();
        verify(almuerzoService, never()).obtenerAlmuerzoPorDepartamento(any(), any());
    }

    @ParameterizedTest(name = "{0}: quien actúa en SIN_EMPRESA da 403")
    @ValueSource(strings = {"/almuerzo", "/almuerzo/imprimir"})
    void almuerzo_quienActuaEnSinEmpresa_403(String ruta) throws Exception {
        mockMvc.perform(get(ruta).with(user(actor("ADMIN_DPTO", ID_SIN_DPTO))).param("fecha", HOY.toString()))
                .andExpect(status().isForbidden());

        verify(almuerzoService, never()).obtenerAlmuerzoPorDepartamento(any(), any());
    }

    @ParameterizedTest(name = "{0}: ADMIN_APP entra sobre su propio departamento")
    @ValueSource(strings = {"/almuerzo", "/almuerzo/imprimir"})
    void almuerzo_adminAppEntraSobreSuPropioDepartamento(String ruta) throws Exception {
        mockMvc.perform(get(ruta).with(user(actor("ADMIN_APP", ID_N1)))
                        .param("fecha", HOY.toString())
                        .param("idDepartamento", String.valueOf(ID_N2)))
                .andExpect(status().isOk())
                .andExpect(model().attribute("departamento", n1));

        verify(almuerzoService).obtenerAlmuerzoPorDepartamento(HOY, ID_N1);
        verify(almuerzoService, never()).obtenerAlmuerzoPorDepartamento(any(), eq(ID_N2));
    }

    @ParameterizedTest(name = "{0}: ADMIN_APP con departamento propio inexistente da 403")
    @ValueSource(strings = {"/almuerzo", "/almuerzo/imprimir"})
    void almuerzo_adminAppConDepartamentoInexistente_403(String ruta) throws Exception {
        mockMvc.perform(get(ruta).with(user(actor("ADMIN_APP", ID_DPTO_INEXISTENTE)))
                        .param("fecha", HOY.toString()))
                .andExpect(status().isForbidden());

        verify(almuerzoService, never()).obtenerAlmuerzoPorDepartamento(any(), any());
    }

    @ParameterizedTest(name = "{0}: sin sesión va al login")
    @ValueSource(strings = {"/almuerzo", "/almuerzo/imprimir"})
    void almuerzo_sinSesion_vaAlLogin(String ruta) throws Exception {
        mockMvc.perform(get(ruta).param("fecha", HOY.toString()))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login"));

        verify(almuerzoService, never()).obtenerAlmuerzoPorDepartamento(any(), any());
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
