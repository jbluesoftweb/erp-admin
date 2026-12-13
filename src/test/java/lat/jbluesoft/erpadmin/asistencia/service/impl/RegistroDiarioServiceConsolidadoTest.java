package lat.jbluesoft.erpadmin.asistencia.service.impl;

import lat.jbluesoft.erpadmin.asistencia.dto.ConsolidadoRegistroDTO;
import lat.jbluesoft.erpadmin.asistencia.model.Ocurrencia;
import lat.jbluesoft.erpadmin.asistencia.model.RegistroDiario;
import lat.jbluesoft.erpadmin.asistencia.repository.RegistroDiarioRepository;
import lat.jbluesoft.erpadmin.rrhh.model.Departamento;
import lat.jbluesoft.erpadmin.rrhh.model.Empresa;
import lat.jbluesoft.erpadmin.rrhh.service.DepartamentoService;
import lat.jbluesoft.erpadmin.rrhh.service.PersonalService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * El consolidado (pantalla, impresión y PDF usan el mismo método) debe pedir
 * al repositorio solo datos de la sucursal recibida: las siete consultas
 * reciben idEmpresa y no se usa ninguna otra consulta sin filtrar.
 * Sin Spring ni base de datos.
 */
@ExtendWith(MockitoExtension.class)
class RegistroDiarioServiceConsolidadoTest {

    private static final LocalDate FECHA = LocalDate.of(2026, 12, 11);
    private static final String ASI = Ocurrencia.CODIGO_ASISTENCIA;

    @Mock private RegistroDiarioRepository registroDiarioRepository;
    @Mock private PersonalService personalService;
    @Mock private DepartamentoService departamentoService;

    @InjectMocks
    private RegistroDiarioServiceImpl service;

    @ParameterizedTest(name = "idEmpresa = {0}")
    @ValueSource(ints = {1, 2})
    void lasSieteConsultasRecibenIdEmpresa(int idEmpresa) {
        when(departamentoService.listarPorEmpresa(idEmpresa))
                .thenReturn(List.of(departamento(10 + idEmpresa, idEmpresa)));

        service.obtenerConsolidadoPorFecha(FECHA, idEmpresa);

        // Conteos por grupo (1 y 2)
        verify(registroDiarioRepository).contarEfectivosPorDepartamento(FECHA, 1, idEmpresa);
        verify(registroDiarioRepository).contarEfectivosPorDepartamento(FECHA, 2, idEmpresa);
        verify(registroDiarioRepository).contarDescuentosPorDepartamento(FECHA, 1, ASI, idEmpresa);
        verify(registroDiarioRepository).contarDescuentosPorDepartamento(FECHA, 2, ASI, idEmpresa);
        // Conteos totales
        verify(registroDiarioRepository).contarEfectivosPorDepartamentoTotal(FECHA, idEmpresa);
        verify(registroDiarioRepository).contarDescuentosPorDepartamentoTotal(FECHA, ASI, idEmpresa);
        // Ocurrencias
        verify(registroDiarioRepository).findOcurrenciasConsolidadoPorTipoPersonal(FECHA, 1, ASI, idEmpresa);
        verify(registroDiarioRepository).findOcurrenciasConsolidadoPorTipoPersonal(FECHA, 2, ASI, idEmpresa);
        verify(registroDiarioRepository).findOcurrenciasConsolidado(FECHA, ASI, idEmpresa);
        // Presentes
        verify(registroDiarioRepository).findPersonalPresenteConsolidado(FECHA, ASI, idEmpresa);

        verifyNoMoreInteractions(registroDiarioRepository);
    }

    @Test
    void presentesYOcurrenciasSalenDeLasConsultasFiltradas() {
        int idEmpresa = 1;
        when(departamentoService.listarPorEmpresa(idEmpresa))
                .thenReturn(List.of(departamento(11, idEmpresa)));

        RegistroDiario presente = new RegistroDiario();
        Ocurrencia permiso = new Ocurrencia();
        permiso.setDescripcion("Permiso");
        RegistroDiario conPermiso = new RegistroDiario();
        conPermiso.setOcurrencia(permiso);

        when(registroDiarioRepository.findPersonalPresenteConsolidado(FECHA, ASI, idEmpresa))
                .thenReturn(List.of(presente));
        when(registroDiarioRepository.findOcurrenciasConsolidado(eq(FECHA), eq(ASI), eq(idEmpresa)))
                .thenReturn(List.of(conPermiso));

        ConsolidadoRegistroDTO consolidado = service.obtenerConsolidadoPorFecha(FECHA, idEmpresa);

        assertThat(consolidado.getPersonalPresente()).containsExactly(presente);
        assertThat(consolidado.getOcurrenciasAgrupadas()).containsOnlyKeys("Permiso");
        assertThat(consolidado.getOcurrenciasAgrupadas().get("Permiso")).containsExactly(conPermiso);
    }

    private static Departamento departamento(int id, int idEmpresa) {
        Empresa empresa = new Empresa(idEmpresa, "SUCURSAL" + idEmpresa, "Sucursal " + idEmpresa);
        return new Departamento(id, "D" + id, "Departamento " + id, true, empresa);
    }
}
