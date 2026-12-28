"use client";
import { useEffect, useMemo, useState } from "react";
import {
  Alert,
  Button,
  Card,
  Col,
  Empty,
  Input,
  Row,
  Select,
  Space,
  Statistic,
  Table,
  Tag,
  Typography,
} from "antd";
import {
  DownloadOutlined,
  SearchOutlined,
  TrophyOutlined,
} from "@ant-design/icons";
import axios from "axios";
import Link from "next/link";
import SiteHeader from "../components/SiteHeader";
import HonorPhotos, { type HonorPhotoData } from "../components/HonorPhotos";
import { officialStandings, resultsUrl } from "@/lib/competitions";
import "./honors.css";
import { eventFamilies, isOfficialAward, isStarAward, contestResultLabel, honorTotals, honorEventCount,
  individualHonor, type IndividualAward } from "@/lib/awardCounts";
type Source = { name: string; url: string };
type Honor = HonorPhotoData & {
  uid: string;
  title: string;
  event?: string;
  academicYear?: string;
  date?: string;
  family?: string;
  tier?: string;
  team?: string;
  members?: string[];
  award?: string;
  contestAward?: string;
  equivalentContestAward?: string;
  individual?: boolean;
  score?: number;
  official?: boolean | null;
  rank?: number;
  officialRank?: number;
  totalTeams?: number;
  totalOfficialTeams?: number;
  teamCountSource?: string;
  location?: string;
  equivalentAward?: string;
  equivalentRank?: number;
  equivalentAwardChecked?: boolean;
  equivalentAwardBasis?: string;
  solved?: number;
  penalty?: number;
  notes?: string;
  sources?: Source[];
};
const contestName = (r: Honor) => r.contestAward || r.award || '';
const equivalentContestName = (r: Honor) => r.equivalentContestAward || r.equivalentAward || '';
const resultName = (r: Honor) => contestResultLabel(
  r.official === false ? equivalentContestName(r) : contestName(r), r.official === false
);
const awardColor = (name: string) => /金牌|一等奖|特等奖/.test(name) ? 'gold' : /银牌|二等奖/.test(name) ? 'blue' : /铜牌|三等奖/.test(name) ? 'orange' : 'default';
const tierNames: Record<string, string> = {
  regional: "区域赛",
  invitational: "邀请赛",
  final: "Final",
  national: "国赛",
  provincial: "省赛",
  individual: "个人国奖",
  preliminary: "网络预选赛",
  ladies: "女生赛",
  other: "其他",
};
export default function SchoolHonorsClient() {
  const [records, setRecords] = useState<Honor[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [year, setYear] = useState("all");
  const [family, setFamily] = useState("all");
  const [mode, setMode] = useState("all");
  const [keyword, setKeyword] = useState("");
  useEffect(() => {
    const controller = new AbortController();
    const config = { signal: controller.signal };
    const teams = axios.get("/api/intro/honors", config).then(({data}) => {
      const rows = JSON.parse(data.data?.content || "null");
      if (data.code !== 200 || !Array.isArray(rows)) throw new Error();
      return rows as Honor[];
    });
    const people = axios.get<{code: number; data: IndividualAward[]}>("/api/leaderboard/archive/individual-awards", config)
      .then(({data}) => {
        if (data.code !== 200 || !Array.isArray(data.data)) throw new Error();
        return data.data.map(individualHonor);
      });
    Promise.allSettled([teams, people]).then(([team, person]) => {
      if (controller.signal.aborted) return;
      setRecords([...(team.status === 'fulfilled' ? team.value : []), ...(person.status === 'fulfilled' ? person.value : [])]);
      const missing = [team.status === 'rejected' && 'XCPC', person.status === 'rejected' && '蓝桥杯和天梯赛'].filter(Boolean);
      if (missing.length) setError(missing.join('、') + '成绩加载失败，统计暂不完整');
      setLoading(false);
    });
    return () => controller.abort();
  }, []);
  const years = useMemo(
    () =>
      [...new Set(records.map((r) => r.academicYear).filter(Boolean))]
        .sort()
        .reverse(),
    [records],
  );
  const families = useMemo(() => eventFamilies(records), [records]);
  const totals = useMemo(() => honorTotals(records), [records]);
  const eventCount = useMemo(() => honorEventCount(records), [records]);
  const officialAwards = useMemo(() => records.filter(isOfficialAward), [records]);
  const starAwards = useMemo(() => records.filter(isStarAward), [records]);
  const filtered = useMemo(
    () =>
      records
        .filter(
          (r) =>
            (year === "all" || r.academicYear === year) &&
            (family === "all" || r.family === family) &&
            (mode === "all" || (mode === "awards" && isOfficialAward(r)) || (mode === "equivalent" && isStarAward(r))) &&
            (keyword.trim() === "" ||
              [r.event, r.title, r.family, tierNames[r.tier || ''], r.team, resultName(r), ...(r.members || [])]
                .join(" ")
                .toLowerCase()
                .includes(keyword.trim().toLowerCase())),
        )
        .sort((a, b) =>
          (b.date || b.academicYear || "").localeCompare(
            a.date || a.academicYear || "",
          ),
        ),
    [records, year, family, mode, keyword],
  );
  const download = () => {
    const fields = [
      "年份",
      "日期",
      "赛事",
      "类别",
      "赛事阶段",
      "队伍",
      "参赛者",
      "赛事结果",
      "比赛得分",
      "统计口径",
      "正式参赛",
      "总排名",
      "正式排名",
      "总队伍数",
      "正式队伍数",
      "打星等效正式名次",
      "等效奖项计算依据",
      "过题数",
      "来源",
    ];
    const rows = filtered.map((r) => [
      r.academicYear,
      r.date,
      r.event || r.title,
      r.family,
      tierNames[r.tier || ''] || r.tier,
      r.team,
      r.members?.join("、"),
      resultName(r),
      r.score,
      isOfficialAward(r) ? "正式获奖" : isStarAward(r) ? "打星等效获奖" : "参赛记录",
      r.official === true
        ? "正式"
        : r.official === false
          ? "打星 / 非正式"
          : "未注明",
      r.rank,
      r.officialRank,
      r.totalTeams,
      r.totalOfficialTeams,
      r.equivalentRank,
      r.equivalentAwardBasis,
      r.solved,
      r.sources?.map((s) => s.url).join(" | "),
    ]);
    const cell = (x: unknown) => {
      let s = String(x ?? "");
      if (/^[=+@-]/.test(s)) s = "'" + s;
      return '"' + s.replaceAll('"', '""') + '"';
    };
    const blob = new Blob(
      [
        "\uFEFF" +
          [fields, ...rows].map((r) => r.map(cell).join(",")).join("\r\n"),
      ],
      { type: "text/csv;charset=utf-8" },
    );
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = "BESTI-ACM-成绩档案.csv";
    a.click();
    URL.revokeObjectURL(url);
  };
  return (
    <>
      <SiteHeader />
      <main className="content-page-shell school-honors">
        <section className="content-hero content-hero-centered">
          <Tag className="bits-pill" icon={<TrophyOutlined />}>
            BESTI ACM · HONORS
          </Tag>
          <Typography.Title className="content-hero-title">
            校队荣誉与参赛档案
          </Typography.Title>
          <Typography.Paragraph>
            北京电子科技学院 · 每一场比赛，都有迹可循。
          </Typography.Paragraph>
        </section>
        <div style={{ maxWidth: 1500, margin: "0 auto" }}>
          <Row className="honor-stats" gutter={[12, 12]}>
            {[
              { label: '正式获奖', value: officialAwards.length },
              { label: '打星等效获奖（队次）', value: starAwards.length },
              { label: '收录比赛', value: eventCount },
              { label: '参赛记录', value: records.length },
            ].map(item => <Col xs={12} md={6} key={item.label}><Card><Statistic title={item.label} value={item.value} /></Card></Col>)}
          </Row>
          <Card style={{ marginTop: 20 }}>
            <div className="honor-summary">
              {['XCPC（队次）','个人赛（人次）'].map((label, i) => {
                const group = totals.filter(t => (t.family === 'XCPC') === (i === 0));
                const columns = group[0].counts.filter((c, index) =>
                  !['特等奖', '优秀奖'].includes(c.name) || group.some(t => t.counts[index].official > 0));
                return <table key={label} className="honor-totals" aria-label={label}>
                  <thead><tr><th scope="col">{label}</th>{columns.map(c => <th key={c.name} scope="col">{c.name}</th>)}</tr></thead>
                  <tbody>{group.map(t => <tr key={t.name}>
                    <th scope="row">{t.name}</th>
                    {t.counts.filter(c => columns.some(col => col.name === c.name)).map(c =>
                      <td key={c.name}><strong>{c.official}</strong>{c.starred > 0 && <span>（+{c.starred}）</span>}</td>)}
                  </tr>)}</tbody>
                </table>;
              })}
            </div>
            <p className="honor-note">括号内为打星等效获奖数。</p>
          </Card>
          <Alert
            style={{ margin: "24px 0" }}
            type="info"
            showIcon
            title="XCPC 成绩来自公开榜单，蓝桥杯和天梯赛个人奖来自已核验的参赛档案。"
            description={
              <>
                来源：
                <a
                  href="https://board.xcpcio.com/"
                  target="_blank"
                  rel="noopener noreferrer"
                >
                  XCPCIO
                </a>
                、
                <a
                  href="https://cpcfinder.com/school/611fb81c-32da-4445-970b-a12d69e47039"
                  target="_blank"
                  rel="noopener noreferrer"
                >
                  CPCFinder
                </a>
                、
                <a
                  href={
                    "https://heimaom.cn/#/school/" +
                    encodeURIComponent("北京电子科技学院")
                  }
                  target="_blank"
                  rel="noopener noreferrer"
                >
                  XCPCRating
                </a>
                。
              </>
            }
          />
          {error && (
            <Alert type="error" title={error} style={{ marginBottom: 16 }} />
          )}
          <Card>
            <div className="honor-filters">
              <Select
                aria-label="记录范围"
                value={mode}
                onChange={setMode}
                style={{ width: 160 }}
                options={[
                  { value: "awards", label: "正式获奖记录" },
                  { value: "equivalent", label: "打星等效获奖" },
                  { value: "all", label: "全部参赛记录" },
                ]}
              />
              <Select
                aria-label="年份"
                value={year}
                onChange={setYear}
                style={{ width: 120 }}
                options={[
                  { value: "all", label: "全部年份" },
                  ...years.map((y) => ({ value: y!, label: y + " 年" })),
                ]}
              />
              <Select
                aria-label="赛事系列"
                value={family}
                onChange={setFamily}
                style={{ width: 130 }}
                options={[
                  { value: "all", label: "全部赛事" },
                  ...families.map((value) => ({
                    value,
                    label: value,
                  })),
                ]}
              />
              <Input
                prefix={<SearchOutlined />}
                allowClear
                placeholder="赛事、队伍或参赛者"
                value={keyword}
                onChange={(e) => setKeyword(e.target.value)}
                style={{ width: 250 }}
              />
              <Button icon={<DownloadOutlined />} onClick={download}>
                导出当前结果
              </Button>
              <Link href="/history-awards"><Button type="primary">认领我的历史战绩</Button></Link>
            </div>
            <Table
              rowKey="uid"
              loading={loading}
              dataSource={filtered}
              pagination={{
                responsive: true,
                defaultPageSize: 20,
                showSizeChanger: true,
                showTotal: (n) => `共 ${n} 条记录`,
              }}
              scroll={{ x: 1100 }}
              locale={{ emptyText: <Empty description="当前筛选下暂无记录" /> }}
              expandable={{
                rowExpandable: r => !r.individual,
                expandedRowRender: (r) => (
                  <div>
                    {r.members && r.members.length > 0 && (
                      <p>队员：{r.members.join("、")}</p>
                    )}
                    {r.notes && <p>{r.notes}</p>}
                    <p><Link href={`/history-awards?uid=${encodeURIComponent(r.uid)}`}>认领这条战绩，关联到我的个人档案</Link></p>
                    {(contestName(r) || equivalentContestName(r)) && <p>赛事结果：{resultName(r)}</p>}
                    <p>总队伍数：{r.totalTeams ?? '待核实'}；正式队伍数：{r.totalOfficialTeams ?? '待核实'}。来源：{r.teamCountSource || '待核实'}。</p>
                    {r.equivalentAwardBasis && <p>打星等效名次：{r.equivalentRank}；{r.equivalentAwardBasis}</p>}
                    <p>
                      榜单原始来源：
                      <Space wrap>
                        {r.sources?.map((s) => (
                          <a
                            key={s.name + s.url}
                            href={s.url}
                            target="_blank"
                            rel="noopener noreferrer"
                          >
                            {s.name} ↗
                          </a>
                        ))}
                      </Space>
                    </p>
                    <HonorPhotos item={r} mode="detail" />
                  </div>
                ),
              }}
              columns={[

                {
                  title: "比赛",
                  render: (_, r) => (
                    <div style={{ minWidth: 260 }}>
                      <strong>{r.individual ? r.title : <a href={officialStandings(r.sources) || resultsUrl('history-' + r.uid)} target="_blank" rel="noopener noreferrer">{r.event || r.title}</a>}</strong>
                      <div style={{ marginTop: 6 }}>
                        <Tag>{r.family || "校队荣誉"}</Tag>
                        {r.tier && <Tag>{tierNames[r.tier] || r.tier}</Tag>}
                        <HonorPhotos item={r} mode="links" />
                      </div>
                    </div>
                  ),
                },
                {
                  title: "队伍 / 参赛者",
                  width: 220,
                  render: (_, r) => (
                    r.individual ? r.members?.join("、") : <div>
                      {r.team || "—"}
                      <div
                        style={{ fontSize: 12, color: "#64748b", marginTop: 6 }}
                      >
                        {r.members?.join("、") || "榜单未提供队员名单"}
                      </div>
                    </div>
                  ),
                },
                {
                  title: "赛事结果 / 身份",
                  render: (_, r) => (
                    r.official === false && !equivalentContestName(r)
                      ? <Space orientation="vertical" size={3}><Tag>打星</Tag>
                          <span style={{ fontSize: 12, color: '#64748b' }}>{r.equivalentAwardChecked ? '未达到奖牌线' : '等效奖项待核实'}</span>
                        </Space>
                      : <Space wrap size={4}><Tag color={awardColor(contestName(r) || equivalentContestName(r))}>{resultName(r)}</Tag>
                        {r.score != null && <span>{r.score} 分</span>}</Space>
                  ),
                },
                { title: '时间', dataIndex: 'date', width: 110 },
                {
                  title: '正式排名 / 正式队伍数',
                  width: 160,
                  render: (_, r) => r.individual ? '—' : r.official === false ? <span title="打星队不占正式名次">*</span> : `${r.officialRank ?? '—'} / ${r.totalOfficialTeams ?? '待核实'}`,
                },
                {
                  title: '全部排名 / 总队伍数',
                  width: 150,
                  render: (_, r) => r.individual ? '—' : `${r.rank ?? '—'} / ${r.totalTeams ?? '待核实'}`,
                },
              ]}
            />
          </Card>
          <p style={{ textAlign: "center", marginTop: 28 }}>
            个人奖项与职务可在 <Link href="/team-space">我的参赛档案</Link>{" "}
            中维护，核验后展示于个人主页。
          </p>
        </div>
      </main>
    </>
  );
}
