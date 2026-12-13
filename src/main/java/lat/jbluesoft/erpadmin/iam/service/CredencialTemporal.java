package lat.jbluesoft.erpadmin.iam.service;

import lat.jbluesoft.erpadmin.iam.model.Usuario;

/**
 * Resultado del alta o el reinicio de un usuario: el usuario guardado y la
 * contraseña temporal en texto plano, que solo debe mostrarse una vez a
 * quien hizo la acción. La base solo guarda su hash.
 *
 * {@link #toString()} está sobrescrito para que la contraseña nunca acabe en
 * un log por imprimir este objeto.
 */
public record CredencialTemporal(Usuario usuario, String password) {

    @Override
    public String toString() {
        return "CredencialTemporal[usuario="
                + (usuario != null ? usuario.getCodigo() : null)
                + ", password=****]";
    }
}
