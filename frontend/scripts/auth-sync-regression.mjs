import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import ts from 'typescript';

const source = readFileSync(new URL('../src/utils/auth.ts', import.meta.url), 'utf8');
const { outputText } = ts.transpileModule(source, {
  compilerOptions: {
    target: ts.ScriptTarget.ES2022,
    module: ts.ModuleKind.CommonJS,
    esModuleInterop: true,
  },
});

const cache = new Map();
const localStorage = {
  setItem: (key, value) => cache.set(key, value),
  getItem: key => cache.get(key) ?? null,
  removeItem: key => cache.delete(key),
};
const location = { protocol: 'https:', pathname: '/honor', search: '?year=2026', hash: '#record', href: '/honor' };
const window = { location, dispatchEvent() {} };
const document = { cookie: '' };
let fulfilled;
let rejected;
let me;
const axios = {
  interceptors: { response: { use(a, b) { fulfilled = a; rejected = b; } } },
  async get(url, config) {
    assert.equal(url, '/api/user/me');
    assert.equal(config.headers['X-Auth-Sync'], '1');
    return fulfilled({ config, data: me });
  },
};
const auth = {};
new Function('require', 'exports', 'window', 'document', 'localStorage', outputText)(
  name => { assert.equal(name, 'axios'); return axios; }, auth, window, document, localStorage,
);

const user = { userId: 23 };
const sync = { headers: { 'X-Auth-Sync': '1' } };
const unauthorized = config => rejected({ config, response: { status: 401 } });
auth.persistAuth(user);
await assert.rejects(unauthorized(sync));
assert.equal(auth.readStoredUser(), null);
assert.equal(location.href, '/honor');

auth.persistAuth(user);
fulfilled({ data: { code: 401 }, config: { headers: new Map(Object.entries(sync.headers)) } });
assert.equal(auth.readStoredUser(), null);
assert.equal(location.href, '/honor');

// A temporary failure cannot invalidate a previously confirmed session.
auth.persistAuth(user);
await assert.rejects(rejected({ config: sync, response: { status: 503 } }));
me = { code: 503 };
await auth.refreshAuth();
assert.deepEqual(auth.readStoredUser(), user);
me = { code: 200, data: null };
await auth.refreshAuth();
assert.equal(auth.readStoredUser(), null);
assert.equal(location.href, '/honor');

const redirect = '/login?redirect=' + encodeURIComponent('/honor?year=2026#record');
await assert.rejects(unauthorized({}));
assert.equal(location.href, redirect);
location.href = '/honor';
fulfilled({ data: { code: 401 }, config: {} });
assert.equal(location.href, redirect);
for (const path of ['/login', '/register']) {
  location.pathname = location.href = path;
  await assert.rejects(unauthorized({}));
  assert.equal(location.href, path);
}
console.log('Session sync, passive notifications and login redirects passed');
