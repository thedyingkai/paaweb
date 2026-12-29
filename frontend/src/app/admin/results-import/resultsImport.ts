import axios from 'axios';

export const templates = ['蓝桥杯', 'XCPC', '天梯赛'] as const;
export const families = ['自动', ...templates] as const;
export type Template = typeof templates[number];
export type Family = typeof families[number];
export type Source = File[] | string;
export type Status = 'ready' | 'duplicate' | 'unmatched' | 'conflict' | 'invalid';

export interface ResultRow {
  id: number;
  source: string;
  family: string;
  event: string;
  date: string;
  stage: string;
  division: string;
  team: string;
  members: string[];
  result: string;
  score?: number | null;
  rank?: number | null;
  solved?: number | null;
  penalty?: number | null;
  starred: boolean;
  matched: number;
  status: Status;
  message: string;
}

export interface Preview {
  token: string;
  items: ResultRow[];
  warnings: string[];
  scanned: boolean;
  dateGroups?: { id: number; event: string; family: string; stage: string; date: string; count: number }[];
}

export interface Receipt {
  batchId: number;
  imported: number;
  linked: number;
}

export interface HistoryItem extends Receipt {
  family: string;
  createdAt: string;
  operator: string;
}

const base = '/api/admin/results-import';
const mib = 1024 * 1024;
const sheets = ['.xlsx', '.xls', '.csv', '.tsv', '.zip'];

export const extensions: Record<Family, string[]> = {
  自动: [...sheets, '.pdf', '.docx', '.json'],
  蓝桥杯: [...sheets, '.pdf'],
  XCPC: [...sheets, '.json'],
  天梯赛: [...sheets, '.docx', '.pdf'],
};

export function isStationUrl(value: string) {
  const text = value.trim();
  if (text.length > 512 || /[\s\\]/.test(text) || !/^https:\/\/(?:board\.xcpcio\.com|xcpcio\.com)(?::443)?\//i.test(text)) {
    return false;
  }
  const { hostname, pathname } = new URL(text);
  if (hostname === 'xcpcio.com' && !pathname.startsWith('/board/')) return false;
  const station = hostname === 'xcpcio.com' ? pathname.replace(/^\/board\/(?:data\/)?/, '/') : pathname;
  return /^\/(?:icpc|ccpc)\/\d{1,4}(?:st|nd|rd|th)?\/[a-zA-Z0-9][a-zA-Z0-9_-]{0,94}(?:\/(?:config\.json)?)?$/.test(station);
}

export function checkSource(family: Family, source: Source): string | undefined {
  if (typeof source === 'string') {
    if ((family !== '自动' && family !== 'XCPC') || !isStationUrl(source)) {
      return '请填写完整的 XCPCIO 赛站链接，例如 https://board.xcpcio.com/icpc/51st/nanchang';
    }
    return;
  }
  if (!source.length) return '请选择成绩文件';
  if (source.length > 8) return '每次最多上传 8 个文件，请分批导入';
  for (const file of source) {
    if (!extensions[family].some(ext => file.name.toLowerCase().endsWith(ext))) {
      return `不支持文件“${file.name}”，请检查赛事和格式${source.length > 1 ? '后重新选择整批文件' : ''}`;
    }
    if (!file.size) return `“${file.name}”是空文件，请重新选择`;
    if (file.size > 10 * mib) return `“${file.name}”超过 10 MiB，请拆分文件`;
  }
  if (source.reduce((sum, file) => sum + file.size, 0) > 32 * mib) {
    return '所选文件合计超过 32 MiB，请分批导入';
  }
}

// Only accept an explicitly pasted table with identifiable contest and entrant headers.
export function pastedTable(text: string): File | undefined {
  if (!text || text.length > 10 * mib) return;
  const lineEnd = text.search(/[\r\n]/);
  if (lineEnd < 0 || !text.slice(lineEnd).trim()) return;
  const header = text.slice(0, lineEnd);
  const separator = header.includes('\t') ? '\t' : ',';
  const columns = header.split(separator).map(x =>
    x.normalize('NFKC').replace(/\s/g, '').replace(/^"|"$/g, '').replace(/(?:\((?:必填|选填|可选)\)|\*)$/, ''),
  );
  if (!columns.some(x => /^(?:(?:赛事|比赛|竞赛)(?:名称|全称)?|contest|event)$/i.test(x))) return;
  if (!columns.some(x => /^(?:姓名|(?:参赛者?|获奖者?|考生|队员|成员|学生|选手)姓名|参赛者|获奖者|选手|队员|成员|队名|队伍|队伍名|队伍名称|团队名称|team|teamname|members|name|student)$/i.test(x))) return;
  if (!columns.some(x => /^(?:奖项|获奖|获奖奖项|获奖等级|获奖等次|奖项等级|奖级|奖等|奖牌|奖次|等次|等级|(?:总|正式|官方)?(?:名次|排名)|过题数|解题数|成绩|award|medal|grade|rank|solved)$/i.test(x))) return;
  return new File([text], separator === '\t' ? '粘贴成绩.tsv' : '粘贴成绩.csv', { type: 'text/plain' });
}

export function readyIds(items: ResultRow[], selected?: ReadonlySet<number>) {
  return items.filter(row => row.status === 'ready' && (!selected || selected.has(row.id))).map(row => row.id);
}

export function filterRows(items: ResultRow[], status: Status | 'all', keyword: string) {
  const query = keyword.trim().toLowerCase();
  return items.filter(row => (status === 'all' || row.status === status) && (!query || [
    row.family, row.event, row.date, row.division, row.team, ...row.members, row.source, row.result, row.message,
  ].join(' ').toLowerCase().includes(query)))
    .sort((a, b) => Number(b.status === 'ready') - Number(a.status === 'ready'));
}

interface Envelope<T> { code: number; msg?: string; data: T }

function unwrap<T>(response: Envelope<T>, fallback: string) {
  if (response?.code !== 200 || response.data == null) throw new Error(response?.msg || fallback);
  return response.data;
}

export function errorText(error: unknown, fallback: string) {
  if (axios.isAxiosError(error)) {
    const response = error.response;
    if (typeof response?.data?.msg === 'string' && response.data.msg) return response.data.msg;
    if (response?.status === 413) return '文件过大，请拆分后重新上传';
    if (response?.status === 403) return '当前账号没有导入成绩的权限';
    if (response?.status === 409) return '预览已失效或成绩已变更，请重新预览';
    return fallback;
  }
  return error instanceof Error ? error.message : fallback;
}

export async function getTemplate(family: Template) {
  const { data } = await axios.get<Blob>(`${base}/template`, { params: { family }, responseType: 'blob' });
  if (data.type.includes('json')) {
    const payload = JSON.parse(await data.text());
    throw new Error(payload.msg || '模板下载失败');
  }
  if (await data.slice(0, 2).text() !== 'PK') throw new Error('未收到有效的 Excel 模板，请重试');
  return data;
}

export async function getPreview(
  family: Family, source: Source, date: string | undefined, signal: AbortSignal,
  onProgress: (percent: number) => void,
) {
  const body = new FormData();
  body.append('family', family);
  if (date) body.append('date', date);
  if (typeof source === 'string') body.append('url', source.trim());
  else source.forEach(file => body.append('files', file));
  const { data } = await axios.post<Envelope<Preview>>(`${base}/preview`, body, {
    signal,
    timeout: 720000,
    // OCR 不可用等业务错误需要保留当前文件，供管理员改用表格或重试。
    validateStatus: status => (status >= 200 && status < 300) || status === 429 || status === 503,
    onUploadProgress: ({ loaded, total }) => {
      if (total) onProgress(Math.floor(loaded / total * 100));
    },
  });
  return readPreview(data);
}

export async function fillDate(token: string, group: number, date: string | null, signal: AbortSignal) {
  const { data } = await axios.post<Envelope<Preview>>(
    base + '/date', { token, group, date }, { signal },
  );
  return readPreview(data);
}

function readPreview(data: Envelope<Preview>) {
  const preview = unwrap(data, '未收到预览数据，请重试');
  if (!Array.isArray(preview.items) || (preview.items.length && !preview.token)) {
    throw new Error('预览数据不完整，请重新读取');
  }
  return preview;
}

export async function confirmImport(preview: Preview, selected: ReadonlySet<number>) {
  const ids = readyIds(preview.items, selected);
  if (!ids.length || !preview.token) throw new Error('没有可导入的记录，请重新预览');
  const { data } = await axios.post<Envelope<Receipt>>(`${base}/confirm`, { token: preview.token, ids });
  return unwrap(data, '未收到导入结果，请核对已导入的成绩后重新预览');
}

export async function getHistory(signal: AbortSignal) {
  const { data } = await axios.get<Envelope<HistoryItem[]>>(`${base}/history`, { signal });
  return unwrap(data, '未收到导入记录，请重试');
}
