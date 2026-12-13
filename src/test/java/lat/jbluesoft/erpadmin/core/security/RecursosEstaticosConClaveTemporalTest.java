package lat.jbluesoft.erpadmin.core.security;

import lat.jbluesoft.erpadmin.core.config.SecurityConfig;
import lat.jbluesoft.erpadmin.core.controller.HomeController;
import lat.jbluesoft.erpadmin.core.service.EtiquetaService;
import lat.jbluesoft.erpadmin.iam.model.RegistroSistema;
import lat.jbluesoft.erpadmin.iam.model.Rol;
import lat.jbluesoft.erpadmin.iam.model.Usuario;
import lat.jbluesoft.erpadmin.rrhh.service.DepartamentoService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Con la configuración real (WebMvcConfig + SecurityConfig + interceptor):
 * un usuario con contraseña temporal recibe los recursos estáticos que usa
 * mi-password (CSS, JS, imágenes, iconos y fuentes), pero cualquier ruta de
 * la aplicación lo sigue llevando a mi-password.
 */
@WebMvcTest(HomeController.class)
@Import(SecurityConfig.class)
class RecursosEstaticosConClaveTemporalTest {

    private static final String MI_PASSWORD = "/asistencia/usuarios/mi-password";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean private DepartamentoService departamentoService;
    @MockitoBean private EtiquetaService etiquetaService;
    @MockitoBean private CustomUserDetailsService customUserDetailsService;

    /** Archivos reales de src/main/resources/static que carga mi-password. */
    @ParameterizedTest
    @ValueSource(strings = {
            "/fonts/bootstrap-icons.woff2",
            "/fonts/bootstrap-icons.woff",
            "/fonts/jb/inter-latin-400-normal.woff2",
            "/fonts/jb/space-grotesk-latin-600-normal.woff2",
            "/css/bootstrap-icons.min.css",
            "/css/jb-tokens.css",
            "/js/layout.js",
            "/img/logo-icon.svg"})
    void recursoEstatico_conClaveTemporal_seSirveSinRedirigir(String ruta) throws Exception {
        mockMvc.perform(get(ruta).with(user(conClaveTemporal())))
                .andExpect(status().isOk());
    }

    /** Las rutas de la aplicación siguen bloqueadas hasta cambiar la clave. */
    @ParameterizedTest
    @ValueSource(strings = {"/dashboard", "/asistencia/usuarios", "/personal/listar", "/fontsx/algo"})
    void rutaDeLaAplicacion_conClaveTemporal_redirigeAMiPassword(String ruta) throws Exception {
        mockMvc.perform(get(ruta).with(user(conClaveTemporal())))
                .andExpect(redirectedUrl(MI_PASSWORD));
    }

    private static CustomUserDetails conClaveTemporal() {
        Usuario usuario = new Usuario();
        usuario.setCodigo("300000003");
        usuario.setDebeCambiarPassword(true);
        Rol rol = new Rol();
        rol.setCodigo("ADMIN_SYS");
        RegistroSistema registro = new RegistroSistema();
        registro.setRol(rol);
        return new CustomUserDetails(usuario, List.of(registro));
    }
}
