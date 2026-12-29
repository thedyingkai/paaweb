import dayjs from 'dayjs';
import utc from 'dayjs/plugin/utc';
import { competitionStatus, eventInstant, type EventItem } from '@/lib/competitions';

dayjs.extend(utc);

export function signupWindow(event: Pick<EventItem, 'signupStart' | 'signupEnd' | 'signupCount' | 'maxSignup'>, now: number) {
  if (now < eventInstant(event.signupStart)) return '报名未开始';
  if (event.signupEnd && now >= eventInstant(event.signupEnd)) return '报名已截止';
  if (event.maxSignup != null && event.signupCount >= event.maxSignup) return '名额已满';
  return null;
}

export function eventPhase(event: EventItem, now = Date.now()) {
  const { key, text } = competitionStatus(event, now);
  if (key === 'registering') return { text, status: key, color: 'green', order: 1 };
  if (key === 'ongoing') return { text, status: key, color: 'red', order: 4 };
  if (key === 'ended') return { text, status: key, color: 'default', order: 5 };
  if (event.signupMode !== 'roster' && now < eventInstant(event.signupStart)) {
    return { text, status: 'pending', color: 'orange', order: 2 };
  }
  return { text, status: 'waiting', color: 'blue', order: 3 };
}

export const eventTimeText = (value: string) => dayjs(eventInstant(value)).utcOffset(8).format('YYYY-MM-DD HH:mm');

export const eventSignupPeriod = (start: string, end?: string | null) =>
  `${eventTimeText(start)}${end ? ` 至 ${eventTimeText(end)}` : ' 起，不设截止时间'}`;

export const eventSignupCount = (count: number, maximum?: number | null, isTeam?: number) =>
  maximum == null ? `已确认 ${count || 0} ${isTeam === 1 ? '支队伍' : '人'}` : `${count || 0} / ${maximum}`;
