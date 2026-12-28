export const categories = {
  winter: "牛客寒假",
  invite: "邀请赛 / 市赛",
  summer: "牛客暑假多校",
  online: "网络赛",
  regional: "区域赛",
};
export type Kind = keyof typeof categories;
export type MyTeam = {
  id: number;
  season: number;
  kind: Exclude<Kind, "winter">;
  name: string;
  captain_name: string;
  first_name: string;
  second_name: string;
  leader: boolean;
};

export const seasonLabel = (year: number) => year + " – " + (year + 1) + " 赛季";

export function lineupNames(team: Pick<MyTeam, "captain_name" | "first_name" | "second_name">) {
  return [team.captain_name, team.first_name, team.second_name].filter(Boolean).join(" · ");
}

export function plannerUrl(season: number, kind: Kind, mine = false, view?: "selection" | "vp") {
  const params = new URLSearchParams({ season: String(season), tab: kind });
  if (view) params.set("view", view);
  if (mine) params.set("mine", "1");
  return "/team-planner?" + params;
}
