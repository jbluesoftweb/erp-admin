package lat.jbluesoft.erpadmin.core.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class TextoBusquedaTest {

    @ParameterizedTest(name = "\"{0}\" -> \"{1}\"")
    @CsvSource({
            "Peña,pena",
            "PEÑA,pena",
            "José Luis,jose luis",
            "HUAMÁN,huaman",
            "Güemes,guemes",
            "'  Ana   María  ',ana maria",
    })
    void normalizar_quitaTildesMayusculasYEspaciosDeMas(String entrada, String esperado) {
        assertThat(TextoBusqueda.normalizar(entrada)).isEqualTo(esperado);
    }

    @Test
    void normalizar_nulo_esVacio() {
        assertThat(TextoBusqueda.normalizar(null)).isEmpty();
    }

    @Test
    void contieneTodas_cadaPalabraEnCualquierOrden() {
        String texto = TextoBusqueda.normalizar("300000101 Peña Quispe José Luis");

        assertThat(TextoBusqueda.contieneTodas(texto, "pena")).isTrue();
        assertThat(TextoBusqueda.contieneTodas(texto, "jose pena")).isTrue();
        assertThat(TextoBusqueda.contieneTodas(texto, "00101")).isTrue();
        assertThat(TextoBusqueda.contieneTodas(texto, "pena rojas")).isFalse();
        assertThat(TextoBusqueda.contieneTodas(texto, "")).isFalse();
    }
}
