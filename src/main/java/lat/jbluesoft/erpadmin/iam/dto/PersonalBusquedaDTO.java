package lat.jbluesoft.erpadmin.iam.dto;

/**
 * Resultado del buscador de personal en Crear Usuario. Solo lo necesario
 * para elegir a la persona: nada de DNI, email ni otros datos.
 */
public record PersonalBusquedaDTO(String codigo,
                                  String nombreCompleto,
                                  String nivelEspecialidad,
                                  String departamento) {
}
