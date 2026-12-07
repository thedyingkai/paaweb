import { Avatar, Tag } from 'antd';
import Link from 'next/link';
import { positionLabel, positionStatusLabels } from '@/lib/besti-members';
import type { RosterMember } from '@/lib/member-cards';
import styles from './MemberCard.module.css';

export default function MemberCard({ member }: { member: RosterMember }) {
  const name = member.realName || '未命名成员';
  return (
    <article className={styles.card} aria-label={name}>
      <Avatar size={72} src={member.avatarUrl || '/avatar-default.svg'} />
      <h3 className={styles.name}>
        {member.userId ? <Link className={styles.profile} href={`/profile/${member.userId}`} prefetch={false}>{name}</Link> : name}
      </h3>
      <ul className={styles.appointments} aria-label="任职记录">
        {member.appointments.map(row => (
          <li key={row.memberId}>
            <div className={styles.role}>
              <Tag color={row.positionStatus === 'current' ? 'blue' : 'default'}>
                {row.displayPosition || positionLabel(row.department, row.position, row.positionStatus)}
              </Tag>
              <span>{positionStatusLabels[row.positionStatus || 'unknown']}</span>
            </div>
            {(row.startDate || row.endDate) && <div className={styles.dates}>
              {row.startDate && <time dateTime={row.startDate}>{row.startDate}</time>}
              {row.startDate && row.endDate ? ' — ' : row.startDate ? ' 起' : '截至 '}
              {row.endDate && <time dateTime={row.endDate}>{row.endDate}</time>}
            </div>}
          </li>
        ))}
      </ul>
      {member.introduction && <p className={styles.intro}>{member.introduction}</p>}
    </article>
  );
}
