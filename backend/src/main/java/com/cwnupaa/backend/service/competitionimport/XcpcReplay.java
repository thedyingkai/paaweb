package com.cwnupaa.backend.service.competitionimport;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.cwnupaa.backend.service.competitionimport.XcpcSource.first;
import static com.cwnupaa.backend.service.competitionimport.XcpcSource.name;

/** XCPCIO ranks by solves, penalty, then the minute of the last solve. */
final class XcpcReplay {
    private static final Comparator<Team> ORDER = Comparator.comparingInt((Team t) -> -t.solved)
            .thenComparingLong(t -> t.penalty).thenComparingLong(t -> t.lastMinute);

    private XcpcReplay() {}

    static List<IncomingResult> results(XcpcSource.Contest contest, JsonNode config, JsonNode rawTeams,
                                        JsonNode organizations, JsonNode rawRuns) {
        checkRows(rawTeams, 10000, "队伍");
        checkRows(rawRuns, 150000, "提交");
        String officialGroup = officialGroup(config);
        Map<String, Team> teams = teams(config.path("group"), officialGroup, rawTeams, organizations);
        score(config, teams, rawRuns);
        List<Team> sorted = new ArrayList<>(teams.values());
        sorted.sort(ORDER);
        int officialTotal = 0, effectiveTotal = 0;
        for (Team t : sorted) {
            if (t.official) {
                officialTotal++;
                if (t.solved > 0) effectiveTotal++;
            }
        }
        Medals medals = Medals.from(config.path("medal"), effectiveTotal, officialGroup, officialTotal == sorted.size());
        List<IncomingResult> results = new ArrayList<>();
        int officialBefore = 0, rank = 0, officialRank = 0;
        for (int i = 0; i < sorted.size(); i++) {
            Team team = sorted.get(i);
            if (i == 0 || ORDER.compare(team, sorted.get(i - 1)) != 0) {
                rank = i + 1;
                officialRank = officialBefore + 1;
            }
            if (team.official) officialBefore++;
            if (!team.besti) continue;
            if (!team.official && !team.starred) {
                throw new IllegalArgumentException("本校队伍的参赛组别不明确，无法确认是否打星");
            }
            String teamName = name(first(team.raw, "name", "team_name"));
            if (teamName.isEmpty()) throw new IllegalArgumentException("XCPCIO 本校队伍缺少队名");
            String row = "总榜第 " + rank + " 名";
            String award = "";
            if (team.starred && officialTotal > 0) row += "，打星等效第 " + officialRank + " 名";
            if (!contest.stage().equals("preliminary")) {
                award = XcpcSource.declaredAward(team.raw, team.starred);
                if (award.isEmpty() && officialTotal > 0 && medals != null) {
                    award = medals.at(officialRank, team.solved);
                    row += "，" + medals.basis;
                }
            }
            results.add(new IncomingResult(contest.family(), contest.event(), contest.date(), contest.stage(), "",
                    teamName, XcpcSource.members(team.raw), award, team.starred, rank, team.starred ? null : officialRank,
                    team.solved, Math.toIntExact(team.penalty / 60), null, contest.source(), row,
                    team.starred && officialTotal > 0 ? officialRank : null, sorted.size(), officialTotal,
                    contest.location(), contest.academicYear(),new IncomingResult.Evidence("",Map.of(),
                    row.contains("，") && !award.isBlank() ? row.substring(row.indexOf("，")+1) : "", !award.isBlank())));
        }
        return results;
    }

    private static String officialGroup(JsonNode config) {
        // Combined invitationals and provincial contests share runs but have separate medal tables.
        JsonNode groups = config.path("group");
        for (String key : List.of("official", "participant", "Invitational_participants", "icpc")) {
            if (groups.has(key)) return key;
        }
        if (config.path("medal").has("all") && !groups.has("unofficial")) return "all";
        return "official";
    }

    private static Map<String, Team> teams(JsonNode groups, String officialGroup, JsonNode rows, JsonNode organizations) {
        Set<String> bestiIds = new HashSet<>();
        var orgEntries = organizations.fields();
        for (JsonNode org : organizations) {
            String key = organizations.isObject() ? orgEntries.next().getKey() : "";
            if (XcpcSource.isBesti(org)) bestiIds.add(org.path("id").asText(key));
        }
        bestiIds.remove("");
        Map<String, Team> teams = new LinkedHashMap<>();
        var entries = rows.fields();
        for (JsonNode row : rows) {
            String key = rows.isObject() ? entries.next().getKey() : "";
            String id = first(row, "id", "team_id").asText(key);
            if (id.isBlank() || teams.containsKey(id)) throw new IllegalArgumentException("XCPCIO 队伍编号缺失或重复");
            JsonNode school = first(row, "organization", "school");
            boolean besti = school.isMissingNode() ? bestiIds.contains(row.path("organization_id").asText(""))
                    : XcpcSource.isBesti(school);
            boolean official = flag(row.path("official"));
            boolean starred = flag(row.path("unofficial")) || flag(row.path("starred"));
            JsonNode group = row.path("group");
            for (JsonNode g : group.isArray() ? group : List.of(group)) {
                String value = g.asText("");
                String label = name(groups.path(value));
                if (value.equals(officialGroup) || label.equals("正式") || label.equals("正式队伍")
                        || (groups.size() == 1 && label.equals("默认队伍组"))
                        || (groups.has("NE-star") && Set.of("NE-A", "NE-B", "NE-female").contains(value))) {
                    official = true;
                }
                if (value.equals("unofficial") || label.equals("打星队伍") || label.equals("打星")) starred = true;
            }
            if (!official && row.hasNonNull("official")) starred = true;
            if (!starred && !official) {
                if (officialGroup.equals("all")) official = true;
                else if (group.isMissingNode() || group.isNull() || (group.isArray() && group.isEmpty())) {
                    if (!groups.isEmpty()) throw new IllegalArgumentException("XCPCIO 赛站设有参赛分组，但部分队伍缺少组别");
                    official = true;
                }
            }
            if (official && starred) throw new IllegalArgumentException("XCPCIO 队伍的正式与打星状态冲突");
            teams.put(id, new Team(row, besti, official, starred));
        }
        return teams;
    }

    private static boolean flag(JsonNode node) {
        return node.asBoolean() || "1".equals(node.asText());
    }

    private static final class Team {
        final JsonNode raw;
        final boolean besti;
        final boolean official;
        final boolean starred;
        final Set<String> solvedProblems = new HashSet<>();
        final Map<String, Integer> failures = new HashMap<>();
        int solved;
        long lastMinute;
        long penalty;

        Team(JsonNode raw, boolean besti, boolean official, boolean starred) {
            this.raw = raw;
            this.besti = besti;
            this.official = official;
            this.starred = starred;
        }
    }

    private static void checkRows(JsonNode rows, int max, String kind) {
        if (!(rows.isArray() || rows.isObject()) || rows.isEmpty() || rows.size() > max) {
            throw new IllegalArgumentException("XCPCIO " + kind + "数据缺失、格式错误或超过 " + max + " 条");
        }
    }

    private record Run(Team team, String problem, long timestamp, boolean accepted) {}

    private static void score(JsonNode config, Map<String, Team> teams, JsonNode rows) {
        JsonNode options = config.path("options");
        long unit = switch (options.path("submission_timestamp_unit").asText("second")) {
            case "second" -> 1;
            case "millisecond" -> 1_000;
            case "microsecond" -> 1_000_000;
            case "nanosecond" -> 1_000_000_000;
            default -> throw new IllegalArgumentException("无法识别 XCPCIO 提交时间单位");
        };
        String mode = options.path("calculation_of_penalty").asText("in_minutes");
        if (!Set.of("in_minutes", "in_seconds", "accumulate_in_seconds_and_finally_to_the_minute").contains(mode)) {
            throw new IllegalArgumentException("无法识别 XCPCIO 罚时规则");
        }
        long penalty = config.path("penalty").asLong(1200);
        if (penalty < 0 || penalty > 86400) throw new IllegalArgumentException("XCPCIO 每次错误提交罚时无效");
        Set<String> problems = new HashSet<>();
        for (JsonNode p : config.path("problems")) {
            if (p.hasNonNull("id")) problems.add(p.get("id").asText());
        }
        List<Run> runs = new ArrayList<>();
        for (JsonNode row : rows) {
            if (row.path("is_ignore").asBoolean()) continue;
            String teamId = row.path("team_id").asText("");
            Team team = teams.get(teamId);
            // The 49th ICPC Kunming data includes jury runs outside the contestant list.
            if (team == null && teamId.equalsIgnoreCase("jury")) continue;
            boolean accepted;
            switch (row.path("status").asText().toUpperCase(Locale.ROOT)) {
                case "ACCEPTED", "CORRECT", "AC" -> accepted = true;
                case "WRONG_ANSWER", "REJECTED", "RUNTIME_ERROR", "TIME_LIMIT_EXCEEDED", "MEMORY_LIMIT_EXCEEDED",
                        "OUTPUT_LIMIT_EXCEEDED", "IDLENESS_LIMIT_EXCEEDED", "NO_OUTPUT", "JUDGEMENT_FAILED",
                        "HACKED", "WA", "RE", "TLE", "MLE", "OLE" -> accepted = false;
                case "COMPILATION_ERROR", "PRESENTATION_ERROR", "CONFIGURATION_ERROR", "SYSTEM_ERROR",
                        "CANCELED", "SKIPPED", "CE", "PE" -> { continue; }
                case "PENDING", "WAITING", "COMPILING", "JUDGING", "FROZEN" ->
                        throw new IllegalArgumentException("XCPCIO 榜单仍有封榜或待判提交，请使用解封后的终榜");
                default -> throw new IllegalArgumentException("XCPCIO 榜单包含无法识别的提交状态");
            }
            String problem = row.path("problem_id").asText("");
            long timestamp = row.path("timestamp").asLong(-1);
            if (team == null || problem.isBlank() || (!problems.isEmpty() && !problems.contains(problem))
                    || timestamp < 0 || timestamp / unit > 7 * 86400) {
                throw new IllegalArgumentException("XCPCIO 提交的队伍、题号或时间与赛站数据不符");
            }
            runs.add(new Run(team, problem, timestamp, accepted));
        }
        runs.sort(Comparator.comparingLong(Run::timestamp).thenComparing(r -> !r.accepted));
        for (Run run : runs) {
            Team t = run.team;
            if (t.solvedProblems.contains(run.problem)) continue;
            if (run.accepted) {
                t.solvedProblems.add(run.problem);
                t.solved++;
                long seconds = run.timestamp / unit;
                t.lastMinute = seconds / 60;
                t.penalty += (mode.equals("in_minutes") ? t.lastMinute * 60 : seconds)
                        + penalty * t.failures.getOrDefault(run.problem, 0);
            } else t.failures.merge(run.problem, 1, Integer::sum);
        }
        if (mode.equals("accumulate_in_seconds_and_finally_to_the_minute")) {
            for (Team t : teams.values()) t.penalty = (t.penalty / 60) * 60;
        }
    }

    private record Medals(int gold, int silver, int bronze, String basis) {
        static Medals from(JsonNode medal, int effective, String group, boolean allOfficial) {
            if ("ccpc".equals(medal.asText()) && effective > 0) {
                // This rule applies only when the station explicitly selects XCPCIO's "ccpc" policy.
                return new Medals((effective + 9) / 10, (effective * 3 + 9) / 10, (effective * 6 + 9) / 10,
                        "榜单指定 CCPC 比例，正式有效队 " + effective + " 支");
            }
            if (group.equals("all") && !allOfficial) return null;
            JsonNode quota = medal.has(group) ? medal.get(group) : medal.path("official");
            if (quota.isMissingNode() && allOfficial) quota = medal.path("all");
            int g = count(quota.path("gold")), s = count(quota.path("silver")), b = count(quota.path("bronze"));
            if (g < 0 || s < 0 || b < 0 || g + s + b == 0) return null;
            return new Medals(g, g + s, g + s + b, "榜单名额 " + g + " 金 " + s + " 银 " + b + " 铜");
        }

        private static int count(JsonNode n) {
            return n.asText("").matches("[0-9]{1,5}") ? n.asInt() : -1;
        }

        String at(int rank, int solved) {
            // BESTI also records confirmed below-cutoff results for teams with zero solves.
            if (rank > bronze) return "优胜奖";
            if (solved == 0) return "";
            if (rank <= gold) return "金牌";
            if (rank <= silver) return "银牌";
            return "铜牌";
        }
    }
}
