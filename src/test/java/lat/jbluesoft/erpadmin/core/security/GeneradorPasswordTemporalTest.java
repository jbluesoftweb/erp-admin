package lat.jbluesoft.erpadmin.core.security;

import lat.jbluesoft.erpadmin.core.util.PasswordValidator;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Las contraseñas temporales son aleatorias, distintas cada vez y siempre
 * cumplen la política de PasswordValidator.
 */
class GeneradorPasswordTemporalTest {

    private static final int MUESTRAS = 1000;

    private final GeneradorPasswordTemporal generador = new GeneradorPasswordTemporal();

    @Test
    void generar_produceValoresDistintosCadaVez() {
        Set<String> generadas = new HashSet<>();
        for (int i = 0; i < MUESTRAS; i++) {
            generadas.add(generador.generar());
        }
        assertThat(generadas).hasSize(MUESTRAS);
    }

    @Test
    void generar_cumpleLargoAlfabetoYPolitica() {
        for (int i = 0; i < MUESTRAS; i++) {
            String password = generador.generar();

            assertThat(password).hasSize(GeneradorPasswordTemporal.LARGO);
            assertThat(password.chars())
                    .allMatch(c -> GeneradorPasswordTemporal.TODOS.indexOf(c) >= 0);
            assertThat(password).containsPattern("[A-Z]");
            assertThat(password).containsPattern("[a-z]");
            assertThat(password).containsPattern("[0-9]");
            assertThat(password).containsPattern("[^A-Za-z0-9]");
            assertThatCode(() -> PasswordValidator.validar(password)).doesNotThrowAnyException();
        }
    }

    @Test
    void generar_noUsaCaracteresAmbiguos() {
        for (int i = 0; i < MUESTRAS; i++) {
            assertThat(generador.generar()).doesNotContainPattern("[0Oo1lI]");
        }
    }
}
