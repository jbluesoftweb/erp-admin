package lat.jbluesoft.erpadmin.core.security;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Cierra las sesiones abiertas de un usuario cuando cambia algo que la
 * sesión tiene guardado (roles, departamento, estado). La próxima petición
 * de esa sesión la envía a /login?expired=true.
 *
 * <p>El registro de sesiones vive en memoria (SessionRegistryImpl): solo ve
 * las sesiones de esta instancia de la aplicación.</p>
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SesionesUsuario {

    private final SessionRegistry sessionRegistry;

    /**
     * Expira ahora todas las sesiones del usuario. Compara por
     * {@code getUsername()}, porque CustomUserDetails no redefine
     * equals/hashCode y cada inicio de sesión registra un principal distinto.
     * Si el usuario no tiene sesiones, no hace nada.
     */
    public void cerrarSesiones(String codigoUsuario) {
        if (codigoUsuario == null) {
            return;
        }
        int cerradas = 0;
        for (Object principal : sessionRegistry.getAllPrincipals()) {
            if (principal instanceof UserDetails ud && codigoUsuario.equals(ud.getUsername())) {
                for (SessionInformation sesion : sessionRegistry.getAllSessions(principal, false)) {
                    sesion.expireNow();
                    cerradas++;
                }
            }
        }
        if (cerradas > 0) {
            log.info("Sesiones cerradas para el usuario {}: {}", codigoUsuario, cerradas);
        }
    }

    /**
     * Cierra las sesiones del usuario cuando la transacción en curso confirme.
     * Si la transacción se revierte, no cierra nada. Sin transacción activa
     * (el cambio ya está guardado) las cierra en el acto.
     */
    public void cerrarSesionesTrasConfirmar(String codigoUsuario) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            cerrarSesiones(codigoUsuario);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                cerrarSesiones(codigoUsuario);
            }
        });
    }
}
