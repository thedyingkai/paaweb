// A 优胜奖 keeps its rating grade. A genuine 优秀奖 in another competition is still an award.
type AwardResult = {
  award?: string; awardGrade?: string; contestAward?: string; official?: boolean | null;
  equivalentAward?: string; equivalentAwardGrade?: string; equivalentContestAward?: string;
};
export const pointsOnly = (result?: string) => result === '优胜奖';

export function isOfficialAward(row: AwardResult) {
  return row.official !== false && !pointsOnly(row.contestAward || row.award)
    && !!(row.awardGrade || row.award);
}
export function isStarAward(row: AwardResult) {
  return row.official === false && !pointsOnly(row.equivalentContestAward || row.equivalentAward)
    && !!(row.equivalentAwardGrade || row.equivalentContestAward || row.equivalentAward);
}

export function eventFamilies(rows: {family?: string}[]) {
  return Array.from(new Set(rows.map(row => row.family).filter((value): value is string => !!value?.trim())))
    .sort((a, b) => a === 'ICPC' ? -1 : b === 'ICPC' ? 1 : a.localeCompare(b, 'zh-CN'));
}
