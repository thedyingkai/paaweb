// Run with node scripts/honor-highlights-regression.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import ts from 'typescript';

function load(name) {
  const api = {};
  const code = ts.transpileModule(readFileSync(new URL('../src/lib/' + name + '.ts', import.meta.url), 'utf8'), {
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS },
  }).outputText;
  new Function('require', 'exports', code)(load, api);
  return api;
}
const { honorHighlights, honorEventName } = load('honor-highlights');

const result = (uid, date, award, officialRank, totalOfficialTeams) =>
  ({ uid, date, award, officialRank, totalOfficialTeams, official: true });
const records = [
  result('silver', '2026-05-17', '银牌', 86, 368),
  result('small', '2026-11-08', '银牌', 84, 299),
  result('old', '2024-05-03', '金牌', 20, 125),
  { ...result('new', '2026-12-20', '铜牌', 213, 397), sortOrder: 132 },
  result('incomplete', '2026-10-18', '银牌', 1, 0),
  result('bestSilver', '2025-07-29', '银牌', 30, 281),
  { ...result('star', '2026-12-23', '金牌', 1, 500), official: false, imageUrl: 'star.jpg' },
  { ...result('points', '2026-12-22', '优胜奖', 2, 500), awardGrade: '优秀奖', imageUrl: 'p.jpg' },
  { uid: 'photo', date: '2026-12-21', imageUrl: 'p.jpg', official: true },
];
const ids = list => list.map(item => item.uid);
const before = structuredClone(records);
const { recent, best } = honorHighlights(records);
assert.deepEqual(ids(recent), ['new', 'small', 'incomplete']);
assert.deepEqual(ids(best), ['old', 'bestSilver', 'silver']);
assert.deepEqual(records, before);
assert.deepEqual(honorHighlights([...records].reverse()), { recent, best });
assert.deepEqual(honorHighlights(records.slice(-3)), { recent: [], best: [] });
assert.deepEqual(honorHighlights([records[0]]), { recent: [records[0]], best: [records[0]] });
const tie = [result('a', '2025-01-01', '银牌', 2, 10), result('b', '2026-01-01', '银牌', 4, 20)];
assert.deepEqual(ids(honorHighlights(tie).best), ['b', 'a']);
const invitational = { family: 'ICPC', tier: 'invitational' };
const group = [
  { ...result('shanghai', '2025-11-23', '铜牌', 121, 331), family: 'ICPC', tier: 'regional' },
  { ...result('other', '2026-05-02', '银牌', 76, 354), ...invitational },
  { ...result('shenyang', '2026-07-29', '银牌', 30, 281), ...invitational },
  { ...result('leshan', '2026-11-08', '银牌', 84, 299), family: 'CCPC', tier: 'regional' },
  ...records.slice(-3),
];
const curated = ['leshan', 'shenyang', 'shanghai'];
assert.deepEqual(ids(honorHighlights(group).best), ['leshan', 'shenyang', 'other']);
assert.deepEqual(ids(honorHighlights(group, curated).best), curated);
assert.deepEqual(ids(honorHighlights(group, curated).recent), ['leshan', 'shenyang', 'other']);
assert.deepEqual(ids(honorHighlights(group, ['missing', 'star', 'points', 'shanghai']).best),
  ['shanghai', 'leshan', 'shenyang']);
assert.deepEqual(ids(honorHighlights([
  { ...group[2], tier: undefined, awardLevel: '省部级' },
  { ...group[3], tier: undefined, awardLevel: '国家级' },
]).best), ['leshan', 'shenyang']);
assert.equal(honorEventName({ ...invitational, event: '全国邀请赛（沈阳）' }), 'ICPC 沈阳邀请赛');
assert.equal(honorEventName({ ...invitational, event: '邀请赛西安站 - 正式赛' }), 'ICPC 西安邀请赛');
assert.equal(honorEventName({ family: 'CCPC', tier: 'regional', location: '乐山' }), 'CCPC 乐山区域赛');
console.log('Home honors passed.');
