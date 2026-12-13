package lat.jbluesoft.erpadmin.iam.controller;

import lat.jbluesoft.erpadmin.core.config.SecurityConfig;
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
import lat.jbluesoft.erpadmin.rrhh.service.DepartamentoService;
import lat.jbluesoft.erpadmin.rrhh.service.PersonalService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.util.HtmlUtils;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Alta y reinicio de contraseña: la clave temporal se muestra una sola vez
 * en la respuesta (sin redirigir, sin caché, sin logs) y todos los POST
 * exigen el token CSRF.
 */
@WebMvcTest(UsuarioController.class)
@Import(SecurityConfig.class)
@ExtendWith(OutputCaptureExtension.class)
class UsuarioControllerTest {

    private static final String CODIGO_ADMIN = "300000001";
    private static final String CODIGO_NUEVO = "300000009";
    private static final Integer ID_USUARIO = 9;
    private static final Integer ID_ROL_DPTO = 3;

    private final GeneradorPasswordTemporal generador = new GeneradorPasswordTemporal();

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean private UsuarioService usuarioService;
    @MockitoBean private RolRepository rolRepository;
    @MockitoBean private PersonalService personalService;
    @MockitoBean private DepartamentoService departamentoService;
    @MockitoBean private EtiquetaService etiquetaService;
    @MockitoBean private CustomUserDetailsService customUserDetailsService;

    // ---------- Alta ----------

    @Test
    void crear_conAdminSys_muestraLaClaveUnaVezSinRedirigirNiCachear(CapturedOutput salida) throws Exception {
        String clave = generador.generar();
        when(usuarioService.crear(eq(CODIGO_NUEVO), isNull(), eq(ID_ROL_DPTO), eq(CODIGO_ADMIN)))
                .thenReturn(new CredencialTemporal(usuario(ID_USUARIO, CODIGO_NUEVO), clave));

        mockMvc.perform(post("/asistencia/usuarios/crear").with(csrf())
                        .with(user(actor("ADMIN_SYS")))
                        .param("codigo", CODIGO_NUEVO)
                        .param("idRol", String.valueOf(ID_ROL_DPTO)))
                .andExpect(status().isOk())
                .andExpect(view().name("usuarios/password-temporal"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(model().attribute("passwordTemporal", clave))
                .andExpect(model().attribute("codigoUsuario", CODIGO_NUEVO))
                .andExpect(flash().attributeCount(0))
                .andExpect(content().string(containsString(HtmlUtils.htmlEscape(clave))))
                .andExpect(content().string(containsString("no se volverá a mostrar")));

        assertThat(salida.getAll()).doesNotContain(clave);
    }

    @Test
    void crear_conAdminAppYRolNoPermitido_rechazaSinCrear() throws Exception {
        Rol rolSys = new Rol(1, "ADMIN_SYS", "Administrador del Sistema");
        when(rolRepository.findById(1)).thenReturn(Optional.of(rolSys));

        mockMvc.perform(post("/asistencia/usuarios/crear").with(csrf())
                        .with(user(actor("ADMIN_APP")))
                        .param("codigo", CODIGO_NUEVO)
                        .param("idRol", "1"))
                .andExpect(redirectedUrl("/asistencia/usuarios/crear"))
                .andExpect(flash().attributeExists("error"));

        verify(usuarioService, never()).crear(anyString(), any(), anyInt(), anyString());
    }

    @Test
    void mostrarCrear_anunciaClaveTemporalYLlevaTokenCsrf() throws Exception {
        when(rolRepository.findAll()).thenReturn(List.of(new Rol(ID_ROL_DPTO, "ADMIN_DPTO", "Administrador de Departamento")));

        mockMvc.perform(get("/asistencia/usuarios/crear").with(user(actor("ADMIN_SYS"))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("contraseña temporal aleatoria")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
    }

    // ---------- Reinicio ----------

    @Test
    void resetear_conAdminSys_muestraLaClaveUnaVezSinRedirigirNiCachear(CapturedOutput salida) throws Exception {
        String clave = generador.generar();
        Usuario objetivo = usuario(ID_USUARIO, CODIGO_NUEVO);
        when(usuarioService.buscarPorId(ID_USUARIO)).thenReturn(Optional.of(objetivo));
        when(usuarioService.resetearPassword(ID_USUARIO)).thenReturn(new CredencialTemporal(objetivo, clave));

        mockMvc.perform(post("/asistencia/usuarios/resetear-password/{id}", ID_USUARIO).with(csrf())
                        .with(user(actor("ADMIN_SYS"))))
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
        Usuario objetivo = usuario(ID_USUARIO, CODIGO_NUEVO);
        when(usuarioService.buscarPorId(ID_USUARIO)).thenReturn(Optional.of(objetivo));
        when(usuarioService.resetearPassword(ID_USUARIO)).thenReturn(new CredencialTemporal(objetivo, clave));

        mockMvc.perform(post("/asistencia/usuarios/resetear-password/{id}", ID_USUARIO).with(csrf())
                        .with(user(actor("ADMIN_SYS")))
                        .param("nuevaPassword", enviada)
                        .param("confirmarPassword", enviada))
                .andExpect(status().isOk())
                .andExpect(model().attribute("passwordTemporal", clave))
                .andExpect(content().string(not(containsString(HtmlUtils.htmlEscape(enviada)))));

        verify(usuarioService).resetearPassword(ID_USUARIO);
    }

    @Test
    void mostrarResetear_sinCamposDeClaveYConTokenCsrf() throws Exception {
        when(usuarioService.buscarPorId(ID_USUARIO)).thenReturn(Optional.of(usuario(ID_USUARIO, CODIGO_NUEVO)));

        mockMvc.perform(get("/asistencia/usuarios/resetear-password/{id}", ID_USUARIO)
                        .with(user(actor("ADMIN_SYS"))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"_csrf\"")))
                .andExpect(content().string(not(containsString("name=\"nuevaPassword\""))))
                .andExpect(content().string(containsString("Generar contraseña temporal")));
    }

    // ---------- Cambio de la propia contraseña ----------

    @Test
    void mostrarMiPassword_conClaveTemporal_muestraAvisoYTokenCsrf() throws Exception {
        CustomUserDetails conTemporal = actor("ADMIN_DPTO");
        conTemporal.getUsuario().setDebeCambiarPassword(true);

        mockMvc.perform(get("/asistencia/usuarios/mi-password").with(user(conTemporal)))
                .andExpect(status().isOk())
                .andExpect(model().attribute("debeCambiar", true))
                .andExpect(content().string(containsString("Tienes una contraseña temporal")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
    }

    // ---------- CSRF: sin token, 403 y el servicio no se llama ----------

    @Test
    void crear_sinTokenCsrf_devuelve403() throws Exception {
        mockMvc.perform(post("/asistencia/usuarios/crear")
                        .with(user(actor("ADMIN_SYS")))
                        .param("codigo", CODIGO_NUEVO)
                        .param("idRol", String.valueOf(ID_ROL_DPTO)))
                .andExpect(status().isForbidden());

        verify(usuarioService, never()).crear(anyString(), any(), anyInt(), anyString());
    }

    @Test
    void resetear_sinTokenCsrf_devuelve403() throws Exception {
        mockMvc.perform(post("/asistencia/usuarios/resetear-password/{id}", ID_USUARIO)
                        .with(user(actor("ADMIN_SYS"))))
                .andExpect(status().isForbidden());

        verify(usuarioService, never()).resetearPassword(anyInt());
    }

    @Test
    void miPassword_sinTokenCsrf_devuelve403() throws Exception {
        String nueva = generador.generar();

        mockMvc.perform(post("/asistencia/usuarios/mi-password")
                        .with(user(actor("ADMIN_DPTO")))
                        .param("passwordActual", generador.generar())
                        .param("nuevaPassword", nueva)
                        .param("confirmarPassword", nueva))
                .andExpect(status().isForbidden());

        verify(usuarioService, never()).cambiarPassword(anyInt(), anyString(), anyString());
    }

    // ---------- Auxiliares ----------

    private static Usuario usuario(Integer id, String codigo) {
        Usuario usuario = new Usuario();
        usuario.setIdUsuario(id);
        usuario.setCodigo(codigo);
        usuario.setDebeCambiarPassword(true);
        return usuario;
    }

    /** Usuario autenticado sin contraseña temporal (el interceptor lo deja pasar). */
    private static CustomUserDetails actor(String codigoRol) {
        Usuario usuario = usuario(1, CODIGO_ADMIN);
        usuario.setDebeCambiarPassword(false);
        Rol rol = new Rol();
        rol.setCodigo(codigoRol);
        RegistroSistema registro = new RegistroSistema();
        registro.setRol(rol);
        return new CustomUserDetails(usuario, List.of(registro));
    }
}
