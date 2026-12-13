package lat.jbluesoft.erpadmin.core.security;

import org.springframework.security.access.AccessDeniedException;

/**
 * Rechazo por alcance de sucursal: el recurso pertenece a otra sucursal u
 * otro departamento, o no se pudo determinar la sucursal de quien actúa.
 * Es una AccessDeniedException, así que Spring Security responde 403.
 *
 * El mensaje es siempre genérico: nunca incluye nombres, códigos ni
 * sucursales del recurso solicitado.
 */
public class AccesoFueraDeSucursalException extends AccessDeniedException {

    private static final long serialVersionUID = 1L;

    public static final String MENSAJE = "No tiene acceso a este recurso.";

    public AccesoFueraDeSucursalException() {
        super(MENSAJE);
    }
}
