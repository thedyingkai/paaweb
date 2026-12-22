"""Apply the maintainer's school recognition policy without losing raw medals."""
from pathlib import Path
import collections
import json

out = Path(__file__).resolve().parents[2] / 'docs/besti'
read = lambda name: json.loads((out / name).read_text(encoding='utf-8'))
policy, records, meta = read('award-recognition.json'), read('records.json'), read('metadata.json')
for r in records:
    level = policy['levels'].get(r['family'], {}).get(r['tier'])
    r.pop('awardRecognitionBasis', None)
    for original, prefix, contest_key in [('award', 'award', 'contestAward'), ('equivalentAward', 'equivalentAward', 'equivalentContestAward')]:
        contest_award = r.get(original) or ''
        if r['family'] in ('ICPC', 'CCPC') and not r.get(original) and level and r['uid'] not in meta.get('unconfirmedAwards', []):
            if prefix == 'award' and r['official'] is True:
                contest_award = policy['honorableAward']
                r['awardRecognitionBasis'] = policy['honorableRule']
            elif prefix == 'equivalentAward' and r['official'] is False and r.get('equivalentAwardChecked'):
                contest_award = policy['honorableAward']
        r[contest_key] = contest_award
        grade = policy['grades'].get(contest_award)
        r.pop(prefix + 'Level', None)
        r.pop(prefix + 'Grade', None)
        if grade and level:
            r[prefix + 'Level'], r[prefix + 'Grade'] = level, grade
        elif r.get(original):
            raise ValueError(f'Missing recognition rule for {r["uid"]}: {r["family"]} {r["tier"]}')
    r['title'] = r['event'] + (f' · {r["contestAward"]}' if r.get('contestAward') else '')

meta['recognitionSource'] = policy['source']
# Keep the grade for scoring and historical ownership checks, including starred results.
for prefix, result, key, total, starred in [
    ('award', 'contestAward', 'recognizedAwards', 'recognizedAwardCount', False),
    ('equivalentAward', 'equivalentContestAward', 'recognizedEquivalents', 'recognizedEquivalentCount', True),
]:
    counts = collections.Counter(
        r[prefix + 'Level'] + r[prefix + 'Grade'] for r in records
        if (r.get('official') is False) == starred and r.get(prefix + 'Grade')
        and r.get(result) != policy['honorableAward']
    )
    meta[key] = dict(counts)
    meta[total] = sum(counts.values())
for name, data in [('records.json', records), ('metadata.json', meta)]:
    (out / name).write_text(json.dumps(data,ensure_ascii=False,indent=2)+'\n', encoding='utf-8')
print(json.dumps({k:meta[k] for k in ['recognizedAwards','recognizedEquivalents']},ensure_ascii=False))
