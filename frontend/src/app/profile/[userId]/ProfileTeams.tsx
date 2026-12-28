"use client";

import Link from 'next/link';
import axios from 'axios';
import { Alert, Button, Empty, Spin, Tag } from 'antd';
import { ArrowRightOutlined, RightOutlined } from '@ant-design/icons';
import { useEffect, useState } from 'react';
import { teamApi, teamError } from '@/lib/besti';
import { readStoredUser } from '@/utils/auth';
import { categories, lineupNames, plannerUrl, seasonLabel, type MyTeam } from '../../team-planner/teams';
import EventTeams from '../../contest/signup/EventTeams';
import styles from './ProfileTeams.module.css';

type Mine = { me: number; teams: MyTeam[] };

export default function ProfileTeams({ userId }: { userId: number }) {
  const [mine, setMine] = useState<Mine | null>();
  const [error, setError] = useState('');
  const [retry, setRetry] = useState(0);
  const [owner, setOwner] = useState(true);

  useEffect(() => {
    let sequence = 0;
    const load = async () => {
      const request = ++sequence;
      const own = Number(readStoredUser()?.userId) === userId;
      setOwner(own);
      if (!own) {
        setMine(undefined);
        return;
      }
      try {
        const data = await teamApi<Mine>('/planner/mine');
        if (request !== sequence) return;
        if (data.me !== userId) throw new Error('账号已切换，请刷新个人主页');
        setMine(data);
        setError('');
      } catch (e) {
        if (request !== sequence) return;
        setMine(null);
        setError(axios.isAxiosError(e) && e.response?.status === 403 ? '' : teamError(e));
      }
    };
    void load();
    const stored = (event: StorageEvent) => {
      if (event.key === 'user_info' || event.key === null) void load();
    };
    window.addEventListener('storage', stored);
    window.addEventListener('auth-state-change', load);
    window.addEventListener('pageshow', load);
    return () => {
      sequence++;
      window.removeEventListener('storage', stored);
      window.removeEventListener('auth-state-change', load);
      window.removeEventListener('pageshow', load);
    };
  }, [userId, retry]);

  if (!owner) return null;
  if (mine === undefined) return <Spin />;

  return (
    <div className={styles.root}>
      {error ? (
        <Alert type="warning" title={error} action={<Button size="small" onClick={() => setRetry(n => n + 1)}>重试</Button>} />
      ) : mine ? (
        <>
          <div className={styles.heading}>
            <strong>校队参赛队伍</strong>
            <Link href="/team-planner">组队与报名 <ArrowRightOutlined /></Link>
          </div>
          {!mine.teams.length && <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂未加入队伍" />}
          {mine.teams.map((team, i) => (
            <div key={team.id}>
              {team.season !== mine.teams[i - 1]?.season && (
                <h3 className={styles.season}>{seasonLabel(team.season)}</h3>
              )}
              <Link className={styles.row} href={plannerUrl(team.season, team.kind, true)}>
                <span className={styles.category}>{categories[team.kind]}</span>
                <span className={styles.lineup}>
                  <strong>{team.name}</strong>
                  <span>{lineupNames(team)}</span>
                </span>
                <Tag color={team.leader ? 'blue' : 'default'}>{team.leader ? '队长' : '队员'}</Tag>
                <RightOutlined className={styles.arrow} />
              </Link>
            </div>
          ))}
        </>
      ) : (
        <Link href="/competitions">查看公开赛事与报名 <ArrowRightOutlined /></Link>
      )}
      <EventTeams userId={userId} />
    </div>
  );
}
