type Standing = { eligible: boolean; total: number; base: number; award: number; practice: number };

// The server has sorted all teams. Split ties before applying any visibility filters.
export function stationOrder<T extends Standing>(requested: T[], seats?: number | null) {
  const same = (a: T, b: T) => b.eligible && a.total === b.total && a.base === b.base &&
    a.award === b.award && a.practice === b.practice;
  let rank = 0;
  let last = 0;
  return requested.map((r, i) => {
    if (!r.eligible) return {r, rank: 0, tied: false, pick: null};
    if (i >= last) {
      rank = i + 1;
      last = rank;
      while (last < requested.length && same(r, requested[last])) last++;
    }
    const pick = seats == null ? null : rank > seats ? "wait" : last <= seats ? "selected" : "draw";
    return {r, rank, tied: last > rank, pick};
  });
}
