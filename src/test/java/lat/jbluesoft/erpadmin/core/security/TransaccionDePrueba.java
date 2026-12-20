package lat.jbluesoft.erpadmin.core.security;

import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Transacción sin base de datos para pruebas unitarias: activa la
 * sincronización de Spring igual que una real, de modo que los
 * TransactionSynchronization#afterCommit registrados se ejecutan solo al
 * confirmar y nunca al revertir.
 */
public final class TransaccionDePrueba {

    private static final TransactionTemplate PLANTILLA = new TransactionTemplate(new GestorSinRecurso());

    private TransaccionDePrueba() {
    }

    /** Ejecuta la acción dentro de una transacción que confirma. */
    public static void confirmar(Runnable accion) {
        PLANTILLA.executeWithoutResult(estado -> accion.run());
    }

    /**
     * Ejecuta la acción y luego lanza un error dentro de la misma
     * transacción, que por eso se revierte.
     */
    public static void fallarDespuesDe(Runnable accion) {
        try {
            PLANTILLA.executeWithoutResult(estado -> {
                accion.run();
                throw new FalloSimulado();
            });
        } catch (FalloSimulado esperado) {
            // la transacción se revirtió
        }
    }

    private static final class FalloSimulado extends RuntimeException {
    }

    private static final class GestorSinRecurso extends AbstractPlatformTransactionManager {
        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }
    }
}
