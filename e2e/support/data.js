/**
 * Datos de prueba controlados (sección 4.2): usuarios únicos por ejecución, sin datos personales reales.
 */

const ALPHABET = 'abcdefghijklmnopqrstuvwxyz0123456789';

function randomChars(length) {
  let out = '';
  for (let i = 0; i < length; i++) {
    out += ALPHABET[Math.floor(Math.random() * ALPHABET.length)];
  }
  return out;
}

/** Usuario único de hasta 20 caracteres (límite de account-service). */
export function uniqueUsername(prefix = 'e2e') {
  return (prefix + Date.now().toString(36) + randomChars(3)).slice(0, 20);
}

/** Usuario de exactamente `length` caracteres (valores límite). Puede repetirse entre ejecuciones. */
export function usernameOfLength(length) {
  return randomChars(length);
}

/** Contraseña de exactamente 6 caracteres: el mínimo válido. */
export const VALID_PASSWORD = 'clave1';

/** Correo ficticio en un dominio reservado para pruebas (RFC 2606). */
export function testEmail(username) {
  return `${username}@example.com`;
}
