-- ============================================================
-- seed_demo02.sql
--
-- Segunda sucursal de demostración, DEMO02, con 2 departamentos y 8
-- trabajadores de ejemplo. Sirve para probar el aislamiento por
-- sucursal con datos reales: los usuarios de DEMO02 no deben ver ni
-- tocar nada de DEMO, y al revés.
--
-- SOLO PARA PRUEBAS: no cargar este seed en producción. Una sucursal
-- real nueva NO se crea así: debe crearse con su propio ADMIN_SYS, en su
-- propia base de datos.
--
-- REQUISITO: ya se corrieron, en este orden, db/init-schema.sql (con su
-- bloque "Datos base obligatorios") y db/seed_demo.sql. Este script usa
-- lo que ellos crean y no lo vuelve a crear: tipos de personal 1 y 2,
-- niveles TS e ING, especialidad Sec, sistema ASISTENCIA y roles. Si
-- falta algo de eso, se detiene con un error y no carga nada.
-- Es idempotente: se puede correr más de una vez sin duplicar datos.
--
-- Estructura:
--   Sucursal (rrhh.empresa) ........ DEMO02
--   Departamentos .................. Sur1, Sur2 (rrhh.departamento.descripcion_corta
--                                    es UNIQUE en toda la base: no pueden
--                                    repetir Dpto1, Dpto2 ni Dpto3 de DEMO)
--   Tipos, niveles, especialidad ... los de seed_demo.sql (VIGILANTE/TS,
--                                    SUPERVISOR/ING, Sec)
--   Códigos de trabajador .......... empiezan con 31 (9 dígitos)
--
-- Usuarios con acceso. Contraseña de DEMOSTRACIÓN: la misma de
-- seed_demo.sql, Peru123 (mismo hash). Los usuarios quedan con
-- debe_cambiar_password = true: la app obliga a cambiarla en el primer
-- login.
--   310000001  Castillo Navarro -> ADMIN_SYS  de DEMO02
--   310000002  Herrera Aguilar  -> ADMIN_APP  de DEMO02
--   310000003  Campos Delgado   -> ADMIN_DPTO de Sur1
--   310000004  Ríos Palacios    -> ADMIN_DPTO de Sur2
-- Los demás trabajadores (310000005 ... 310000008) no tienen usuario.
-- Los DNI, nombres y correos son ficticios.
-- ============================================================

BEGIN;

-- 0. Requisitos: sin ellos los JOIN de abajo descartarían filas en
--    silencio y la sucursal quedaría a medias.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM rrhh.nivel WHERE id_tipo_personal = 1 AND descripcion_corta = 'TS')
       OR NOT EXISTS (SELECT 1 FROM rrhh.nivel WHERE id_tipo_personal = 2 AND descripcion_corta = 'ING')
       OR NOT EXISTS (SELECT 1 FROM rrhh.especialidad WHERE id_tipo_personal = 1 AND descripcion_corta = 'Sec')
       OR NOT EXISTS (SELECT 1 FROM rrhh.especialidad WHERE id_tipo_personal = 2 AND descripcion_corta = 'Sec') THEN
        RAISE EXCEPTION 'Faltan niveles TS/ING o la especialidad Sec: corra antes db/seed_demo.sql.';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM iam.sistema WHERE codigo = 'ASISTENCIA')
       OR (SELECT count(*) FROM iam.rol WHERE codigo IN ('ADMIN_SYS','ADMIN_APP','ADMIN_DPTO')) <> 3 THEN
        RAISE EXCEPTION 'Faltan el sistema ASISTENCIA o los roles: corra antes db/init-schema.sql.';
    END IF;
    IF EXISTS (SELECT 1 FROM rrhh.departamento d
               LEFT JOIN rrhh.empresa e ON e.id_empresa = d.id_empresa
               WHERE d.descripcion_corta IN ('Sur1','Sur2')
                 AND e.descripcion_corta IS DISTINCT FROM 'DEMO02') THEN
        RAISE EXCEPTION 'Ya existe un departamento Sur1 o Sur2 que no es de la sucursal DEMO02.';
    END IF;
END $$;

-- 1. Sucursal
INSERT INTO rrhh.empresa (descripcion_corta, descripcion_larga)
SELECT 'DEMO02', 'Sucursal DEMO02'
WHERE NOT EXISTS (SELECT 1 FROM rrhh.empresa WHERE descripcion_corta = 'DEMO02');

-- 2. Departamentos de la sucursal
INSERT INTO rrhh.departamento (descripcion_corta, descripcion_larga, enabled, id_empresa)
SELECT v.corta, v.larga, true, (SELECT id_empresa FROM rrhh.empresa WHERE descripcion_corta = 'DEMO02')
FROM (VALUES ('Sur1','Sur 1'),('Sur2','Sur 2')) AS v(corta, larga)
WHERE NOT EXISTS (SELECT 1 FROM rrhh.departamento d WHERE d.descripcion_corta = v.corta);

-- 3. Tipos de personal, niveles y especialidad: los crean
--    init-schema.sql y seed_demo.sql (tipo 1 = VIGILANTE con nivel TS,
--    tipo 2 = SUPERVISOR con nivel ING, especialidad Sec en ambos).
--    Se buscan por id de tipo, como en seed_demo.sql.

-- 4. Personal (8 trabajadores; antiguedad en años)
INSERT INTO rrhh.personal (
    codigo, dni, ap_pat, ap_mat, nombres,
    id_nivel, id_especialidad, id_departamento,
    antiguedad, cargo, enabled, created_at, updated_at, created_by
)
SELECT v.codigo, v.dni, v.ap_pat, v.ap_mat, v.nombres,
       n.id_nivel, e.id_especialidad, d.id_departamento,
       v.antiguedad, v.cargo, true, now(), now(), '310000001'
FROM (VALUES
    ('310000001', '31000001', 'Castillo', 'Navarro', 'Lucía Fernanda', 'SUPERVISOR', 'Sur1', 9, 'Administrador del Sistema'),
    ('310000002', '31000002', 'Herrera', 'Aguilar', 'Raúl Alberto', 'SUPERVISOR', 'Sur1', 12, 'Administrador'),
    ('310000003', '31000003', 'Campos', 'Delgado', 'Gloria Patricia', 'SUPERVISOR', 'Sur1', 5, 'Supervisor de Turno'),
    ('310000004', '31000004', 'Ríos', 'Palacios', 'Marco Antonio', 'SUPERVISOR', 'Sur2', 4, 'Supervisor de Turno'),
    ('310000005', '31000005', 'Vega', 'Núñez', 'Sandra Milagros', 'VIGILANTE', 'Sur1', 3, 'Vigilante'),
    ('310000006', '31000006', 'Soto', 'Benites', 'Víctor Hugo', 'VIGILANTE', 'Sur1', 6, 'Vigilante'),
    ('310000007', '31000007', 'Romero', 'Lozano', 'Kevin Arturo', 'VIGILANTE', 'Sur2', 2, 'Vigilante'),
    ('310000008', '31000008', 'Cabrera', 'Morales', 'Noemí Isabel', 'VIGILANTE', 'Sur2', 8, 'Vigilante')
) AS v(codigo, dni, ap_pat, ap_mat, nombres, tipo, dpto, antiguedad, cargo)
JOIN rrhh.tipo_personal t ON t.id_tipo_personal = CASE v.tipo WHEN 'VIGILANTE' THEN 1 WHEN 'SUPERVISOR' THEN 2 END
JOIN rrhh.nivel n ON n.id_tipo_personal = t.id_tipo_personal
                 AND n.descripcion_corta = CASE v.tipo WHEN 'VIGILANTE' THEN 'TS' ELSE 'ING' END
JOIN rrhh.especialidad e ON e.id_tipo_personal = t.id_tipo_personal AND e.descripcion_corta = 'Sec'
JOIN rrhh.departamento d ON d.descripcion_corta = v.dpto
WHERE NOT EXISTS (SELECT 1 FROM rrhh.personal p WHERE p.codigo = v.codigo);

-- 5. Usuarios (codigo = personal.codigo; lo exige el trigger).
--    SOLO DEMO: el mismo hash BCrypt de seed_demo.sql (contraseña de
--    demostración "Peru123"). debe_cambiar_password = true: la app fuerza
--    el cambio al primer login.
INSERT INTO iam.usuario (codigo, password_hash, email, enabled, debe_cambiar_password, id_personal, created_at, updated_at)
SELECT v.codigo, '$2b$10$rAdQcn1Mp/amW/pONHHuJuxmnHOJxU3mcIkAys/5.n589GI0b9E7S',
       v.email, true, true, p.id_personal, now(), now()
FROM (VALUES ('310000001','system.demo02@example.com'),('310000002','admin.demo02@example.com'),
             ('310000003','sur1.demo02@example.com'),('310000004','sur2.demo02@example.com')) AS v(codigo, email)
JOIN rrhh.personal p ON p.codigo = v.codigo
WHERE NOT EXISTS (SELECT 1 FROM iam.usuario u WHERE u.codigo = v.codigo);

-- 6. Usuario - rol - sistema (sin esto el login falla)
INSERT INTO iam.registro_sistema (id_usuario, id_rol, id_sistema, created_at, created_by)
SELECT u.id_usuario, r.id_rol, s.id_sistema, now(), '310000001'
FROM (VALUES ('310000001','ADMIN_SYS'),('310000002','ADMIN_APP'),
             ('310000003','ADMIN_DPTO'),('310000004','ADMIN_DPTO')) AS v(codigo, rol)
JOIN iam.usuario u ON u.codigo = v.codigo
JOIN iam.rol r ON r.codigo = v.rol
JOIN iam.sistema s ON s.codigo = 'ASISTENCIA'
WHERE NOT EXISTS (SELECT 1 FROM iam.registro_sistema x
                  WHERE x.id_usuario = u.id_usuario AND x.id_rol = r.id_rol AND x.id_sistema = s.id_sistema);

-- Ocurrencias y etiquetas de pantalla son globales (no por sucursal):
-- DEMO02 usa las que dejaron init-schema.sql y seed_demo.sql.

COMMIT;
