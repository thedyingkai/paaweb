package com.cwnupaa.backend.service;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.time.LocalDate;

class CompetitionPointsTests {
    private int score(String family,String title,String stage,String division,String level,String grade,String medal) {
        return CompetitionPoints.award(family,title, LocalDate.of(2026,1,1),stage,division,
                level,grade,medal,false,null,123).points();
    }
    @Test void fullGridAndZeroes() {
        String[] stages={"final","regional","invitational","city","national","provincial",null};
        int[][] expected={{1000,850,700},{850,700,550},{700,550,400},{700,550,400},
                          {550,400,250},{250,200,150},{550,400,250}};
        for(int i=0;i<stages.length;i++) {
            String family=i<4?"ICPC":i<6?"蓝桥杯":"天梯赛";
            String division=i<4?null:i<6?"B组":"个人奖";
            for(int j=0;j<3;j++) {
                String grade=new String[]{"一等奖","二等奖","三等奖"}[j];
                String medal=i<4?new String[]{"金牌","银牌","铜牌"}[j]:null;
                assertEquals(expected[i][j],score(family,"赛事",stages[i],division,i<6?"省部级":"国家级",grade,medal));
            }
        }
        assertEquals(0,score("CCPC","竞赛","invitational",null,"省部级","优秀奖","优胜奖"));
        assertEquals(0,score("ICPC","打星打铁","regional",null,"国家级","优秀奖",null));
        assertEquals(0,score("ICPC","线上训练赛","regional",null,"国家级","二等奖","银牌"));
    }
    @Test void legacyCertificatesAndExplicitGroups() {
        assertEquals(550,score(null,"蓝桥杯 大学 B 组全国总决赛",null,null,"省部级","一等奖",null));
        assertEquals(550,score(null,"ICPC 全国邀请赛",null,null,"省部级","二等奖",null));
        assertEquals(550,score(null,"团体程序设计天梯赛个人奖",null,null,"国家级","一等奖",null));
        assertEquals(123,score("蓝桥杯","蓝桥杯","national","A组","省部级","一等奖",null));
        assertEquals(123,score("天梯赛","团体程序设计天梯赛",null,"团体奖","国家级","一等奖",null));
        assertEquals(123,score("天梯赛","天梯赛",null,"个人奖","省部级","一等奖",null));
        assertEquals(123,score("马蹄杯","邀请赛",null,null,"省部级","二等奖",null));
    }
}
