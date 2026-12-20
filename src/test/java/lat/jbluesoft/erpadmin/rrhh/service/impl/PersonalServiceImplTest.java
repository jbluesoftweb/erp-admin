package lat.jbluesoft.erpadmin.rrhh.service.impl;

import lat.jbluesoft.erpadmin.asistencia.model.RegistroDiario;
import lat.jbluesoft.erpadmin.asistencia.repository.RegistroDiarioRepository;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetails;
import lat.jbluesoft.erpadmin.core.security.GeneradorPasswordTemporal;
import lat.jbluesoft.erpadmin.core.security.SesionesUsuario;
import lat.jbluesoft.erpadmin.core.security.TransaccionDePrueba;
import lat.jbluesoft.erpadmin.iam.model.Usuario;
import lat.jbluesoft.erpadmin.iam.repository.RegistroSistemaRepository;
import lat.jbluesoft.erpadmin.iam.repository.RolRepository;
import lat.jbluesoft.erpadmin.iam.repository.SistemaRepository;
import lat.jbluesoft.erpadmin.iam.repository.UsuarioRepository;
import lat.jbluesoft.erpadmin.iam.service.UsuarioService;
import lat.jbluesoft.erpadmin.iam.service.impl.UsuarioServiceImpl;
import lat.jbluesoft.erpadmin.rrhh.model.Departamento;
import lat.jbluesoft.erpadmin.rrhh.model.Personal;
import lat.jbluesoft.erpadmin.rrhh.repository.PersonalRepository;
import lat.jbluesoft.erpadmin.rrhh.service.PersonalConRegistrosException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Cambio de departamento y paso a SIN_EMPRESA: eliminan el usuario de la
 * persona, salvo que tenga registros de asistencia desde hoy, en cuyo caso
 * se lanza el aviso {@link PersonalConRegistrosException} sin cambiar nada.
 */
class PersonalServiceImplTest {

    private static final int ID = 101;

    private PersonalRepository personalRepository;
    private RegistroDiarioRepository registroDiarioRepository;
    private UsuarioService usuarioService;
    private PersonalServiceImpl servicio;

    private final Departamento n1 = departamento(11, "N1");
    private final Departamento n2 = departamento(12, "N2");

    @BeforeEach
    void preparar() {
        personalRepository = mock(PersonalRepository.class);
        registroDiarioRepository = mock(RegistroDiarioRepository.class);
        usuarioService = mock(UsuarioService.class);
        servicio = new PersonalServiceImpl(personalRepository, registroDiarioRepository, usuarioService);

        when(personalRepository.findById(ID)).thenReturn(Optional.of(persona(n1)));
        when(personalRepository.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void actualizar_cambiaDeDepartamento_eliminaElUsuario() {
        servicio.actualizar(persona(n2));

        verify(personalRepository).save(any());
        verify(usuarioService).eliminarPorPersonal(ID);
    }

    @Test
    void actualizar_mismoDepartamento_conservaElUsuario() {
        servicio.actualizar(persona(n1));

        verify(personalRepository).save(any());
        verify(usuarioService, never()).eliminarPorPersonal(anyInt());
    }

    @Test
    void actualizar_cambioConRegistros_lanzaElAvisoSinCambios() {
        conRegistroFuturo();

        assertThatThrownBy(() -> servicio.actualizar(persona(n2)))
                .isInstanceOf(PersonalConRegistrosException.class)
                .hasMessageContaining("antes de cambiar de departamento");

        verify(personalRepository, never()).save(any());
        verify(usuarioService, never()).eliminarPorPersonal(anyInt());
    }

    @Test
    void moverASinEmpresa_eliminaElUsuario() {
        servicio.moverASinEmpresa(ID, 31);

        verify(personalRepository).save(any());
        verify(usuarioService).eliminarPorPersonal(ID);
    }

    @Test
    void moverASinEmpresa_conRegistros_lanzaElAvisoSinCambios() {
        conRegistroFuturo();

        assertThatThrownBy(() -> servicio.moverASinEmpresa(ID, 31))
                .isInstanceOf(PersonalConRegistrosException.class)
                .hasMessageContaining("antes de mover al personal");

        verify(personalRepository, never()).save(any());
        verify(usuarioService, never()).eliminarPorPersonal(anyInt());
    }

    @Test
    void eliminar_pideCerrarLasSesionesDelUsuario() {
        servicio.eliminar(ID);

        verify(personalRepository).save(any());
        verify(usuarioService).cerrarSesionesDePersonal(ID);
    }

    // ---------- Cierre de sesiones, con UsuarioServiceImpl y registro reales ----------

    @Test
    void actualizar_cambioDeDepartamento_cierraLaSesionSoloAlConfirmar() {
        PersonalServiceImpl conSesiones = servicioConSesionesReales();

        TransaccionDePrueba.fallarDespuesDe(() -> conSesiones.actualizar(persona(n2)));
        assertThat(sesionExpirada()).isFalse();

        TransaccionDePrueba.confirmar(() -> conSesiones.actualizar(persona(n2)));
        assertThat(sesionExpirada()).isTrue();
    }

    @Test
    void actualizar_mismoDepartamento_noCierraLaSesion() {
        PersonalServiceImpl conSesiones = servicioConSesionesReales();

        TransaccionDePrueba.confirmar(() -> conSesiones.actualizar(persona(n1)));

        assertThat(sesionExpirada()).isFalse();
    }

    @Test
    void moverASinEmpresa_cierraLaSesionSoloAlConfirmar() {
        PersonalServiceImpl conSesiones = servicioConSesionesReales();

        TransaccionDePrueba.fallarDespuesDe(() -> conSesiones.moverASinEmpresa(ID, 31));
        assertThat(sesionExpirada()).isFalse();

        TransaccionDePrueba.confirmar(() -> conSesiones.moverASinEmpresa(ID, 31));
        assertThat(sesionExpirada()).isTrue();
    }

    @Test
    void eliminar_cierraLaSesionSoloAlConfirmar() {
        PersonalServiceImpl conSesiones = servicioConSesionesReales();

        TransaccionDePrueba.fallarDespuesDe(() -> conSesiones.eliminar(ID));
        assertThat(sesionExpirada()).isFalse();

        TransaccionDePrueba.confirmar(() -> conSesiones.eliminar(ID));
        assertThat(sesionExpirada()).isTrue();
    }

    @Test
    void eliminar_personaSinUsuario_noHaceNada() {
        PersonalServiceImpl conSesiones = servicioConSesionesReales();
        when(usuarioRepository.findByPersonal_IdPersonal(ID)).thenReturn(Optional.empty());

        TransaccionDePrueba.confirmar(() -> conSesiones.eliminar(ID));

        assertThat(sesionExpirada()).isFalse();
    }

    private static final String CODIGO_USUARIO = "300000101";
    private static final String SESION = "sesion-1";
    private SessionRegistryImpl sessionRegistry;
    private UsuarioRepository usuarioRepository;

    /**
     * PersonalServiceImpl con un UsuarioServiceImpl real (repositorios
     * simulados) y un registro de sesiones real con una sesión abierta del
     * usuario de la persona.
     */
    private PersonalServiceImpl servicioConSesionesReales() {
        sessionRegistry = new SessionRegistryImpl();
        usuarioRepository = mock(UsuarioRepository.class);

        Usuario usuario = new Usuario();
        usuario.setIdUsuario(5);
        usuario.setCodigo(CODIGO_USUARIO);
        usuario.setEnabled(true);
        when(usuarioRepository.findByPersonal_IdPersonal(ID)).thenReturn(Optional.of(usuario));
        sessionRegistry.registerNewSession(SESION, new CustomUserDetails(usuario, List.of()));

        UsuarioServiceImpl usuarios = new UsuarioServiceImpl(usuarioRepository,
                mock(PersonalRepository.class), mock(RegistroSistemaRepository.class),
                mock(RolRepository.class), mock(SistemaRepository.class),
                mock(PasswordEncoder.class), mock(GeneradorPasswordTemporal.class),
                new SesionesUsuario(sessionRegistry));
        return new PersonalServiceImpl(personalRepository, registroDiarioRepository, usuarios);
    }

    private boolean sesionExpirada() {
        return sessionRegistry.getSessionInformation(SESION).isExpired();
    }

    private void conRegistroFuturo() {
        RegistroDiario registro = new RegistroDiario();
        registro.setFechaRegistro(LocalDate.now());
        registro.setDepartamento(n1);
        when(registroDiarioRepository
                .findByPersonal_IdPersonalAndFechaRegistroGreaterThanEqualOrderByFechaRegistroAsc(eq(ID), any()))
                .thenReturn(List.of(registro));
    }

    private static Personal persona(Departamento dpto) {
        Personal p = new Personal();
        p.setIdPersonal(ID);
        p.setApPat("A");
        p.setApMat("B");
        p.setNombres("C");
        p.setDepartamento(dpto);
        return p;
    }

    private static Departamento departamento(int id, String nombre) {
        Departamento d = new Departamento();
        d.setIdDepartamento(id);
        d.setDescripcionCorta(nombre);
        return d;
    }
}
