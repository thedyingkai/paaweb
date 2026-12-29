package com.cwnupaa.backend.service.competitionimport;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** One team or individual result, before account matching and duplicate checks. */
public record IncomingResult(
        String family, String event, LocalDate date, String stage, String division,
        String team, List<String> members, String award, boolean starred,
        Integer rank, Integer officialRank, Integer solved, Integer penalty, Integer score,
        String source, String row, Integer equivalentRank, Integer totalTeams, Integer totalOfficialTeams,
        String location, String academicYear, Evidence evidence) {
    public record Evidence(String uid, Map<String,String> sources, String basis, boolean checked) {
        public static final Evidence EMPTY=new Evidence("",Map.of(),"",false);
        public Evidence { sources=Map.copyOf(sources); }
    }
    public IncomingResult(String family, String event, LocalDate date, String stage, String division,
                          String team, List<String> members, String award, boolean starred,
                          Integer rank, Integer officialRank, Integer solved, Integer penalty, Integer score,
                          String source, String row) {
        this(family, event, date, stage, division, team, members, award, starred,
                rank, officialRank, solved, penalty, score, source, row, null, null, null, "", "", Evidence.EMPTY);
    }

    public IncomingResult {
        members = members == null ? List.of() : List.copyOf(members);
    }

    public IncomingResult withDate(LocalDate value) {
        return new IncomingResult(family, event, value, stage, division, team, members, award, starred, rank,
                officialRank, solved, penalty, score, source, row, equivalentRank, totalTeams, totalOfficialTeams,
                location, academicYear, evidence);
    }
}
