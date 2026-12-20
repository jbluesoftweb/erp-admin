package lat.jbluesoft.erpadmin.iam.controller;

import lat.jbluesoft.erpadmin.core.security.AlcanceSucursal;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetails;
import lat.jbluesoft.erpadmin.core.security.GeneradorPasswordTemporal;
import lat.jbluesoft.erpadmin.core.security.SesionesUsuario;
import lat.jbluesoft.erpadmin.core.security.TransaccionDePrueba;
import lat.jbluesoft.erpadmin.iam.model.RegistroSistema;
import lat.jbluesoft.erpadmin.iam.model.Rol;
import lat.jbluesoft.erpadmin.iam.model.Usuario;
import lat.jbluesoft.erpadmin.iam.repository.RegistroSistemaRepository;
import lat.jbluesoft.erpadmin.iam.repository.RolRepository;
import lat.jbluesoft.erpadmin.iam.repository.SistemaRepository;
import lat.jbluesoft.erpadmin.iam.repository.UsuarioRepository;
import lat.jbluesoft.erpadmin.iam.service.UsuarioService;
import lat.jbluesoft.erpadmin.iam.service.impl.UsuarioServiceImpl;
import lat.jbluesoft.erpadmin.rrhh.model.Departamento;
import lat.jbluesoft.erpadmin.rrhh.model.Empresa;
import lat.jbluesoft.erpadmin.rrhh.model.Personal;
import lat.jbluesoft.erpadmin.rrhh.repository.PersonalRepository;
import lat.jbluesoft.erpadmin.rrhh.service.DepartamentoService;
import lat.jbluesoft.erpadmin.rrhh.service.PersonalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Alta de usuario con transacciones reales de Spring (proxies de
 * {@code @Transactional} sobre el controlador y el servicio verdaderos) y
 * sin base de datos: los repositorios son simulados y el gestor de
 * transacciones es el de {@link TransaccionDePrueba}, que marca la
 * transacción compartida para rollback igual que uno real.
 *
 * Reproduce el fallo: con una transacción abierta en el controlador, un
 * email repetido acababa en UnexpectedRollbackException (500) en vez de
 * volver al formulario con el mensaje.
 */
@SpringJUnitConfig(UsuarioControllerTransaccionTest.Config.class)
@ExtendWith(OutputCaptureExtension.class)
class UsuarioControllerTransaccionTest {

    private static final String CODIGO = "300000009";
    private static final String EMAIL = "repetido@correo.test";
    private static final String MENSAJE = "El email " + EMAIL + " ya está en uso.";
    private static final int ID_ROL_DPTO = 3;

    private static final Empresa NORTE = new Empresa(1, "NORTE", "Sucursal Norte");
    private static final Departamento N1 = departamento(11, NORTE);
    private static final Rol ROL_DPTO = new Rol(ID_ROL_DPTO, "ADMIN_DPTO", "Administrador de Departamento");

    @Configuration
    @EnableTransactionManagement(proxyTargetClass = true)
    static class Config {
        @Bean PlatformTransactionManager transactionManager() { return TransaccionDePrueba.gestor(); }

        @Bean UsuarioRepository usuarioRepository() { return mock(UsuarioRepository.class); }
        @Bean PersonalRepository personalRepository() { return mock(PersonalRepository.class); }
        @Bean RegistroSistemaRepository registroSistemaRepository() { return mock(RegistroSistemaRepository.class); }
        @Bean RolRepository rolRepository() { return mock(RolRepository.class); }
        @Bean SistemaRepository sistemaRepository() { return mock(SistemaRepository.class); }
        @Bean PasswordEncoder passwordEncoder() { return mock(PasswordEncoder.class); }
        @Bean SesionesUsuario sesionesUsuario() { return mock(SesionesUsuario.class); }
        @Bean PersonalService personalService() { return mock(PersonalService.class); }
        @Bean DepartamentoService departamentoService() { return mock(DepartamentoService.class); }

        @Bean GeneradorPasswordTemporal generadorPasswordTemporal() { return new GeneradorPasswordTemporal(); }
        @Bean AlcanceSucursal alcanceSucursal(DepartamentoService d) { return new AlcanceSucursal(d); }

        @Bean
        UsuarioService usuarioService(UsuarioRepository u, PersonalRepository p, RegistroSistemaRepository r,
                                      RolRepository rol, SistemaRepository s, PasswordEncoder e,
                                      GeneradorPasswordTemporal g, SesionesUsuario ses) {
            return new UsuarioServiceImpl(u, p, r, rol, s, e, g, ses);
        }

        @Bean
        UsuarioController usuarioController(UsuarioService u, RolRepository r, PersonalService p, AlcanceSucursal a) {
            return new UsuarioController(u, r, p, a);
        }
    }

    @Autowired private UsuarioController controller;
    @Autowired private UsuarioService usuarioService;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PersonalRepository personalRepository;
    @Autowired private RolRepository rolRepository;
    @Autowired private PersonalService personalService;
    @Autowired private DepartamentoService departamentoService;

    /** Se pone a true si el servicio comprobó el email dentro de una transacción. */
    private final AtomicBoolean emailComprobadoEnTransaccion = new AtomicBoolean();

    @BeforeEach
    void preparar() {
        reset(usuarioRepository, personalRepository, rolRepository, personalService, departamentoService);

        Personal personal = personal();
        when(departamentoService.buscarPorId(N1.getIdDepartamento())).thenReturn(Optional.of(N1));
        when(rolRepository.findById(ID_ROL_DPTO)).thenReturn(Optional.of(ROL_DPTO));
        when(personalService.buscarPorCodigoConRelaciones(CODIGO)).thenReturn(Optional.of(personal));
        when(personalRepository.findByCodigo(CODIGO)).thenReturn(Optional.of(personal));
        when(usuarioRepository.findByCodigo(CODIGO)).thenReturn(Optional.empty());
        when(usuarioRepository.existsByEmail(EMAIL)).thenAnswer(invocacion -> {
            emailComprobadoEnTransaccion.set(TransactionSynchronizationManager.isActualTransactionActive());
            return true;
        });
    }

    @Test
    void elServicioLlevaElProxyTransaccionalReal() {
        assertThat(AopUtils.isAopProxy(usuarioService)).isTrue();
    }

    @Test
    void emailRepetido_vuelveAlFormularioConElMensaje() {
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String vista = crear(redirect);

        assertThat(vista).isEqualTo("redirect:/asistencia/usuarios/crear");
        assertThat(redirect.getFlashAttributes().get("error")).isEqualTo(MENSAJE);
        assertThat(emailComprobadoEnTransaccion).isTrue();
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
        verify(usuarioRepository, never()).save(any());
    }

    /**
     * El estado anterior: el controlador abría su propia transacción. Aquí se
     * simula envolviendo la llamada en una, y el resultado es el fallo
     * original. Demuestra que este montaje detecta el problema.
     */
    @Test
    void conTransaccionEnElControlador_elRechazoAcabaEnUnexpectedRollback() {
        TransactionTemplate comoAntes = new TransactionTemplate(TransaccionDePrueba.gestor());

        assertThatThrownBy(() -> comoAntes.execute(estado -> crear(new RedirectAttributesModelMap())))
                .isInstanceOf(UnexpectedRollbackException.class);
    }

    @Test
    void emailRepetido_registraElMotivoSinDatosPersonales(CapturedOutput salida) {
        crear(new RedirectAttributesModelMap());

        List<String> rechazos = salida.getAll().lines()
                .filter(linea -> linea.contains("Creación de usuario rechazada"))
                .toList();
        assertThat(rechazos).hasSize(1);
        assertThat(rechazos.get(0)).contains("WARN").contains("email en uso")
                .doesNotContain(EMAIL).doesNotContain(CODIGO);
    }

    private String crear(RedirectAttributesModelMap redirect) {
        return controller.crear(CODIGO, EMAIL, ID_ROL_DPTO, actor(),
                new ExtendedModelMap(), new MockHttpServletResponse(), redirect);
    }

    private static Personal personal() {
        Personal p = new Personal();
        p.setIdPersonal(9);
        p.setCodigo(CODIGO);
        p.setApPat("Apellido");
        p.setApMat("Materno");
        p.setNombres("Nombre");
        p.setDepartamento(N1);
        p.setEnabled(true);
        return p;
    }

    private static Departamento departamento(int id, Empresa empresa) {
        Departamento d = new Departamento();
        d.setIdDepartamento(id);
        d.setDescripcionCorta("N1");
        d.setEmpresa(empresa);
        return d;
    }

    /** ADMIN_SYS de N1. */
    private static CustomUserDetails actor() {
        Personal p = personal();
        p.setCodigo("300000001");
        Usuario usuario = new Usuario();
        usuario.setIdUsuario(1);
        usuario.setCodigo("300000001");
        usuario.setEnabled(true);
        usuario.setDebeCambiarPassword(false);
        usuario.setPersonal(p);
        Rol rol = new Rol();
        rol.setCodigo("ADMIN_SYS");
        RegistroSistema registro = new RegistroSistema();
        registro.setRol(rol);
        return new CustomUserDetails(usuario, List.of(registro));
    }
}
