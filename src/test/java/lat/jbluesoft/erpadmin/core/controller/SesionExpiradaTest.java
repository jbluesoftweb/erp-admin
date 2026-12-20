package lat.jbluesoft.erpadmin.core.controller;

import lat.jbluesoft.erpadmin.core.config.SecurityConfig;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetails;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetailsService;
import lat.jbluesoft.erpadmin.core.security.SesionesUsuario;
import lat.jbluesoft.erpadmin.core.service.EtiquetaService;
import lat.jbluesoft.erpadmin.iam.model.Usuario;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

/**
 * Un usuario cuya sesión se expiró (por un cambio de rol, departamento o
 * estado) es enviado a /login?expired=true en su siguiente petición.
 */
@WebMvcTest(AuthController.class)
@Import({SecurityConfig.class, SesionesUsuario.class})
class SesionExpiradaTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SessionRegistry sessionRegistry;

    @Autowired
    private SesionesUsuario sesionesUsuario;

    @MockitoBean
    private EtiquetaService etiquetaService;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @Test
    void sesionExpirada_redirigeALoginConAviso() throws Exception {
        MockHttpSession sesion = sesionAutenticada("300000001");
        sesionesUsuario.cerrarSesiones("300000001");

        mockMvc.perform(get("/dashboard").session(sesion))
                .andExpect(redirectedUrl("/login?expired=true"));

        assertThat(sesion.isInvalid()).as("la sesión expirada se invalida").isTrue();
    }

    @Test
    void sesionDeOtroUsuario_noSeRedirigeALoginExpired() throws Exception {
        MockHttpSession sesion = sesionAutenticada("300000002");
        sesionesUsuario.cerrarSesiones("300000001");

        String destino = mockMvc.perform(get("/dashboard").session(sesion))
                .andReturn().getResponse().getRedirectedUrl();

        assertThat(destino).isNull();
        assertThat(sesion.isInvalid()).isFalse();
    }

    private MockHttpSession sesionAutenticada(String codigo) {
        Usuario usuario = new Usuario();
        usuario.setCodigo(codigo);
        usuario.setEnabled(true);
        usuario.setDebeCambiarPassword(false);
        CustomUserDetails principal = new CustomUserDetails(usuario, List.of());

        MockHttpSession sesion = new MockHttpSession();
        sesion.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(UsernamePasswordAuthenticationToken.authenticated(
                        principal, null, principal.getAuthorities())));
        sessionRegistry.registerNewSession(sesion.getId(), principal);
        return sesion;
    }
}
