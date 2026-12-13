package lat.jbluesoft.erpadmin.core.config;

import lat.jbluesoft.erpadmin.core.security.PasswordForceChangeInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final PasswordForceChangeInterceptor passwordForceChangeInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(passwordForceChangeInterceptor)
                .addPathPatterns("/**")
                // Recursos estáticos: los mismos que SecurityConfig deja públicos
                .excludePathPatterns("/css/**", "/js/**", "/img/**", "/fonts/**", "/webjars/**",
                        "/login", "/logout", "/error");
    }
}
