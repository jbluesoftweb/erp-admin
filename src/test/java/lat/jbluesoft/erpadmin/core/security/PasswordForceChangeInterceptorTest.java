package lat.jbluesoft.erpadmin.core.security;

import lat.jbluesoft.erpadmin.iam.model.RegistroSistema;
import lat.jbluesoft.erpadmin.iam.model.Rol;
import lat.jbluesoft.erpadmin.iam.model.Usuario;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * El interceptor decide solo por usuario.debe_cambiar_password, sin comparar
 * con ninguna contraseña.
 */
class PasswordForceChangeInterceptorTest {

    private final PasswordForceChangeInterceptor interceptor = new PasswordForceChangeInterceptor();

    @AfterEach
    void limpiarContexto() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void conMarcaActiva_redirigeAMiPassword() throws Exception {
        autenticar(true);
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean continuar = interceptor.preHandle(peticion("/dashboard"), response, null);

        assertThat(continuar).isFalse();
        assertThat(response.getRedirectedUrl()).isEqualTo(PasswordForceChangeInterceptor.RUTA_CAMBIO_PASSWORD);
    }

    @Test
    void conMarcaApagada_dejaPasar() throws Exception {
        autenticar(false);
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean continuar = interceptor.preHandle(peticion("/dashboard"), response, null);

        assertThat(continuar).isTrue();
        assertThat(response.getRedirectedUrl()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/asistencia/usuarios/mi-password", "/login", "/logout",
            "/css/common.css", "/js/layout.js", "/img/logo-icon.svg", "/webjars/x.js",
            "/fonts/bootstrap-icons.woff2", "/fonts/jb/inter-latin-400-normal.woff2"})
    void rutasPermitidas_pasanAunqueDebaCambiar(String uri) throws Exception {
        autenticar(true);
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(interceptor.preHandle(peticion(uri), response, null)).isTrue();
        assertThat(response.getRedirectedUrl()).isNull();
    }

    @Test
    void sinAutenticacion_dejaPasar() throws Exception {
        assertThat(interceptor.preHandle(peticion("/dashboard"), new MockHttpServletResponse(), null)).isTrue();
    }

    @Test
    void principalQueNoEsCustomUserDetails_dejaPasar() throws Exception {
        TestingAuthenticationToken auth = new TestingAuthenticationToken("otro", null, "ROLE_X");
        auth.setAuthenticated(true);
        SecurityContextHolder.getContext().setAuthentication(auth);

        assertThat(interceptor.preHandle(peticion("/dashboard"), new MockHttpServletResponse(), null)).isTrue();
    }

    private static MockHttpServletRequest peticion(String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        request.setRequestURI(uri);
        return request;
    }

    private static void autenticar(boolean debeCambiar) {
        Usuario usuario = new Usuario();
        usuario.setCodigo("300000001");
        usuario.setDebeCambiarPassword(debeCambiar);
        Rol rol = new Rol();
        rol.setCodigo("ADMIN_SYS");
        RegistroSistema registro = new RegistroSistema();
        registro.setRol(rol);
        CustomUserDetails principal = new CustomUserDetails(usuario, List.of(registro));
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
    }
}
