package lat.jbluesoft.erpadmin.core;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Ningún controlador abre una transacción de escritura.
 *
 * Si un método de controlador tiene @Transactional y llama a un servicio
 * @Transactional que lanza una excepción, la transacción compartida queda
 * marcada para rollback; si además el controlador la atrapa para mostrar un
 * mensaje, confirmarla al salir da UnexpectedRollbackException (500). Que
 * haya un catch no se puede ver por reflexión, así que la regla es más
 * simple: en un @Controller solo se admite @Transactional(readOnly = true),
 * salvo las excepciones de {@link #PERMITIDOS}. Las transacciones de
 * escritura van en los servicios.
 */
class ControladoresSinTransaccionTest {

    private static final String PAQUETE_BASE = "lat.jbluesoft.erpadmin";

    /**
     * Excepciones permitidas, "Clase#metodo" -> justificación. Cada entrada
     * debe explicar por qué ese método necesita una transacción de escritura
     * propia y por qué no atrapa excepciones de los servicios que llama.
     * Hoy no hay ninguna.
     */
    private static final Map<String, String> PERMITIDOS = Map.of();

    @Test
    void ningunControladorTieneTransaccionDeEscritura() throws Exception {
        List<String> infractores = new ArrayList<>();

        for (Class<?> controlador : controladores()) {
            if (esDeEscritura(controlador)) {
                infractores.add(controlador.getName() + " (anotación en la clase)");
            }
            for (Method metodo : controlador.getDeclaredMethods()) {
                String clave = controlador.getSimpleName() + "#" + metodo.getName();
                if (esDeEscritura(metodo) && !PERMITIDOS.containsKey(clave)) {
                    infractores.add(clave);
                }
            }
        }

        assertThat(infractores)
                .as("Métodos de @Controller con @Transactional sin readOnly = true. Quita la anotación "
                        + "y deja la transacción en el servicio, o añádelo a PERMITIDOS con su justificación.")
                .isEmpty();
    }

    @Test
    void lasExcepcionesPermitidasExistenYEstanJustificadas() throws Exception {
        Set<String> metodos = new HashSet<>();
        for (Class<?> controlador : controladores()) {
            for (Method metodo : controlador.getDeclaredMethods()) {
                metodos.add(controlador.getSimpleName() + "#" + metodo.getName());
            }
        }
        PERMITIDOS.forEach((clave, motivo) -> {
            assertThat(metodos).as("PERMITIDOS nombra un método que no existe").contains(clave);
            assertThat(motivo).as("Justificación de " + clave).isNotBlank();
        });
    }

    /** El escaneo encuentra los controladores conocidos: la regla no pasa por no ver nada. */
    @Test
    void elEscaneoEncuentraLosControladores() throws Exception {
        assertThat(controladores()).extracting(Class::getSimpleName)
                .contains("UsuarioController", "PersonalController",
                        "RegistroDiarioController", "AlmuerzoController");
    }

    private static List<Class<?>> controladores() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider escaner = new ClassPathScanningCandidateComponentProvider(false);
        escaner.addIncludeFilter(new AnnotationTypeFilter(Controller.class));
        List<Class<?>> clases = new ArrayList<>();
        for (BeanDefinition definicion : escaner.findCandidateComponents(PAQUETE_BASE)) {
            clases.add(Class.forName(definicion.getBeanClassName()));
        }
        return clases;
    }

    /**
     * @Transactional de Spring sin readOnly = true (también como
     * meta-anotación), o cualquier jakarta.transaction.Transactional, que no
     * tiene modo de solo lectura.
     */
    private static boolean esDeEscritura(AnnotatedElement elemento) {
        Transactional spring = AnnotatedElementUtils.findMergedAnnotation(elemento, Transactional.class);
        if (spring != null && !spring.readOnly()) {
            return true;
        }
        for (Annotation anotacion : elemento.getAnnotations()) {
            if (anotacion.annotationType().getName().equals("jakarta.transaction.Transactional")) {
                return true;
            }
        }
        return false;
    }
}
