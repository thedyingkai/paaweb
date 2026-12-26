import { memberRoleKey } from './besti-members';

export interface MemberAppointment {
  memberId: number | string;
  userId?: number | string;
  realName?: string;
  schoolName?: string;
  numberId?: string;
  avatarUrl?: string;
  introduction?: string;
  department?: string;
  position?: string;
  displayPosition?: string;
  positionStatus?: string;
  startDate?: string;
  endDate?: string;
  sortOrder?: number;
}

export interface RosterMember {
  key: string;
  userId?: number | string;
  realName?: string;
  avatarUrl?: string;
  introduction?: string;
  appointments: MemberAppointment[];
}

const statusOrder: Record<string, number> = { current: 0, upcoming: 1, former: 2 };

function studentIdentity(row: MemberAppointment) {
  const fields = [row.schoolName, row.numberId, row.realName].map(value => value?.trim());
  return fields.every(Boolean) ? JSON.stringify(fields) : undefined;
}

export function buildMemberCards(rows: MemberAppointment[], role = 'all', status = 'all'): RosterMember[] {
  // An unlinked appointment may belong to a linked student. Ambiguous matches stay separate.
  const accountsByStudent = new Map<string, Set<string>>();
  for (const row of rows) {
    const student = studentIdentity(row);
    if (!student || !row.userId) continue;
    const accounts = accountsByStudent.get(student) ?? new Set<string>();
    accounts.add(String(row.userId));
    accountsByStudent.set(student, accounts);
  }

  const byPerson = new Map<string, MemberAppointment[]>();
  for (const row of rows) {
    const student = studentIdentity(row);
    const accounts = student ? accountsByStudent.get(student) : undefined;
    const account = row.userId || (accounts?.size === 1 ? accounts.values().next().value : undefined);
    let key = `record:${row.memberId}`;
    if (account) key = `account:${account}`;
    else if (student && !accounts) key = `student:${student}`;
    const appointments = byPerson.get(key);
    if (appointments) appointments.push(row);
    else byPerson.set(key, [row]);
  }

  const cards: RosterMember[] = [];
  for (const [key, rowsForPerson] of byPerson) {
    rowsForPerson.sort((a, b) =>
      (statusOrder[a.positionStatus ?? ''] ?? 3) - (statusOrder[b.positionStatus ?? ''] ?? 3)
      || (b.endDate ?? '').localeCompare(a.endDate ?? ''));
    const seen = new Set<string>();
    const appointments = rowsForPerson.filter(row => {
      if (role !== 'all' && memberRoleKey(row.department, row.position) !== role) return false;
      if (status !== 'all' && (row.positionStatus || 'unknown') !== status) return false;
      const tenure = JSON.stringify([row.department, row.position, row.startDate, row.endDate, row.positionStatus]);
      if (seen.has(tenure)) return false;
      seen.add(tenure);
      return true;
    });
    if (appointments.length) cards.push({
      key,
      userId: rowsForPerson.find(row => row.userId)?.userId,
      realName: rowsForPerson.find(row => row.realName)?.realName,
      avatarUrl: rowsForPerson.find(row => row.avatarUrl)?.avatarUrl,
      introduction: rowsForPerson.find(row => row.introduction)?.introduction,
      appointments,
    });
  }
  // Only the selected role counts. A current team member may be a former captain.
  return cards.sort((a, b) =>
    (statusOrder[a.appointments[0].positionStatus ?? ''] ?? 3)
    - (statusOrder[b.appointments[0].positionStatus ?? ''] ?? 3));
}
