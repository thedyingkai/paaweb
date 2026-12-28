// XCPC 优胜奖 is participation only. A genuine 优秀奖 still counts.
type AwardResult = {
  award?: string; awardGrade?: string; contestAward?: string; official?: boolean | null;
  equivalentAward?: string; equivalentAwardGrade?: string; equivalentContestAward?: string;
};
export const isHonorableMention = (result?: string) => result === '优胜奖' || result === '等效优胜奖';

export function contestResultLabel(result?: string, starred = false) {
  if (isHonorableMention(result)) return starred || result === '等效优胜奖' ? '打星打铁' : '优胜奖';
  if (starred) return result ? '打星 · 等效' + result : '打星参赛';
  return result || '参赛记录';
}

export function isOfficialAward(row: AwardResult) {
  return row.official !== false && !isHonorableMention(row.contestAward || row.award)
    && !!(row.awardGrade || row.award);
}
export function isStarAward(row: AwardResult) {
  return row.official === false && !isHonorableMention(row.equivalentContestAward || row.equivalentAward)
    && !!(row.equivalentAwardGrade || row.equivalentContestAward || row.equivalentAward);
}

export function eventFamilies(rows: {family?: string}[]) {
  return Array.from(new Set(rows.map(row => row.family).filter((value): value is string => !!value?.trim())))
    .sort((a, b) => a === 'ICPC' ? -1 : b === 'ICPC' ? 1 : a.localeCompare(b, 'zh-CN'));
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
  family?: string; tier?: string; individual?: boolean; event?: string; title?: string; academicYear?: string;
};

// Subjects and divisions are separate awards within the same edition and stage.
export function honorEventCount(rows: HonorRow[]) {
  return new Set(rows.map(row => {
    const title = row.event || row.title || '';
    const event = row.individual ? title.replace(/（[^（）]*(?:组|个人奖)）$/, '') : title;
    return [row.family, row.academicYear, row.individual ? row.tier : '', event].join('|');
  })).size;
}

export const medalNames = ['金牌', '银牌', '铜牌'];
export const prizeNames = ['特等奖', '一等奖', '二等奖', '三等奖', '优秀奖'];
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
      const family = row.family === 'ICPC' || row.family === 'CCPC' ? 'XCPC' : row.family;
      if (family !== group.family) continue;
      const star = isStarAward(row);
      if (!star && !isOfficialAward(row)) continue;
      const result = star ? (row.equivalentContestAward || row.equivalentAward)?.replace(/^等效/, '')
        : row.individual ? row.award : row.contestAward || row.award;
      const count = counts.find(c => c.name === result);
      if (count) count[star ? 'starred' : 'official']++;
    }
    return { name: group.name, family: group.family, counts };
  });
}
