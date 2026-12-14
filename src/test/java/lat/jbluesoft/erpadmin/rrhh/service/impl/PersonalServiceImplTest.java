package lat.jbluesoft.erpadmin.rrhh.service.impl;

import lat.jbluesoft.erpadmin.asistencia.model.RegistroDiario;
import lat.jbluesoft.erpadmin.asistencia.repository.RegistroDiarioRepository;
import lat.jbluesoft.erpadmin.iam.service.UsuarioService;
import lat.jbluesoft.erpadmin.rrhh.model.Departamento;
import lat.jbluesoft.erpadmin.rrhh.model.Personal;
import lat.jbluesoft.erpadmin.rrhh.repository.PersonalRepository;
import lat.jbluesoft.erpadmin.rrhh.service.PersonalConRegistrosException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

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
