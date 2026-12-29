package com.cwnupaa.backend.service;

import com.cwnupaa.backend.utils.BestiRecordPolicy;
import com.cwnupaa.backend.vo.CompetitionPoint;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/** Team points are independent of the school's certificate grade and honor statistics. */
public final class CompetitionPoints {
    private CompetitionPoints() {}
    public static final String XCPC = "XCPC", LANQIAO = "蓝桥杯", GPLT = "天梯赛", OTHER = "其他";
    public record Band(String family, String stage, int first, int second, int third) {
        int score(String result, int fallback) {
            return switch (result) {
                case "金牌", "一等奖" -> first;
                case "银牌", "二等奖" -> second;
                case "铜牌", "三等奖" -> third;
                default -> fallback;
            };
        }
    }
    private static final Band FINAL = new Band(XCPC,"总决赛",1000,850,700);
    private static final Band REGIONAL = new Band(XCPC,"区域赛",850,700,550);
    private static final Band INVITE = new Band(XCPC,"邀请赛 / 市赛",700,550,400);
    private static final Band NATIONAL_B = new Band(LANQIAO,"B 组国赛",550,400,250);
    private static final Band PROVINCIAL_B = new Band(LANQIAO,"B 组省赛",250,200,150);
    private static final Band INDIVIDUAL = new Band(GPLT,"个人全国奖",550,400,250);
    public static final List<Band> RULES = List.of(FINAL,REGIONAL,INVITE,NATIONAL_B,PROVINCIAL_B,INDIVIDUAL);
    private static final Pattern GROUP_B = Pattern.compile("(?<![A-Z])B组|大学B类|本科B类|GROUPB(?![A-Z])");

    static String normalize(String text) {
        return Normalizer.normalize(Objects.toString(text,""), Normalizer.Form.NFKC)
                .replaceAll("[\\s\\p{Z}]+","").toUpperCase(Locale.ROOT);
    }
    static String family(String declared, String title) {
        if (XCPC.equals(declared) || BestiRecordPolicy.isXcpc(declared)) return XCPC;
        if (LANQIAO.equals(declared) || GPLT.equals(declared)) return declared;
        if (declared != null && !declared.isBlank()) return OTHER;
        String name=normalize(title);
        if (name.contains("蓝桥杯") || name.contains("LANQIAO")) return LANQIAO;
        if (name.contains("天梯赛") || name.contains("GPLT")) return GPLT;
        if (name.contains("ICPC") || name.contains("CCPC") || name.contains("XCPC")
                || name.contains("国际大学生程序设计竞赛") || name.contains("中国大学生程序设计竞赛")) return XCPC;
        return OTHER;
    }
    private static Band band(String family,String stage,String division,String level,String name) {
        if (XCPC.equals(family)) {
            if ("regional".equals(stage)) return REGIONAL;
            if ("invitational".equals(stage) || "city".equals(stage)) return INVITE;
            if ("final".equals(stage)) return FINAL;
            if (name.contains("总决赛") || name.contains("CHAMPIONSHIP") || name.contains("ECFINAL")
                    || name.contains("CCPCFINAL")) return FINAL;
            if (name.contains("邀请赛") || name.contains("市赛") || name.contains("INVITATIONAL")) return INVITE;
            if (name.contains("区域赛") || name.contains("分站赛") || name.contains("REGIONAL")) return REGIONAL;
        }
        if (LANQIAO.equals(family) && ("B组".equals(division)
                || (division.isBlank() && GROUP_B.matcher(name).find()))) {
            if ("provincial".equals(stage)) return PROVINCIAL_B;
            if ("national".equals(stage)) return NATIONAL_B;
            if (name.contains("省赛") || name.contains("省级")) return PROVINCIAL_B;
            // The official competition name on provincial certificates also contains “全国”.
            String stageText=name.replace("全国软件和信息技术专业人才大赛","")
                    .replace("全国大学生软件和信息技术大赛","");
            if (stageText.contains("国赛") || stageText.contains("全国") || stageText.contains("总决赛")) return NATIONAL_B;
        }
        if (GPLT.equals(family) && "国家级".equals(level) && ("个人奖".equals(division)
                || (division.isBlank() && name.contains("个人") && !name.contains("团体奖")))) return INDIVIDUAL;
        return null;
    }
    static CompetitionPoint award(String declared, String title, LocalDate date, String stage,
                                  String division, String level, String grade, String medal,
                                  boolean starred, String project, int fallback) {
        String family=family(declared,title);
        String name=normalize(title)+" "+normalize(project);
        Band rule=band(family,stage,normalize(division),level,name);
        String result=Objects.toString(grade,"");
        if (XCPC.equals(family)) {
            if (medal!=null && !medal.isBlank()) result=medal;
            else result=switch(result) {
                case "一等奖" -> "金牌";
                case "二等奖" -> "银牌";
                case "三等奖" -> "铜牌";
                default -> result;
            };
        }
        int points=rule==null?fallback:rule.score(result,fallback);
        if (MemberAwardRatingService.excluded(title) || MemberAwardRatingService.excluded(project)
                || MemberAwardRatingService.excluded(result) || (XCPC.equals(family) && "优秀奖".equals(result))) points=0;
        String stageName=rule==null?Objects.toString(division,""):rule.stage();
        if (rule==INVITE) stageName="city".equals(stage) || name.contains("市赛") ? "市赛" : "邀请赛";
        return new CompetitionPoint(family,Objects.toString(title,""),Objects.toString(date,""),stageName,
                (starred?"打星等效":"")+(result.isBlank()?"获奖":result),Math.max(0,points));
    }
}
