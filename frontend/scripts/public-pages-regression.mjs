// Run with node scripts/public-pages-regression.mjs. Uses local fixtures only.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import ts from 'typescript';
import React from 'react';
import { renderToStaticMarkup } from 'react-dom/server';

const require = createRequire(import.meta.url);
const deps = new Map();
function load(file) {
  const source = readFileSync(new URL('../src/' + file, import.meta.url), 'utf8');
  const code = ts.transpileModule(source, {
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS, jsx: ts.JsxEmit.ReactJSX, esModuleInterop: true },
  }).outputText;
  const api = {};
  new Function('require', 'exports', code)(name => name.endsWith('.css') ? {} : deps.get(name) || require(name), api);
  return api;
}
const render = (component, props = {}) => renderToStaticMarkup(React.createElement(component, props));
const competitions = load('lib/competitions.ts');
deps.set('@/lib/competitions', competitions);
deps.set('@/utils/eventSignup', load('utils/eventSignup.ts'));
const { eventPhase, eventTimeText, eventSignupCount, signupWindow } = deps.get('@/utils/eventSignup');
const registration = {
  signupStart: '2026-12-21 09:00:00', signupEnd: '2026-12-22 10:00:00', signupCount: 1, maxSignup: 2,
  eventStart: '2026-12-23 11:00:00', eventEnd: '2026-12-23 16:00:00',
};
const opening = Date.parse('2026-12-21T01:00:00Z'), cutoff = Date.parse('2026-12-22T02:00:00Z');
assert.equal(eventTimeText('2026-12-21T01:00:00Z'), '2026-12-21 09:00');
assert.equal(signupWindow(registration, opening - 1), '报名未开始');
assert.equal(signupWindow(registration, opening), null);
assert.equal(signupWindow(registration, cutoff - 1), null);
assert.equal(signupWindow(registration, cutoff), '报名已截止');
assert.equal(signupWindow({ ...registration, signupEnd: null }, cutoff), null);
assert.equal(signupWindow({ ...registration, signupCount: 2 }, opening), '名额已满');
assert.equal(eventPhase({ ...registration, signupMode: 'roster' }, opening).text, '名单已确定');
assert.equal(eventPhase({ ...registration, signupEnd: null }, Date.parse('2026-12-23T03:00:00Z')).status, 'ongoing');
assert.equal(eventSignupCount(3, null, 1), '已确认 3 支队伍');
assert.equal(eventSignupCount(3, null, 0), '已确认 3 人');
const home = load('app/home-data.ts');
const now = competitions.eventInstant('2026-12-29 12:00:00');
const ended = [1, 2, 3, 4, 5].map(n => ({
  eventId: n, name: '赛事' + n, eventStart: `2026-12-0${n} 09:00:00`,
  eventEnd: `2026-12-0${n} 17:00:00`, signupStart: '2026-11-21 12:00:00', signupEnd: null,
}));
const registering = { ...ended[0], eventId: 6, name: 'C++ 赛', eventStart: '2027-01-20 09:00:00', eventEnd: '2027-01-20 17:00:00' };
const honors = ended.map(item => ({
  uid: String(item.eventId), event: item.name, contestAward: '铜牌', official: true, date: item.eventStart.slice(0, 10),
}));
const notices = [{ infoId: 1, title: '公告', type: 'news', createTime: '2026-12-05 12:00:00' }];
const fixtures = {
  '/intro/showcase_bg': { content: '{"unexpected":true}' },
  '/intro/honors': { content: JSON.stringify(honors) },
  '/notice/list?type=all&size=5': { records: notices },
  '/training/list': [],
  '/event/list': [...ended, registering],
  '/association-member/terms': ['2025', '2026 秋'],
  ['/association-member/list?term=' + encodeURIComponent('2026 秋')]: [],
};
const requested = [];
const pending = home.loadHomeData(async path => {
  requested.push(path);
  return { code: 200, data: fixtures[path] };
}, now);
assert.equal(requested.length, 6, 'independent requests should start together');
const first = await pending;
assert.equal(first.carousel, null);
assert.deepEqual(first.members, []);
assert.deepEqual(first.events.map(e => e.eventId), [6, 5, 4, 3], 'sort before taking four, newest finished first');
assert.deepEqual(first.notices, notices);
const retries = [];
const data = await home.loadHomeData(async path => {
  retries.push(path);
  return { code: 200, data: { content: '[{"imageUrl":"/photo.jpg"}]' } };
}, now, first);
assert.deepEqual(retries, ['/intro/showcase_bg'], 'valid empty lists need no duplicate requests');
assert.equal(data.carousel[0].imageUrl, '/photo.jpg');

deps.set('./home-data', home);
deps.set('@/lib/notice-category', load('lib/notice-category.ts'));
deps.set('@/lib/site-photos', load('lib/site-photos.ts'));
deps.set('./besti-members', load('lib/besti-members.ts'));
deps.set('@/lib/besti-members', deps.get('./besti-members'));
deps.set('@/lib/member-cards', load('lib/member-cards.ts'));
deps.set('./awardCounts', load('lib/awardCounts.ts'));
deps.set('@/lib/honor-highlights', load('lib/honor-highlights.ts'));
deps.set('./HonorPhotos', () => null);
deps.set('./components/HomeHonors', load('app/components/HomeHonors.tsx'));
deps.set('./components/MemberCard', () => null);
deps.set('./components/SiteHeader', () => null);
deps.set('next/link', ({ href, children, ...props }) => React.createElement('a', { href, ...props }, children));
const page = render(load('app/ShowcaseClient.tsx').default, { initialNow: now, initialData: data, bestHonorIds: ['1'] });
assert.equal((page.match(/<article/g) || []).length, 6);
assert.equal((page.match(/<h2>校队公告<\/h2>/g) || []).length, 1);
assert.doesNotMatch(page, /<a [^>]*>\s*<button/);
for (const href of ['/notice', '/news/1', '/competitions', '/training', '/team-space', '/honor', '/member']) {
  assert.equal(page.split(`href="${href}"`).length - 1, 1, 'one homepage link for ' + href);
}
assert.doesNotMatch(page, /href="\/contest\/signup"/);
assert.match(page, /src="\/photo.jpg"/);

// Expose drawer contents and supply the signed-in or search state before rendering.
let pathname = '';
let keyword = '';
let fixture = null;
deps.set('react', { ...React, useState: initial => React.useState(initial === null ? fixture : initial) });
deps.set('next/navigation', {
  usePathname: () => pathname,
  useRouter: () => ({}),
  useSearchParams: () => new URLSearchParams({ keyword }),
});
deps.set('./AuthNav', () => null);
deps.set('./TeamBrand', () => null);
deps.set('@/utils/auth', {});
deps.set('antd', { ...require('antd'), Drawer: ({ children }) => children });
const Header = load('app/components/SiteHeader.tsx').default;
for (const [route, target] of [['/news/1', '/notice'], ['/publicity/2', '/notice'], ['/contest/signup/3', '/competitions']]) {
  pathname = route;
  const html = render(Header);
  assert.equal(html.split(`href="${target}" aria-current="location"`).length - 1, 2, 'desktop and mobile highlight ' + target);
  assert.doesNotMatch(html, /href="\/(?:admin|profile\/|team-planner)/);
}
fixture = { role: 'super_admin', accountStatus: 'normal', userId: 27 };
const signedIn = render(Header);
for (const href of ['/profile/27', '/admin', '/team-planner']) assert.ok(signedIn.includes(`href="${href}"`));
fixture = { accountStatus: 'normal' };
assert.doesNotMatch(render(Header), /href="\/(?:admin|profile\/)/);

deps.set('../components/SiteHeader', () => null);
deps.set('@/types/user', load('types/user.ts'));
const Search = load('app/search/page.tsx').default;
fixture = { data: { contestSignups: [registering, ended[0]], notices }, now };
assert.doesNotMatch(render(Search), /搜索结果|没有匹配/);
keyword = 'C++';
const results = render(Search);
assert.match(results, /<mark>C\+\+<\/mark>/);
assert.match(results, /href="\/news\/1"/);
assert.match(results, /href="\/contest\/signup\/6"/);
assert.match(results, /正在报名/);
assert.match(results, /已结束/);
keyword = '.';
assert.doesNotMatch(render(Search), /<mark>/);
console.log('Public homepage, section links, status, partial loading, navigation and literal search passed.');
