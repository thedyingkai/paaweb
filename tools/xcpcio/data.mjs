// The public archive has real XCPCIO event feeds. A subset of older competitions
// and the live leaderboard API supply published scores only. Never invent runs.
function epoch(date) {
  const iso = date.replace(" ", "T");
  return Date.parse(/(Z|[+-]\d\d:\d\d)$/.test(iso) ? iso : iso + "+08:00") / 1000;
}

function award(row) {
  if (row.medal) return row.medal;
  const value = row.awards?.find(item => /^[金银铜][奖牌]$/.test(item));
  return value && {金:"Gold", 银:"Silver", 铜:"Bronze"}[value[0]];
}

export function adapt(response) {
  if (response?.code !== 200 || !response.data) throw Error("榜单数据不可用");
  const data = response.data;
  if (data.contest && data.teams && data.submissions) return data;
  const history = data.board?.format === "xcpc";
  if (!history && data.type !== "XCPC") throw Error("所选赛事没有 XCPC 榜单");
  const board = history ? data.board : data;
  const start = epoch(history ? board.date + "T00:00:00" : board.startTime);
  const groups = { official: "正式队伍", unofficial: "打星队伍" };
  const teams = [];
  const standings = [];
  for (const row of data.rows) {
    const id = String(history ? row.key : row.itemId);
    const star = history ? !row.official : row.isStar;
    const group = [star ? "unofficial" : "official"];
    if (row.group) {
      const key = "division-" + row.group;
      groups[key] = row.group;
      group.push(key);
    }
    teams.push({
      id, group, name: row.name || board.title,
      organization: row.school || row.organization || "",
      members: history ? row.members ?? [] : row.memberInfos?.map(m => m.name) ?? [],
    });
    standings.push({
      id, rank: star ? "*" : row.rank ?? row.allRank ?? "—",
      medal: star ? undefined : award(row),
      solved: row.solved, penalty: row.penalty, cells: row.problemStatus,
    });
  }
  return {
    contest: {
      contest_name: board.title,
      start_time: start, end_time: history ? start + 86400 : epoch(board.endTime),
      penalty: 1200, frozen_time: 0, group: groups,
      problem_id: (history ? [] : board.problems.map(p => String(p.id))),
      options: { enable_organization: true, disable_pending_page: true },
    },
    teams, submissions: [], standings, snapshot: true,
  };
}

function setSnapshot(team, row) {
  team.solvedProblemNum = row.solved ?? 0;
  team.penalty = (row.penalty ?? 0) * 60;
  for (const p of team.problemStatistics) {
    const cell = row.cells?.[p.problem.label];
    if (!cell || cell.status === "NONE") continue;
    p.isSubmitted = true;
    p.totalCount = Math.max(1, cell.tryCount || 0);
    p.isSolved = cell.status === "AC";
    p.isFirstSolved = !!cell.isFirstAc;
    p.pendingCount = cell.status === "PENDING" ? p.totalCount : 0;
    p.failedCount = p.totalCount - Number(p.isSolved) - p.pendingCount;
    p.lastSubmitTimestamp = (cell.time ?? 0) * 60;
    if (p.isSolved) {
      p.solvedTimestamp = p.lastSubmitTimestamp;
      p.problem.statistics.acceptedNum++;
    }
  }
}

export function applyPublished(rank, data) {
  if (!data?.standings) return;
  const { options, contest, teams, rankStatistics } = rank;
  if (!data.snapshot && (contest.replayContestStartTimestamp != null ||
      options.enableFilterSubmissionsByTimestamp)) return;
  // An official rank can exclude starred teams. Keep the published tie order
  // and medals on the overall final board only. XCPCIO computes subgroup ranks.
  const all = options.group === "all" && !options.battleOfGiants.enable;
  const byId = new Map(data.standings.map((s, index) => [s.id, { ...s, index }]));
  for (const team of teams) {
    const row = byId.get(team.id);
    if (!row) continue;
    if (data.snapshot) setSnapshot(team, row);
    if (all || data.snapshot) {
      team.rank = row.rank;
      team.originalRank = row.index + 1;
    }
    team.awards = row.medal ? [row.medal] : [];
  }
  if (all || data.snapshot) {
    teams.sort((a, b) => a.originalRank - b.originalRank);
  }
  if (data.snapshot) {
    const counts = [];
    for (const t of teams) counts[t.solvedProblemNum] = (counts[t.solvedProblemNum] || 0) + 1;
    rankStatistics.maxSolvedProblems = Math.max(0, counts.length - 1);
    rankStatistics.teamSolvedNum = counts;
    let level = 0;
    for (let i = counts.length - 1; i >= 0; i--) {
      if (counts[i]) level++;
      rankStatistics.teamSolvedNumIndex[i] = level;
    }
  }
}
