// Run with node scripts/honor-views-regression.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import ts from 'typescript';
import React from 'react';
import { renderToStaticMarkup } from 'react-dom/server';

const require = createRequire(import.meta.url);
const deps = new Map();
function load(file) {
  const code = ts.transpileModule(readFileSync(new URL('../src/' + file, import.meta.url), 'utf8'), {
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS, jsx: ts.JsxEmit.ReactJSX, esModuleInterop: true },
  }).outputText;
  const api = {};
  new Function('require', 'exports', code)(name => name.endsWith('.css') ? {} : deps.get(name) || require(name), api);
  return api;
}
const counts = load('lib/awardCounts.ts');
deps.set('@/lib/awardCounts', counts);
deps.set('@/lib/competitions', load('lib/competitions.ts'));
const { filterHonors, honorEventCount, honorTotals, honorResultName, individualHonor, isOfficialAward, isStarAward } = counts;
const event = { family: 'ICPC', event: 'A 站', tier: 'regional', date: '2027-11-11', official: true };
const school = [
  { ...event, uid: 'one', team: 'A', members: ['选手甲'], contestAward: '铜牌' },
  { ...event, uid: 'two', team: 'B', contestAward: '优胜奖', awardGrade: '优秀奖' },
  { ...event, uid: 'three', team: 'C', official: false, equivalentContestAward: '优胜奖', equivalentAwardGrade: '优秀奖' },
  { ...event, uid: 'four', team: 'D', official: false, equivalentContestAward: '等效银牌' },
  { ...event, uid: 'five', team: 'E', official: false, equivalentAwardGrade: '优秀奖' },
  { ...event, uid: 'six', team: 'F', date: '2026-11-11', contestAward: '金牌' },
];
const participant = { family: '蓝桥杯', stage: 'provincial', date: '2027-04-10', participant: '选手甲', grade: '一等奖', award: '省赛一等奖' };
const people = [
  { ...participant, uid: 'member-1', title: '蓝桥杯省赛（Java，大学B组）' },
  { ...participant, uid: 'member-2', title: '蓝桥杯省赛（C/C++，大学A组）', participant: '选手乙', grade: '优秀奖', award: '省赛优秀奖' },
  { ...participant, uid: 'member-3', title: '天梯赛（个人奖）', family: '天梯赛', stage: 'individual', score: 0, award: '全国个人一等奖' },
].map(individualHonor);
const records = [...school, ...people];
assert.deepEqual(counts.eventFamilies([...people, ...school, {family:'CCPC'}]), ['ICPC','CCPC','蓝桥杯','天梯赛']);
const selected = (mode = 'all', name = '', family = 'all') => filterHonors(records, '2027', family, mode, name);
assert.equal(honorEventCount(records), 4);
assert.equal(honorEventCount(selected()), 3);
assert.deepEqual(selected('awards').map(row => row.uid), ['one', 'member-1', 'member-2', 'member-3']);
assert.deepEqual(selected('equivalent').map(row => row.uid), ['four']);
assert.deepEqual(selected('all', '选手甲').map(row => row.uid), ['one', 'member-1', 'member-3']);
assert.deepEqual(selected('all', '打星打铁').map(row => row.uid), ['three']);
assert.deepEqual(selected('all', '优胜奖').map(row => row.uid), ['two']);
assert.equal(selected('all', ' java ', '蓝桥杯').length, 1);
assert.equal(selected('awards', '', '天梯赛')[0].score, 0);
assert.equal(honorResultName(school[3]), '打星 · 等效银牌');
assert.equal(isOfficialAward({ ...event, awardGrade: '优秀奖' }), false);
assert.equal(isStarAward(school[4]), false);
const groups = honorTotals(selected());
assert.equal(groups.length, 6);
assert.deepEqual(groups.map(group => group.counts.reduce((n, c) => n + c.official, 0)), [0, 1, 0, 0, 2, 1]);
assert.deepEqual(groups.map(group => group.counts.reduce((n, c) => n + c.starred, 0)), [0, 1, 0, 0, 0, 0]);

const { PersonalResultTable } = load('app/contest/results/ArchivedResults.tsx');
const rows = [
  ...school.slice(0, 4).map(item => ({
    board: { slug: 'history-' + item.uid, title: item.team, date: item.date, format: 'xcpc' },
    result: { key: item.uid, official: item.official, rank: 4, solved: 0, penalty: 0,
      awards: [item.official ? item.contestAward : item.uid === 'three' ? '等效优胜奖' : item.equivalentContestAward] },
  })),
  ...people.map(item => ({
    board: { slug: item.uid, title: item.title, date: item.date, format: 'award' },
    result: { key: item.uid, official: true, rank: null, awards: [item.contestAward], points: item.score },
  })),
  { board: {slug:'local', title:'校内赛', format:'ioi', local:true}, result:{key:'x', rank: 8, points: 100} },
  { board: {slug:'outside', title:'校外赛', format:'xcpc', sourceUrl:'https://example.org/results'}, result:{key:'y', official:null} },
];
const html = renderToStaticMarkup(React.createElement(PersonalResultTable, { rows }));
for (const value of ['铜牌', '优胜奖', '打星打铁', '打星 · 等效银牌', '省赛一等奖', '省赛优秀奖', '全国个人一等奖',
  '0 分', '0 题 · 罚时 0', '/standings/history-one', '/contest/results/local', 'https://example.org/results']) {
  assert.ok(html.includes(value), value);
}
assert.equal(html.match(/>\*</g)?.length, 2);
assert.doesNotMatch(html, /等效等效|等效优胜奖|学校认定|\/contest\/results\/member-|\/standings\/outside/);
console.log('Honor filters, multi-team counts, personal results and standings links passed.');
