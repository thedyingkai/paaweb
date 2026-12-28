import assert from 'node:assert/strict';
import { categories, lineupNames, plannerUrl, seasonLabel } from '../src/app/team-planner/teams.ts';

assert.deepEqual(Object.keys(categories), ['winter', 'invite', 'summer', 'online', 'regional']);
assert.equal(seasonLabel(2026), '2026 – 2027 赛季');
assert.equal(lineupNames({ captain_name: '甲', first_name: '乙', second_name: '丙' }), '甲 · 乙 · 丙');
assert.equal(lineupNames({ captain_name: '甲', first_name: '', second_name: '丙' }), '甲 · 丙');
for (const kind of ['invite', 'summer', 'online', 'regional']) {
  for (const season of [2026, 2027]) {
    const direct = '/team-planner?season=' + season + '&tab=' + kind;
    assert.equal(plannerUrl(season, kind, true), direct + '&mine=1');
    assert.equal(plannerUrl(season, kind, false), direct);
  }
}
assert.equal(plannerUrl(2027, 'invite', true, 'selection'), '/team-planner?season=2027&tab=invite&view=selection&mine=1');
assert.equal(plannerUrl(2026, 'regional', false, 'vp'), '/team-planner?season=2026&tab=regional&view=vp');
console.log('Verified season labels, team lineups, personal filters and planner links.');
