export interface EventItem {
  eventId: number; name: string; categoryName?: string; isTeam?: number; signupMode?: string;
  signupStart: string; signupEnd: string | null; eventStart: string; eventEnd: string;
  signupCount: number; maxSignup: number | null;
}

export interface Board {
  slug: string; title: string; date: string; format: 'ioi' | 'xcpc';
  local?: boolean;
  problems?: {id:string; color?:string; accepted?:number}[];
  eventId?: number; total: number; officialTotal?: number; note?: string; sourceUrl?: string;
}

export type Competition =
  | { event: EventItem; board?: Board; category?: string }
  | { event?: undefined; board: Board; category?: string };

// Some archived school contests predate online registration.
export const hasLocalStandings = (board: Board) => board.local === true || board.eventId != null;
export const resultsUrl = (slug: string, format?: Board['format']) =>
  (format === 'xcpc' || slug.startsWith('history-') ? '/standings/' : '/contest/results/') + encodeURIComponent(slug);
export const officialStandings = (sources?: {name: string; url: string}[]) =>
  sources?.find(s => s.name === 'XCPCIO' && /^https:\/\/board\.xcpcio\.com\//.test(s.url))?.url;
export const boardCount = (board: Board, team = false) =>
  board.total + (board.format === 'ioi' ? ' 个账号' : team ? ' 支队伍' : ' 人');

// Normalize the event API's Beijing wall time before comparing it with a date-only archive.
export function eventInstant(value: string) {
  const iso = value.replace(' ', 'T');
  return Date.parse(/(?:Z|[+-]\d{2}:\d{2})$/i.test(iso) ? iso : iso + '+08:00');
}
function beijingDate(value: string) {
  const stamp = eventInstant(value);
  return Number.isFinite(stamp) ? new Date(stamp + 8 * 3600000).toISOString().slice(0, 10) : '';
}

export function competitionRows(events: EventItem[], archive: Board[]): Competition[] {
  const rows: Competition[] = events.map(event => ({ event, category: event.categoryName }));
  const byId = new Map(events.map((event, i) => [event.eventId, rows[i]]));
  const seen = new Set<string>();
  for (const board of archive) {
    if (!hasLocalStandings(board) || seen.has(board.slug)) continue;
    seen.add(board.slug);
    const parent = board.eventId == null ? undefined : byId.get(board.eventId);
    // Preliminary and warm-up rounds can share the final's eventId, but not its roster.
    if (parent?.event && !parent.board && beijingDate(parent.event.eventStart) === board.date) {
      parent.board = board;
    } else {
      rows.push({ board, category: parent?.category });
    }
  }
  return rows;
}

export function competitionStatus(event: EventItem | undefined, now: number) {
  if (!event || now >= eventInstant(event.eventEnd)) return { key: 'ended', text: '已结束', order: 3 };
  if (now >= eventInstant(event.eventStart)) return { key: 'ongoing', text: '进行中', order: 0 };
  if (event.signupMode === 'roster') return { key: 'upcoming', text: '名单已确定', order: 2 };
  if (now >= eventInstant(event.signupStart) && (!event.signupEnd || now < eventInstant(event.signupEnd)))
    return { key: 'registering', text: '正在报名', order: 1 };
  return { key: 'upcoming', text: now < eventInstant(event.signupStart) ? '报名未开始' : '等待开赛', order: 2 };
}

export function filterCompetitions(rows: Competition[], query: string, tab: string, now: number) {
  const key = query.trim().toLowerCase();
  return rows.map(row => ({
    ...row, status: competitionStatus(row.event, now),
    start: eventInstant(row.event ? row.event.eventStart : row.board.date + 'T00:00:00'),
  })).filter(({event, board, category, status}) =>
    (tab === 'all' || status.key === tab) &&
    (!key || [event?.name, board?.title, category, board?.date].some(v => v?.toLowerCase().includes(key))))
    .sort((a,b) => a.status.order - b.status.order || (a.status.key === 'ended' ? b.start - a.start : a.start - b.start));
}
