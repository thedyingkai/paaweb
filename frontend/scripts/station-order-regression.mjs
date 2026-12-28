// Run with node --experimental-strip-types scripts/station-order-regression.mjs from frontend.
import assert from "node:assert/strict";
import { stationOrder } from "../src/app/team-planner/stationOrder.ts";

const team = (total, award, eligible = true) => ({ total, base: total, award, practice: 100, eligible });
const rows = [team(1000, 250), team(950, 200), team(950, 200), team(950, 180), team(950, 180, false)];
const results = (seats) => stationOrder(rows, seats).map(x => x.pick);
assert.deepEqual(stationOrder(rows, 2).map(x => x.rank), [1,2,2,4,0]);
assert.deepEqual(results(null), [null, null, null, null, null]);
assert.deepEqual(results(0), ["wait", "wait", "wait", "wait", null]);
assert.deepEqual(results(2), ["selected", "draw", "draw", "wait", null]);
assert.deepEqual(results(3), ["selected", "selected", "selected", "wait", null]);
assert.deepEqual(stationOrder(rows.slice(1), 2).map(x => x.pick), ["selected", "selected", "wait", null]);
console.log("Station ties, alternate order and unknown capacities passed");
