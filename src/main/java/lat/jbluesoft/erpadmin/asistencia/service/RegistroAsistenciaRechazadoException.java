package lat.jbluesoft.erpadmin.asistencia.service;

/**
 * Rechazo de un registro de asistencia (alta o actualización) porque alguna
 * fila no es válida: persona inexistente, de otro departamento, ajena al
 * registro guardado o repetida, u ocurrencia inexistente.
 *
 * Se lanza antes de escribir nada, así que no se guarda ninguna fila. El
 * mensaje es siempre genérico: el motivo solo va al log, sin datos personales.
 */
public class RegistroAsistenciaRechazadoException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public static final String MENSAJE = "El registro de asistencia no es válido.";

    public RegistroAsistenciaRechazadoException() {
        super(MENSAJE);
    }
}
