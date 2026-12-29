"use client";
import { useEffect, useState } from "react";
import { Alert, Button, Empty, Input, InputNumber, Modal, Select, Spin, Tag } from "antd";
import { teamApi, teamError } from "@/lib/besti";
import { stationOrder } from "./stationOrder";
import styles from "./SelectionPanel.module.css";

type Member = {
  id: number | null;
  name: string;
  practice: number;
  award: number;
  contest: number;
  winter: number;
  makeup: number;
  pending: boolean;
};
type Score = {
  id: number;
  name: string;
  members: Member[];
  practice: number;
  award: number;
  contest: number;
  winter: number;
  vp: number;
  sessions: number;
  pendingVp: number;
  played: number;
  offsets: number;
  protection: number;
  base: number;
  total: number;
  eligible: boolean;
  requests: number[];
};
type Board = {
  rows: Score[];
  batches: { id: number; label: string; cutoff: string; reviewEnd: string; frozen: boolean }[];
  stations: { id: number; label: string; seats: number | null }[];
};
const date = (value: string) => value.slice(0,16).replace("T"," ");
const ready = (r: Score) => r.members.length === 3 && new Set(r.members.map(m => m.id).filter(id => id != null)).size === 3;
const time = (value: FormDataEntryValue | null) => String(value) + ":00";

export default function SelectionPanel({ season, manager, query, mine, me, refreshToken }: {
  season: number; manager: boolean; query: string; mine: boolean; me: number; refreshToken: object;
}) {
  const [batch, setBatch] = useState(0);
  const [station, setStation] = useState(0);
  const [board, setBoard] = useState<Board>();
  const [failure, setFailure] = useState("");
  const [editing, setEditing] = useState(false);
  const [detail, setDetail] = useState<number>();
  const [applicant, setApplicant] = useState<Member>();
  const [sessions,setSessions] = useState(0);
  const [saving,setSaving] = useState(false);
  const [error,setError] = useState("");
  const [version, setVersion] = useState(0);
  useEffect(() => {
    let active = true;
    const load = async () => {
      try {
        const data = await teamApi<Board>("/planner/selection?season=" + season + (batch ? "&batch=" + batch : ""));
        if (active) { setBoard(data); setFailure(""); }
      } catch (e) { if (active) setFailure(teamError(e)); }
    };
    void load();
    return () => { active = false; };
  }, [batch,season,version,refreshToken]);
  async function update(path: string, values: object) {
    if (saving) return;
    setSaving(true);
    try {
      const result = await teamApi<number>("/planner/" + path, "POST", { ...values, season });
      if(path === "selection") {
        setStation(0);
        setBoard(undefined);
        setBatch(result);
      }
      setEditing(false);
      setApplicant(undefined);
      setVersion(v => v+1);
    } catch(e) { setError(teamError(e)); }
    finally { setSaving(false); }
  }
  if (failure) return <Alert type="error" title={failure} action={<Button onClick={() => setVersion(v => v+1)}>重试</Button>} />;
  if (!board) return <div className="tp-loading"><Spin /></div>;
  const current = board.batches.find(b => b.id === batch);
  const active = board.rows.find(r => r.id === detail);
  const requested = board.rows.filter(r => !station || r.requests.includes(station));
  const seats = board.stations.find(s => s.id === station)?.seats;
  const rows = stationOrder(requested, seats).filter(({r}) => (!mine || r.members.some(m=>m.id===me)) &&
    [r.name,...r.members.map(m=>m.name)].some(name=>name.toLowerCase().includes(query)));
  return <section className={`tp-selection ${styles.panel}`} aria-label="邀请赛选站积分">
    <div className={`tp-help ${styles.filters}`}>
      <Select aria-label="计分批次" value={batch} onChange={n=>{
        setBoard(undefined); setBatch(n); setStation(0); setDetail(undefined);
      }} options={[{value:0,label:"实时试算"},...board.batches.map(b=>({value:b.id,label:b.label}))]} />
      <Select aria-label="申报赛站" value={station} onChange={setStation}
        options={[{value:0,label:"全部队伍"},...board.stations.map(s=>({value:s.id,label:s.label}))]} />
      {!!station && <span>{seats == null ? "名额待定" : "可用名额 " + seats}{!current?.frozen && " · 试算"}</span>}
      {manager && <Button onClick={()=>{setError(""); setEditing(true);}}>公布计分批次</Button>}
      {current && <div className={styles.dates}>
        <span>计分截止 {date(current.cutoff)}</span>
        <span>复核截止 {date(current.reviewEnd)}</span>
        <span>北京时间{current.frozen?" · 已封存":""}</span>
      </div>}
    </div>
    <p className="tp-help">三人个人分之和 ＋ 寒假出勤 ＋ 有效 VP ＋ 首场保护分。点队名查看明细。
      {station ? "同分依次比基础、奖项、刷题分，仍相同则公开抽签。" : "选择赛站可看该站申报顺位。"}
    </p>
    {rows.length ? <div className="tp-scroll" tabIndex={0} role="region" aria-label="队伍选站积分明细">
      <table>
        <thead><tr><th className="tp-pin">队伍</th><th>顺位</th><th>选站积分</th><th>基础分</th>
          <th>刷题</th><th>奖项</th><th>比赛</th><th>寒假出勤</th><th>有效 VP</th><th>首场保护</th></tr></thead>
        <tbody>{rows.map(({r,rank,tied,pick})=><tr key={r.id} className={r.members.some(m=>m.id===me)?"tp-self":""}>
          <th scope="row" className="tp-pin">
            <button type="button" className="tp-detail-link" onClick={()=>setDetail(r.id)}>{r.name}</button>
            {r.members.some(m=>m.pending) && <small>{current?.frozen?"未核项未计分":"有待核项"}</small>}
          </th>
          <td>{!ready(r)?"阵容待核":!r.eligible?"出勤不足":tied?"并列 "+rank:rank}
            {pick && <span className={"tp-pick tp-pick-"+pick}>
              {pick==="selected" ? (current?.frozen?"入选":"预计入选") : pick==="wait" ? "候补" : "待公开抽签"}
            </span>}
            {tied && pick!=="draw" && <small>顺位待公开抽签</small>}
          </td>
          <td><strong>{ready(r)?r.total:"—"}</strong></td><td>{ready(r)?r.base:"—"}</td>
          <td>{r.practice}</td><td>{r.award}</td><td>{r.contest}</td><td>{r.winter}</td>
          <td>{r.vp}{r.pendingVp>0 && <small>{r.pendingVp} 场待核</small>}</td><td>{ready(r)?r.protection:"—"}</td>
        </tr>)}</tbody>
      </table>
    </div> : <Empty className="tp-empty" image={Empty.PRESENTED_IMAGE_SIMPLE}
      description={board.rows.length?"没有符合条件的队伍":"本赛季尚无邀请赛队伍"} />}
    <Modal title={<span className={styles.title}>{active?.name}</span>} open={!!active} footer={null} onCancel={()=>setDetail(undefined)} width={620}>
      {active && <div className={`tp-breakdown ${styles.breakdown}`}>
        {ready(active) && <div className={styles.total}>
          <span>基础分 <b>{active.base}</b></span>
          <span>首场保护 <b>{active.protection}</b></span>
          <span>选站积分 <b>{active.total}</b></span>
        </div>}
        {active.members.map((m,i)=><div key={i}>
          <div className={styles.member}>
            <strong>{m.name||"空位"}</strong>
            {m.id == null ? <Tag>阵容待核</Tag> : <>
              <span>个人 {m.practice+m.award+m.contest} 分</span>
              {m.pending && <Tag color="orange">{current?.frozen?"未核项未计分":"账号或奖项待核"}</Tag>}
            </>}
          </div>
          {m.id != null && <>
            <p className={styles.parts}><span>刷题 {m.practice}</span><span>奖项 {m.award}</span><span>比赛 {m.contest}</span></p>
            <p>寒假实到 {m.winter}/6 场，计 {m.winter*50} 分{m.makeup>0?" · 补训 "+m.makeup+" 场":""}
              {m.winter+m.makeup<4?" · 未满 4 场":""}
              {manager && !current?.frozen && <Button type="link" size="small" onClick={()=>{
                setApplicant(m); setSessions(m.makeup); setError("");
              }}>核定补训</Button>}</p>
          </>}
        </div>)}
        <p>寒假出勤共 {active.winter} 分，有效 VP {active.sessions} 场，计 {active.vp} 分。下一站累计需 {3+active.played} 场，已批准折抵 {Math.min(active.played,active.offsets)} 场。</p>
        <p>{!ready(active)?"三名队员需全部关联账号。":active.protection
          ? `首场保护 ${active.protection} 分。首次参加邀请赛的队员每人 1000 分，曾参赛的队员每人 500 分。本队本赛季首次实际出赛后清零。`
          : "本赛季已实际参加邀请赛，首场保护分已清零。"}</p>
      </div>}
    </Modal>
    <Modal title={"核定补训 · "+applicant?.name} open={!!applicant} onCancel={()=>setApplicant(undefined)}
      confirmLoading={saving} onOk={()=>update("makeup",{userId:applicant?.id,sessions})}>
      <p>填入经批准且已验代码的个人补训场次。仅补足组队资格，不计入寒假出勤分。填 0 可撤销。</p>
      <InputNumber min={0} max={4} precision={0} value={sessions} onChange={v=>setSessions(v??0)} />
      {error && <Alert type="error" title={error} />}
    </Modal>
    <Modal title="公布计分批次" open={editing} destroyOnHidden footer={null} onCancel={()=>setEditing(false)}>
      <form className="tp-form" onSubmit={e=>{
        e.preventDefault();
        const f=new FormData(e.currentTarget);
        void update("selection",{label:f.get("label"),cutoff:time(f.get("cutoff")),reviewEnd:time(f.get("review"))});
      }}>
        <label>批次名称<Input name="label" maxLength={60} required /></label>
        <label>计分截止（北京时间）<input type="datetime-local" name="cutoff" required /></label>
        <label>复核截止（北京时间）<input type="datetime-local" name="review" required /></label>
        <small>队员可在复核期内补正截止前的记录。复核结束后自动封存本批次积分。</small>
        {error && <Alert type="error" title={error} />}
        <Button htmlType="submit" type="primary" loading={saving}>公布批次</Button>
      </form>
    </Modal>
  </section>;
}
