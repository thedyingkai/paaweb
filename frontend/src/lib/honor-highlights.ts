import { isOfficialAward } from './awardCounts';
import type { PhotoFields } from './site-photos';
import { awardGrades, awardStages, contestStageLabels, xcpcAwardGrades } from './besti-members';

export interface HonorItem extends PhotoFields {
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
  awardLevel?: string;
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

const levelPriority = ['国家级', '省部级', '校级'];

function levelOrder(item: HonorItem) {
  const level = item.awardLevel || awardStages(item.family).find(stage => stage.value === item.tier)?.level;
  const index = levelPriority.indexOf(level || '');
  return index < 0 ? levelPriority.length : index;
}

// Compare the same official field for both the numerator and denominator.
export function rankRatio({ officialRank: rank, totalOfficialTeams: total }: HonorItem) {
  if (rank && total && rank > 0 && rank <= total) return rank / total;
  return null;
}

function newest(a: HonorItem, b: HonorItem) {
  return (b.date || '').localeCompare(a.date || '') || (a.uid || '').localeCompare(b.uid || '');
}

export function honorHighlights(records: HonorItem[], bestIds: readonly string[] = []) {
  const awards = records.filter(isOfficialAward);
  const recent = awards.sort(newest).slice(0, 3);
  // The school can curate the best row. Only eligible results can be pinned.
  // Fill any vacancies by medal, recognition level, then official rank ratio.
  const priority = (item: HonorItem) => {
    const position = bestIds.indexOf(item.uid);
    return position < 0 ? bestIds.length : position;
  };
  const best = awards.sort((a, b) =>
    priority(a) - priority(b)
    || awardOrder(a) - awardOrder(b)
    || levelOrder(a) - levelOrder(b)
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
