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
