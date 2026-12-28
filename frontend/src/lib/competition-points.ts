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
