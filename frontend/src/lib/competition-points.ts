export const competitionFamilies = ['XCPC', '蓝桥杯', '天梯赛'] as const;

export type CompetitionPoint = {
  family: string;
  event: string;
  date: string;
  stage: string;
  result: string;
  points: number;
};

export type ScoreBand = {
  family: string;
  stage: string;
  first: number;
  second: number;
  third: number;
};

export function competitionScore(lines: CompetitionPoint[] | undefined, family: string) {
  return (lines ?? []).reduce((sum, line) => sum + (line.family === family ? line.points : 0), 0);
}

export type RatingHistoryItem = {
  termName?: string;
  startTime?: string;
  contestName?: string;
  ratingAll?: number;
  ratingContest?: number;
  ratingCertificate?: number;
  ratingPractice?: number;
  competitionDetails?: CompetitionPoint[];
};

export const ratingSeries = ['总分', ...competitionFamilies, '刷题'] as const;
export type RatingSeries = typeof ratingSeries[number];
export function ratingValue(record: RatingHistoryItem, series: RatingSeries) {
  if (series === '总分') return record.ratingAll ?? 0;
  if (series === '刷题') return record.ratingPractice ?? 0;
  return competitionScore(record.competitionDetails, series);
}

// Keep the five series stable. Older snapshots can have totals without event lines.
export function ratingExtras(record: RatingHistoryItem) {
  let other = 0;
  let accounted = record.ratingPractice ?? 0;
  for (const line of record.competitionDetails ?? []) {
    accounted += line.points;
    if (!competitionFamilies.some(family => family === line.family)) other += line.points;
  }
  return { other, unitemized: Math.max(0, (record.ratingAll ?? 0) - accounted) };
}
