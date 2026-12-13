package lat.jbluesoft.erpadmin.asistencia.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Entidad: Ocurrencia
 * Tabla: ocurrencia
 * Descripción: Ocurrencias del registro de asistencia (Asistió, Permiso, etc.)
 */
@Entity
@Table(name = "ocurrencia", schema = "asistencia")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Ocurrencia {

    /** Código de la ocurrencia "Asistió". Identifica la asistencia sin depender del id. */
    public static final String CODIGO_ASISTENCIA = "ASI";

    /** Código de la ocurrencia "Permiso". */
    public static final String CODIGO_PERMISO = "PER";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_ocurrencia")
    private Integer idOcurrencia;

    @Column(name = "codigo", nullable = false, unique = true, length = 10)
    private String codigo;  // 'ASI', 'PER', 'SS', 'LIC'

    @Column(name = "descripcion", nullable = false, length = 50)
    private String descripcion;  // 'Asistió', 'Permiso'

    @Column(name = "tipo", nullable = false, length = 20)
    private String tipo;  // 'DISPONIBLE', 'DESCUENTO'

    @Column(name = "color", length = 7)
    private String color;  // '#28a745' (verde), '#dc3545' (rojo)

    @Column(name = "orden")
    private Integer orden;  // Para ordenar en UI

    @Column(name = "enabled", nullable = false)
    private Boolean enabled = true;

    @Column(name = "almuerzo", nullable = false)
    private Boolean almuerzo = false;

    /**
     * Indica si esta ocurrencia es "Asistió" (código ASI).
     * No es un getter, así que ni JPA ni Lombok lo tratan como propiedad.
     */
    public boolean esAsistencia() {
        return CODIGO_ASISTENCIA.equals(codigo);
    }

    /**
     * Indica si esta ocurrencia es fija (ASI o PER): nadie puede editarla,
     * tampoco su descripción, color ni orden.
     * No es un getter, así que ni JPA ni Lombok lo tratan como propiedad.
     */
    public boolean esFija() {
        return CODIGO_ASISTENCIA.equals(codigo) || CODIGO_PERMISO.equals(codigo);
    }
}