package lat.jbluesoft.erpadmin.iam.service.impl;

import lat.jbluesoft.erpadmin.core.security.CustomUserDetails;
import lat.jbluesoft.erpadmin.core.security.GeneradorPasswordTemporal;
import lat.jbluesoft.erpadmin.core.security.SesionesUsuario;
import lat.jbluesoft.erpadmin.core.security.TransaccionDePrueba;
import lat.jbluesoft.erpadmin.iam.model.Rol;
import lat.jbluesoft.erpadmin.iam.model.Sistema;
import lat.jbluesoft.erpadmin.iam.model.Usuario;
import lat.jbluesoft.erpadmin.iam.repository.RegistroSistemaRepository;
import lat.jbluesoft.erpadmin.iam.repository.RolRepository;
import lat.jbluesoft.erpadmin.iam.repository.SistemaRepository;
import lat.jbluesoft.erpadmin.iam.repository.UsuarioRepository;
import lat.jbluesoft.erpadmin.iam.service.CredencialTemporal;
import lat.jbluesoft.erpadmin.rrhh.model.Personal;
import lat.jbluesoft.erpadmin.rrhh.repository.PersonalRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Alta, reinicio y cambio de contraseña: solo se guarda el hash, la clave
 * temporal es distinta cada vez, la marca debe_cambiar_password se activa y
 * se apaga cuando corresponde, y la clave nunca aparece en los logs.
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class UsuarioServiceImplTest {

    private static final String CODIGO = "300000009";
    private static final Integer ID_USUARIO = 9;
    private static final Integer ID_ROL = 3;

    @Mock private UsuarioRepository usuarioRepository;
    @Mock private PersonalRepository personalRepository;
    @Mock private RegistroSistemaRepository registroSistemaRepository;
    @Mock private RolRepository rolRepository;
    @Mock private SistemaRepository sistemaRepository;

    /** BCrypt real (coste bajo para que la prueba sea rápida). */
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);
    private final GeneradorPasswordTemporal generador = new GeneradorPasswordTemporal();

    /** Registro de sesiones real: se comprueba qué sesiones quedan expiradas. */
    private final SessionRegistryImpl sessionRegistry = new SessionRegistryImpl();

    private UsuarioServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new UsuarioServiceImpl(usuarioRepository, personalRepository,
                registroSistemaRepository, rolRepository, sistemaRepository,
                passwordEncoder, generador, new SesionesUsuario(sessionRegistry));
    }

    // ---------- Alta ----------

    @Test
    void crear_guardaSoloElHashYMarcaCambioObligatorio(CapturedOutput salida) {
        prepararAlta();

        CredencialTemporal credencial = service.crear(CODIGO, null, ID_ROL, "300000001");

        ArgumentCaptor<Usuario> guardado = ArgumentCaptor.forClass(Usuario.class);
        verify(usuarioRepository).save(guardado.capture());
        Usuario usuario = guardado.getValue();

        assertThat(credencial.password()).isNotBlank();
        assertThat(usuario.getPasswordHash()).isNotEqualTo(credencial.password());
        assertThat(passwordEncoder.matches(credencial.password(), usuario.getPasswordHash())).isTrue();
        assertThat(usuario.getDebeCambiarPassword()).isTrue();
        assertThat(credencial.usuario()).isSameAs(usuario);

        assertThat(salida.getAll()).doesNotContain(credencial.password());
        assertThat(credencial.toString()).doesNotContain(credencial.password());
        assertThat(usuario.toString()).doesNotContain(usuario.getPasswordHash());
    }

    @Test
    void crear_dosAltasGeneranClavesDistintas() {
        prepararAlta();

        String primera = service.crear(CODIGO, null, ID_ROL, "300000001").password();
        String segunda = service.crear(CODIGO, null, ID_ROL, "300000001").password();

        assertThat(primera).isNotEqualTo(segunda);
    }

    // ---------- Reinicio ----------

    @Test
    void resetearPassword_reemplazaHashYMarcaCambioObligatorio(CapturedOutput salida) {
        Usuario usuario = usuarioExistente("ClaveAnterior#1", false);
        String hashAnterior = usuario.getPasswordHash();
        when(usuarioRepository.findById(ID_USUARIO)).thenReturn(Optional.of(usuario));
        when(usuarioRepository.save(any(Usuario.class))).thenAnswer(i -> i.getArgument(0));

        CredencialTemporal credencial = service.resetearPassword(ID_USUARIO);

        assertThat(usuario.getPasswordHash()).isNotEqualTo(hashAnterior);
        assertThat(passwordEncoder.matches(credencial.password(), usuario.getPasswordHash())).isTrue();
        assertThat(passwordEncoder.matches("ClaveAnterior#1", usuario.getPasswordHash())).isFalse();
        assertThat(usuario.getDebeCambiarPassword()).isTrue();
        assertThat(salida.getAll()).doesNotContain(credencial.password());
    }

    // ---------- Cambio de la propia contraseña ----------

    @Test
    void cambiarPassword_conActualIncorrecta_rechaza() {
        String temporal = generador.generar();
        Usuario usuario = usuarioExistente(temporal, true);
        when(usuarioRepository.findById(ID_USUARIO)).thenReturn(Optional.of(usuario));

        assertThatThrownBy(() -> service.cambiarPassword(ID_USUARIO, "incorrecta", generador.generar()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("actual no es correcta");
        verify(usuarioRepository, never()).save(any());
        assertThat(usuario.getDebeCambiarPassword()).isTrue();
    }

    @Test
    void cambiarPassword_conNuevaIgualALaTemporal_rechaza() {
        String temporal = generador.generar();
        Usuario usuario = usuarioExistente(temporal, true);
        when(usuarioRepository.findById(ID_USUARIO)).thenReturn(Optional.of(usuario));

        assertThatThrownBy(() -> service.cambiarPassword(ID_USUARIO, temporal, temporal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("distinta de la actual");
        verify(usuarioRepository, never()).save(any());
        assertThat(usuario.getDebeCambiarPassword()).isTrue();
    }

    @Test
    void cambiarPassword_correcto_guardaNuevaYApagaMarca(CapturedOutput salida) {
        String temporal = generador.generar();
        String nueva = generador.generar();
        Usuario usuario = usuarioExistente(temporal, true);
        when(usuarioRepository.findById(ID_USUARIO)).thenReturn(Optional.of(usuario));

        service.cambiarPassword(ID_USUARIO, temporal, nueva);

        verify(usuarioRepository).save(usuario);
        assertThat(passwordEncoder.matches(nueva, usuario.getPasswordHash())).isTrue();
        assertThat(usuario.getDebeCambiarPassword()).isFalse();
        assertThat(salida.getAll()).doesNotContain(temporal).doesNotContain(nueva);
    }

    // ---------- Cierre de sesiones tras el cambio ----------

    @Test
    void deshabilitar_cierraLasSesionesAlConfirmar() {
        conUsuarioEnBd();
        conSesionAbierta();

        TransaccionDePrueba.confirmar(() -> {
            service.deshabilitar(ID_USUARIO, 1);
            assertThat(sesionExpirada()).as("no antes del commit").isFalse();
        });

        assertThat(sesionExpirada()).isTrue();
    }

    @Test
    void deshabilitar_siLaTransaccionFalla_noCierraLasSesiones() {
        conUsuarioEnBd();
        conSesionAbierta();

        TransaccionDePrueba.fallarDespuesDe(() -> service.deshabilitar(ID_USUARIO, 1));

        assertThat(sesionExpirada()).isFalse();
    }

    @Test
    void cambiarRol_cierraLasSesionesAlConfirmar() {
        conUsuarioEnBd();
        conSesionAbierta();
        Rol rol = new Rol();
        rol.setIdRol(ID_ROL);
        rol.setCodigo("ADMIN_APP");
        when(rolRepository.findById(ID_ROL)).thenReturn(Optional.of(rol));
        when(sistemaRepository.findByCodigo("ASISTENCIA")).thenReturn(Optional.of(new Sistema()));

        TransaccionDePrueba.confirmar(() -> service.cambiarRol(ID_USUARIO, ID_ROL, "300000001"));

        assertThat(sesionExpirada()).isTrue();
    }

    @Test
    void cambiarRol_siLaTransaccionFalla_noCierraLasSesiones() {
        conUsuarioEnBd();
        conSesionAbierta();
        Rol rol = new Rol();
        rol.setIdRol(ID_ROL);
        rol.setCodigo("ADMIN_APP");
        when(rolRepository.findById(ID_ROL)).thenReturn(Optional.of(rol));
        when(sistemaRepository.findByCodigo("ASISTENCIA")).thenReturn(Optional.of(new Sistema()));

        TransaccionDePrueba.fallarDespuesDe(() -> service.cambiarRol(ID_USUARIO, ID_ROL, "300000001"));

        assertThat(sesionExpirada()).isFalse();
    }

    @Test
    void resetearPassword_cierraLasSesionesAlConfirmar() {
        conUsuarioEnBd();
        conSesionAbierta();

        TransaccionDePrueba.confirmar(() -> service.resetearPassword(ID_USUARIO));

        assertThat(sesionExpirada()).isTrue();
    }

    @Test
    void resetearPassword_siLaTransaccionFalla_noCierraLasSesiones() {
        conUsuarioEnBd();
        conSesionAbierta();

        TransaccionDePrueba.fallarDespuesDe(() -> service.resetearPassword(ID_USUARIO));

        assertThat(sesionExpirada()).isFalse();
    }

    @Test
    void eliminarPorPersonal_cierraLasSesionesAlConfirmar() {
        conUsuarioDePersonal();
        conSesionAbierta();

        TransaccionDePrueba.confirmar(() -> service.eliminarPorPersonal(ID_PERSONAL));

        assertThat(sesionExpirada()).isTrue();
    }

    @Test
    void eliminarPorPersonal_siLaTransaccionFalla_noCierraLasSesiones() {
        conUsuarioDePersonal();
        conSesionAbierta();

        TransaccionDePrueba.fallarDespuesDe(() -> service.eliminarPorPersonal(ID_PERSONAL));

        assertThat(sesionExpirada()).isFalse();
    }

    @Test
    void cerrarSesionesDePersonal_conUsuario_cierraAlConfirmarYNoSiFalla() {
        conUsuarioDePersonal();
        conSesionAbierta();

        TransaccionDePrueba.fallarDespuesDe(() -> service.cerrarSesionesDePersonal(ID_PERSONAL));
        assertThat(sesionExpirada()).isFalse();

        TransaccionDePrueba.confirmar(() -> service.cerrarSesionesDePersonal(ID_PERSONAL));
        assertThat(sesionExpirada()).isTrue();
    }

    @Test
    void cerrarSesionesDePersonal_sinUsuario_noHaceNada() {
        when(usuarioRepository.findByPersonal_IdPersonal(ID_PERSONAL)).thenReturn(Optional.empty());
        conSesionAbierta();

        TransaccionDePrueba.confirmar(() -> service.cerrarSesionesDePersonal(ID_PERSONAL));

        assertThat(sesionExpirada()).isFalse();
    }

    @Test
    void cambiarPasswordPropia_noCierraLasSesiones() {
        String temporal = generador.generar();
        Usuario usuario = usuarioExistente(temporal, true);
        when(usuarioRepository.findById(ID_USUARIO)).thenReturn(Optional.of(usuario));
        conSesionAbierta();

        TransaccionDePrueba.confirmar(() -> service.cambiarPassword(ID_USUARIO, temporal, generador.generar()));

        assertThat(sesionExpirada()).isFalse();
    }

    // ---------- Auxiliares ----------

    private static final Integer ID_PERSONAL = 77;
    private static final String SESION = "sesion-1";

    private void conUsuarioEnBd() {
        Usuario usuario = usuarioExistente("Clave#Actual1", false);
        when(usuarioRepository.findById(ID_USUARIO)).thenReturn(Optional.of(usuario));
    }

    private void conUsuarioDePersonal() {
        Usuario usuario = usuarioExistente("Clave#Actual1", false);
        when(usuarioRepository.findByPersonal_IdPersonal(ID_PERSONAL)).thenReturn(Optional.of(usuario));
    }

    private void conSesionAbierta() {
        Usuario enSesion = new Usuario();
        enSesion.setCodigo(CODIGO);
        enSesion.setEnabled(true);
        sessionRegistry.registerNewSession(SESION, new CustomUserDetails(enSesion, List.of()));
    }

    private boolean sesionExpirada() {
        return sessionRegistry.getSessionInformation(SESION).isExpired();
    }

    private void prepararAlta() {
        Personal personal = new Personal();
        personal.setCodigo(CODIGO);
        Rol rol = new Rol();
        rol.setIdRol(ID_ROL);
        rol.setCodigo("ADMIN_DPTO");
        Sistema sistema = new Sistema();
        sistema.setCodigo("ASISTENCIA");

        when(personalRepository.findByCodigo(CODIGO)).thenReturn(Optional.of(personal));
        when(usuarioRepository.findByCodigo(CODIGO)).thenReturn(Optional.empty());
        when(rolRepository.findById(ID_ROL)).thenReturn(Optional.of(rol));
        when(sistemaRepository.findByCodigo("ASISTENCIA")).thenReturn(Optional.of(sistema));
        when(usuarioRepository.save(any(Usuario.class))).thenAnswer(i -> i.getArgument(0));
    }

    private Usuario usuarioExistente(String passwordPlano, boolean debeCambiar) {
        Usuario usuario = new Usuario();
        usuario.setIdUsuario(ID_USUARIO);
        usuario.setCodigo(CODIGO);
        usuario.setPasswordHash(passwordEncoder.encode(passwordPlano));
        usuario.setDebeCambiarPassword(debeCambiar);
        return usuario;
    }
}
