// One-time Spotify sign-in (PKCE), run on a computer with a browser:
//   node auth.mjs <client id> [output file]
// The Spotify app must list http://127.0.0.1:8912/callback as a redirect URI. The authorization
// lasts 180 days, after which this must be run again.
import { createHash, randomBytes } from 'node:crypto';
import { writeFile } from 'node:fs/promises';
import { createServer } from 'node:http';

const [clientId, output = 'token.json'] = process.argv.slice(2);
if (!clientId) {
  console.error('Usage: node auth.mjs <client id> [output file]');
  process.exit(1);
}
const PORT = 8912;
const redirectUri = `http://127.0.0.1:${PORT}/callback`;
const verifier = randomBytes(48).toString('base64url');
const state = randomBytes(16).toString('base64url');
const authorize = `https://accounts.spotify.com/authorize?${new URLSearchParams({
  client_id: clientId,
  response_type: 'code',
  redirect_uri: redirectUri,
  state,
  scope: 'playlist-read-private playlist-read-collaborative user-library-read',
  code_challenge_method: 'S256',
  code_challenge: createHash('sha256').update(verifier).digest('base64url'),
})}`;

const server = createServer(async (request, response) => {
  const url = new URL(request.url, redirectUri);
  if (url.pathname !== '/callback' || url.searchParams.get('state') !== state) {
    response.writeHead(404).end();
    return;
  }
  let message = 'Connexion Spotify réussie, vous pouvez fermer cette page.';
  try {
    const code = url.searchParams.get('code');
    if (!code) throw new Error(url.searchParams.get('error') ?? 'no code');
    const answer = await fetch('https://accounts.spotify.com/api/token', {
      method: 'POST',
      body: new URLSearchParams({
        grant_type: 'authorization_code',
        code,
        redirect_uri: redirectUri,
        client_id: clientId,
        code_verifier: verifier,
      }),
    });
    const body = await answer.json();
    if (!answer.ok) throw new Error(body.error_description ?? body.error);
    await writeFile(output, JSON.stringify({ refresh_token: body.refresh_token }), { mode: 0o600 });
    console.log(`Token written to ${output}`);
  } catch (error) {
    message = `Échec : ${error.message}`;
    console.error(message);
    process.exitCode = 1;
  }
  response.writeHead(200, { 'Content-Type': 'text/plain; charset=utf-8' }).end(message);
  server.close();
});

server.listen(PORT, '127.0.0.1', () => {
  console.log(`Open this address and accept:\n\n${authorize}\n`);
});
