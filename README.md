# erpadmin

ERP administrativo genérico: gestión de personal, asistencia y reportes
consolidados para cualquier institución u organización — pública o privada.

Todo texto visible en pantalla (nombres de niveles, especialidades,
departamentos, grupos de personal, etc.) es **personalizable por cada
institución** desde la propia aplicación, sin tocar código ni base de
datos. Ver [Personalización](#personalización) más abajo.

## Stack técnico

- Java 25 · Spring Boot 4.0.3
- Spring Data JPA / Hibernate
- Spring Security
- Thymeleaf + Bootstrap 5
- PostgreSQL 18
- Maven

## Arquitectura y diseño

Aplicación web por capas (Spring Boot). Cada petición pasa por Spring Security (sesión, CSRF, rol), después por el controlador, que consulta a `AlcanceSucursal` para comprobar que el recurso pertenece a la sucursal del usuario, y por último por el servicio y el repositorio hasta PostgreSQL. Haz clic en cada imagen para verla en tamaño completo.

### Arquitectura de la aplicación

[![Arquitectura de erp-admin: navegador, seguridad, controladores, AlcanceSucursal, servicios, repositorios y PostgreSQL](https://blogger.googleusercontent.com/img/b/R29vZ2xl/AVvXsEgsCuZCnNmZY0RZBCduSJ_SOZu2UYSVBV-MgiMnOKIMCsl_IIVY_gSb4CMkNFoqf7tilIQGLw0w93g_wdI3LVYaeyMzrscscOuv6tAvcK9eqDZEhWvxMmxvYLX2opUmw8OJVYd7Q_P5TVEZPl8vDnIbLUpacNUeJIOeb39KLZHeKTeAaqpYsPL-DJXnq84/s1600/erp-admin%20arquitectura%20de%20la%20aplicacion.png)](https://blogger.googleusercontent.com/img/b/R29vZ2xl/AVvXsEgsCuZCnNmZY0RZBCduSJ_SOZu2UYSVBV-MgiMnOKIMCsl_IIVY_gSb4CMkNFoqf7tilIQGLw0w93g_wdI3LVYaeyMzrscscOuv6tAvcK9eqDZEhWvxMmxvYLX2opUmw8OJVYd7Q_P5TVEZPl8vDnIbLUpacNUeJIOeb39KLZHeKTeAaqpYsPL-DJXnq84/s1600/erp-admin%20arquitectura%20de%20la%20aplicacion.png)

### Modelo de datos

PostgreSQL con 4 esquemas (`rrhh`, `iam`, `asistencia` y `core`) y 13 tablas, creadas por `db/init-schema.sql`.

[![Diagrama de base de datos de erp-admin: 13 tablas en 4 esquemas](https://blogger.googleusercontent.com/img/b/R29vZ2xl/AVvXsEgcMVK_RNq3AUBZJy5TsC_BkIghq1JpD2yZ0ICRO0T2KlXH9r7P9CXBnlixNjtN9h8VDMPDRA72AoVfzQjIgjOQoif3zn8BJU9Hq7sURzjoH3s7UZt1iuAya6-Q-38O0lmLonX-QfYLWNxfx3avRz41nERdb_af0vTYVzrMewswEbp_pugpjlw5s3EDsAc/s1600/erp-admin%20diagrama%20base%20de%20datos.png)](https://blogger.googleusercontent.com/img/b/R29vZ2xl/AVvXsEgcMVK_RNq3AUBZJy5TsC_BkIghq1JpD2yZ0ICRO0T2KlXH9r7P9CXBnlixNjtN9h8VDMPDRA72AoVfzQjIgjOQoif3zn8BJU9Hq7sURzjoH3s7UZt1iuAya6-Q-38O0lmLonX-QfYLWNxfx3avRz41nERdb_af0vTYVzrMewswEbp_pugpjlw5s3EDsAc/s1600/erp-admin%20diagrama%20base%20de%20datos.png)

### Sucursales y roles

Cada sucursal (`rrhh.empresa`) es independiente: ningún usuario ve ni modifica datos de otra. `SIN_EMPRESA` es la bolsa de personal sin sucursal y no tiene usuarios. Ver [Roles del sistema](#roles-del-sistema).

[![Sucursales y roles de erp-admin: ADMIN_SYS, ADMIN_APP y ADMIN_DPTO, con aislamiento entre sucursales](https://blogger.googleusercontent.com/img/b/R29vZ2xl/AVvXsEjCzDiG1jWBEx4t1FWmUNXAtoHi0DO75mIxISMrm8TkwudJfa_YaDDkZuvFijQGLEsVp5d7loB4LXmgWMZNcfjlClmGhjHhOgN3xvlf897u9oN8tzXgEmbIIVMVxfFTM8uHu5hi1034kaPMJb8nx7CAOSXvOoUIr-MkLMn5kLOEZrx79FrKVTpuXN2DJ0Q/s1600/erp-admin%20sucursales%20y%20roles.png)](https://blogger.googleusercontent.com/img/b/R29vZ2xl/AVvXsEjCzDiG1jWBEx4t1FWmUNXAtoHi0DO75mIxISMrm8TkwudJfa_YaDDkZuvFijQGLEsVp5d7loB4LXmgWMZNcfjlClmGhjHhOgN3xvlf897u9oN8tzXgEmbIIVMVxfFTM8uHu5hi1034kaPMJb8nx7CAOSXvOoUIr-MkLMn5kLOEZrx79FrKVTpuXN2DJ0Q/s1600/erp-admin%20sucursales%20y%20roles.png)

## Requisitos

- JDK 25
- PostgreSQL 18
- Maven (o usar el wrapper incluido, `./mvnw`)

## Puesta en marcha (desarrollo local)

1. Crear un usuario para la aplicación y una base de datos a su nombre
   (desde la consola de administración de PostgreSQL, por ejemplo
   `sudo -u postgres psql`):

   ```sql
   CREATE ROLE tu_usuario LOGIN;
   \password tu_usuario
   CREATE DATABASE tu_base OWNER tu_usuario;
   ```

2. Crear el esquema completo (tablas, vistas, triggers, más los datos
   base que la aplicación necesita siempre: la empresa `SIN_EMPRESA` y su
   departamento `SIN_DPTO`, los tipos de personal 1 y 2 (`GRUPO1`,
   `GRUPO2`), las ocurrencias `ASI` y `PER`, el sistema `ASISTENCIA`, los
   roles y las etiquetas de pantalla) y cargar los datos de ejemplo para
   poder iniciar sesión por primera vez, ejecutando los scripts con ese
   mismo usuario y **en este orden**:

   ```bash
   psql -h localhost -U tu_usuario -d tu_base -f db/init-schema.sql
   psql -h localhost -U tu_usuario -d tu_base -f db/seed_demo.sql
   ```

   Ver [Datos de ejemplo](#datos-de-ejemplo-sucursal-demo) abajo para el
   detalle de qué crea el segundo script y con qué usuarios podrás
   loguearte.

3. Configurar las variables de entorno de conexión antes de levantar la
   aplicación:

   ```bash
   export DB_URL=jdbc:postgresql://localhost:5432/tu_base
   export DB_USERNAME=tu_usuario
   export DB_PASSWORD=tu_password
   ./mvnw spring-boot:run
   ```

   (Las tres variables son obligatorias: no hay valores por defecto. La
   contraseña nunca debe escribirse en `application.properties` ni
   commitearse. En IntelliJ IDEA se definen en *Run → Edit
   Configurations → Environment variables*.)

4. La aplicación queda disponible en `http://localhost:8080`.

> **Importante:** `spring.jpa.hibernate.ddl-auto` debe quedar siempre en
> `none`. La aplicación nunca crea ni modifica el esquema por sí misma —
> eso es responsabilidad de `db/init-schema.sql` y, en instalaciones ya
> existentes, de las migraciones de `db/migrations/` (ver
> [Actualizar una instalación existente](#actualizar-una-instalación-existente)).
> Usar `create` o `update`, aunque sea para pruebas, borra y recrea las tablas mapeadas por JPA en
> cada arranque — incluyendo los datos que haya cargado
> `seed_demo.sql`.

### Datos de ejemplo (sucursal DEMO)

`db/seed_demo.sql` carga un caso de ejemplo completo: la sucursal DEMO
de una empresa ficticia de seguridad y vigilancia ("Blue Security"), con
sus departamentos, personal y usuarios. Es idempotente: puede ejecutarse
más de una vez sin duplicar datos. Todos los nombres y DNI son ficticios.
Para tu propia organización, parte de este archivo y cámbiale los datos.

| Elemento | Contenido |
|---|---|
| Sucursal (`rrhh.empresa`) | `DEMO` |
| Departamentos | `Dpto1`, `Dpto2`, `Dpto3` |
| Tipos de personal (grupos) | `VIGILANTE` (tipo 1) y `SUPERVISOR` (tipo 2): renombra los genéricos `GRUPO1` y `GRUPO2` |
| Niveles | `TS` (Técnico en Seguridad) para vigilantes; `ING` (Ingeniero en Seguridad) para supervisores |
| Especialidad | `Sec` (Seguridad), en ambos tipos |
| Personal | 20 trabajadores, códigos `300000001` a `300000020`, repartidos entre los 3 departamentos |
| Ocurrencias de asistencia | agrega `HOS` Hospitalizado a las base `ASI` Asistió y `PER` Permiso |
| Etiquetas de pantalla | personaliza grupo 1 como "Vigilantes" y grupo 2 como "Supervisores" (si no tenían ya un valor propio) |

Usuarios con acceso. Contraseña de demostración **`Peru123`**: es
**solo para la demo**. No cargues `seed_demo.sql` en producción ni dejes
estas cuentas activas en una instalación real. Los usuarios del seed
quedan marcados con `debe_cambiar_password = true`, así que la aplicación
obliga a cambiar la contraseña en el primer login (ver
`PasswordForceChangeInterceptor`):

| Código | Trabajador | Rol |
|---|---|---|
| `300000001` | System | `ADMIN_SYS` |
| `300000002` | Administrador | `ADMIN_APP` |
| `300000003` | Supervisor de Dpto1 | `ADMIN_DPTO` |
| `300000004` | Supervisor de Dpto2 | `ADMIN_DPTO` |
| `300000005` | Supervisor de Dpto3 | `ADMIN_DPTO` |

El resto del personal no tiene usuario: lo registra el `ADMIN_DPTO` de su
departamento.

Para probar el aislamiento por sucursal, `db/seed_demo02.sql` (solo pruebas; correrlo después de `seed_demo.sql`) agrega una segunda sucursal `DEMO02` con los departamentos `Sur1` y `Sur2`, 8 trabajadores (`310000001` a `310000008`) y los usuarios `310000001` `ADMIN_SYS`, `310000002` `ADMIN_APP`, `310000003` `ADMIN_DPTO` de Sur1 y `310000004` `ADMIN_DPTO` de Sur2, con la misma contraseña de demostración.

> **Notas:** (1) La aplicación reconoce la ocurrencia "Asistió" por su
> código `ASI` (no por su id), y toma como grupo 1 el tipo de personal
> con id 1 y como grupo 2 el de id 2; `db/init-schema.sql` los crea así.
> (2) Las etiquetas se cargan en memoria al arrancar: si las modificas
> directamente en la base, reinicia la aplicación.

### Contraseñas de los usuarios

Al **crear** un usuario o **reiniciar** su contraseña (**Menú → USUARIOS**),
la aplicación genera una contraseña temporal aleatoria distinta cada vez y
la muestra **una sola vez** a quien hizo la acción. No se guarda en texto
plano (solo su hash BCrypt) ni se registra en los logs. El usuario queda
marcado con `debe_cambiar_password` y no puede usar el sistema hasta
reemplazarla por una propia, distinta de la temporal. Al cambiarla se
cierra la sesión y debe ingresar de nuevo con la nueva contraseña.

## Actualizar una instalación existente

Si tu base se creó con una versión anterior de `db/init-schema.sql`, aplica
las migraciones de `db/migrations/` en orden. Cada una es idempotente
(puede ejecutarse más de una vez) y no borra datos.

La base también debe tener los datos base: la empresa `SIN_EMPRESA` y,
dentro de ella, el departamento `SIN_DPTO` (sin ellos falla "Mover a
SIN_EMPRESA" y la opción "Agregar" no encuentra a nadie), los tipos de
personal con id 1 y 2, las ocurrencias `ASI` y `PER`, el sistema
`ASISTENCIA`, los roles `ADMIN_SYS`, `ADMIN_APP` y `ADMIN_DPTO`, y las 5
etiquetas de pantalla. `db/init-schema.sql` los crea en las bases nuevas;
si a la tuya le falta alguno, ejecuta el bloque *Datos base obligatorios*
del final de ese script. Es idempotente: solo agrega lo que falta y no
modifica lo que ya existe (nombres, colores ni etiquetas personalizadas).
Si agregó etiquetas, reinicia la aplicación.

**`001_debe_cambiar_password.sql`** agrega la columna
`iam.usuario.debe_cambiar_password` y marca a **todos** los usuarios
existentes para que cambien su contraseña en el próximo inicio de sesión.
No contiene contraseñas.

1. Respalda la base:
   ```bash
   pg_dump -h localhost -U tu_usuario -d tu_base -F c -f respaldo_antes_001.dump
   ```
2. Aplica la migración **antes** de desplegar la nueva versión (la nueva
   versión necesita la columna; la anterior sigue funcionando con ella):
   ```bash
   psql -h localhost -U tu_usuario -d tu_base -f db/migrations/001_debe_cambiar_password.sql
   ```
3. Despliega la nueva versión de la aplicación.
4. Avisa a los usuarios de que, en su próximo ingreso, el sistema les
   pedirá cambiar la contraseña (deben ingresar con la que ya tenían).

## Personalización

El sistema no tiene textos hardcodeados de un rubro específico. Cada
institución configura sus propias etiquetas (nombres de campos que se
muestran en pantalla) desde:

**Menú → SISTEMA → Administrar Etiquetas** (requiere rol `ADMIN_SYS`)

Ahí se puede cambiar, por ejemplo, cómo se llama el "nivel jerárquico" del
personal, la "especialidad", el "departamento" o los dos grupos en que se
divide el personal — sin necesidad de reiniciar la aplicación ni tocar la
base de datos directamente.

Desde **Menú → SISTEMA → Administrar Ocurrencias**, `ADMIN_SYS` también puede registrar ocurrencias nuevas y editar la descripción, el color y el orden de las existentes.

Las páginas de error (404, 403, 500 y una genérica) están en `src/main/resources/templates/error/`; nunca muestran detalles técnicos y llevan un botón para regresar al comienzo.

## Roles del sistema

Solo existen tres roles y los tres son **por sucursal**: actúan únicamente dentro de la suya. Cuando un id pedido es de otra sucursal o no existe, la respuesta es la misma (403), para no revelar qué existe en otras sucursales.

| Rol | Alcance |
|---|---|
| `ADMIN_SYS` | Administra su sucursal: personal, usuarios (puede crear `ADMIN_SYS`, `ADMIN_APP` y `ADMIN_DPTO`), asistencia y almuerzo de cualquier departamento, consolidado, y las etiquetas y ocurrencias del sistema. |
| `ADMIN_APP` | Gestiona el personal de su sucursal, crea y gestiona solo usuarios `ADMIN_DPTO`, y consulta el consolidado y la administración de registros. No registra asistencia. |
| `ADMIN_DPTO` | Solo su departamento: ve al personal (edita únicamente el cargo), registra, actualiza e imprime la asistencia, y consulta el almuerzo. No gestiona usuarios. |

El primer `ADMIN_SYS` de una sucursal nueva se crea directamente en la base de datos. Cambiar a una persona de departamento elimina su usuario (es intencional); su asistencia ya registrada permanece en el departamento donde se anotó.

## Licencia

MIT — ver [LICENSE](LICENSE).

## Contribuir

El flujo de contribución para el repositorio público aún no está definido.

Si vas a modificar o agregar pantallas, lee primero la
[guía de diseño de la interfaz](docs/DISENO.md): explica la paleta y la
tipografía, cómo se organizan las hojas de estilo, qué componentes
compartidos existen y los pasos para que una pantalla nueva siga el mismo
estilo.
