package lat.jbluesoft.erpadmin.rrhh.controller;

import jakarta.servlet.RequestDispatcher;
import lat.jbluesoft.erpadmin.core.config.PaginaErrorResolver;
import lat.jbluesoft.erpadmin.core.config.SecurityConfig;
import lat.jbluesoft.erpadmin.core.security.AccesoFueraDeSucursalException;
import lat.jbluesoft.erpadmin.core.security.AlcanceSucursal;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetails;
import lat.jbluesoft.erpadmin.core.security.CustomUserDetailsService;
import lat.jbluesoft.erpadmin.core.service.EtiquetaService;
import lat.jbluesoft.erpadmin.core.util.MensajesError;
import lat.jbluesoft.erpadmin.iam.model.RegistroSistema;
import lat.jbluesoft.erpadmin.iam.model.Rol;
import lat.jbluesoft.erpadmin.iam.model.Usuario;
import lat.jbluesoft.erpadmin.rrhh.model.Departamento;
import lat.jbluesoft.erpadmin.rrhh.model.Empresa;
import lat.jbluesoft.erpadmin.rrhh.model.Especialidad;
import lat.jbluesoft.erpadmin.rrhh.model.Nivel;
import lat.jbluesoft.erpadmin.rrhh.model.Personal;
import lat.jbluesoft.erpadmin.rrhh.model.TipoPersonal;
import lat.jbluesoft.erpadmin.rrhh.service.DepartamentoService;
import lat.jbluesoft.erpadmin.rrhh.service.EspecialidadService;
import lat.jbluesoft.erpadmin.rrhh.service.NivelService;
import lat.jbluesoft.erpadmin.rrhh.service.PersonalConRegistrosException;
import lat.jbluesoft.erpadmin.rrhh.service.PersonalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Gestión de personal con dos sucursales ficticias, sin base de datos:
 * NORTE (departamentos N1, N2), SUR (S1) y SIN_EMPRESA (SIN_DPTO). Se usa el
 * AlcanceSucursal real sobre un DepartamentoService simulado.
 *
 * Quien actúa está en N1 (NORTE) o en S1 (SUR, para la simetría).
 */
@WebMvcTest(PersonalController.class)
@Import({SecurityConfig.class, AlcanceSucursal.class, PaginaErrorResolver.class})
class PersonalControllerTest {

    private static final String SYS = "ADMIN_SYS";
    private static final String APP = "ADMIN_APP";
    private static final String DPTO = "ADMIN_DPTO";

    private static final int ID_NORTE = 1;
    private static final int ID_SUR = 2;

    private static final int ID_N1 = 11;
    private static final int ID_N2 = 12;
    private static final int ID_S1 = 21;
    private static final int ID_SIN_DPTO = 31;
    private static final int ID_DPTO_INEXISTENTE = 99;

    private static final int ID_P_N1 = 101;
    private static final int ID_P_N2 = 102;
    private static final int ID_P_S1 = 201;
    private static final int ID_P_SIN = 301;
    private static final int ID_P_SIN_DESHABILITADO = 302;
    private static final int ID_P_INEXISTENTE = 999;

    private static final String SECRETO = "detalle interno: tabla rrhh.personal";
    private static final String AVISO_REGISTROS =
            "PERSONA tiene un registro en N1 para el/los día(s): 2026-12-14. Elimine ese(esos) registro(s) antes de cambiar de departamento.";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean private PersonalService personalService;
    @MockitoBean private DepartamentoService departamentoService;
    @MockitoBean private NivelService nivelService;
    @MockitoBean private EspecialidadService especialidadService;
    @MockitoBean private EtiquetaService etiquetaService;
    @MockitoBean private CustomUserDetailsService customUserDetailsService;

    private final Empresa norte = new Empresa(ID_NORTE, "NORTE", "Sucursal Norte");
    private final Empresa sur = new Empresa(ID_SUR, "SUR", "Sucursal Sur");
    private final Empresa sinEmpresa = new Empresa(3, Empresa.SIN_EMPRESA, "Sin empresa");

    private final Departamento n1 = departamento(ID_N1, "N1", norte);
    private final Departamento n2 = departamento(ID_N2, "N2", norte);
    private final Departamento s1 = departamento(ID_S1, "S1", sur);
    private final Departamento sinDpto = departamento(ID_SIN_DPTO, "SIN_DPTO", sinEmpresa);

    private final TipoPersonal tipo = new TipoPersonal();
    private final Nivel nivel = new Nivel();
    private final Especialidad especialidad = new Especialidad();

    private final Map<Integer, Personal> personas = new HashMap<>();

    @BeforeEach
    void preparar() {
        for (Departamento d : List.of(n1, n2, s1, sinDpto)) {
            when(departamentoService.buscarPorId(d.getIdDepartamento())).thenReturn(Optional.of(d));
        }
        when(departamentoService.listarPorEmpresa(ID_NORTE)).thenReturn(List.of(n1, n2));
        when(departamentoService.listarPorEmpresa(ID_SUR)).thenReturn(List.of(s1));
        when(departamentoService.buscarPorDescripcionCorta("SIN_DPTO")).thenReturn(Optional.of(sinDpto));

        tipo.setIdTipoPersonal(1);
        tipo.setDescripcionCorta("TP");
        tipo.setDescripcionLarga("Tipo");
        nivel.setIdNivel(5);
        nivel.setDescripcionCorta("NIV");
        nivel.setDescripcionLarga("Nivel");
        nivel.setTipoPersonal(tipo);
        especialidad.setIdEspecialidad(6);
        especialidad.setDescripcionCorta("ESP");
        especialidad.setDescripcionLarga("Especialidad");
        especialidad.setTipoPersonal(tipo);
        when(nivelService.buscarPorId(5)).thenReturn(Optional.of(nivel));
        when(especialidadService.buscarPorId(6)).thenReturn(Optional.of(especialidad));
        when(nivelService.listarTodos()).thenReturn(List.of(nivel));
        when(especialidadService.listarTodas()).thenReturn(List.of(especialidad));
        when(nivelService.listarTipoPersonales()).thenReturn(List.of(tipo));

        // Otro nivel y otra especialidad válidos, para comprobar que ADMIN_DPTO no los cambia
        Nivel otroNivel = new Nivel();
        otroNivel.setIdNivel(7);
        otroNivel.setTipoPersonal(tipo);
        Especialidad otraEspecialidad = new Especialidad();
        otraEspecialidad.setIdEspecialidad(8);
        otraEspecialidad.setTipoPersonal(tipo);
        when(nivelService.buscarPorId(7)).thenReturn(Optional.of(otroNivel));
        when(especialidadService.buscarPorId(8)).thenReturn(Optional.of(otraEspecialidad));

        persona(ID_P_N1, "300000101", n1, true);
        persona(ID_P_N2, "300000102", n2, true);
        persona(ID_P_S1, "400000201", s1, true);
        persona(ID_P_SIN, "500000301", sinDpto, true);
        persona(ID_P_SIN_DESHABILITADO, "500000302", sinDpto, false);
    }

    // =============================================
    // LISTAR
    // =============================================

    static Stream<Arguments> adminsPorSucursal() {
        return Stream.of(
                Arguments.of(SYS, ID_N1, ID_NORTE),
                Arguments.of(APP, ID_N1, ID_NORTE),
                Arguments.of(SYS, ID_S1, ID_SUR),
                Arguments.of(APP, ID_S1, ID_SUR));
    }

    @ParameterizedTest(name = "{0} de {1}: sin filtro ve toda su sucursal")
    @MethodSource("adminsPorSucursal")
    void listar_adminSinFiltro_veTodaSuSucursal(String rol, int idDepto, int idEmpresa) throws Exception {
        mockMvc.perform(get("/personal/listar").with(user(actor(rol, idDepto))))
                .andExpect(status().isOk())
                .andExpect(model().attribute("departamentos", departamentoService.listarPorEmpresa(idEmpresa)));

        verify(personalService).listarPorEmpresaOrdenadoAntiguedad(idEmpresa);
    }

    @ParameterizedTest(name = "{0}: filtro de un departamento propio")
    @ValueSource(strings = {SYS, APP})
    void listar_adminConFiltroPropio_listaEseDepartamento(String rol) throws Exception {
        mockMvc.perform(get("/personal/listar").param("idDepartamento", String.valueOf(ID_N2))
                        .with(user(actor(rol, ID_N1))))
                .andExpect(status().isOk())
                .andExpect(model().attribute("idDepartamentoSeleccionada", ID_N2));

        verify(personalService).listarPorDepartamentoConRelaciones(ID_N2);
    }

    static Stream<Arguments> filtrosAjenos() {
        return Stream.of(
                Arguments.of(SYS, ID_N1, ID_S1, null),
                Arguments.of(APP, ID_N1, ID_S1, null),
                Arguments.of(SYS, ID_N1, ID_SIN_DPTO, null),
                Arguments.of(APP, ID_N1, ID_DPTO_INEXISTENTE, null),
                Arguments.of(SYS, ID_S1, ID_N2, null),
                Arguments.of(APP, ID_S1, ID_N1, null),
                // Con búsqueda el filtro ajeno también se rechaza
                Arguments.of(SYS, ID_N1, ID_S1, "PEREZ"),
                Arguments.of(APP, ID_N1, ID_DPTO_INEXISTENTE, "PEREZ"));
    }

    @ParameterizedTest(name = "{0} de {1}: filtro {2} (buscar={3}) -> 403")
    @MethodSource("filtrosAjenos")
    void listar_adminConFiltroAjenoOInexistente_403(String rol, int idDepto, int filtro, String buscar) throws Exception {
        MockHttpServletRequestBuilder peticion = get("/personal/listar")
                .param("idDepartamento", String.valueOf(filtro))
                .with(user(actor(rol, idDepto)));
        if (buscar != null) {
            peticion.param("buscar", buscar);
        }

        mockMvc.perform(peticion).andExpect(es403());

        verify(personalService, never()).listarPorDepartamentoConRelaciones(anyInt());
        verify(personalService, never()).listarPorEmpresaOrdenadoAntiguedad(anyInt());
        verify(personalService, never()).buscarPorCodigoONombreEnEmpresa(anyString(), anyInt());
    }

    @Test
    void listar_filtroInexistente_respondeIgualQueAjeno() throws Exception {
        MvcResult ajeno = mockMvc.perform(get("/personal/listar").param("idDepartamento", String.valueOf(ID_S1))
                .with(user(actor(SYS, ID_N1)))).andReturn();
        MvcResult inexistente = mockMvc.perform(get("/personal/listar").param("idDepartamento", String.valueOf(ID_DPTO_INEXISTENTE))
                .with(user(actor(SYS, ID_N1)))).andReturn();

        assertMismaRespuesta(inexistente, ajeno);
    }

    @ParameterizedTest(name = "{0}: la búsqueda se limita a su sucursal")
    @ValueSource(strings = {SYS, APP})
    void listar_adminConBusqueda_buscaSoloEnSuSucursal(String rol) throws Exception {
        mockMvc.perform(get("/personal/listar").param("buscar", " PEREZ ").with(user(actor(rol, ID_S1))))
                .andExpect(status().isOk());

        verify(personalService).buscarPorCodigoONombreEnEmpresa("PEREZ", ID_SUR);
    }

    @Test
    void listar_adminDpto_soloSuDepartamentoEIgnoraElFiltro() throws Exception {
        mockMvc.perform(get("/personal/listar").param("idDepartamento", String.valueOf(ID_S1))
                        .with(user(actor(DPTO, ID_N1))))
                .andExpect(status().isOk())
                .andExpect(model().attribute("departamentos", List.of(n1)))
                .andExpect(model().attribute("esAdminDepto", true));

        verify(personalService).listarPorDepartamentoConRelaciones(ID_N1);
        verify(personalService, never()).listarPorDepartamentoConRelaciones(ID_S1);
    }

    @Test
    void listar_adminDptoConBusqueda_soloSuDepartamento() throws Exception {
        when(personalService.buscarPorCodigoONombreEnEmpresa("APELLIDO", ID_NORTE))
                .thenReturn(List.of(personas.get(ID_P_N1), personas.get(ID_P_N2)));

        mockMvc.perform(get("/personal/listar").param("buscar", "APELLIDO").with(user(actor(DPTO, ID_N1))))
                .andExpect(status().isOk())
                .andExpect(model().attribute("listaPersonal", List.of(personas.get(ID_P_N1))));
    }

    @ParameterizedTest(name = "{0} en SIN_EMPRESA o sin departamento: 403")
    @ValueSource(strings = {SYS, APP, DPTO})
    void listar_actorSinSucursal_403(String rol) throws Exception {
        mockMvc.perform(get("/personal/listar").with(user(actor(rol, ID_SIN_DPTO)))).andExpect(es403());
        mockMvc.perform(get("/personal/listar").with(user(actor(rol, ID_DPTO_INEXISTENTE)))).andExpect(es403());
    }

    // =============================================
    // AGREGAR Y BUSCAR
    // =============================================

    @ParameterizedTest(name = "{0} de {1}: agregar ofrece los destinos de su sucursal")
    @MethodSource("adminsPorSucursal")
    void agregar_ofreceDestinosDeSuSucursal(String rol, int idDepto, int idEmpresa) throws Exception {
        mockMvc.perform(get("/personal/agregar").with(user(actor(rol, idDepto))))
                .andExpect(status().isOk())
                .andExpect(model().attribute("departamentos", departamentoService.listarPorEmpresa(idEmpresa)));
    }

    @ParameterizedTest(name = "{0} de {1}: la búsqueda sigue solo en SIN_EMPRESA")
    @MethodSource("adminsPorSucursal")
    void buscar_soloIncorporablesDeSinEmpresaYDestinosPropios(String rol, int idDepto, int idEmpresa) throws Exception {
        // Aunque el servicio devolviera algo fuera de SIN_EMPRESA o deshabilitado, no se muestra
        when(personalService.buscarEnSinEmpresa("APELLIDO")).thenReturn(List.of(
                personas.get(ID_P_SIN), personas.get(ID_P_SIN_DESHABILITADO),
                personas.get(ID_P_N1), personas.get(ID_P_S1)));

        mockMvc.perform(post("/personal/buscar").with(csrf()).param("query", " APELLIDO ")
                        .with(user(actor(rol, idDepto))))
                .andExpect(status().isOk())
                .andExpect(model().attribute("resultados", List.of(personas.get(ID_P_SIN))))
                .andExpect(model().attribute("departamentos", departamentoService.listarPorEmpresa(idEmpresa)));

        verify(personalService).buscarEnSinEmpresa("APELLIDO");
    }

    @Test
    void agregarYBuscar_adminDpto_403() throws Exception {
        mockMvc.perform(get("/personal/agregar").with(user(actor(DPTO, ID_N1)))).andExpect(es403());
        mockMvc.perform(post("/personal/buscar").with(csrf()).param("query", "X")
                .with(user(actor(DPTO, ID_N1)))).andExpect(es403());
        verify(personalService, never()).buscarEnSinEmpresa(anyString());
    }

    // =============================================
    // ASIGNAR
    // =============================================

    static Stream<Arguments> asignacionesPermitidas() {
        return Stream.of(
                Arguments.of(SYS, ID_N1, ID_N2),
                Arguments.of(APP, ID_N1, ID_N1),
                Arguments.of(SYS, ID_S1, ID_S1),
                Arguments.of(APP, ID_S1, ID_S1));
    }

    @ParameterizedTest(name = "{0} de {1}: incorpora a {2}")
    @MethodSource("asignacionesPermitidas")
    void asignar_incorporableADestinoPropio_actualiza(String rol, int idDepto, int destino) throws Exception {
        mockMvc.perform(asignar(rol, idDepto, ID_P_SIN, destino))
                .andExpect(redirectedUrl("/personal/listar"))
                .andExpect(flash().attributeExists("success"));

        Personal actualizado = capturarActualizar();
        assertThat(actualizado.getIdPersonal()).isEqualTo(ID_P_SIN);
        assertThat(actualizado.getDepartamento().getIdDepartamento()).isEqualTo(destino);
    }

    static Stream<Arguments> destinosAjenos() {
        return Stream.of(
                Arguments.of(SYS, ID_N1, ID_S1),
                Arguments.of(APP, ID_N1, ID_S1),
                Arguments.of(SYS, ID_N1, ID_SIN_DPTO),
                Arguments.of(APP, ID_N1, ID_DPTO_INEXISTENTE),
                Arguments.of(SYS, ID_S1, ID_N1),
                Arguments.of(APP, ID_S1, ID_N2));
    }

    @ParameterizedTest(name = "{0} de {1}: incorporar a {2} -> 403")
    @MethodSource("destinosAjenos")
    void asignar_destinoAjenoOInexistente_403(String rol, int idDepto, int destino) throws Exception {
        mockMvc.perform(asignar(rol, idDepto, ID_P_SIN, destino)).andExpect(es403());
        verify(personalService, never()).actualizar(any());
    }

    static Stream<Arguments> personasNoDisponibles() {
        List<Arguments> casos = new ArrayList<>();
        for (String rol : List.of(SYS, APP)) {
            casos.add(Arguments.of(rol, ID_P_N1));                  // ya es de su sucursal
            casos.add(Arguments.of(rol, ID_P_S1));                  // de otra sucursal
            casos.add(Arguments.of(rol, ID_P_SIN_DESHABILITADO));   // deshabilitada
            casos.add(Arguments.of(rol, ID_P_INEXISTENTE));         // no existe
        }
        return casos.stream();
    }

    @ParameterizedTest(name = "{0}: persona {1} no disponible")
    @MethodSource("personasNoDisponibles")
    void asignar_personaNoDisponible_mismoMensajeSinCambios(String rol, int idPersonal) throws Exception {
        MvcResult resultado = mockMvc.perform(asignar(rol, ID_N1, idPersonal, ID_N2))
                .andExpect(redirectedUrl("/personal/agregar"))
                .andExpect(flash().attribute("error", "Esa persona no está disponible para incorporar."))
                .andReturn();

        MvcResult referencia = mockMvc.perform(asignar(rol, ID_N1, ID_P_INEXISTENTE, ID_N2)).andReturn();
        assertMismaRespuesta(resultado, referencia);
        verify(personalService, never()).actualizar(any());
    }

    @Test
    void asignar_conRegistrosDeAsistencia_muestraElAviso() throws Exception {
        when(personalService.actualizar(any())).thenThrow(new PersonalConRegistrosException(AVISO_REGISTROS));

        mockMvc.perform(asignar(APP, ID_N1, ID_P_SIN, ID_N2))
                .andExpect(redirectedUrl("/personal/agregar"))
                .andExpect(flash().attribute("error", AVISO_REGISTROS));
    }

    @Test
    void asignar_errorInterno_mensajeGenericoSinDetalle() throws Exception {
        when(personalService.actualizar(any())).thenThrow(new IllegalStateException(SECRETO));

        mockMvc.perform(asignar(SYS, ID_N1, ID_P_SIN, ID_N2))
                .andExpect(redirectedUrl("/personal/agregar"))
                .andExpect(flash().attribute("error", MensajesError.GENERICO));
    }

    @Test
    void asignar_rechazoDentroDelTry_noSeTraga() throws Exception {
        when(personalService.actualizar(any())).thenThrow(new AccesoFueraDeSucursalException());

        mockMvc.perform(asignar(SYS, ID_N1, ID_P_SIN, ID_N2)).andExpect(es403());
    }

    @Test
    void asignar_adminDpto_403() throws Exception {
        mockMvc.perform(asignar(DPTO, ID_N1, ID_P_SIN, ID_N1)).andExpect(es403());
        verify(personalService, never()).actualizar(any());
    }

    // =============================================
    // REGISTRAR
    // =============================================

    @ParameterizedTest(name = "{0} de {1}: registrar ofrece los departamentos de su sucursal")
    @MethodSource("adminsPorSucursal")
    void mostrarRegistrar_ofreceDepartamentosDeSuSucursal(String rol, int idDepto, int idEmpresa) throws Exception {
        mockMvc.perform(get("/personal/registrar").with(user(actor(rol, idDepto))))
                .andExpect(status().isOk())
                .andExpect(model().attribute("departamentos", departamentoService.listarPorEmpresa(idEmpresa)));
    }

    @ParameterizedTest(name = "{0} de {1}: registra en {2}")
    @MethodSource("asignacionesPermitidas")
    void registrar_enDepartamentoPropio_guarda(String rol, int idDepto, int destino) throws Exception {
        mockMvc.perform(registrar(rol, idDepto, destino, "600000001", "12345678"))
                .andExpect(redirectedUrl("/personal/listar"))
                .andExpect(flash().attributeExists("success"));

        ArgumentCaptor<Personal> captor = ArgumentCaptor.forClass(Personal.class);
        verify(personalService).guardar(captor.capture());
        assertThat(captor.getValue().getDepartamento().getIdDepartamento()).isEqualTo(destino);
    }

    @ParameterizedTest(name = "{0} de {1}: registrar en {2} -> 403")
    @MethodSource("destinosAjenos")
    void registrar_departamentoAjenoOInexistente_403(String rol, int idDepto, int destino) throws Exception {
        mockMvc.perform(registrar(rol, idDepto, destino, "600000001", "12345678")).andExpect(es403());
        verify(personalService, never()).guardar(any());
    }

    @ParameterizedTest(name = "código ya registrado por la persona {0}: no revela nombre ni sucursal")
    @ValueSource(ints = {ID_P_N1, ID_P_S1, ID_P_SIN})
    void registrar_codigoExistente_noRevelaNombreNiSucursal(int idExistente) throws Exception {
        Personal existente = personas.get(idExistente);
        when(personalService.buscarPorCodigo(existente.getCodigo())).thenReturn(Optional.of(existente));

        MvcResult resultado = mockMvc.perform(registrar(APP, ID_N1, ID_N2, existente.getCodigo(), "12345678"))
                .andExpect(redirectedUrl("/personal/registrar"))
                .andReturn();

        String mensaje = (String) resultado.getFlashMap().get("error");
        assertThat(mensaje).isEqualTo(PersonalController.CODIGO_YA_REGISTRADO);
        assertSinDatosDe(mensaje, existente);
        verify(personalService, never()).guardar(any());
    }

    @ParameterizedTest(name = "DNI ya registrado por la persona {0}: no revela nombre ni sucursal")
    @ValueSource(ints = {ID_P_N1, ID_P_S1, ID_P_SIN})
    void registrar_dniExistente_noRevelaNombreNiSucursal(int idExistente) throws Exception {
        Personal existente = personas.get(idExistente);
        when(personalService.buscarPorDni(existente.getDni())).thenReturn(Optional.of(existente));

        MvcResult resultado = mockMvc.perform(registrar(SYS, ID_N1, ID_N2, "600000001", existente.getDni()))
                .andExpect(redirectedUrl("/personal/registrar"))
                .andReturn();

        String mensaje = (String) resultado.getFlashMap().get("error");
        assertThat(mensaje).isEqualTo(PersonalController.DNI_YA_REGISTRADO);
        assertSinDatosDe(mensaje, existente);
        verify(personalService, never()).guardar(any());
    }

    @Test
    void registrar_codigoExistente_mismaRespuestaSeaDeLaSucursalQueSea() throws Exception {
        for (Personal p : List.of(personas.get(ID_P_N1), personas.get(ID_P_S1), personas.get(ID_P_SIN))) {
            when(personalService.buscarPorCodigo(p.getCodigo())).thenReturn(Optional.of(p));
        }
        MvcResult propia = mockMvc.perform(registrar(SYS, ID_N1, ID_N2, personas.get(ID_P_N1).getCodigo(), "1")).andReturn();
        MvcResult ajena = mockMvc.perform(registrar(SYS, ID_N1, ID_N2, personas.get(ID_P_S1).getCodigo(), "1")).andReturn();
        MvcResult sin = mockMvc.perform(registrar(SYS, ID_N1, ID_N2, personas.get(ID_P_SIN).getCodigo(), "1")).andReturn();

        assertMismaRespuesta(ajena, propia);
        assertMismaRespuesta(sin, propia);
    }

    @Test
    void registrar_errorInterno_mensajeGenericoSinDetalle() throws Exception {
        when(personalService.guardar(any())).thenThrow(new IllegalArgumentException(SECRETO));

        mockMvc.perform(registrar(SYS, ID_N1, ID_N2, "600000001", "12345678"))
                .andExpect(redirectedUrl("/personal/registrar"))
                .andExpect(flash().attribute("error", MensajesError.GENERICO));
    }

    @Test
    void registrar_adminDpto_403() throws Exception {
        mockMvc.perform(get("/personal/registrar").with(user(actor(DPTO, ID_N1)))).andExpect(es403());
        mockMvc.perform(registrar(DPTO, ID_N1, ID_N1, "600000001", "12345678")).andExpect(es403());
        verify(personalService, never()).guardar(any());
    }

    // =============================================
    // EDITAR (GET)
    // =============================================

    static Stream<Arguments> edicionesPermitidas() {
        return Stream.of(
                Arguments.of(SYS, ID_N1, ID_P_N1),
                Arguments.of(SYS, ID_N1, ID_P_N2),
                Arguments.of(APP, ID_N1, ID_P_N2),
                Arguments.of(DPTO, ID_N1, ID_P_N1),
                Arguments.of(SYS, ID_S1, ID_P_S1),
                Arguments.of(APP, ID_S1, ID_P_S1));
    }

    @ParameterizedTest(name = "{0} de {1}: ve la edición de {2}")
    @MethodSource("edicionesPermitidas")
    void verEditar_personaPropia_ok(String rol, int idDepto, int idPersonal) throws Exception {
        mockMvc.perform(get("/personal/editar/{id}", idPersonal).with(user(actor(rol, idDepto))))
                .andExpect(status().isOk())
                .andExpect(view().name("personal/editar-persona"))
                .andExpect(model().attribute("personal", personas.get(idPersonal)))
                .andExpect(model().attribute("esAdminDepto", DPTO.equals(rol)));
    }

    static Stream<Arguments> personasAjenas() {
        return Stream.of(
                Arguments.of(SYS, ID_N1, ID_P_S1),
                Arguments.of(APP, ID_N1, ID_P_S1),
                Arguments.of(DPTO, ID_N1, ID_P_S1),
                Arguments.of(DPTO, ID_N1, ID_P_N2),      // otro departamento de su sucursal
                Arguments.of(SYS, ID_N1, ID_P_SIN),
                Arguments.of(APP, ID_N1, ID_P_SIN),
                Arguments.of(SYS, ID_N1, ID_P_INEXISTENTE),
                Arguments.of(APP, ID_N1, ID_P_INEXISTENTE),
                Arguments.of(DPTO, ID_N1, ID_P_INEXISTENTE),
                Arguments.of(SYS, ID_S1, ID_P_N1),
                Arguments.of(APP, ID_S1, ID_P_N2));
    }

    @ParameterizedTest(name = "{0} de {1}: editar {2} (GET) -> 403")
    @MethodSource("personasAjenas")
    void verEditar_personaAjenaOInexistente_403(String rol, int idDepto, int idPersonal) throws Exception {
        mockMvc.perform(get("/personal/editar/{id}", idPersonal).with(user(actor(rol, idDepto))))
                .andExpect(es403())
                .andExpect(content().string(not(containsString("400000201"))));
    }

    // =============================================
    // EDITAR (POST)
    // =============================================

    @ParameterizedTest(name = "{0} de {1}: edita {2}")
    @MethodSource("edicionesPermitidas")
    void editar_personaPropia_actualiza(String rol, int idDepto, int idPersonal) throws Exception {
        Departamento original = personas.get(idPersonal).getDepartamento();

        mockMvc.perform(editar(rol, idDepto, idPersonal, null).param("cargo", " JEFE "))
                .andExpect(redirectedUrl("/personal/listar"));

        Personal actualizado = capturarActualizar();
        assertThat(actualizado.getCargo()).isEqualTo("JEFE");
        assertThat(actualizado.getDepartamento()).isSameAs(original);
    }

    @ParameterizedTest(name = "{0}: cambia de departamento dentro de su sucursal")
    @ValueSource(strings = {SYS, APP})
    void editar_adminCambiaADepartamentoPropio(String rol) throws Exception {
        mockMvc.perform(editar(rol, ID_N1, ID_P_N1, ID_N2))
                .andExpect(redirectedUrl("/personal/listar"));

        assertThat(capturarActualizar().getDepartamento().getIdDepartamento()).isEqualTo(ID_N2);
    }

    @ParameterizedTest(name = "{0} de {1}: editar {2} (POST) -> 403")
    @MethodSource("personasAjenas")
    void editar_personaAjenaOInexistente_403(String rol, int idDepto, int idPersonal) throws Exception {
        mockMvc.perform(editar(rol, idDepto, idPersonal, null).param("cargo", "X")).andExpect(es403());
        verify(personalService, never()).actualizar(any());
    }

    @ParameterizedTest(name = "{0} de {1}: mover a {2} al editar -> 403")
    @MethodSource("destinosAjenos")
    void editar_destinoAjenoOInexistente_403(String rol, int idDepto, int destino) throws Exception {
        int idPersonal = idDepto == ID_N1 ? ID_P_N1 : ID_P_S1;
        mockMvc.perform(editar(rol, idDepto, idPersonal, destino)).andExpect(es403());
        verify(personalService, never()).actualizar(any());
    }

    @Test
    void editar_adminDpto_soloCambiaElCargo() throws Exception {
        Personal p = personas.get(ID_P_N1);
        Integer antiguedadOriginal = p.getAntiguedad();

        mockMvc.perform(editar(DPTO, ID_N1, ID_P_N1, ID_S1)
                        .param("cargo", "COORDINADOR")
                        .param("antiguedad", "1")
                        .param("idNivel", "7")
                        .param("idEspecialidad", "8"))
                .andExpect(redirectedUrl("/personal/listar"))
                .andExpect(flash().attributeExists("success"));

        Personal actualizado = capturarActualizar();
        assertThat(actualizado.getCargo()).isEqualTo("COORDINADOR");
        assertThat(actualizado.getDepartamento().getIdDepartamento()).isEqualTo(ID_N1);
        assertThat(actualizado.getAntiguedad()).isEqualTo(antiguedadOriginal);
        assertThat(actualizado.getNivel()).isSameAs(nivel);
        assertThat(actualizado.getEspecialidad()).isSameAs(especialidad);
    }

    @Test
    void editar_conRegistrosDeAsistencia_muestraElAviso() throws Exception {
        when(personalService.actualizar(any())).thenThrow(new PersonalConRegistrosException(AVISO_REGISTROS));

        mockMvc.perform(editar(APP, ID_N1, ID_P_N1, ID_N2))
                .andExpect(redirectedUrl("/personal/editar/" + ID_P_N1))
                .andExpect(flash().attribute("error", AVISO_REGISTROS));
    }

    @Test
    void editar_errorInterno_mensajeGenericoSinDetalle() throws Exception {
        when(personalService.actualizar(any())).thenThrow(new IllegalStateException(SECRETO));

        mockMvc.perform(editar(SYS, ID_N1, ID_P_N1, ID_N2))
                .andExpect(redirectedUrl("/personal/editar/" + ID_P_N1))
                .andExpect(flash().attribute("error", MensajesError.GENERICO));
    }

    @Test
    void editar_rechazoDentroDelTry_noSeTraga() throws Exception {
        when(personalService.actualizar(any())).thenThrow(new AccesoFueraDeSucursalException());

        mockMvc.perform(editar(SYS, ID_N1, ID_P_N1, ID_N2)).andExpect(es403());
    }

    @Test
    void editar_inexistenteRespondeIgualQueAjeno() throws Exception {
        for (String rol : List.of(SYS, APP, DPTO)) {
            assertMismaRespuesta(
                    mockMvc.perform(editar(rol, ID_N1, ID_P_INEXISTENTE, null)).andReturn(),
                    mockMvc.perform(editar(rol, ID_N1, ID_P_S1, null)).andReturn());
            assertMismaRespuesta(
                    mockMvc.perform(get("/personal/editar/{id}", ID_P_INEXISTENTE).with(user(actor(rol, ID_N1)))).andReturn(),
                    mockMvc.perform(get("/personal/editar/{id}", ID_P_S1).with(user(actor(rol, ID_N1)))).andReturn());
        }
    }

    // =============================================
    // MOVER A SIN_EMPRESA
    // =============================================

    static Stream<Arguments> movimientosPermitidos() {
        return Stream.of(
                Arguments.of(SYS, ID_N1, ID_P_N1),
                Arguments.of(APP, ID_N1, ID_P_N2),
                Arguments.of(SYS, ID_S1, ID_P_S1),
                Arguments.of(APP, ID_S1, ID_P_S1));
    }

    @ParameterizedTest(name = "{0} de {1}: mueve {2} a SIN_EMPRESA")
    @MethodSource("movimientosPermitidos")
    void mover_personaPropia_mueve(String rol, int idDepto, int idPersonal) throws Exception {
        mockMvc.perform(mover(rol, idDepto, idPersonal))
                .andExpect(redirectedUrl("/personal/listar"))
                .andExpect(flash().attributeExists("success"));

        verify(personalService).moverASinEmpresa(idPersonal, ID_SIN_DPTO);
    }

    static Stream<Arguments> movimientosRechazados() {
        return Stream.of(
                Arguments.of(SYS, ID_N1, ID_P_S1),
                Arguments.of(APP, ID_N1, ID_P_S1),
                Arguments.of(SYS, ID_N1, ID_P_SIN),
                Arguments.of(APP, ID_N1, ID_P_INEXISTENTE),
                Arguments.of(SYS, ID_S1, ID_P_N1),
                Arguments.of(APP, ID_S1, ID_P_N2),
                Arguments.of(DPTO, ID_N1, ID_P_N1));
    }

    @ParameterizedTest(name = "{0} de {1}: mover {2} -> 403")
    @MethodSource("movimientosRechazados")
    void mover_personaAjenaOInexistente_403(String rol, int idDepto, int idPersonal) throws Exception {
        mockMvc.perform(mover(rol, idDepto, idPersonal)).andExpect(es403());
        verify(personalService, never()).moverASinEmpresa(anyInt(), anyInt());
    }

    @Test
    void mover_inexistenteRespondeIgualQueAjeno() throws Exception {
        assertMismaRespuesta(
                mockMvc.perform(mover(APP, ID_N1, ID_P_INEXISTENTE)).andReturn(),
                mockMvc.perform(mover(APP, ID_N1, ID_P_S1)).andReturn());
    }

    @Test
    void mover_conRegistrosDeAsistencia_muestraElAviso() throws Exception {
        when(personalService.moverASinEmpresa(ID_P_N1, ID_SIN_DPTO))
                .thenThrow(new PersonalConRegistrosException(AVISO_REGISTROS));

        mockMvc.perform(mover(SYS, ID_N1, ID_P_N1))
                .andExpect(redirectedUrl("/personal/listar"))
                .andExpect(flash().attribute("error", AVISO_REGISTROS));
    }

    @Test
    void mover_errorInterno_mensajeGenericoSinDetalle() throws Exception {
        when(personalService.moverASinEmpresa(ID_P_N1, ID_SIN_DPTO)).thenThrow(new IllegalStateException(SECRETO));

        mockMvc.perform(mover(SYS, ID_N1, ID_P_N1))
                .andExpect(redirectedUrl("/personal/listar"))
                .andExpect(flash().attribute("error", MensajesError.GENERICO));
    }

    @Test
    void mover_rechazoDentroDelTry_noSeTraga() throws Exception {
        when(personalService.moverASinEmpresa(ID_P_N1, ID_SIN_DPTO)).thenThrow(new AccesoFueraDeSucursalException());

        mockMvc.perform(mover(SYS, ID_N1, ID_P_N1)).andExpect(es403());
    }

    // =============================================
    // Página de error
    // =============================================

    @Test
    void personaAjena_seMuestraLaPagina403SinDatosDeLaPersona() throws Exception {
        Personal ajena = personas.get(ID_P_S1);
        String ruta = "/personal/editar/" + ID_P_S1;

        MvcResult rechazo = mockMvc.perform(get(ruta).with(user(actor(SYS, ID_N1))))
                .andExpect(es403())
                .andReturn();

        // MockMvc no reenvía a /error: se simula el reenvío del contenedor.
        mockMvc.perform(get("/error").with(user(actor(SYS, ID_N1)))
                        .accept(MediaType.TEXT_HTML)
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, rechazo.getResponse().getStatus())
                        .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, ruta)
                        .requestAttr(RequestDispatcher.ERROR_MESSAGE, rechazo.getResponse().getErrorMessage())
                        .requestAttr(RequestDispatcher.ERROR_EXCEPTION, new AccesoFueraDeSucursalException()))
                .andExpect(status().isForbidden())
                .andExpect(view().name("error/403"))
                .andExpect(content().string(containsString("No tienes permiso para entrar aquí")))
                .andExpect(content().string(not(containsString(ajena.getCodigo()))))
                .andExpect(content().string(not(containsString(ajena.getNombres()))))
                .andExpect(content().string(not(containsString("Sucursal Sur"))))
                .andExpect(content().string(not(containsString("Exception"))));
    }

    // =============================================
    // Auxiliares
    // =============================================

    private static ResultMatcher es403() {
        return r -> {
            assertThat(r.getResponse().getStatus()).isEqualTo(403);
            assertThat(r.getResponse().getHeader("Location")).isNull();
            assertThat(r.getFlashMap() == null || r.getFlashMap().isEmpty()).isTrue();
        };
    }

    private static void assertMismaRespuesta(MvcResult a, MvcResult b) throws Exception {
        assertThat(a.getResponse().getStatus()).isEqualTo(b.getResponse().getStatus());
        assertThat(a.getResponse().getErrorMessage()).isEqualTo(b.getResponse().getErrorMessage());
        assertThat(a.getResponse().getContentAsString()).isEqualTo(b.getResponse().getContentAsString());
        assertThat(a.getResponse().getHeader("Location")).isEqualTo(b.getResponse().getHeader("Location"));
        assertThat((Object) a.getFlashMap()).isEqualTo(b.getFlashMap());
    }

    /** El mensaje es fijo; además se comprueba que no lleva nombre, departamento ni sucursal reales. */
    private void assertSinDatosDe(String mensaje, Personal p) {
        assertThat(mensaje)
                .doesNotContain(p.getNombres())
                .doesNotContain(p.getApPat())
                .doesNotContain(p.getCodigo())
                .doesNotContain(p.getDni())
                .doesNotContain("Sucursal Norte")
                .doesNotContain("Sucursal Sur")
                .doesNotContain("NORTE")
                .doesNotContain("SUR");
    }

    private Personal capturarActualizar() {
        ArgumentCaptor<Personal> captor = ArgumentCaptor.forClass(Personal.class);
        verify(personalService).actualizar(captor.capture());
        return captor.getValue();
    }

    private MockHttpServletRequestBuilder asignar(String rol, int idDepto, int idPersonal, int destino) {
        return post("/personal/asignar").with(csrf()).with(user(actor(rol, idDepto)))
                .param("idPersonal", String.valueOf(idPersonal))
                .param("idDepartamento", String.valueOf(destino));
    }

    private MockHttpServletRequestBuilder registrar(String rol, int idDepto, int destino, String codigo, String dni) {
        return post("/personal/registrar").with(csrf()).with(user(actor(rol, idDepto)))
                .param("codigo", codigo)
                .param("dni", dni)
                .param("apPat", "Nuevo")
                .param("apMat", "Nuevo")
                .param("nombres", "Nuevo")
                .param("idNivel", "5")
                .param("idEspecialidad", "6")
                .param("idDepartamento", String.valueOf(destino))
                .param("antiguedad", "3");
    }

    private MockHttpServletRequestBuilder editar(String rol, int idDepto, int idPersonal, Integer destino) {
        MockHttpServletRequestBuilder peticion = post("/personal/editar/{id}", idPersonal).with(csrf())
                .with(user(actor(rol, idDepto)));
        if (destino != null) {
            peticion.param("idDepartamento", String.valueOf(destino));
        }
        return peticion;
    }

    private MockHttpServletRequestBuilder mover(String rol, int idDepto, int idPersonal) {
        return post("/personal/mover-sin-unidad/{id}", idPersonal).with(csrf()).with(user(actor(rol, idDepto)));
    }

    private void persona(int id, String codigo, Departamento dpto, boolean habilitada) {
        Personal p = new Personal();
        p.setIdPersonal(id);
        p.setCodigo(codigo);
        p.setDni("4" + codigo.substring(2));
        p.setApPat("APELLIDO" + id);
        p.setApMat("MATERNO" + id);
        p.setNombres("NOMBRE" + id);
        p.setDepartamento(dpto);
        p.setEnabled(habilitada);
        p.setAntiguedad(id);
        p.setNivel(nivel);
        p.setEspecialidad(especialidad);
        personas.put(id, p);
        when(personalService.obtenerPorId(id)).thenReturn(Optional.of(p));
        when(personalService.buscarPorId(id)).thenReturn(Optional.of(p));
    }

    private static Departamento departamento(int id, String nombre, Empresa empresa) {
        Departamento d = new Departamento();
        d.setIdDepartamento(id);
        d.setDescripcionCorta(nombre);
        d.setEmpresa(empresa);
        d.setEnabled(true);
        return d;
    }

    /** Usuario autenticado del departamento dado (puede no existir). */
    private CustomUserDetails actor(String codigoRol, int idDepartamento) {
        Departamento dpto = new Departamento();
        dpto.setIdDepartamento(idDepartamento);
        Personal p = new Personal();
        p.setIdPersonal(1);
        p.setDepartamento(dpto);

        Usuario usuario = new Usuario();
        usuario.setIdUsuario(1);
        usuario.setCodigo("300000001");
        usuario.setEnabled(true);
        usuario.setDebeCambiarPassword(false);
        usuario.setPersonal(p);

        Rol rol = new Rol();
        rol.setCodigo(codigoRol);
        RegistroSistema registro = new RegistroSistema();
        registro.setRol(rol);
        return new CustomUserDetails(usuario, List.of(registro));
    }
}
