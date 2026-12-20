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

import java.util.List;
import java.util.Optional;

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
