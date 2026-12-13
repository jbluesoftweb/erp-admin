package lat.jbluesoft.erpadmin.core.security;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/**
 * Genera contraseñas temporales aleatorias para el alta y el reinicio de
 * usuarios. Cada llamada devuelve un valor nuevo.
 *
 * Las contraseñas generadas cumplen siempre la política de
 * {@link lat.jbluesoft.erpadmin.core.util.PasswordValidator}: tienen
 * {@value #LARGO} caracteres e incluyen al menos una mayúscula, una
 * minúscula, un dígito y un carácter especial. Se excluyen los caracteres
 * que se confunden al leerlos o dictarlos (0/O/o, 1/l/I).
 *
 * Esta clase nunca registra en logs el valor generado.
 */
@Component
public class GeneradorPasswordTemporal {

    static final int LARGO = 14;

    static final String MAYUSCULAS = "ABCDEFGHJKLMNPQRSTUVWXYZ";
    static final String MINUSCULAS = "abcdefghijkmnpqrstuvwxyz";
    static final String DIGITOS = "23456789";
    static final String ESPECIALES = "!@#$%&*?";
    static final String TODOS = MAYUSCULAS + MINUSCULAS + DIGITOS + ESPECIALES;

    private final SecureRandom random = new SecureRandom();

    public String generar() {
        char[] password = new char[LARGO];
        password[0] = caracterDe(MAYUSCULAS);
        password[1] = caracterDe(MINUSCULAS);
        password[2] = caracterDe(DIGITOS);
        password[3] = caracterDe(ESPECIALES);
        for (int i = 4; i < LARGO; i++) {
            password[i] = caracterDe(TODOS);
        }
        mezclar(password);
        return new String(password);
    }

    private char caracterDe(String alfabeto) {
        return alfabeto.charAt(random.nextInt(alfabeto.length()));
    }

    /** Fisher-Yates con el mismo SecureRandom, para que los obligatorios no queden al inicio. */
    private void mezclar(char[] password) {
        for (int i = password.length - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            char tmp = password[i];
            password[i] = password[j];
            password[j] = tmp;
        }
    }
}
