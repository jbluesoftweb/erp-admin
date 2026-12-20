package lat.jbluesoft.erpadmin.core.security;

import lat.jbluesoft.erpadmin.iam.model.Usuario;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.session.SessionRegistryImpl;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cierre de las sesiones de un usuario con un SessionRegistryImpl real.
 */
class SesionesUsuarioTest {

    private SessionRegistryImpl registry;
    private SesionesUsuario sesiones;

    @BeforeEach
    void preparar() {
        registry = new SessionRegistryImpl();
        sesiones = new SesionesUsuario(registry);
    }

    @Test
    void cerrarSesiones_expiraTodasLasDelUsuario_aunqueCadaLoginTengaSuPropioPrincipal() {
        // Dos inicios de sesión del mismo usuario: dos objetos principal distintos
        registry.registerNewSession("s1", principal("300000001"));
        registry.registerNewSession("s2", principal("300000001"));

        sesiones.cerrarSesiones("300000001");

        assertThat(registry.getSessionInformation("s1").isExpired()).isTrue();
        assertThat(registry.getSessionInformation("s2").isExpired()).isTrue();
    }

    @Test
    void cerrarSesiones_noAfectaAOtroUsuario() {
        registry.registerNewSession("s1", principal("300000001"));
        registry.registerNewSession("otro", principal("300000002"));

        sesiones.cerrarSesiones("300000001");

        assertThat(registry.getSessionInformation("s1").isExpired()).isTrue();
        assertThat(registry.getSessionInformation("otro").isExpired()).isFalse();
    }

    @Test
    void cerrarSesiones_usuarioSinSesiones_noHaceNada() {
        registry.registerNewSession("otro", principal("300000002"));

        sesiones.cerrarSesiones("300000001");
        sesiones.cerrarSesiones(null);

        assertThat(registry.getSessionInformation("otro").isExpired()).isFalse();
    }

    @Test
    void cerrarSesiones_ignoraPrincipalesQueNoSonUserDetails() {
        registry.registerNewSession("texto", "300000001");
        registry.registerNewSession("s1", principal("300000001"));

        sesiones.cerrarSesiones("300000001");

        assertThat(registry.getSessionInformation("texto").isExpired()).isFalse();
        assertThat(registry.getSessionInformation("s1").isExpired()).isTrue();
    }

    @Test
    void cerrarSesionesTrasConfirmar_esperaAlCommit() {
        registry.registerNewSession("s1", principal("300000001"));

        TransaccionDePrueba.confirmar(() -> {
            sesiones.cerrarSesionesTrasConfirmar("300000001");
            assertThat(registry.getSessionInformation("s1").isExpired()).isFalse();
        });

        assertThat(registry.getSessionInformation("s1").isExpired()).isTrue();
    }

    @Test
    void cerrarSesionesTrasConfirmar_siSeRevierte_noCierraNada() {
        registry.registerNewSession("s1", principal("300000001"));

        TransaccionDePrueba.fallarDespuesDe(() -> sesiones.cerrarSesionesTrasConfirmar("300000001"));

        assertThat(registry.getSessionInformation("s1").isExpired()).isFalse();
    }

    @Test
    void cerrarSesionesTrasConfirmar_sinTransaccion_cierraEnElActo() {
        registry.registerNewSession("s1", principal("300000001"));

        sesiones.cerrarSesionesTrasConfirmar("300000001");

        assertThat(registry.getSessionInformation("s1").isExpired()).isTrue();
    }

    static CustomUserDetails principal(String codigo) {
        Usuario usuario = new Usuario();
        usuario.setCodigo(codigo);
        usuario.setEnabled(true);
        return new CustomUserDetails(usuario, List.of());
    }
}
