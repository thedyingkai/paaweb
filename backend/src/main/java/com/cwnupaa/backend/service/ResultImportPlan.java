package com.cwnupaa.backend.service;

import com.cwnupaa.backend.service.competitionimport.CompetitionSources.Entry;
import com.cwnupaa.backend.service.competitionimport.IncomingResult;
import com.cwnupaa.backend.utils.BestiRecordPolicy;

import java.text.Normalizer;
import java.time.LocalDate;
import java.util.*;

/** Pure planning shared by preview and locked confirmation. Account identifiers never enter the public DTO. */
final class ResultImportPlan {
    record Account(long id, String number) {}
    record Owner(int slot, Account account) {}
    record Prior(long userId, String family, String title, LocalDate date, String stage, String division,
                 String award, Integer score, String status) {}

    record Decision(Entry entry, List<Owner> owners, String status, String message) {
        boolean ready() { return "ready".equals(status); }
        Decision exclude(String status, String reason) { return new Decision(entry, owners, status, reason); }
        Map<String,Object> publicRow(int id) {
            var r = entry.result();
            var v = new LinkedHashMap<String,Object>();
            v.put("id",id);
            v.put("source",entry.origin());
            v.put("family",r.family());
            v.put("event",r.event());
            v.put("date",Objects.toString(r.date(),""));
            v.put("stage",r.stage());
            v.put("division",r.division());
            v.put("team",r.team());
            v.put("members",r.members());
            v.put("result",label(r));
            v.put("score",r.score());
            v.put("rank",r.rank());
            v.put("solved",r.solved());
            v.put("penalty",r.penalty());
            v.put("starred",r.starred());
            v.put("matched",owners.size());
            v.put("status",status);
            v.put("message",message);
            return v;
        }
    }

    static String label(IncomingResult r) {
        if (!BestiRecordPolicy.isXcpc(r.family())) return BestiRecordPolicy.competitionAward(
                r.family(), r.stage(), r.division(), "天梯赛".equals(r.family()) ? "国家级" : "", r.award());
        if (r.award().isBlank()) return r.starred() ? "打星参赛" : "参赛记录";
        if (!r.starred()) return r.award();
        return "优胜奖".equals(r.award()) ? "打星打铁" : "打星 · 等效" + r.award();
    }

    private static String key(Object text) {
        return Normalizer.normalize(Objects.toString(text,""), Normalizer.Form.NFKC)
                .replaceAll("[\\s\\p{Z}]+","").toLowerCase(Locale.ROOT);
    }

    private static String invalid(IncomingResult r) {
        if (r.event().isBlank() || r.event().length()>200) return "请填写赛事全称（不超过 200 字）";
        if (r.date()==null) return "请在上方补充比赛日期";
        if (r.date().getYear()<1970 || r.date().isAfter(BestiRecordPolicy.today())) return "比赛日期无效或尚未到达";
        if (r.team().length()>200 || r.members().stream().anyMatch(s -> s.isBlank() || s.length()>100))
            return "队名或成员姓名不符合长度要求";
        if (BestiRecordPolicy.isXcpc(r.family())) {
            if (r.team().isBlank()) return "缺少队名";
            if (r.members().size()>3) return "请核对队员名单，最多 3 人";
            if (!Set.of("invitational","city","regional","final","preliminary").contains(r.stage())) return "未识别比赛阶段";
            if (!r.award().isEmpty() && (!BestiRecordPolicy.XCPC_AWARD_GRADES.containsKey(r.award()) ||
                    "preliminary".equals(r.stage()))) return "比赛阶段和奖项不符";
            if (r.officialRank()!=null && r.starred()) return "打星队不能填写正式名次";
            if (r.location().length()>100 || r.source().length()>1000) return "赛站信息过长";
        } else {
            if (r.members().size()!=1) return "个人奖需要一位获奖人";
            if (!BestiRecordPolicy.AWARD_GRADES.contains(r.award())) return "请核对个人奖项";
            if ("蓝桥杯".equals(r.family())) {
                if (!Set.of("national","provincial").contains(r.stage()) || r.division().isBlank() ||
                        r.division().length()>24) return "请核对蓝桥杯阶段和组别";
            } else if (!"天梯赛".equals(r.family()) || !"national".equals(r.stage()) ||
                    !"个人奖".equals(r.division())) return "只接受天梯赛全国个人奖";
        }
        return "";
    }

    private final Map<String,List<Account>> accounts;
    private final Map<Long,List<Prior>> awards = new HashMap<>();
    private final Map<String,List<Map<String,Object>>> archive = new HashMap<>();
    private final Set<String> knownIds = new HashSet<>();

    ResultImportPlan(Map<String,List<Account>> accounts, List<Prior> records, List<Map<String,Object>> honors) {
        this.accounts=accounts;
        for (Prior p:records) awards.computeIfAbsent(p.userId(), k->new ArrayList<>()).add(p);
        for (var h:honors) {
            if (h.get("uid")!=null) knownIds.add(h.get("uid").toString());
            if (BestiRecordPolicy.isXcpc(Objects.toString(h.get("family"),"")))
                archive.computeIfAbsent(h.get("family")+"|"+key(h.get("team")), k->new ArrayList<>()).add(h);
        }
    }

    List<Decision> review(List<Entry> entries) {
        var plans = new ArrayList<Decision>(entries.size());
        var positions = new HashMap<String,List<Integer>>();
        var individualDays = new HashMap<String,List<Integer>>();
        for (var entry:entries) {
            var decision = decide(entry);
            int index = plans.size();
            plans.add(decision);
            if (!decision.ready()) continue;
            var r = entry.result();
            String prefix = r.family()+"|"+r.stage()+"|";
            if (BestiRecordPolicy.isXcpc(r.family())) {
                add(positions, prefix + r.date()+"|"+key(r.team()), index);
                if (!r.evidence().uid().isEmpty()) add(positions,"uid|"+r.evidence().uid(),index);
                if (!r.source().isEmpty()) add(positions, prefix + r.source()+"|"+key(r.team()), index);
                for (Owner owner : decision.owners()) {
                    add(positions, prefix+r.date()+"|user|"+owner.account.id(), index);
                    if (!r.source().isBlank()) add(positions,prefix+r.source()+"|user|"+owner.account.id(),index);
                }
            } else {
                add(individualDays, prefix+r.date()+"|"+decision.owners().getFirst().account.id(),index);
                add(positions, prefix+r.date().getYear()+"|"+key(r.event())+"|"+decision.owners().getFirst().account.id(),index);
            }
        }
        for (var day:individualDays.entrySet()) {
            var projects=new HashMap<String,List<Integer>>();
            for (int index:day.getValue()) {
                var r=entries.get(index).result();
                add(projects,"蓝桥杯".equals(r.family())?MemberAwardRatingService.lanqiaoProject(r.event()):"",index);
            }
            if (projects.containsKey("")) positions.put("day|"+day.getKey(),day.getValue());
            else projects.forEach((project,ids)->positions.put("project|"+day.getKey()+"|"+project,ids));
        }
        for (var group : positions.values()) {
            if (group.size()<2) continue;
            int first = group.getFirst();
            boolean same = group.stream().allMatch(i -> alike(plans.get(first).entry.result(),plans.get(i).entry.result()));
            for (int i:group) {
                var d = plans.get(i);
                if (!same) plans.set(i,d.exclude("conflict","同一批名单中有不同的成绩或队员，请核对后重传"));
                else if (i!=first && d.ready()) plans.set(i,d.exclude("duplicate","与本批第 "+(first+1)+" 条重复"));
            }
        }
        return List.copyOf(plans);
    }

    private static void add(Map<String,List<Integer>> keys, String key, int index) {
        keys.computeIfAbsent(key,k -> new ArrayList<>()).add(index);
    }

    private static boolean alike(IncomingResult a, IncomingResult b) {
        return Objects.equals(a.date(),b.date()) && a.award().equals(b.award()) && a.starred()==b.starred() &&
                key(a.team()).equals(key(b.team())) && a.division().equals(b.division()) &&
                key(a.event()).equals(key(b.event())) && a.members().equals(b.members()) &&
                Objects.equals(a.score(),b.score()) && Objects.equals(a.rank(),b.rank()) &&
                Objects.equals(a.officialRank(),b.officialRank()) && Objects.equals(a.equivalentRank(),b.equivalentRank()) &&
                Objects.equals(a.solved(),b.solved()) && Objects.equals(a.penalty(),b.penalty());
    }

    private Decision decide(Entry entry) {
        var r = entry.result();
        String error=invalid(r);
        if (!error.isEmpty()) return new Decision(entry,List.of(),"invalid",error);
        var owners=new ArrayList<Owner>();
        boolean ambiguous=false;
        for (int i=0; i<r.members().size(); i++) {
            var name=r.members().get(i);
            var people=accounts.getOrDefault(name,List.of());
            if (Collections.frequency(r.members(),name)>1 || people.size()>1) ambiguous=true;
            else if (people.size()==1 && !people.getFirst().number().isBlank()) owners.add(new Owner(i+1,people.getFirst()));
        }
        var d=new Decision(entry,List.copyOf(owners),"ready","");
        if (BestiRecordPolicy.isXcpc(r.family())) {
            for (var h:archive.getOrDefault(r.family()+"|"+key(r.team()),List.of())) {
                boolean day=r.date().toString().equals(h.get("date"));
                boolean station=!r.source().isBlank() && h.get("sourceRefs") instanceof Map<?,?> refs &&
                        r.source().equals("https://board.xcpcio.com/"+refs.get("xcpcio"));
                if (!station && !(day && (r.stage().equals(h.get("tier")) || key(r.event()).equals(key(h.get("event")))))) continue;
                boolean oldStar=Boolean.FALSE.equals(h.get("official"));
                String field=oldStar ? "equivalentContestAward":"contestAward";
                String award=Objects.toString(h.get(field),"");
                if (award.isBlank()) award=Objects.toString(h.get(oldStar?"equivalentAward":"award"),"");
                if (!day || r.starred()!=oldStar || !r.stage().equals(h.get("tier")) || !r.award().equals(award) ||
                        differs(r.rank(),h.get("rank")) || differs(r.officialRank(),h.get("officialRank")) ||
                        differs(r.equivalentRank(),h.get("equivalentRank")) || differs(r.solved(),h.get("solved")) ||
                        differs(r.penalty(),h.get("penalty")) || differs(r.score(),h.get("score")) ||
                        (!r.members().isEmpty() && h.get("members") instanceof List<?> members &&
                                !new HashSet<>(r.members()).equals(new HashSet<>(members))))
                    return d.exclude("conflict","已有同队赛站记录，成绩、日期或成员不同，保留原记录");
                return d.exclude("duplicate","已收录该队的赛站成绩");
            }
            if (knownIds.contains(r.evidence().uid())) return d.exclude("conflict","该战绩编号已属于其他记录");
            if (ambiguous) return d.exclude("conflict","队内或本校存在同名成员，请核对姓名");
            for (var owner:owners) for (Prior p:awards.getOrDefault(owner.account.id(),List.of())) {
                if (r.family().equals(p.family()) && r.date().equals(p.date()) &&
                        (r.stage().equals(p.stage()) || key(r.event()).equals(key(p.title()))))
                    return d.exclude("conflict","队员已有同场个人记录，请先核对归属");
            }
            if (r.members().isEmpty()) return d.exclude("ready","无队员名单，收录队伍成绩，支持后续认领");
            if (owners.size()!=r.members().size()) return d.exclude("ready","仅关联已实名匹配的 "+owners.size()+" 人，其余等待实名");
            return d;
        }
        if (ambiguous) return d.exclude("conflict","本校存在同名账号，无法唯一匹配");
        if (owners.isEmpty()) return d.exclude("unmatched","没有匹配的本校实名账号");
        for (Prior p:awards.getOrDefault(owners.getFirst().account.id(),List.of())) {
            if (!r.family().equals(p.family())) continue;
            boolean sameTitle=key(r.event()).equals(key(p.title()));
            if (!r.date().equals(p.date()) && !(sameTitle && (p.date()==null || r.date().getYear()==p.date().getYear()))) continue;
            String stage = "天梯赛".equals(p.family()) && (p.stage()==null || p.stage().isBlank()) ? "national" : p.stage();
            if ("蓝桥杯".equals(r.family())) {
                String incoming=MemberAwardRatingService.lanqiaoProject(r.event());
                String previous=MemberAwardRatingService.lanqiaoProject(p.title());
                if (!incoming.isEmpty() && !previous.isEmpty() && !incoming.equals(previous)) continue;
            }
            if ("pending".equals(p.status())) return d.exclude("conflict","有同场个人记录正在审核，请先核对");
            if (!r.date().equals(p.date()) || !r.stage().equals(stage) || !r.division().equals(p.division()) ||
                    !r.award().equals(p.award()) || differs(r.score(),p.score()))
                return d.exclude("conflict","已登记同场其他成绩，保留原记录");
            return d.exclude("duplicate","已登记该场个人奖项");
        }
        return d;
    }

    private static boolean differs(Integer reported, Object previous) {
        return reported!=null && (!(previous instanceof Number n) || reported.intValue()!=n.intValue());
    }
}
