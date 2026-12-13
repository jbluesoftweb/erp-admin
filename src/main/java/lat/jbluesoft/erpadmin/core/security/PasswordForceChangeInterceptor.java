package lat.jbluesoft.erpadmin.core.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Si el usuario autenticado todavía tiene una contraseña temporal
 * (usuario.debe_cambiar_password = true, tras un alta o un reinicio), lo
 * redirige a la pantalla de cambio de contraseña, bloqueando el acceso a
 * cualquier otra pantalla del sistema.
 *
 * Lee la marca del usuario cargado al iniciar sesión. No hay bucle tras el
 * cambio: POST /mi-password cierra la sesión y el siguiente login vuelve a
 * leer el usuario de la base, ya con la marca en false.
 */
@Component
public class PasswordForceChangeInterceptor implements HandlerInterceptor {

    static final String RUTA_CAMBIO_PASSWORD = "/asistencia/usuarios/mi-password";

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {

        String uri = request.getRequestURI();

        // Rutas siempre permitidas, aunque deba cambiar la contraseña
        if (uri.startsWith(RUTA_CAMBIO_PASSWORD)
                || uri.equals("/login")
                || uri.equals("/logout")
                || uri.startsWith("/css/")
                || uri.startsWith("/js/")
                || uri.startsWith("/img/")
                || uri.startsWith("/fonts/")
                || uri.startsWith("/webjars/")) {
            return true;
        }

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof CustomUserDetails userDetails)) {
            return true;
        }

        if (Boolean.TRUE.equals(userDetails.getUsuario().getDebeCambiarPassword())) {
            response.sendRedirect(RUTA_CAMBIO_PASSWORD);
            return false;
        }

        return true;
    }
}
