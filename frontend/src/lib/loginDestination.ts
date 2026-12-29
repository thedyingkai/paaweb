/** Return to an internal page after login. Keep links to specific records and filters intact. */
export function loginDestination(search: string): string {
  const value = new URLSearchParams(search).get('redirect');
  if (!value || !/^\/(?!\/)/.test(value) || /[\\\r\n\t]/.test(value)) return '/';
  try {
    const url = new URL(value, 'https://site.invalid');
    if (url.origin !== 'https://site.invalid' || /^\/(?:\/|api(?:\/|$)|login(?:\/|$)|register(?:\/|$))/i.test(url.pathname)) return '/';
    return url.pathname + url.search + url.hash;
  } catch {
    return '/';
  }
}
