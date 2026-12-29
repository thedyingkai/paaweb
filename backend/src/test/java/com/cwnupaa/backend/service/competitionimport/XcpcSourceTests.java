package com.cwnupaa.backend.service.competitionimport;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class XcpcSourceTests {
    private static final String DATA = """
            {
              "contest": {
                "contest_name":{"texts":{"zh-CN":"第 51 届 ICPC 区域赛南昌站 - 正式赛","en":"ICPC"}},
                "start_time":1797728400000,
                "options":{"submission_timestamp_unit":"millisecond"},
                "organizations":{"url":"organizations.json"},
                "problems":[{"id":"0"},{"id":"1"}],
                "medal":{"official":{"gold":1,"silver":1,"bronze":1}}
              },
              "organizations":[
                {"id":1,"name":{"texts":{"zh-CN":"北京电子科技学院"}}},
                {"id":"2","name":"北京电子科技职业学院"}
              ],
              "teams":[
                {"id":1,"name":{"texts":{"zh-CN":"测试甲","en":"test"}},"organization_id":"1","group":["official","girl"],
                 "members":[{"name":{"texts":{"zh-CN":"选手甲"}}},"选手乙"],"coaches":["教练"]},
                {"id":"2","name":"测试乙","organization":"BEIJING ELECTRONIC SCIENCE AND TECHNOLOGY INSTITUTE","group":["unofficial"]},
                {"id":"3","name":"测试丙","organization_id":2,"group":["official"]},
                {"id":"4","name":"测试丁","organization":"北京信息科技大学","group":["official"]}
              ],
              "submissions":[
                {"team_id":"1","problem_id":0,"timestamp":120000,"status":"ACCEPTED"},
                {"team_id":"1","problem_id":0,"timestamp":5000,"status":"COMPILATION_ERROR"},
                {"team_id":"1","problem_id":0,"timestamp":10000,"status":"WRONG_ANSWER"},
                {"team_id":"1","problem_id":0,"timestamp":11000,"status":"REJECTED","is_ignore":true},
                {"team_id":"1","problem_id":0,"timestamp":120000,"status":"WRONG_ANSWER"},
                {"team_id":"1","problem_id":0,"timestamp":130000,"status":"ACCEPTED"},
                {"team_id":2,"problem_id":"0","timestamp":60000,"status":"ACCEPTED"},
                {"team_id":3,"problem_id":"0","timestamp":300000,"status":"ACCEPTED"},
                {"team_id":4,"problem_id":"0","timestamp":300000,"status":"ACCEPTED"}
              ]
            }
            """;

    private static List<IncomingResult> parse(String json) throws IOException {
        return XcpcSource.parse(json.getBytes(StandardCharsets.UTF_8), null);
    }

    @Test
    void rawStationFilesMatchPackagedReplayAndCanShareABatchWithIndividualAwards() throws IOException {
        var source = new CompetitionSources("");
        var root = XcpcSource.readJson(DATA.getBytes(StandardCharsets.UTF_8));
        java.util.function.BiFunction<String,String,MultipartFile> part = (name,field) ->
                new MockMultipartFile("files",name,"application/json",root.path(field).toString().getBytes(StandardCharsets.UTF_8));
        var config = part.apply("Config.JSON","contest");
        var teams = part.apply("team.json","teams");
        var orgs = part.apply("organizations.json","organizations");
        var runs = part.apply("run.json","submissions");
        var mixed = new MockMultipartFile("files","成绩.csv","text/csv",
                "赛事,姓名,奖项\n第十一届天梯赛,测试甲,个人国一".getBytes(StandardCharsets.UTF_8));
        var batch = source.read("自动",List.of(teams,mixed,runs,orgs,config),"",null);
        var expected = parse(DATA);
        assertEquals(expected,batch.entries().stream().limit(expected.size()).map(CompetitionSources.Entry::result).toList());
        assertEquals(expected.size()+1,batch.entries().size());
        assertEquals("天梯赛",batch.entries().getLast().result().family());
        for (var bad : List.of(List.of(teams,runs,orgs),List.of(config,teams,runs),List.of(teams,teams,runs,config,orgs))) {
            assertThrows(IllegalArgumentException.class, () -> source.read("自动",bad,"",null));
        }
    }

    private static MultipartFile stationZip(String site, String json) throws IOException {
        var root = XcpcSource.readJson(json.getBytes(StandardCharsets.UTF_8));
        var parts = new java.util.LinkedHashMap<String,byte[]>();
        for (var field : java.util.Map.of("config","contest", "team","teams","run","submissions",
                "organizations","organizations").entrySet()) {
            parts.put(site + "/" + field.getKey() + ".json",root.path(field.getValue()).toString().getBytes(StandardCharsets.UTF_8));
        }
        return ResultBundleTests.archive(site + ".zip",parts,StandardCharsets.UTF_8);
    }

    @Test
    void stationArchivesKeepTheirOwnConfigTeamsAndRuns() throws IOException {
        var second = DATA.replace("南昌站", "上海站");
        var expected = new java.util.ArrayList<>(parse(DATA));
        expected.addAll(parse(second));
        var result = new CompetitionSources("").read("自动", List.of(stationZip("南昌",DATA),stationZip("上海",second)), "", null);
        assertEquals(expected,result.entries().stream().map(CompetitionSources.Entry::result).toList());
        assertTrue(result.warnings().isEmpty());
    }

    private static String timed(String fields) {
        return DATA.replace("\"start_time\":1797728400000", fields);
    }

    @Test
    void rejectsLiveBoardsEvenWhenAllSubmittedRunsHaveVerdicts() {
        Instant now = Instant.now();
        Instant start = now.minusSeconds(600);
        Instant end = now.plusSeconds(600);
        String localEnd = end.atZone(ZoneId.of("Asia/Shanghai")).toLocalDateTime().toString().replace('T', ' ');
        for (String fields : List.of(
                "\"end_time\":" + end.getEpochSecond(),
                "\"end_time\":\"" + end.toEpochMilli() + "\"",
                "\"end_time\":\"" + end + "\"",
                "\"end_time\":\"" + end.atOffset(ZoneOffset.ofHours(-5)) + "\"",
                "\"end_time\":\"" + end.atOffset(ZoneOffset.ofHours(8)).toString().replace("+08:00", "+0800") + "\"",
                "\"end_time\":\"" + localEnd + "\"",
                "\"start_time\":" + start.getEpochSecond() + ",\"duration\":1800",
                "\"start_time\":" + start.toEpochMilli() + ",\"duration\":1800000",
                "\"start_time\":\"" + start + "\",\"duration\":\"00:30:00\"",
                "\"start_time\":\"" + start + "\",\"duration\":\"PT30M\"",
                "\"start_time\":" + end.toEpochMilli())) {
            var error = assertThrows(IllegalArgumentException.class, () -> parse(timed(fields)), fields);
            assertTrue(error.getMessage().contains("尚未结束"), fields);
        }
    }

    @Test
    void allowsCompletedBoardsAndKeepsArchivalRowsIndependentOfSchedule() throws IOException {
        Instant start = Instant.now().minusSeconds(7200);
        Instant end = start.plusSeconds(3600);
        for (String fields : List.of(
                "\"start_time\":" + start.toEpochMilli() + ",\"end_time\":" + end.getEpochSecond(),
                "\"start_time\":\"" + start.atOffset(ZoneOffset.ofHours(-9)) + "\",\"duration\":3600",
                "\"start_time\":\"" + start + "\",\"duration\":60000,\"duration_unit\":\"millisecond\"",
                "\"start_time\":" + start.getEpochSecond() + ",\"duration\":3600000")) {
            var row = parse(timed(fields)).getFirst();
            assertEquals(start.atZone(ZoneId.of("Asia/Shanghai")).toLocalDate(), row.date(), fields);
            assertEquals(1, row.rank());
        }
        var archived = parse("""
                [{"school":"北京电子科技学院","event":"ICPC 区域赛","team":"参赛队","official":true,"rank":5,
                  "end_time":"2099-01-01T11:00:00Z"}]
                """).getFirst();
        assertNull(archived.date());
        assertEquals(5, archived.rank());
        assertThrows(IllegalArgumentException.class, () -> parse(timed("\"end_time\":\"不可识别\"")));
        assertThrows(IllegalArgumentException.class, () -> parse(timed(
                "\"start_time\":" + end.getEpochSecond() + ",\"end_time\":" + start.toEpochMilli())));
    }

    @Test
    void replaysTheFullBoardBeforeSelectingBestiAndKeepsStarsSeparate() throws IOException {
        var rows = parse(DATA);
        assertEquals(2, rows.size());
        var star = rows.get(0);
        assertTrue(star.starred());
        assertEquals("测试乙", star.team());
        assertEquals(1, star.rank());
        assertEquals(1, star.equivalentRank());
        assertNull(star.officialRank());
        assertEquals("金牌", star.award());
        assertEquals(List.of(), star.members());

        var team = rows.get(1);
        assertEquals("ICPC", team.family());
        assertEquals("regional", team.stage());
        assertEquals("南昌", team.location());
        assertEquals(LocalDate.of(2026, 12, 20), team.date());
        assertEquals("2026", team.academicYear());
        assertEquals("测试甲", team.team());
        assertEquals(List.of("选手甲", "选手乙"), team.members());
        assertEquals(4, team.rank());
        assertEquals(3, team.officialRank());
        assertEquals(4, team.totalTeams());
        assertEquals(3, team.totalOfficialTeams());
        assertEquals(1, team.solved());
        assertEquals(22, team.penalty());
        assertEquals("铜牌", team.award());
        assertNull(team.equivalentRank());
        assertFalse(team.starred());
    }

    @Test
    void handlesTheParticipantGroupAndLegacyMapBasedTeamAndSubmissionFiles() throws IOException {
        String json = """
                {
                  "config":{"contest_name":"2026 CCPC 全国邀请赛（南昌）","group":{"participant":"邀请赛队伍","province":"省赛队伍"},
                    "options":{"calculation_of_penalty":"accumulate_in_seconds_and_finally_to_the_minute"},
                    "medal":"ccpc"},
                  "team":{
                    "a":{"name":"省赛队","organization":"其他高校","group":["province"]},
                    "b":{"name":"测试队","organization":"北京电子科技学院","group":["participant","province"],"members":"甲、乙、丙"}
                  },
                  "run":{
                    "1":{"team_id":"a","problem_id":"B","timestamp":10,"status":"ACCEPTED"},
                    "2":{"team_id":"a","problem_id":"A","timestamp":20,"status":"ACCEPTED"},
                    "3":{"team_id":"b","problem_id":"A","timestamp":119,"status":"ACCEPTED"},
                    "4":{"team_id":"b","problem_id":"B","timestamp":179,"status":"ACCEPTED"}
                  }
                }
                """;
        LocalDate fallback = LocalDate.of(2026, 5, 24);
        var team = XcpcSource.parse(json.getBytes(StandardCharsets.UTF_8), fallback).getFirst();
        assertEquals("CCPC", team.family());
        assertEquals("invitational", team.stage());
        assertEquals(fallback, team.date());
        assertEquals(List.of("甲", "乙", "丙"), team.members());
        assertEquals(2, team.rank());
        assertEquals(1, team.officialRank());
        assertEquals(1, team.totalOfficialTeams());
        assertEquals(4, team.penalty());
        assertEquals("金牌", team.award());
        assertEquals(3, parse(json.replace("accumulate_in_seconds_and_finally_to_the_minute", "in_minutes")).getFirst().penalty());
    }

    @Test
    void usesOnlyTheInvitationalQuotaOnCombinedBoards() throws IOException {
        String combined = """
                {
                  "config":{"contest_name":"ICPC 全国邀请赛（武汉）",
                    "group":{"Invitational_participants":"邀请赛队伍","Provincial_participants":"省赛队伍","Stars":"打星队伍"},
                    "medal":{"Invitational_participants":{"gold":1,"silver":0,"bronze":0},
                             "Provincial_participants":{"gold":0,"silver":1,"bronze":0}}},
                  "team":[
                    {"id":"1","name":"省赛","organization":"其他高校","group":["Provincial_participants"]},
                    {"id":"2","name":"邀请赛","organization":"北京电子科技学院","group":["Invitational_participants","Provincial_participants"]},
                    {"id":"3","name":"打星","organization":"北京电子科技学院","group":["Stars"]}
                  ],
                  "run":[
                    {"team_id":"1","problem_id":0,"timestamp":60,"status":"ACCEPTED"},
                    {"team_id":"2","problem_id":0,"timestamp":120,"status":"ACCEPTED"},
                    {"team_id":"3","problem_id":0,"timestamp":180,"status":"ACCEPTED"}
                  ]
                }
                """;
        for (String key : List.of("Invitational_participants", "participant", "icpc")) {
            var rows = parse(combined.replace("Invitational_participants", key));
            assertEquals(2, rows.getFirst().rank());
            assertEquals(1, rows.getFirst().officialRank());
            assertEquals(1, rows.getFirst().totalOfficialTeams());
            assertEquals("金牌", rows.getFirst().award());
            assertEquals(2, rows.getLast().equivalentRank());
            assertEquals("优胜奖", rows.getLast().award());
        }
        var unknown = parse(combined.replace("\"Invitational_participants\":{\"gold\"", "\"unknown\":{\"gold\""));
        assertTrue(unknown.stream().allMatch(row -> row.award().isEmpty()));
    }

    @Test
    void avoidsAwardingFromAnAllTeamsTableThatIncludesStarredTeams() throws IOException {
        String mixed = DATA.replace("\"medal\":{\"official\"", "\"medal\":{\"all\"");
        assertTrue(parse(mixed).stream().allMatch(r -> r.award().isEmpty()));
        var officialOnly = parse(mixed.replace("[\"unofficial\"]", "[\"official\"]"));
        assertEquals("金牌", officialOnly.getFirst().award());
        assertEquals(4, officialOnly.getFirst().totalOfficialTeams());
    }

    @Test
    void neverGuessesMedalsOrAwardsAnOnlineQualifier() throws IOException {
        var qualifying = parse(DATA.replace("区域赛南昌站", "网络预选赛"));
        assertEquals("preliminary", qualifying.getFirst().stage());
        assertTrue(qualifying.stream().allMatch(r -> r.award().isEmpty()));
        var unverified = parse(DATA.replace("\"medal\"", "\"old_medal\""));
        assertTrue(unverified.stream().allMatch(r -> r.award().isEmpty()));
        var emptyQuota = parse(DATA.replace("\"gold\":1,\"silver\":1,\"bronze\":1", "\"gold\":0,\"silver\":0,\"bronze\":0"));
        assertTrue(emptyQuota.stream().allMatch(r -> r.award().isEmpty()));
    }

    @Test
    void recognizesOnlyConfirmedBelowCutoffTeamsIncludingStarsAndZeroSolves() throws IOException {
        String station = """
                {
                  "config":{"contest_name":"ICPC 区域赛昆明站","medal":{"official":{"gold":1,"silver":0,"bronze":0}}},
                  "team":[
                    {"id":"A","name":"领跑队","organization":"其他高校","official":true},
                    {"id":"B","name":"本校甲","organization":"北京电子科技学院","official":true},
                    {"id":"C","name":"本校乙","organization":"北京电子科技学院","unofficial":true}
                  ],
                  "run":[
                    {"team_id":"A","problem_id":0,"timestamp":60,"status":"ACCEPTED"},
                    {"team_id":"B","problem_id":0,"timestamp":75,"status":"WRONG_ANSWER"},
                    {"team_id":"C","problem_id":0,"timestamp":120,"status":"ACCEPTED"}
                  ]
                }
                """;
        var rows = parse(station);
        assertEquals(2, rows.size());
        assertTrue(rows.getFirst().starred());
        assertEquals(2, rows.getFirst().equivalentRank());
        assertFalse(rows.getLast().starred());
        assertEquals(0, rows.getLast().solved());
        assertTrue(rows.stream().allMatch(r -> r.award().equals("优胜奖")));
        assertTrue(parse(station.replace("区域赛昆明站", "网络预选赛")).stream().allMatch(r -> r.award().isEmpty()));
        assertTrue(parse(station.replace("\"bronze\":0", "\"other\":0")).stream().allMatch(r -> r.award().isEmpty()));
    }

    @Test
    void keepsRecognizedArchiveHonorableMentionsSeparateFromUnconfirmedResults() throws IOException {
        var rows = parse("""
                [{"school":"北京电子科技学院","event":"ICPC 区域赛","team":"甲","official":true,
                  "award":"","contestAward":"优胜奖"},
                 {"school":"北京电子科技学院","event":"CCPC 邀请赛","team":"乙","official":false,
                  "equivalentAward":"","equivalentContestAward":"优胜奖","contestAward":"金牌"},
                 {"school":"北京电子科技学院","event":"ICPC 邀请赛","team":"丙","official":true,
                  "award":"","contestAward":"","rank":317,"officialRank":310},
                 {"school":"北京电子科技学院","event":"ICPC 网络预选赛","team":"丁","official":true,
                  "award":"","contestAward":"优胜奖"}]
                """);
        assertEquals(List.of("优胜奖", "优胜奖", "", ""), rows.stream().map(IncomingResult::award).toList());
        assertFalse(rows.get(0).starred());
        assertTrue(rows.get(1).starred());
    }

    @Test
    void breaksTiesByLastSolvedMinuteAndExcludesJurySubmissions() throws IOException {
        String json = """
                {
                  "config":{"contest_name":"ICPC 区域赛昆明站","start_time":1797728400},
                  "team":[
                    {"team_id":"A","name":"其他队","organization":"其他高校","official":1},
                    {"team_id":"B","name":"本校队","organization":"北京电子科技学院","official":1}
                  ],
                  "run":[
                    {"team_id":"jury","problem_id":0,"timestamp":1,"status":"ACCEPTED"},
                    {"team_id":"A","problem_id":0,"timestamp":120,"status":"ACCEPTED"},
                    {"team_id":"A","problem_id":1,"timestamp":180,"status":"ACCEPTED"},
                    {"team_id":"B","problem_id":0,"timestamp":60,"status":"ACCEPTED"},
                    {"team_id":"B","problem_id":1,"timestamp":240,"status":"ACCEPTED"}
                  ]
                }
                """;
        var result = parse(json).getFirst();
        assertEquals(5, result.penalty());
        assertEquals(2, result.rank());
        assertEquals(LocalDate.of(2026, 12, 20), result.date());
        assertEquals(1, parse(json.replace("timestamp\":60,", "timestamp\":120,")
                .replace("timestamp\":240,", "timestamp\":185,")).getFirst().rank());
    }

    @Test
    void keepsKnownArchiveValuesAndDoesNotTreatOtherSchoolsAsBesti() throws IOException {
        var rows = parse("""
                [{"uid":"synthetic","event":"ICPC 上海站","family":"ICPC","date":"2026-12-06","tier":"regional",
                  "team":"例队","official":false,"members":["甲","乙"],"award":"金牌","equivalentAward":"银牌",
                  "rank":12,"officialRank":10,"equivalentRank":9,"solved":3,"penalty":95,
                  "sources":[],"sourceRefs":{"xcpcio":"icpc/51st/shanghai"}},
                 {"school":"北京电子科技学院附属学校","event":"ICPC","team":"其他","official":true}]
                """);
        assertEquals(1, rows.size());
        var row = rows.getFirst();
        assertEquals(12, row.rank());
        assertNull(row.officialRank());
        assertEquals(9, row.equivalentRank());
        assertEquals("银牌", row.award());
        assertEquals("https://board.xcpcio.com/icpc/51st/shanghai", row.source());
        assertThrows(IllegalArgumentException.class, () -> parse("[{\"team\":\"未说明学校\"}]"));
    }

    @Test
    void rejectsMissingOrganizationsFrozenResultsAndAmbiguousData() {
        assertThrows(IllegalArgumentException.class, () -> parse(DATA.replace("\"organizations\":[", "\"missing\":[")));
        assertThrows(IllegalArgumentException.class, () -> parse(DATA.replace("ACCEPTED", "FROZEN")));
        assertThrows(IllegalArgumentException.class, () -> parse(DATA.replace("正式赛", "热身赛")));
        assertThrows(IllegalArgumentException.class, () -> parse(DATA.replace("\"id\":\"2\",\"name\":\"测试乙\"", "\"id\":\"1\",\"name\":\"测试乙\"")));
        assertThrows(IOException.class, () -> parse(DATA + "{}"));
    }

    @Test
    void acceptsOnlyStationPathsAndDiscardsUntrustedQueryParameters() {
        String station = "icpc/51st/nanchang";
        assertEquals(station, XcpcDownload.stationOf("https://board.xcpcio.com/" + station + "/?group=official"));
        assertEquals(station, XcpcDownload.stationOf("https://xcpcio.com/board/data/" + station + "/config.json"));
        for (String url : List.of("http://board.xcpcio.com/" + station,
                "https://board.xcpcio.com.evil.invalid/" + station,
                "https://user@board.xcpcio.com/" + station,
                "https://board.xcpcio.com:8443/" + station,
                "https://board.xcpcio.com/icpc/51st/%2e%2e",
                "https://board.xcpcio.com/" + station + "/../../other",
                "https://xcpcio.com/" + station,
                "file:///icpc/51st/nanchang", "https://127.0.0.1/" + station)) {
            assertThrows(IllegalArgumentException.class, () -> XcpcSource.fetch(url, null));
        }
    }
}
