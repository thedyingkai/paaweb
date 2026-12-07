import { Avatar, Tag } from 'antd';
import Link from 'next/link';
import { positionLabel, positionStatusLabels } from '@/lib/besti-members';
import type { RosterMember } from '@/lib/member-cards';
import { groupRolePeriods } from '@/lib/role-periods';
import styles from './MemberCard.module.css';

export default function MemberCard({ member }: { member: RosterMember }) {
  const name = member.realName || '未命名成员';
  const roles = groupRolePeriods(member.appointments, row => ({
    organization: row.department, title: row.position, start: row.startDate, end: row.endDate, status: row.positionStatus
  }));
  return (
    <article className={styles.card} aria-label={name}>
      <Avatar size={72} src={member.avatarUrl || '/avatar-default.svg'} />
      <h3 className={styles.name}>
        {member.userId ? <Link className={styles.profile} href={`/profile/${member.userId}`} prefetch={false}>{name}</Link> : name}
      </h3>
      <ul className={styles.appointments} aria-label="任职记录">
        {roles.map(({key, lead: row, periods}) => (
          <li key={key}>
            <div className={styles.role}>
              <Tag color={row.positionStatus === 'current' ? 'blue' : 'default'}>
                {row.displayPosition || positionLabel(row.department, row.position, row.positionStatus)}
              </Tag>
              {periods.length === 1 && <span>{positionStatusLabels[row.positionStatus || 'unknown']}</span>}
            </div>
            {periods.map(period => <div className={styles.dates} key={period.records[0].memberId}>
              {periods.length > 1 && <span>{positionStatusLabels[period.status || 'unknown']}　</span>}
              {period.start && <time dateTime={period.start}>{period.start}</time>}
              {period.start && period.end ? ' — ' : period.start ? ' 起' : period.end ? '截至 ' : ''}
              {period.end && <time dateTime={period.end}>{period.end}</time>}
            </div>)}
          </li>
        ))}
      </ul>
      {member.introduction && <p className={styles.intro}>{member.introduction}</p>}
    </article>
  );
}
