package com.cwnupaa.backend.vo;

/** Public score lines contain no evidence, account information or reviewer notes. */
public record CompetitionPoint(String family, String event, String date, String stage,
                               String result, int points) {}
