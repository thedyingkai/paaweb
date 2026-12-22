import { isOfficialAward } from './awardCounts';
import { awardGrades, contestStageLabels, xcpcAwardGrades } from './besti-members';

export interface HonorItem {
  uid: string;
  title?: string;
  event?: string;
  family?: string;
  location?: string;
  tier?: string;
  date?: string;
  team?: string;
  imageUrl?: string;
  medalUrl?: string;
  official?: boolean | null;
  award?: string;
  contestAward?: string;
  awardGrade?: string;
  officialRank?: number;
  totalOfficialTeams?: number;
}

function awardOrder(item: HonorItem) {
  const award = item.contestAward || item.award || '';
  const grade = xcpcAwardGrades[award] || item.awardGrade || award;
  const index = awardGrades.indexOf(grade);
  return index < 0 ? awardGrades.length : index;
}

// Compare the same official field for both the numerator and denominator.
export function rankRatio({ officialRank: rank, totalOfficialTeams: total }: HonorItem) {
  if (rank && total && rank > 0 && rank <= total) return rank / total;
  return null;
}

function newest(a: HonorItem, b: HonorItem) {
  return (b.date || '').localeCompare(a.date || '') || (a.uid || '').localeCompare(b.uid || '');
}

export function honorHighlights(records: HonorItem[]) {
  const awards = records.filter(isOfficialAward);
  const recent = awards.sort(newest).slice(0, 3);
  const best = awards.sort((a, b) =>
    awardOrder(a) - awardOrder(b)
    || (rankRatio(a) ?? Infinity) - (rankRatio(b) ?? Infinity)
    || newest(a, b)
  ).slice(0, 3);
  return { recent, best };
}

export function honorEventName(item: HonorItem) {
  const name = item.event || item.title || '';
  const stage = contestStageLabels[item.tier || ''];
  if (stage && (item.family === 'ICPC' || item.family === 'CCPC')) {
    const city = item.location || name.match(/邀请赛（([^）]+)）/)?.[1] || name.match(/邀请赛([^\s（]+?)站/)?.[1];
    if (city) return `${item.family} ${city}${stage}`;
  }
  return name;
}
