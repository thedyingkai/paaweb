import { contestResultLabel } from '../src/lib/awardCounts.ts';
import assert from 'node:assert/strict';
import { resultsUrl, officialStandings, competitionRows, filterCompetitions, boardCount, eventInstant } from '../src/lib/competitions.ts';
import { isOfficialAward, isStarAward, eventFamilies, individualHonor, honorTotals, honorEventCount } from '../src/lib/awardCounts.ts';
const campus = {
  eventId: 1, name: '校赛决赛', categoryName: 'DKYCPC-F 校赛', signupMode: 'roster',
  eventStart: '2026-11-28 13:00:00', eventEnd: '2026-11-28 18:00:00',
};
const league = { ...campus, eventId: 2, name: '联赛', categoryName: '联赛', eventStart: '2026-11-27T17:00:00Z' };
const camp = {
  eventId: 3, name: '牛客', signupMode: 'squad', signupStart: '2026-12-21 22:09:00', signupEnd: '2027-01-04 22:09:00',
  eventStart: '2027-01-27 14:00:00', eventEnd: '2027-02-17 18:00:00',
};
const final = { slug: 'final', title: '校赛决赛', eventId: 1, date: '2026-11-28', total: 61, format: 'xcpc' };
const boards = [
  { slug: 'external', title: 'ICPC 南昌', date: '2026-12-20' },
  { ...final, slug: 'league', title: '大学生程序设计联赛', eventId: 2, total: 246 },
  final, { ...final, slug: 'warmup', title: '热身赛', date: '2026-11-27' },
  { ...final, slug: 'prelim', title: '校赛初赛', date: '2026-10-20', format: 'ioi', total: 106 }, final,
];
const events = [campus, league, camp];
const rows = competitionRows(events, boards);
const filter = (tab, query = '', time = '2026-12-22 00:00:00') => filterCompetitions(rows, query, tab, eventInstant(time));
assert.equal(rows.length, 5);
assert.equal(filter('all')[0].event.eventId, 3);
assert.deepEqual(filter('ended').map(row => row.board.slug), ['final','league','warmup','prelim']);
assert.equal(filter('all','DKYCPC').length, 3);
assert.equal(filter('all','决赛').length, 1);
assert.equal(filter('all','初赛')[0].event, undefined);
assert.equal(filter('all','ICPC').length, 0);
assert.equal(boardCount(filter('all','联赛')[0].board), '246 人');
assert.equal(boardCount(filter('all','初赛')[0].board), '106 个账号');
assert.equal(filter('registering','','2026-12-21 22:09:00').length, 1);
assert.equal(filter('registering','','2027-01-04 22:09:00').length, 0);
assert.equal(filter('ongoing','','2027-01-27 14:00:00').length, 1);
assert.equal(competitionRows([],boards).length, 4);
assert.equal(competitionRows(events,[]).length, 3);

const entries = [
  { family:'CCPC', contestAward:'优胜奖', awardGrade:'优秀奖', official:true },
  { family:'ICPC', equivalentContestAward:'优胜奖', equivalentAwardGrade:'优秀奖', official:false },
  { family:'ICPC', contestAward:'铜牌', awardGrade:'三等奖', official:true },
  { family:'CCPC', equivalentContestAward:'金牌', equivalentAwardGrade:'一等奖', official:false },
  { family:'CCPC', official:true },
];
assert.deepEqual(eventFamilies(entries), ['ICPC','CCPC']);
assert.deepEqual(entries.filter(isOfficialAward), [entries[2]]);
assert.deepEqual(entries.filter(isStarAward), [entries[3]]);
assert.equal(isOfficialAward({awardGrade:'优秀奖', official:true}), true);
assert.equal(isOfficialAward({award:'优胜奖', official:true}), false);
assert.equal(isStarAward({equivalentAward:'优胜奖', official:false}), false);
console.log('Competition merge, search, status, partial API failures and award accounting passed.');

const old = { slug:'2025-final', local:true, date:'2025-10-12', format:'xcpc', title:'首届校赛' };
assert.equal(competitionRows([], [old, old]).length, 1);
assert.equal(competitionRows([], [old])[0].event, undefined);
assert.equal(competitionRows([], [{...old, local:false}]).length, 0);
assert.equal(contestResultLabel('优胜奖', false), '优胜奖');
assert.equal(contestResultLabel('优胜奖', true), '打星打铁');
assert.equal(contestResultLabel('等效优胜奖'), '打星打铁');
assert.equal(contestResultLabel('铜牌', true), '打星 · 等效铜牌');

const provincial = {
  uid: 'member-101', family: '蓝桥杯', date: '2026-04-12', stage: 'provincial',
  title: '第十七届蓝桥杯省赛（Java 软件开发，大学B组）', participant: '选手甲', grade: '一等奖', award: '省赛一等奖',
};
const individual = [
  provincial,
  { ...provincial, uid: 'member-102', title: '第十七届蓝桥杯省赛（C/C++ 程序设计，大学B组）', participant: '选手乙' },
  { ...provincial, uid: 'member-103', stage: 'national', title: '第十七届蓝桥杯全国总决赛', grade: '二等奖', award: '全国总决赛二等奖' },
  { ...provincial, uid: 'member-104', family: '天梯赛', stage: 'individual', title: '天梯赛（个人奖）', award: '全国个人一等奖', score: 252 },
].map(individualHonor);
assert.equal(honorEventCount(individual), 3);
assert.equal(individual[0].contestAward, '省赛一等奖');
assert.deepEqual(individual[1].members, ['选手乙']);
assert.equal(individual[3].score, 252);
const totals = honorTotals([
  ...individual,
  { family: 'ICPC', tier: 'invitational', contestAward: '银牌', awardGrade: '二等奖' },
  { family: 'CCPC', tier: 'regional', official: false, equivalentContestAward: '铜牌' },
  { family: 'CCPC', tier: 'final', contestAward: '优胜奖', awardGrade: '优秀奖' },
]);
assert.deepEqual(totals.map(g => g.name), ['省赛 / 邀请赛', '区域赛', 'Final', '蓝桥杯国赛', '蓝桥杯省赛', '天梯赛个人国奖']);
assert.deepEqual(totals.map(g => g.counts.map(c => c.official)), [
  [0,1,0], [0,0,0], [0,0,0], [0,0,1,0,0], [0,2,0,0,0], [0,1,0,0,0],
]);
assert.equal(totals[1].counts.find(c => c.name === '铜牌').starred, 1);


assert.equal(resultsUrl('prelim', 'ioi'), '/contest/results/prelim');
assert.equal(resultsUrl('final', 'xcpc'), '/standings/final');
assert.equal(resultsUrl('history-1234'), '/standings/history-1234');
const source = { name: 'XCPCIO', url: 'https://board.xcpcio.com/icpc/2015/pku_online' };
assert.equal(officialStandings([{name:'CPCFinder', url:'https://example.org'}, source]), source.url);
assert.equal(officialStandings([{...source, url:'https://board.xcpcio.com.example.org/'}]), undefined);

const leagueFinal = { ...final, slug:'league-final', eventId:2, title:'登峰杯联赛（正式赛）' };
const leagueWarmup = { ...leagueFinal, slug:'league-warmup', date:'2026-11-27', title:'登峰杯联赛（热身赛）', total:247 };
const rounds = competitionRows([league], [leagueWarmup, leagueFinal, {slug:'away', format:'xcpc'}]);
assert.equal(rounds.length, 2);
assert.equal(rounds[0].board.slug, leagueFinal.slug);
assert.equal(rounds[1].board.slug, leagueWarmup.slug);
assert.equal(rounds[1].event, undefined);
assert.equal(filterCompetitions(rounds, '热身赛', 'all', eventInstant('2026-12-01 00:00:00'))[0].board.total, 247);
