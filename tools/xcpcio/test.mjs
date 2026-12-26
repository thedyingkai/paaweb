import { strict as assert } from 'node:assert';
import { readFileSync } from 'node:fs';
import { adapt, applyPublished } from './data.mjs';
const read = name => readFileSync(new URL(name, import.meta.url), 'utf8');
const route = read('../../frontend/src/app/standings/[slug]/route.ts');
// The async chunks import ../board.js. A query string on the entry point creates a
// second Vue instance in browsers, which breaks both the router and slot rendering.
assert.match(route, /type="module" src="\/xcpcio\/board\.js"/);
assert.doesNotMatch(route, /<iframe|_next|SiteHeader/);
assert.match(read('../../frontend/public/xcpcio/board.css'), /\.stnd\b/);
const feed = { contest: {}, teams: [], submissions: [] };
assert.equal(adapt({code:200,data:feed}), feed);
assert.throws(() => adapt({code:404}));
assert.throws(() => adapt({code:200,data:{type:"GPLT"}}));
const snapshot = adapt({code:200,data:{
  board:{format:'xcpc',date:'2025-01-01',title:'Test'},
  rows:[{key:'a',name:'A',official:true,rank:15,solved:4,penalty:501,awards:['银牌']}],
}});
assert.equal(snapshot.submissions.length,0);
assert.deepEqual(snapshot.contest.problem_id,[]);
function makeRank() {
  return {teams:[{id:'a',rank:1,problemStatistics:[]},{id:'b',rank:2,problemStatistics:[]}],
    options:{group:"all",battleOfGiants:{enable:false}},contest:{},rankStatistics:{teamSolvedNumIndex:[]}};
}
const history=makeRank();
history.teams.pop();
applyPublished(history,snapshot);
assert.equal(history.teams[0].rank,15);
assert.equal(history.teams[0].penalty,501*60);
assert.deepEqual(history.teams[0].awards,["Silver"]);
const standings = [{id:'b',rank:1,medal:'Gold'},{id:'a',rank:'*'}];
const final=makeRank();
applyPublished(final,{standings});
assert.deepEqual(final.teams.map(t=>[t.id,t.rank,t.awards]),[['b',1,['Gold']],['a','*',[]]]);
const progress=makeRank();
progress.options.enableFilterSubmissionsByTimestamp = true;
applyPublished(progress,{standings});
assert.deepEqual(progress.teams,makeRank().teams);
const replay=makeRank();
replay.contest.replayContestStartTimestamp = 600;
applyPublished(replay,{standings});
assert.deepEqual(replay.teams,makeRank().teams);
const group=makeRank();
group.options.group="official";
applyPublished(group,{standings});
assert.deepEqual(group.teams.map(t=>t.rank),[1,2]);
console.log("XCPCIO entry, snapshots, publication order, group ranking and replay passed.");
