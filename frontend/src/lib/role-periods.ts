interface Term {
  organization?: string;
  title?: string;
  start?: string;
  end?: string;
  status?: string;
}

interface Period<T> {
  start?: string;
  end?: string;
  status?: string;
  records: T[];
}

const priority: Record<string, number> = { current: 0, upcoming: 1, former: 2 };
const weight = (status?: string) => priority[status || ''] ?? 3;

export function groupRolePeriods<T>(records: T[], describe: (record: T) => Term) {
  const roles = new Map<string, { record: T; term: Term }[]>();
  for (const [index, record] of records.entries()) {
    const term = describe(record);
    const key = term.title ? JSON.stringify([term.organization?.trim(), term.title.trim()]) : String(index);
    const entries = roles.get(key) || [];
    entries.push({ record, term });
    roles.set(key, entries);
  }

  return Array.from(roles, ([key, entries]) => {
    const lead = entries.reduce((best, next) => weight(next.term.status) < weight(best.term.status) ? next : best);
    const periods: Period<T>[] = [];
    entries.sort((a, b) => Number(Boolean(b.term.start && b.term.end)) - Number(Boolean(a.term.start && a.term.end))
      || (a.term.start || '').localeCompare(b.term.start || ''));
    for (const { record, term } of entries) {
      const previous = periods.at(-1);
      // Merge only covered calendar days. A spell in a different role leaves a gap.
      if (previous?.start && previous.end && term.start && term.end &&
          Date.parse(term.start) <= Date.parse(previous.end) + 86_400_000) {
        previous.end = previous.end > term.end ? previous.end : term.end;
        if (weight(term.status) < weight(previous.status)) previous.status = term.status;
        previous.records.push(record);
      } else {
        periods.push({ start: term.start, end: term.end, status: term.status, records: [record] });
      }
    }
    periods.sort((a, b) => weight(a.status) - weight(b.status) || (b.start || '').localeCompare(a.start || ''));
    return { key, lead: lead.record, periods };
  });
}
