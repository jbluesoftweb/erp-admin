package lat.jbluesoft.erpadmin.asistencia.service.impl;

import lat.jbluesoft.erpadmin.asistencia.dto.AsistenciaBloqueDTO.RegistroIndividualDTO;
import lat.jbluesoft.erpadmin.asistencia.model.Ocurrencia;
import lat.jbluesoft.erpadmin.asistencia.model.RegistroDiario;
import lat.jbluesoft.erpadmin.asistencia.repository.RegistroDiarioRepository;
import lat.jbluesoft.erpadmin.asistencia.service.OcurrenciaService;
import lat.jbluesoft.erpadmin.asistencia.service.RegistroAsistenciaRechazadoException;
import lat.jbluesoft.erpadmin.rrhh.model.Departamento;
import lat.jbluesoft.erpadmin.rrhh.model.Especialidad;
import lat.jbluesoft.erpadmin.rrhh.model.Nivel;
import lat.jbluesoft.erpadmin.rrhh.model.Personal;
import lat.jbluesoft.erpadmin.rrhh.service.DepartamentoService;
import lat.jbluesoft.erpadmin.rrhh.service.PersonalService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Validación de guardar-bloque y actualizar en el servicio: el departamento
 * llega del contexto de quien actúa; cada fila se valida antes de escribir y,
 * si una falla, no se guarda ni se modifica nada. Sin Spring ni base de datos.
 */
@ExtendWith(MockitoExtension.class)
class RegistroDiarioServiceGuardarActualizarTest {

    private static final Integer DPTO = 10;
    private static final Integer OTRO_DPTO = 20;
    private static final LocalDate FECHA = LocalDate.of(2026, 12, 11);
    private static final String USUARIO = "U00000001";

    @Mock private RegistroDiarioRepository registroDiarioRepository;
    @Mock private PersonalService personalService;
    @Mock private DepartamentoService departamentoService;
    @Mock private OcurrenciaService ocurrenciaService;

    @InjectMocks
    private RegistroDiarioServiceImpl service;

    private final Ocurrencia asistio = ocurrencia(1, Ocurrencia.CODIGO_ASISTENCIA);
    private final Ocurrencia permiso = ocurrencia(2, "PER");

    // =============================================
    // GUARDAR-BLOQUE
    // =============================================

    @Nested
    @DisplayName("guardarRegistrosEnBloque")
    class Guardar {

        @Test
        @DisplayName("Personas del departamento: guarda todas con ese departamento")
        void personasDelDepartamento_seGuardan() {
            Personal p1 = persona(1, DPTO);
            Personal p2 = persona(2, DPTO);
            when(personalService.buscarPorId(1)).thenReturn(Optional.of(p1));
            when(personalService.buscarPorId(2)).thenReturn(Optional.of(p2));
            when(ocurrenciaService.obtenerPorId(1)).thenReturn(Optional.of(asistio));
            when(ocurrenciaService.obtenerPorId(2)).thenReturn(Optional.of(permiso));
            when(registroDiarioRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

            List<RegistroDiario> guardados = service.guardarRegistrosEnBloque(DPTO, FECHA, List.of(
                    fila(1, 1, FECHA, FECHA, "ignorado por ser ASI"),
                    fila(2, 2, FECHA, FECHA.plusDays(2), "Cita médica")), USUARIO);

            assertThat(guardados).hasSize(2);
            assertThat(guardados).allSatisfy(r -> {
                assertThat(r.getDepartamento().getIdDepartamento()).isEqualTo(DPTO);
                assertThat(r.getFechaRegistro()).isEqualTo(FECHA);
                assertThat(r.getCreatedBy()).isEqualTo(USUARIO);
            });

            RegistroDiario asi = guardados.get(0);
            assertThat(asi.getPersonal()).isSameAs(p1);
            assertThat(asi.getOcurrencia()).isSameAs(asistio);
            assertThat(asi.getFechaInicio()).isNull();
            assertThat(asi.getFechaTermino()).isNull();
            assertThat(asi.getDetalle()).isNull();

            RegistroDiario per = guardados.get(1);
            assertThat(per.getOcurrencia()).isSameAs(permiso);
            assertThat(per.getFechaInicio()).isEqualTo(FECHA);
            assertThat(per.getFechaTermino()).isEqualTo(FECHA.plusDays(2));
            assertThat(per.getDetalle()).isEqualTo("Cita médica");
        }

        @Test
        @DisplayName("Persona inexistente: rechaza y no guarda nada")
        void personaInexistente_rechaza() {
            validaPrimeraFila();
            when(personalService.buscarPorId(99)).thenReturn(Optional.empty());

            assertRechazoSinGuardar(List.of(fila(1, 1), fila(99, 1)));
        }

        @Test
        @DisplayName("Persona de otro departamento: rechaza y no guarda nada")
        void personaDeOtroDepartamento_rechaza() {
            validaPrimeraFila();
            when(personalService.buscarPorId(2)).thenReturn(Optional.of(persona(2, OTRO_DPTO)));

            assertRechazoSinGuardar(List.of(fila(1, 1), fila(2, 1)));
        }

        @Test
        @DisplayName("Persona sin departamento: rechaza y no guarda nada")
        void personaSinDepartamento_rechaza() {
            validaPrimeraFila();
            Personal sinDepartamento = persona(2, DPTO);
            sinDepartamento.setDepartamento(null);
            when(personalService.buscarPorId(2)).thenReturn(Optional.of(sinDepartamento));

            assertRechazoSinGuardar(List.of(fila(1, 1), fila(2, 1)));
        }

        @Test
        @DisplayName("Persona repetida: rechaza y no guarda nada")
        void personaRepetida_rechaza() {
            validaPrimeraFila();

            assertRechazoSinGuardar(List.of(fila(1, 1), fila(1, 2)));
        }

        @Test
        @DisplayName("Fila sin persona: rechaza y no guarda nada")
        void filaSinPersona_rechaza() {
            validaPrimeraFila();

            assertRechazoSinGuardar(List.of(fila(1, 1), fila(null, 1)));
        }

        @Test
        @DisplayName("Ocurrencia inexistente: rechaza y no guarda nada")
        void ocurrenciaInexistente_rechaza() {
            validaPrimeraFila();
            when(personalService.buscarPorId(2)).thenReturn(Optional.of(persona(2, DPTO)));
            when(ocurrenciaService.obtenerPorId(99)).thenReturn(Optional.empty());

            assertRechazoSinGuardar(List.of(fila(1, 1), fila(2, 99)));
        }

        private void validaPrimeraFila() {
            when(personalService.buscarPorId(1)).thenReturn(Optional.of(persona(1, DPTO)));
            when(ocurrenciaService.obtenerPorId(1)).thenReturn(Optional.of(asistio));
        }

        private void assertRechazoSinGuardar(List<RegistroIndividualDTO> filas) {
            assertThatThrownBy(() -> service.guardarRegistrosEnBloque(DPTO, FECHA, filas, USUARIO))
                    .isInstanceOf(RegistroAsistenciaRechazadoException.class)
                    .hasMessage(RegistroAsistenciaRechazadoException.MENSAJE);
            verify(registroDiarioRepository, never()).saveAll(any());
        }
    }

    // =============================================
    // ACTUALIZAR
    // =============================================

    @Nested
    @DisplayName("actualizarRegistro")
    class Actualizar {

        @Test
        @DisplayName("Persona movida de departamento después del registro: se acepta y conserva el departamento histórico")
        void personaMovidaDespues_seAceptaYConservaDepartamento() {
            Personal movida = persona(1, OTRO_DPTO);   // hoy está en otro departamento
            RegistroDiario guardado = registroGuardado(movida, DPTO);
            Departamento historico = guardado.getDepartamento();
            stubRegistroGuardado(guardado);
            when(ocurrenciaService.obtenerPorId(2)).thenReturn(Optional.of(permiso));
            when(registroDiarioRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

            service.actualizarRegistro(DPTO, FECHA, List.of(fila(1, 2, FECHA, FECHA, "Trámite")));

            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<RegistroDiario>> captor = ArgumentCaptor.forClass(List.class);
            verify(registroDiarioRepository).saveAll(captor.capture());
            assertThat(captor.getValue()).containsExactly(guardado);

            assertThat(guardado.getDepartamento()).isSameAs(historico);
            assertThat(guardado.getDepartamento().getIdDepartamento()).isEqualTo(DPTO);
            assertThat(guardado.getPersonal()).isSameAs(movida);
            assertThat(guardado.getOcurrencia()).isSameAs(permiso);
            assertThat(guardado.getFechaInicio()).isEqualTo(FECHA);
            assertThat(guardado.getDetalle()).isEqualTo("Trámite");
            assertThat(guardado.getCreatedBy()).isEqualTo("ORIGINAL");
            // No se consulta el departamento actual de la persona
            verify(personalService, never()).buscarPorId(any());
        }

        @Test
        @DisplayName("Id ajeno al registro guardado (aunque hoy esté en el departamento): rechaza y no modifica nada")
        void idAjeno_rechaza() {
            RegistroDiario guardado = registroGuardado(persona(1, DPTO), DPTO);
            stubRegistroGuardado(guardado);
            when(ocurrenciaService.obtenerPorId(2)).thenReturn(Optional.of(permiso));

            assertRechazoSinCambios(List.of(fila(1, 2), fila(77, 2)), guardado);
        }

        @Test
        @DisplayName("Persona repetida: rechaza y no modifica nada")
        void personaRepetida_rechaza() {
            RegistroDiario guardado = registroGuardado(persona(1, DPTO), DPTO);
            stubRegistroGuardado(guardado);
            when(ocurrenciaService.obtenerPorId(2)).thenReturn(Optional.of(permiso));

            assertRechazoSinCambios(List.of(fila(1, 2), fila(1, 2)), guardado);
        }

        @Test
        @DisplayName("Fila sin persona: rechaza y no modifica nada")
        void filaSinPersona_rechaza() {
            RegistroDiario guardado = registroGuardado(persona(1, DPTO), DPTO);
            stubRegistroGuardado(guardado);

            assertRechazoSinCambios(List.of(fila(null, 2)), guardado);
        }

        @Test
        @DisplayName("Ocurrencia inexistente: rechaza y no modifica nada")
        void ocurrenciaInexistente_rechaza() {
            RegistroDiario guardado = registroGuardado(persona(1, DPTO), DPTO);
            stubRegistroGuardado(guardado);
            when(ocurrenciaService.obtenerPorId(99)).thenReturn(Optional.empty());

            assertRechazoSinCambios(List.of(fila(1, 99)), guardado);
        }

        @Test
        @DisplayName("Sin registro guardado para ese departamento y fecha: rechaza")
        void sinRegistroGuardado_rechaza() {
            when(registroDiarioRepository.findByDepartamento_IdDepartamentoAndFechaRegistro(DPTO, FECHA))
                    .thenReturn(List.of());

            assertThatThrownBy(() -> service.actualizarRegistro(DPTO, FECHA, List.of(fila(1, 2))))
                    .isInstanceOf(RegistroAsistenciaRechazadoException.class);
            verify(registroDiarioRepository, never()).saveAll(any());
        }

        private void stubRegistroGuardado(RegistroDiario... registros) {
            when(registroDiarioRepository.findByDepartamento_IdDepartamentoAndFechaRegistro(DPTO, FECHA))
                    .thenReturn(Arrays.asList(registros));
        }

        private void assertRechazoSinCambios(List<RegistroIndividualDTO> filas, RegistroDiario guardado) {
            assertThatThrownBy(() -> service.actualizarRegistro(DPTO, FECHA, filas))
                    .isInstanceOf(RegistroAsistenciaRechazadoException.class)
                    .hasMessage(RegistroAsistenciaRechazadoException.MENSAJE);
            verify(registroDiarioRepository, never()).saveAll(any());
            assertThat(guardado.getOcurrencia()).isSameAs(asistio);
            assertThat(guardado.getDepartamento().getIdDepartamento()).isEqualTo(DPTO);
        }

        private RegistroDiario registroGuardado(Personal persona, Integer idDepartamento) {
            RegistroDiario r = new RegistroDiario();
            r.setIdRegistro(500 + persona.getIdPersonal());
            r.setFechaRegistro(FECHA);
            r.setPersonal(persona);
            r.setCodigo(persona.getCodigo());
            r.setDepartamento(departamento(idDepartamento));
            r.setOcurrencia(asistio);
            r.setCreatedBy("ORIGINAL");
            return r;
        }
    }

    // =============================================
    // APOYO
    // =============================================

    private static RegistroIndividualDTO fila(Integer idPersonal, Integer idOcurrencia) {
        return fila(idPersonal, idOcurrencia, null, null, null);
    }

    private static RegistroIndividualDTO fila(Integer idPersonal, Integer idOcurrencia,
                                              LocalDate inicio, LocalDate termino, String detalle) {
        return new RegistroIndividualDTO(idPersonal, idOcurrencia, inicio, termino, detalle);
    }

    private static Ocurrencia ocurrencia(Integer id, String codigo) {
        Ocurrencia o = new Ocurrencia();
        o.setIdOcurrencia(id);
        o.setCodigo(codigo);
        o.setDescripcion(codigo);
        return o;
    }

    private static Departamento departamento(Integer id) {
        Departamento d = new Departamento();
        d.setIdDepartamento(id);
        return d;
    }

    private static Personal persona(Integer id, Integer idDepartamento) {
        Nivel nivel = new Nivel();
        nivel.setDescripcionCorta("N");
        Especialidad especialidad = new Especialidad();
        especialidad.setDescripcionCorta("E");

        Personal p = new Personal();
        p.setIdPersonal(id);
        p.setCodigo(String.format("P%08d", id));
        p.setAntiguedad(id);
        p.setApPat("Ap");
        p.setApMat("Am");
        p.setNombres("Nombre");
        p.setNivel(nivel);
        p.setEspecialidad(especialidad);
        p.setDepartamento(departamento(idDepartamento));
        return p;
    }
}
