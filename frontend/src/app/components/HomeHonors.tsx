import { useMemo } from 'react';
import Link from 'next/link';
import { ArrowRightOutlined, CalendarOutlined, TrophyOutlined } from '@ant-design/icons';
import { honorEventName, honorHighlights, rankRatio, type HonorItem } from '@/lib/honor-highlights';
import HonorPhotos from './HonorPhotos';
import styles from './HomeHonors.module.css';

function HonorCard({ item, best, loadPhotos }: { item: HonorItem; best: boolean; loadPhotos: boolean }) {
  const award = item.contestAward || item.award || item.awardGrade;
  const ratio = rankRatio(item);
  return (
    <article className={styles.card}>
      <div className={styles.cover}>
        {loadPhotos && (item.imageUrl || item.medalUrl)
          ? <HonorPhotos item={item} mode="cover" medalFirst={best} />
          : <span className={styles.placeholder} aria-hidden="true"><TrophyOutlined /></span>}
      </div>
      <div className={styles.content}>
        <div className={styles.result}>
          <h4 title={item.event || item.title}>{honorEventName(item)}</h4>
          <span className={styles.medal} data-award={award}>{award}</span>
        </div>
        {item.team && <p>{item.team}</p>}
        <div className={styles.stats}>
          {item.date && <time dateTime={item.date}>{item.date}</time>}
          {ratio !== null && (
            <span title="正式排名 / 正式队伍数">排名 {item.officialRank} / {item.totalOfficialTeams}</span>
          )}
        </div>
        {best && ratio !== null && <strong className={styles.ratio}>前 {(ratio * 100).toFixed(2)}%</strong>}
      </div>
    </article>
  );
}

export default function HomeHonors({ records, bestIds, loadPhotos }: {
  records: HonorItem[]; bestIds: string[]; loadPhotos: boolean;
}) {
  const { recent, best } = useMemo(() => honorHighlights(records, bestIds), [records, bestIds]);
  const groups = [
    { title: '最近获奖', icon: <CalendarOutlined />, items: recent, best: false },
    { title: '最佳成绩', icon: <TrophyOutlined />, items: best, best: true },
  ];
  return (
    <div className={styles.wall}>
      <div className={styles.heading}>
        <h2>荣誉墙</h2>
        <Link href="/honor">查看全部荣誉 <ArrowRightOutlined /></Link>
      </div>
      {!recent.length ? <p>暂无获奖记录</p> : groups.map(group => (
        <section key={group.title} aria-label={group.title}>
          <h3>{group.icon}{group.title}</h3>
          <div className={`${styles.grid} ${group.best ? styles.best : ''}`}>
            {group.items.map(item => (
              <HonorCard key={item.uid || item.title} item={item} best={group.best} loadPhotos={loadPhotos} />
            ))}
          </div>
        </section>
      ))}
    </div>
  );
}
