import { useEffect, useState } from "react";
import { Empty } from "antd";
import { teamApi } from "@/lib/besti";

const byTier = {
  invitational: "invite",
  preliminary: "online",
  regional: "regional",
} as const;

type SourceRow = {
  uid: string;
  academicYear?: string;
  tier?: string;
  event?: string;
  date?: string;
  team?: string;
  members?: string[];
  slots?: { own: boolean }[];
};
type Lineup = {
  uid: string;
  year: number;
  kind: (typeof byTier)[keyof typeof byTier];
  event: string;
  date: string;
  team: string;
  members: string[];
  mine: boolean;
};

// Prior seasons can have confirmed appearances without a registration sheet.
// Keep these read-only and never infer a captain or a sign-up from a result.
function parseLineups(rows: SourceRow[]): Lineup[] {
  return rows
    .flatMap((row) => {
      const year = Number(row.academicYear);
      if (
        !Number.isInteger(year) ||
        year < 2000 ||
        year > 2100 ||
        !row.tier ||
        !Object.hasOwn(byTier, row.tier)
      )
        return [];
      return [
        {
          uid: row.uid,
          year,
          kind: byTier[row.tier as keyof typeof byTier],
          event: row.event || "",
          date: row.date || "",
          team: row.team || "",
          members: row.members?.filter(Boolean) || [],
          mine: !!row.slots?.some((s) => s.own),
        },
      ];
    })
    .sort((a, b) => b.date.localeCompare(a.date));
}

export function useSeasonArchive(account?: number) {
  const [archive, setArchive] = useState<{
    account: number;
    rows: Lineup[];
    failed?: boolean;
  }>();
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    if (!account) return;
    let current = true;
    teamApi<{ items: SourceRow[] }>("/history/catalog?mine=false")
      .then((result) => {
        if (current) setArchive({ account, rows: parseLineups(result.items) });
      })
      .catch(() => {
        if (current) setArchive({ account, rows: [], failed: true });
      });
    return () => {
      current = false;
    };
  }, [account, attempt]);
  const ready = archive && archive.account === account;
  return {
    rows: ready ? archive.rows : [],
    failed: ready && archive.failed,
    loading: !ready,
    retry: () => {
      setArchive(undefined);
      setAttempt((n) => n + 1);
    },
  };
}

export function SeasonLineups({
  rows,
  filtered,
}: {
  rows: Lineup[];
  filtered: boolean;
}) {
  if (!rows.length)
    return (
      <Empty
        className="tp-empty"
        image={Empty.PRESENTED_IMAGE_SIMPLE}
        description={
          filtered ? "没有符合条件的记录" : "该赛季未收录这类比赛的组队记录"
        }
      />
    );
  return (
    <div className="tp-scroll" tabIndex={0} aria-label="历史组队记录">
      <table className="tp-lineups">
        <thead>
          <tr>
            <th className="tp-pin">队伍</th>
            <th>参赛队员</th>
            <th>比赛</th>
            <th>日期</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={row.uid} className={row.mine ? "tp-self" : ""}>
              <th scope="row" className="tp-pin">
                <div className="tp-name">{row.team || "未记录队名"}</div>
              </th>
              <td>{row.members.join(" · ") || "未记录队员"}</td>
              <td>{row.event}</td>
              <td>{row.date || "—"}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
