import assert from "node:assert/strict";
import { competitionFamilies, competitionScore, ratingSeries, ratingValue, ratingExtras } from "../src/lib/competition-points.ts";

assert.deepEqual(competitionFamilies, ["XCPC", "蓝桥杯", "天梯赛"]);
assert.deepEqual(ratingSeries, ["总分", "XCPC", "蓝桥杯", "天梯赛", "刷题"]);
const term = { ratingAll: 2250, ratingPractice: 200, competitionDetails: [
  {family:'XCPC', points:700}, {family:'蓝桥杯', points:250}, {family:'蓝桥杯', points:550}, {family:'天梯赛', points:550}
] };
assert.deepEqual(ratingSeries.map(key => ratingValue(term,key)), [2250,700,800,550,200]);
assert.deepEqual(ratingSeries.map(key => ratingValue({},key)), [0,0,0,0,0]);
assert.deepEqual(ratingExtras(term), { other: 0, unitemized: 0 });
const mixed = { ...term, ratingAll: 2800, competitionDetails: [
  ...term.competitionDetails, { family: "其他", points: 250 }, { family: "其他", points: 300 }
] };
assert.deepEqual(ratingSeries.map(key => ratingValue(mixed,key)), [2800,700,800,550,200]);
assert.deepEqual(ratingExtras(mixed), { other: 550, unitemized: 0 });
assert.deepEqual(ratingExtras({ ratingAll: 650, ratingPractice: 150 }), { other: 0, unitemized: 500 });
assert.deepEqual(ratingExtras({}), { other: 0, unitemized: 0 });
const scores = lines => competitionFamilies.map(family => competitionScore(lines, family));
assert.deepEqual(scores([]), [0, 0, 0]);
assert.deepEqual(scores(undefined), [0, 0, 0]);
assert.deepEqual(scores([
  { family: "XCPC", stage: "邀请赛", points: 550 },
  { family: "XCPC", stage: "区域赛", points: 700 },
  { family: "天梯赛", points: 550 },
  { family: "蓝桥杯", points: 400 },
  { family: "其他", points: 250 },
]), [1250, 400, 550]);
assert.deepEqual(scores([{ family: "XCPC", points: 550 }]), [550, 0, 0]);
console.log("All three competition columns remain present. Scores reconcile by family.");
