package lat.jbluesoft.erpadmin.iam.controller;

import lat.jbluesoft.erpadmin.core.config.SecurityConfig;
import lat.jbluesoft.erpadmin.core.security.AlcanceSucursal;
import lat.jbluesoft.erpadmin.core.controller.AuthController;
import lat.jbluesoft.erpadmin.core.controller.HomeController;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetails;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetailsService;
import lat.jbluesoft.erpadmin.core.security.GeneradorPasswordTemporal;
import lat.jbluesoft.erpadmin.core.service.EtiquetaService;
import lat.jbluesoft.erpadmin.iam.model.RegistroSistema;
import lat.jbluesoft.erpadmin.iam.model.Rol;
import lat.jbluesoft.erpadmin.iam.model.Usuario;
import lat.jbluesoft.erpadmin.iam.repository.RolRepository;
import lat.jbluesoft.erpadmin.iam.service.UsuarioService;
import lat.jbluesoft.erpadmin.rrhh.model.Departamento;
import lat.jbluesoft.erpadmin.rrhh.model.Personal;
import lat.jbluesoft.erpadmin.rrhh.service.DepartamentoService;
import lat.jbluesoft.erpadmin.rrhh.service.PersonalService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Flujo completo con la seguridad y el interceptor reales:
 * login con clave temporal → obligado a ir a mi-password → cambio de clave
 * → la sesión se cierra → login con la clave nueva → acceso normal.
 */
@WebMvcTest({UsuarioController.class, HomeController.class, AuthController.class})
@Import({SecurityConfig.class, AlcanceSucursal.class})
class CambioPasswordFlujoTest {

    private static final String CODIGO = "300000003";
    private static final String MI_PASSWORD = "/asistencia/usuarios/mi-password";
    private static final Integer ID_DEPARTAMENTO = 1;

    private final GeneradorPasswordTemporal generador = new GeneradorPasswordTemporal();
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean private UsuarioService usuarioService;
    @MockitoBean private RolRepository rolRepository;
    @MockitoBean private PersonalService personalService;
    @MockitoBean private DepartamentoService departamentoService;
    @MockitoBean private EtiquetaService etiquetaService;
    @MockitoBean private CustomUserDetailsService customUserDetailsService;

    @Test
    void loginConTemporal_cambioDeClave_cierraSesion_yLoginNuevoEntraConNormalidad() throws Exception {
        String temporal = generador.generar();
        String nueva = generador.generar();

        // Lo que leería CustomUserDetailsService de la base en cada login:
        // primero con la clave temporal y la marca activa; tras el cambio,
        // con la clave nueva y la marca apagada.
        when(customUserDetailsService.loadUserByUsername(CODIGO)).thenReturn(
                detalles(encoder.encode(temporal), true),
                detalles(encoder.encode(nueva), false));
        Departamento departamento = new Departamento();
        departamento.setIdDepartamento(ID_DEPARTAMENTO);
        departamento.setDescripcionCorta("Dpto1");
        when(departamentoService.buscarPorId(ID_DEPARTAMENTO)).thenReturn(Optional.of(departamento));

        // 1. Login con la clave temporal
        MvcResult login = mockMvc.perform(formLogin("/login").userParameter("codigo")
                        .user(CODIGO).password(temporal))
                .andExpect(authenticated())
                .andReturn();
        MockHttpSession sesion = (MockHttpSession) login.getRequest().getSession(false);
        assertThat(sesion).isNotNull();

        // 2. Cualquier pantalla redirige a mi-password; mi-password sí se muestra
        mockMvc.perform(get("/dashboard").session(sesion))
                .andExpect(redirectedUrl(MI_PASSWORD));
        mockMvc.perform(get(MI_PASSWORD).session(sesion))
                .andExpect(status().isOk())
                .andExpect(view().name("usuarios/mi-password"));

        // 3. Cambio de clave en la misma sesión: se cierra la sesión
        mockMvc.perform(post(MI_PASSWORD).session(sesion).with(csrf())
                        .param("passwordActual", temporal)
                        .param("nuevaPassword", nueva)
                        .param("confirmarPassword", nueva))
                .andExpect(redirectedUrl("/login?passwordCambiada=true"));
        verify(usuarioService).cambiarPassword(1, temporal, nueva);
        assertThat(sesion.isInvalid()).isTrue();

        // 4. La sesión anterior ya no da acceso
        mockMvc.perform(get("/dashboard").session(sesion))
                .andExpect(redirectedUrl("/login"));

        // 5. Login nuevo con la clave nueva
        MvcResult segundoLogin = mockMvc.perform(formLogin("/login").userParameter("codigo")
                        .user(CODIGO).password(nueva))
                .andExpect(authenticated())
                .andReturn();
        MockHttpSession sesionNueva = (MockHttpSession) segundoLogin.getRequest().getSession(false);
        assertThat(sesionNueva).isNotNull();

        // 6. Acceso normal, sin bucle hacia mi-password
        mockMvc.perform(get("/dashboard").session(sesionNueva))
                .andExpect(status().isOk())
                .andExpect(view().name("dashboard/index"));
    }

    @Test
    void cambioDeClave_sinTokenCsrf_devuelve403YNoCambiaNada() throws Exception {
        String temporal = generador.generar();
        String nueva = generador.generar();
        when(customUserDetailsService.loadUserByUsername(CODIGO))
                .thenReturn(detalles(encoder.encode(temporal), true));

        MvcResult login = mockMvc.perform(formLogin("/login").userParameter("codigo")
                        .user(CODIGO).password(temporal))
                .andExpect(authenticated())
                .andReturn();
        MockHttpSession sesion = (MockHttpSession) login.getRequest().getSession(false);

        mockMvc.perform(post(MI_PASSWORD).session(sesion)
                        .param("passwordActual", temporal)
                        .param("nuevaPassword", nueva)
                        .param("confirmarPassword", nueva))
                .andExpect(status().isForbidden());

        verify(usuarioService, never()).cambiarPassword(anyInt(), anyString(), anyString());
        assertThat(sesion.isInvalid()).isFalse();
    }

    private static CustomUserDetails detalles(String hash, boolean debeCambiar) {
        Departamento departamento = new Departamento();
        departamento.setIdDepartamento(ID_DEPARTAMENTO);
        Personal personal = new Personal();
        personal.setCodigo(CODIGO);
        personal.setDepartamento(departamento);

        Usuario usuario = new Usuario();
        usuario.setIdUsuario(1);
        usuario.setCodigo(CODIGO);
        usuario.setPasswordHash(hash);
        usuario.setEnabled(true);
        usuario.setDebeCambiarPassword(debeCambiar);
        usuario.setPersonal(personal);

        Rol rol = new Rol();
        rol.setCodigo("ADMIN_DPTO");
        RegistroSistema registro = new RegistroSistema();
        registro.setRol(rol);
        return new CustomUserDetails(usuario, List.of(registro));
    }
}
