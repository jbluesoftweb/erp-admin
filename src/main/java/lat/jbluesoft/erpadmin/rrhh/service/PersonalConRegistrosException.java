package lat.jbluesoft.erpadmin.rrhh.service;

/**
 * Aviso de negocio: la persona tiene registros de asistencia desde hoy en
 * adelante, así que no se la puede cambiar de departamento ni mover a
 * SIN_EMPRESA hasta que se eliminen.
 *
 * El mensaje está pensado para mostrarse al usuario (persona, departamento
 * del registro y fechas). Es la única excepción del servicio de personal cuyo
 * mensaje muestra el controlador; cualquier otra se trata como error interno.
 */
public class PersonalConRegistrosException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    public PersonalConRegistrosException(String mensaje) {
        super(mensaje);
    }
}
