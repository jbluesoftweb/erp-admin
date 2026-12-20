package lat.jbluesoft.erpadmin.core.util;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Comparación de texto para buscadores: sin distinguir mayúsculas ni tildes
 * ("Peña", "PENA" y "pena" son iguales). Se hace en Java para no depender de
 * extensiones de PostgreSQL como unaccent.
 */
public final class TextoBusqueda {

    private static final Pattern MARCAS = Pattern.compile("\\p{M}+");
    private static final Pattern ESPACIOS = Pattern.compile("\\s+");

    private TextoBusqueda() {
    }

    /** Minúsculas, sin tildes ni diéresis (ñ pasa a n) y con espacios simples. */
    public static String normalizar(String texto) {
        if (texto == null) {
            return "";
        }
        String sinMarcas = MARCAS.matcher(Normalizer.normalize(texto, Normalizer.Form.NFD)).replaceAll("");
        return ESPACIOS.matcher(sinMarcas.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }

    /**
     * True si cada palabra de la consulta (ya normalizada) aparece en el texto
     * (ya normalizado), en cualquier orden: "juan perez" encuentra
     * "perez lopez juan".
     */
    public static boolean contieneTodas(String textoNormalizado, String consultaNormalizada) {
        if (consultaNormalizada.isEmpty()) {
            return false;
        }
        for (String palabra : consultaNormalizada.split(" ")) {
            if (!textoNormalizado.contains(palabra)) {
                return false;
            }
        }
        return true;
    }
}
