// Asks for the password in SITE_PASSWORD, a Cloudflare secret, before serving any file.
// Any user name will do.
export default {
  async fetch(request, env) {
    if (!env.SITE_PASSWORD) return new Response('SITE_PASSWORD is not set', { status: 500 });
    if (givenPassword(request) !== env.SITE_PASSWORD) {
      return new Response('Password needed', {
        status: 401,
        headers: { 'WWW-Authenticate': 'Basic realm="Centurion"', 'Cache-Control': 'no-store' },
      });
    }
    return env.ASSETS.fetch(request);
  },
};

function givenPassword(request) {
  const [scheme, encoded] = (request.headers.get('Authorization') ?? '').split(' ');
  if (scheme.toLowerCase() !== 'basic' || !encoded) return null;
  try {
    const decoded = atob(encoded);
    const colon = decoded.indexOf(':');
    return colon < 0 ? null : decoded.slice(colon + 1);
  } catch {
    return null;
  }
}
