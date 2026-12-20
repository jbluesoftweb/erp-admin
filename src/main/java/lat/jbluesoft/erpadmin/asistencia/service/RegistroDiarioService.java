package lat.jbluesoft.erpadmin.asistencia.service;

import lat.jbluesoft.erpadmin.asistencia.dto.ConsolidadoRegistroDTO;
import lat.jbluesoft.erpadmin.asistencia.dto.AsistenciaBloqueDTO.RegistroIndividualDTO;
import lat.jbluesoft.erpadmin.asistencia.dto.AsistenciaRegistroDTO;
import lat.jbluesoft.erpadmin.asistencia.dto.ResumenRegistroDTO;
import lat.jbluesoft.erpadmin.asistencia.model.RegistroDiario;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Registro diario de asistencia.
 *
 * Este servicio no comprueba el alcance: todo idDepartamento que recibe debe
 * venir del contexto de quien actúa o estar ya validado con
 * AlcanceSucursal.exigirDepartamento, y todo idEmpresa debe salir de
 * AlcanceSucursal.idEmpresa. No hay consultas sin departamento ni sucursal.
 */
public interface RegistroDiarioService {

    List<RegistroDiario> listarPorDepartamentoYFecha(Integer idDepartamento, LocalDate fecha);

    /**
     * Guarda el registro de asistencia de un departamento en una fecha, en
     * una sola transacción. idDepartamento debe venir del contexto de quien
     * actúa (AlcanceSucursal.contexto), nunca de la petición.
     *
     * Cada persona debe existir, pertenecer hoy a idDepartamento y aparecer
     * una sola vez; cada ocurrencia debe existir. Si alguna fila falla se
     * lanza {@link RegistroAsistenciaRechazadoException} y no se guarda nada.
     */
    List<RegistroDiario> guardarRegistrosEnBloque(Integer idDepartamento, LocalDate fechaRegistro,
                                                  List<RegistroIndividualDTO> filas, String creadoPor);

    // ========== NUEVOS MÉTODOS ==========

    /**
     * Prepara los datos para el formulario de registro de asistencia
     * Compara el efectivo actual vs el último registro
     * Separa en: Grupo 1, Grupo 2 y Ocurrencias
     *
     * @param idDepartamento ID del departamento
     * @param fechaRegistro Fecha del registro a registrar
     * @return DTO con las listas separadas
     */
    AsistenciaRegistroDTO prepararRegistroDiario(Integer idDepartamento, LocalDate fechaRegistro);

    /**
     * Obtiene el último registro de un departamento
     *
     * @param idDepartamento ID del departamento
     * @return Lista de registros del último registro (puede estar vacía si no hay registros)
     */
    List<RegistroDiario> obtenerUltimoRegistro(Integer idDepartamento);

    /**
     * Obtiene la fecha del último registro de un departamento
     *
     * @param idDepartamento ID del departamento
     * @return Fecha del último registro o null si no existe
     */
    LocalDate obtenerFechaUltimoRegistro(Integer idDepartamento);

    /**
     * Determina si un departamento puede registrar la asistencia de una fecha dada,
     * según la regla de "día hábil anterior": si ya existe al menos un registro
     * histórico para el departamento, el último registro debe ser del
     * día hábil inmediatamente anterior a la fecha que se quiere registrar.
     * Si el departamento nunca registró ningún registro, siempre retorna true
     * (primer uso, no aplica la regla).
     */
    boolean puedeRegistrarAsistencia(Integer idDepartamento, LocalDate fechaRegistro);

    /**
     * Calcula el día hábil anterior a una fecha dada (retrocede hasta
     * encontrar un día que no sea sábado ni domingo).
     */
    LocalDate obtenerDiaHabilAnterior(LocalDate fecha);

    /**
     * Calcula el día hábil siguiente a una fecha dada (avanza hasta
     * encontrar un día que no sea sábado ni domingo).
     */
    LocalDate obtenerDiaHabilSiguiente(LocalDate fecha);

    /**
     * Obtiene solo las ocurrencias (código distinto de ASI) del último registro
     *
     * @param idDepartamento ID del departamento
     * @return Lista de registros con ocurrencias del último registro
     */
    List<RegistroDiario> obtenerOcurrenciasUltimoRegistro(Integer idDepartamento);

    /**
     * Actualiza el registro guardado de un departamento en una fecha. Hace
     * UPDATE de las filas existentes (conserva id_registro, created_at,
     * created_by y el departamento histórico); solo cambian ocurrencia,
     * fechas y detalle.
     *
     * Solo se aceptan personas que están en ese registro guardado, aunque
     * después se hayan movido de departamento. Un id ajeno al registro, una
     * persona repetida o una ocurrencia inexistente lanzan
     * {@link RegistroAsistenciaRechazadoException} y no se cambia nada.
     *
     * @param idDepartamento departamento del contexto de quien actúa
     * @param fechaRegistro Fecha del registro a actualizar
     * @param filas Datos nuevos por persona (ocurrencia, fechas, detalle)
     * @return Lista de registros actualizados
     */
    List<RegistroDiario> actualizarRegistro(Integer idDepartamento, LocalDate fechaRegistro,
                                            List<RegistroIndividualDTO> filas);

    /**
     * Elimina todas las filas de un registro específico
     *
     * @param idDepartamento ID del departamento
     * @param fechaRegistro Fecha del registro a eliminar
     */
    void eliminarRegistro(Integer idDepartamento, LocalDate fechaRegistro);

    // ========== NUEVOS MÉTODOS PARA IMPRIMIR REGISTRO ==========

    /**
     * Obtiene el resumen del registro con efectivos, descuentos y disponibles
     * separados por tipo de personal (Grupo 1 y Grupo 2)
     *
     * @param idDepartamento ID del departamento
     * @param fechaRegistro Fecha del registro
     * @return DTO con el resumen del registro
     */
    ResumenRegistroDTO obtenerResumenRegistro(Integer idDepartamento, LocalDate fechaRegistro);

    /**
     * Obtiene las ocurrencias (código distinto de ASI) por tipo de personal
     * Agrupadas por tipo de ocurrencia para mostrar en secciones
     *
     * @param idDepartamento ID del departamento
     * @param fechaRegistro Fecha del registro
     * @param tipoPersonal 1=Grupo 1, 2=Grupo 2
     * @return Mapa: Descripción de ocurrencia -> Lista de registros con esa ocurrencia
     */
    Map<String, List<RegistroDiario>> obtenerOcurrenciasAgrupadasPorTipo(
            Integer idDepartamento, LocalDate fechaRegistro, Integer tipoPersonal);

    /**
     * Obtiene el personal presente (código ASI)
     * Mezclados: Grupo 1 + Grupo 2 ordenados por antigüedad
     *
     * @param idDepartamento ID del departamento
     * @param fechaRegistro Fecha del registro
     * @return Lista de registros con personal presente
     */
    List<RegistroDiario> obtenerPersonalPresenteRegistro(Integer idDepartamento, LocalDate fechaRegistro);
    /**
     * Obtiene el consolidado general de asistencia para una fecha
     * Incluye datos agregados de todos los departamentos de la empresa
     *
     * @param fechaRegistro Fecha del registro a consolidar
     * @param idEmpresa ID de la empresa a consolidar
     * @return ConsolidadoRegistroDTO con datos del Grupo 1, Grupo 2 y ocurrencias
     */
    ConsolidadoRegistroDTO obtenerConsolidadoPorFecha(LocalDate fechaRegistro, Integer idEmpresa);

    /**
     * Elimina el último registro (el más reciente) de un departamento.
     * Lo usan ADMIN_SYS (departamento validado de su sucursal) y ADMIN_DPTO
     * (su propio departamento); las reglas de fecha están en el controlador.
     */
    void eliminarUltimoRegistro(Integer idDepartamento);

    /**
     * Verifica si existe registro para un departamento en una fecha específica.
     * Usado en la vista de administración para mostrar qué registros existen.
     */
    boolean existeRegistroPorDepartamentoYFecha(Integer idDepartamento, LocalDate fecha);

    /**
     * Elimina el registro de un departamento en una fecha específica, y en
     * cascada los registros posteriores de ese departamento.
     * Lo usan ADMIN_APP (solo el de hoy) y ADMIN_SYS, siempre sobre un
     * departamento validado de su sucursal; la regla de fecha está en el
     * controlador.
     */
    void eliminarRegistroPorDepartamentoYFecha(Integer idDepartamento, LocalDate fecha);

    /**
     * Lista los registros de asistencia de un departamento en una fecha específica.
     * Usado para previsualizar antes de eliminar.
     */
    List<RegistroDiario> listarPorDepartamentoYFechaAdmin(Integer idDepartamento, LocalDate fecha);

}