import { eventInstant, filterCompetitions, type EventItem } from '@/lib/competitions';
import type { HonorItem } from '@/lib/honor-highlights';
import type { MemberAppointment } from '@/lib/member-cards';
import type { PhotoSize } from '@/lib/site-photos';

export interface CarouselItem {
  imageUrl: string;
  imageSizes?: PhotoSize[];
  linkUrl?: string;
  title?: string;
  theme?: 'light' | 'dark';
  focusY?: number;
}

export interface NoticeItem {
  infoId: number;
  title: string;
  createTime: string;
  type: string;
}

export interface TrainingItem {
  trainId: number;
  name: string;
  signupStart: string;
  signupEnd: string;
  trainStart: string;
  teacherName?: string;
}

export interface HomeData {
  carousel: CarouselItem[] | null;
  honors: HonorItem[] | null;
  notices: NoticeItem[] | null;
  trainings: TrainingItem[] | null;
  events: EventItem[] | null;
  members: MemberAppointment[] | null;
}

export function trainingStatus(item: TrainingItem, now: number) {
  if (now < eventInstant(item.signupStart)) return { text: '报名未开始', color: 'orange', order: 2 };
  if (now < eventInstant(item.signupEnd)) return { text: '报名进行中', color: 'green', order: 1 };
  return { text: '报名已结束', color: 'default', order: 3 };
}

type ApiResponse = { code?: number; data?: unknown };
type FetchApi = (path: string) => Promise<ApiResponse>;

function records<T>(value: unknown): T[] {
  if (!Array.isArray(value)) throw new Error('Expected a list');
  return value.filter(item => item && typeof item === 'object' && !Array.isArray(item));
}

function content<T>(value: unknown) {
  const json = (value as { content?: string })?.content;
  return records<T>(json ? JSON.parse(json) : []);
}

// A failed source is retried in the browser. An empty list is a valid response.
export async function loadHomeData(fetchApi: FetchApi, now: number, cached?: HomeData): Promise<HomeData> {
  async function get(path: string) {
    const response = await fetchApi(path);
    if (response?.code !== 200) throw new Error('Invalid response');
    return response.data;
  }
  async function load<T>(previous: T[] | null | undefined, request: () => Promise<T[]>) {
    if (previous) return previous;
    try {
      return await request();
    } catch {
      return null;
    }
  }

  const [carousel, honors, notices, trainings, events, members] = await Promise.all([
    load(cached?.carousel, async () => content<CarouselItem>(await get('/intro/showcase_bg'))),
    load(cached?.honors, async () => content<HonorItem>(await get('/intro/honors'))),
    load(cached?.notices, async () => {
      const page = await get('/notice/list?type=all&size=5') as { records?: unknown };
      return records<NoticeItem>(page?.records).slice(0, 5);
    }),
    load(cached?.trainings, async () =>
      records<TrainingItem>(await get('/training/list')).sort((a, b) => {
        const first = trainingStatus(a, now), second = trainingStatus(b, now);
        if (first.order !== second.order) return first.order - second.order;
        return first.order === 3
          ? eventInstant(b.trainStart) - eventInstant(a.trainStart)
          : eventInstant(a.signupEnd) - eventInstant(b.signupEnd);
      }).slice(0, 4)),
    load(cached?.events, async () => {
      const rows = records<EventItem>(await get('/event/list')).map(event => ({ event }));
      return filterCompetitions(rows, '', 'all', now).slice(0, 4).map(row => row.event!);
    }),
    load(cached?.members, async () => {
      const terms = await get('/association-member/terms');
      if (!Array.isArray(terms)) throw new Error('Expected terms');
      const latest = terms.filter((term): term is string => typeof term === 'string')
        .sort((a, b) => b.localeCompare(a))[0];
      return latest ? records<MemberAppointment>(await get(`/association-member/list?term=${encodeURIComponent(latest)}`)) : [];
    }),
  ]);
  return { carousel, honors, notices, trainings, events, members };
}
