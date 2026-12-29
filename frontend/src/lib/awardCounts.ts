// XCPC 优胜奖 is participation only. A genuine 优秀奖 still counts.
type AwardResult = {
  family?: string;
  award?: string; awardGrade?: string; contestAward?: string; official?: boolean | null;
  equivalentAward?: string; equivalentAwardGrade?: string; equivalentContestAward?: string;
};
export const medalNames = ['金牌', '银牌', '铜牌'];
export const prizeNames = ['特等奖', '一等奖', '二等奖', '三等奖', '优秀奖'];
export const isHonorableMention = (result?: string) =>
  ['优胜奖', '等效优胜奖', '打星打铁'].includes(result?.trim() || '');

export function contestResultLabel(result?: string, starred = false) {
  const name = result?.trim();
  if (isHonorableMention(name)) return !starred && name === '优胜奖' ? '优胜奖' : '打星打铁';
  if (starred) return name ? '打星 · 等效' + name.replace(/^等效/, '') : '打星参赛';
  return name || '参赛记录';
}

// XCPC stores the organizer's medal separately from the school's grade.
const isXcpc = (row: AwardResult) => row.family === 'ICPC' || row.family === 'CCPC' || row.family === 'XCPC';
export function competitionAwardName(row: AwardResult) {
  return row.official === false
    ? row.equivalentContestAward?.trim() || row.equivalentAward?.trim() || ''
    : row.contestAward?.trim() || row.award?.trim() || '';
}

export function isOfficialAward(row: AwardResult) {
  if (row.official === false) return false;
  const result = competitionAwardName(row);
  if (isXcpc(row)) return medalNames.includes(result);
  const award = result || row.awardGrade?.trim();
  return !!award && !isHonorableMention(award);
}
export function isStarAward(row: AwardResult) {
  if (row.official !== false) return false;
  const result = competitionAwardName(row);
  if (isXcpc(row)) return medalNames.includes(result.replace(/^等效/, ''));
  const award = result || row.equivalentAwardGrade?.trim();
  return !!award && !isHonorableMention(award);
}

export function eventFamilies(rows: {family?: string}[]) {
  const order = new Map(['ICPC', 'CCPC', '蓝桥杯', '天梯赛'].map((name, index) => [name, index]));
  return Array.from(new Set(rows.map(row => row.family).filter((value): value is string => !!value?.trim())))
    .sort((a, b) => (order.get(a) ?? order.size) - (order.get(b) ?? order.size) || a.localeCompare(b, 'zh-CN'));
}

export type IndividualAward = {
  uid: string; title: string; date: string; family: '蓝桥杯' | '天梯赛';
  stage: 'national' | 'provincial' | 'individual';
  participant: string; grade: string; award: string; score?: number;
};
export function individualHonor(row: IndividualAward) {
  return {
    uid: row.uid, title: row.title, date: row.date, family: row.family,
    academicYear: row.date.slice(0, 4), tier: row.stage, members: [row.participant],
    award: row.grade, contestAward: row.award, official: true, individual: true, score: row.score,
  };
}

type HonorRow = AwardResult & {
  tier?: string; individual?: boolean; event?: string; title?: string; academicYear?: string;
  date?: string; members?: string[]; team?: string; location?: string;
};

export function honorYear(row: HonorRow) {
  return String(row.academicYear || row.date?.slice(0, 4) || '');
}

export const honorTierNames: Record<string, string> = {
  regional: '区域赛', invitational: '邀请赛', city: '市赛', final: 'Final', national: '国赛',
  provincial: '省赛', individual: '个人国奖', preliminary: '网络预选赛', ladies: '女生赛', other: '其他',
};
export const honorResultName = (row: HonorRow) => contestResultLabel(competitionAwardName(row), row.official === false);

export function filterHonors<T extends HonorRow>(rows: T[], year: string, family: string, mode: string, keyword: string) {
  const term = keyword.trim().toLowerCase();
  return rows.filter(row =>
    (year === 'all' || honorYear(row) === year) &&
    (family === 'all' || row.family === family) &&
    (mode === 'all' || (mode === 'awards' && isOfficialAward(row)) || (mode === 'equivalent' && isStarAward(row))) &&
    (!term || [row.event, row.title, row.family, honorTierNames[row.tier || ''], row.location, row.team,
      honorResultName(row), ...(row.members || [])].join(' ').toLowerCase().includes(term))
  ).sort((a, b) => (b.date || honorYear(b)).localeCompare(a.date || honorYear(a)));
}

// Subjects and divisions are separate awards within the same edition and stage.
export function honorEventCount(rows: HonorRow[]) {
  return new Set(rows.map(row => {
    const title = row.event || row.title || '';
    const event = row.individual ? title.replace(/（[^（）]*(?:组|个人奖)）$/, '') : title;
    // Match the date/family/event key used by the historical team standings.
    return row.individual ? [row.family, honorYear(row), row.tier, event].join('|')
      : [row.family, row.date || honorYear(row), event].join('|');
  })).size;
}

export function honorTotals(rows: HonorRow[]) {
  const groups = [
    { name: '省赛 / 邀请赛', tiers: ['invitational','city','provincial'], family: 'XCPC' },
    { name: '区域赛', tiers: ['regional'], family: 'XCPC' },
    { name: 'Final', tiers: ['final'], family: 'XCPC' },
    { name: '蓝桥杯国赛', tiers: ['national'], family: '蓝桥杯' },
    { name: '蓝桥杯省赛', tiers: ['provincial'], family: '蓝桥杯' },
    { name: '天梯赛个人国奖', tiers: ['individual'], family: '天梯赛' },
  ];
  return groups.map(group => {
    const counts = (group.family === 'XCPC' ? medalNames : prizeNames)
      .map(name => ({ name, official: 0, starred: 0 }));
    for (const row of rows) {
      if (!group.tiers.includes(row.tier || '')) continue;
      const family = isXcpc(row) ? 'XCPC' : row.family;
      if (family !== group.family) continue;
      const star = isStarAward(row);
      if (!star && !isOfficialAward(row)) continue;
      const result = row.individual ? row.award : competitionAwardName(row).replace(/^等效/, '');
      const count = counts.find(c => c.name === result);
      if (count) count[star ? 'starred' : 'official']++;
    }
    return { name: group.name, family: group.family, counts };
  });
}
