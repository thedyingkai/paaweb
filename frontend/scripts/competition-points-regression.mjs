import assert from "node:assert/strict";
import { competitionFamilies, competitionScore } from "../src/lib/competition-points.ts";

assert.deepEqual(competitionFamilies, ["XCPC", "蓝桥杯", "天梯赛"]);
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
