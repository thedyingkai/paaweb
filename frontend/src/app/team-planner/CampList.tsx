import { Empty } from "antd";

export type RosterSeat = {
  kind: "winter" | "summer";
  subject_id: number;
  team_name: string;
  lineup: number;
  seat: number;
  member_uid: number;
  member_name: string;
  source_contest: number;
  mine: boolean;
};

type Camp = {
  id: number;
  team: string;
  members: Map<number, RosterSeat[]>;
  mine: boolean;
};

export function campRosters(
  seats: RosterSeat[],
  kind: string,
  mine: boolean,
  query: string,
) {
  const camps = new Map<number, Camp>();
  for (const seat of seats) {
    if (seat.kind !== kind) continue;
    const row = camps.get(seat.subject_id) ?? {
      id: seat.subject_id,
      team: seat.team_name,
      members: new Map<number, RosterSeat[]>(),
      mine: false,
    };
    row.mine ||= seat.mine;
    const group = row.members.get(seat.lineup) ?? [];
    group.push(seat);
    row.members.set(seat.lineup, group);
    camps.set(row.id, row);
  }
  return Array.from(camps.values()).filter(
    (row) =>
      (!mine || row.mine) &&
      (!query ||
        [
          row.team,
          ...Array.from(row.members.values())
            .flat()
            .map((p) => p.member_name),
        ]
          .join(" ")
          .toLowerCase()
          .includes(query)),
  );
}

function Profile({ p }: { p: RosterSeat }) {
  return (
    <a
      href={"https://ac.nowcoder.com/acm/contest/profile/" + p.member_uid}
      target="_blank"
      rel="noreferrer"
    >
      {p.member_name}
    </a>
  );
}

export function CampList({
  rows,
  winter,
  filtered,
}: {
  rows: Camp[];
  winter: boolean;
  filtered: boolean;
}) {
  if (!rows.length)
    return (
      <Empty
        className="tp-empty"
        image={Empty.PRESENTED_IMAGE_SIMPLE}
        description={
          filtered ? "没有符合条件的记录" : "该赛季暂无可核实的牛客名单"
        }
      />
    );
  if (winter)
    return (
      <ul className="tp-camp-list" aria-label="寒假参赛名单">
        {rows.map((row) => {
          const p = Array.from(row.members.values())[0][0];
          return (
            <li key={row.id} className={row.mine ? "is-mine" : ""}>
              <Profile p={p} />
            </li>
          );
        })}
      </ul>
    );
  return (
    <div className="tp-scroll" tabIndex={0} aria-label="暑期多校参赛名单">
      <table className="tp-camp-teams">
        <thead>
          <tr>
            <th className="tp-pin">队伍</th>
            <th>参赛队员</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={row.id} className={row.mine ? "tp-self" : ""}>
              <th className="tp-pin" scope="row">
                <div className="tp-name">{row.team}</div>
              </th>
              <td>
                {Array.from(row.members).map(([n, people]) => (
                  <div key={n} className="tp-camp-members">
                    {row.members.size > 1 && (
                      <span className="tp-muted">阵容 {n}</span>
                    )}
                    {people.map((p) => (
                      <Profile key={p.member_uid} p={p} />
                    ))}
                  </div>
                ))}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
