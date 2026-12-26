import type { NextRequest } from 'next/server';
import { contentSecurityPolicy } from '@/security/contentSecurityPolicy';
import { officialStandings, type Board } from '@/lib/competitions';

async function historicalSource(uid: string) {
  try {
    const response = await fetch(`${process.env.API_URL || 'http://backend:8080'}/intro/honors`, {
      next: { revalidate: 60 },
    });
    const items = JSON.parse((await response.json()).data.content);
    return officialStandings(items.find((item: {uid: string}) => item.uid === uid)?.sources);
  } catch {
    // The local archive still has the school's published results.
    return undefined;
  }
}

// Serve XCPCIO as the document itself, without the site layout, React or Ant Design CSS.
export async function GET(request: NextRequest, {params}: {params:Promise<{slug:string}>}) {
  const {slug} = await params;
  if (!/^[a-zA-Z0-9_-]{1,128}$/.test(slug)) return new Response(null, {status:404});
  const live = /^live-(\d+)$/.exec(slug);
  const history = slug.startsWith('history-');
  if (history) {
    const url = await historicalSource(slug.slice('history-'.length));
    if (url) return Response.redirect(url, 302);
  }
  if (!live && !history) {
    // Only render the app for a published local XCPC board. Obsolete links
    // must not open an empty XCPCIO page when the feed is gone.
    const archive = await fetch((process.env.API_URL || 'http://backend:8080') + '/leaderboard/archive',
      { cache: 'no-store' }).then(r => r.json()).catch(() => null);
    if (!Array.isArray(archive?.data)) return new Response(null, {status:503});
    if (!archive.data.some((b: Board) => b.slug === slug && b.format === 'xcpc')) {
      return new Response(null, {status:404});
    }
  }
  const path = live ? live[1] : 'archive/' + slug + (history ? '' : '/xcpc');
  const config = {
    baseUrl: '/', defaultLang: 'zh-CN', dataHost: '/',
    dataSource: '/api/leaderboard/' + path + '#allInOne=true',
    refetchInterval: live ? 30000 : false,
  };
  const supplied = request.headers.get('x-nonce');
  const nonce = supplied && /^[a-zA-Z0-9+/]{48}$/.test(supplied) ? supplied : Buffer.from(crypto.randomUUID()).toString('base64');
  return new Response(`<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Board - XCPCIO</title>
<link rel="icon" href="/xcpcio/favicon.svg" type="image/svg+xml">
<link rel="stylesheet" href="/xcpcio/board.css?v=0.85.4-1">
<script nonce="${nonce}">window.RUNTIME_CONFIG=${JSON.stringify(config)}</script>
<script nonce="${nonce}" type="module" src="/xcpcio/board.js"></script>
</head><body class="font-sans"><div id="app"></div></body></html>`, {
    headers: {
      'Content-Type': 'text/html; charset=utf-8',
      'Content-Security-Policy': contentSecurityPolicy(nonce, false),
      'Cache-Control': 'no-store',
    },
  });
}
