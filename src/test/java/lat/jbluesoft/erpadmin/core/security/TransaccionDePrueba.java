package lat.jbluesoft.erpadmin.core.security;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.SmartTransactionObject;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Transacción sin base de datos para pruebas unitarias: activa la
 * sincronización de Spring igual que una real, de modo que los
 * TransactionSynchronization#afterCommit registrados se ejecutan solo al
 * confirmar y nunca al revertir.
 *
 * Una transacción interna (REQUIRED) participa en la externa como con una
 * base real: si falla, marca la compartida para rollback, y confirmar luego
 * la externa lanza UnexpectedRollbackException.
 */
public final class TransaccionDePrueba {

    private static final GestorSinRecurso GESTOR = new GestorSinRecurso();
    private static final TransactionTemplate PLANTILLA = new TransactionTemplate(GESTOR);

    private TransaccionDePrueba() {
    }

    /** El gestor de transacciones, para montar un contexto de Spring sin base de datos. */
    public static PlatformTransactionManager gestor() {
        return GESTOR;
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

    /** Estado compartido por la transacción externa y las que participan en ella. */
    private static final class Compartida {
        boolean soloRollback;
    }

    private static final class Transaccion implements SmartTransactionObject {
        Compartida compartida;

        @Override
        public boolean isRollbackOnly() {
            return compartida != null && compartida.soloRollback;
        }

        @Override
        public void flush() {
        }
    }

    private static final class GestorSinRecurso extends AbstractPlatformTransactionManager {

        @Override
        protected Object doGetTransaction() {
            Transaccion transaccion = new Transaccion();
            transaccion.compartida = (Compartida) TransactionSynchronizationManager.getResource(this);
            return transaccion;
        }

        @Override
        protected boolean isExistingTransaction(Object transaction) {
            return ((Transaccion) transaction).compartida != null;
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            Compartida compartida = new Compartida();
            ((Transaccion) transaction).compartida = compartida;
            TransactionSynchronizationManager.bindResource(this, compartida);
        }

        @Override
        protected void doSetRollbackOnly(DefaultTransactionStatus status) {
            ((Transaccion) status.getTransaction()).compartida.soloRollback = true;
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }

        @Override
        protected void doCleanupAfterCompletion(Object transaction) {
            TransactionSynchronizationManager.unbindResourceIfPossible(this);
        }
    }
}
