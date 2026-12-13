-- ============================================================
-- 001_debe_cambiar_password.sql
--
-- Para instalaciones existentes (creadas antes de esta columna).
-- Las instalaciones nuevas ya la tienen en db/init-schema.sql.
--
-- Agrega iam.usuario.debe_cambiar_password y marca a TODOS los
-- usuarios existentes para que cambien su contraseña en el próximo
-- inicio de sesión. Este script no contiene ni escribe contraseñas.
--
-- Idempotente y sin pérdida de datos:
--   - ADD COLUMN IF NOT EXISTS no hace nada si la columna ya existe.
--   - El UPDATE solo toca filas con valor NULL, es decir, solo en la
--     primera ejecución: si se repite, no vuelve a marcar a quien ya
--     cambió su contraseña.
--   - No borra ni modifica ninguna otra columna.
--
-- Aplicar ANTES de desplegar la nueva versión de la aplicación:
--   psql -h <host> -U tu_usuario -d tu_base -f db/migrations/001_debe_cambiar_password.sql
-- ============================================================

BEGIN;

ALTER TABLE iam.usuario
    ADD COLUMN IF NOT EXISTS debe_cambiar_password boolean;

UPDATE iam.usuario
   SET debe_cambiar_password = true
 WHERE debe_cambiar_password IS NULL;

ALTER TABLE iam.usuario
    ALTER COLUMN debe_cambiar_password SET DEFAULT true;

ALTER TABLE iam.usuario
    ALTER COLUMN debe_cambiar_password SET NOT NULL;

COMMENT ON COLUMN iam.usuario.debe_cambiar_password IS 'true mientras el usuario tenga una contraseña temporal (alta o reinicio); la app lo obliga a cambiarla';

COMMIT;
