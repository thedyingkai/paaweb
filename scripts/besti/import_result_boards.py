"""Build a transactional psql import from verified result boards, including optional private roster matches."""
import argparse
import base64
import json
import re
from pathlib import Path

SUMMARY = {'slug', 'title', 'date', 'format', 'eventId', 'total', 'officialTotal', 'note', 'sourceUrl'}
DETAIL = {'key', 'name', 'school', 'members', 'division', 'official', 'rank', 'allRank',
          'solved', 'penalty', 'points', 'awards', 'problemScores'}

def build(boards):
    if not boards or len({b['summary']['slug'] for b in boards}) != len(boards):
        raise ValueError('请提供互不重复的榜单')
    for board in boards:
        summary, entries = board['summary'], board['entries']
        if set(summary) - SUMMARY or not re.fullmatch(r'[a-z0-9-]{1,80}', summary['slug']):
            raise ValueError('榜单标识或公开字段无效')
        if summary['format'] not in ('xcpc', 'ioi') or not entries or summary['total'] < len(entries):
            raise ValueError('请核对赛制、参赛数与成绩行数')
        keys = set()
        for entry in entries:
            row = entry['detail']
            if set(row) - DETAIL or not row['name'] or not row['school'] or row['key'] in keys or not isinstance(entry['people'], list):
                raise ValueError('成绩记录缺失、重复，或含有非公开字段')
            keys.add(row['key'])
            for person in entry['people']:
                if not person['name'] or not person['school']:
                    raise ValueError('选手姓名和学校不能为空')
    encoded = base64.b64encode(json.dumps(boards, ensure_ascii=False).encode()).decode('ascii')
    return r"""\set ON_ERROR_STOP on
BEGIN;
LOCK TABLE besti_result_board IN SHARE ROW EXCLUSIVE MODE;
CREATE TEMP TABLE incoming ON COMMIT DROP AS
SELECT b->'summary'->>'slug' AS slug, b->'summary' AS summary, b->'entries' AS entries
FROM jsonb_array_elements(convert_from(decode('""" + encoded + """','base64'),'UTF8')::jsonb) AS b;
INSERT INTO besti_result_board(slug,summary) SELECT slug,summary FROM incoming
ON CONFLICT(slug) DO UPDATE SET summary=excluded.summary;
DELETE FROM besti_result_entry WHERE board_slug IN (SELECT slug FROM incoming);
INSERT INTO besti_result_entry(board_slug,entry_key,sort_order,detail)
SELECT i.slug,e.v->'detail'->>'key',e.ord,e.v->'detail'
FROM incoming i CROSS JOIN LATERAL jsonb_array_elements(i.entries) WITH ORDINALITY e(v,ord);
INSERT INTO besti_result_participant(board_slug,entry_key,member_index,school,real_name,student_number)
SELECT i.slug,e.v->'detail'->>'key',p.ord-1,btrim(p.v->>'school'),btrim(p.v->>'name'),nullif(btrim(p.v->>'number'),'')
FROM incoming i CROSS JOIN LATERAL jsonb_array_elements(i.entries) e(v)
CROSS JOIN LATERAL jsonb_array_elements(e.v->'people') WITH ORDINALITY p(v,ord);
COMMIT;
"""

if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('input', type=Path)
    parser.add_argument('output', type=Path, help='private SQL file for psql')
    args = parser.parse_args()
    args.output.write_text(build(json.loads(args.input.read_text(encoding='utf-8-sig'))), encoding='utf-8')
