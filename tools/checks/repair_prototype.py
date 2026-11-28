import json, re, sys
d = json.load(open('sys.argv[1]'))['deck']

def norm(s): return re.sub(r'[^a-z0-9]+', ' ', s.lower()).strip()
def stem(w): return w[:-1] if len(w) > 3 and w.endswith('s') and not w.endswith('ss') else w
def key(name):
    base = re.sub(r'\s*\([^)]*\)', '', name)
    return ' '.join(stem(w) for w in norm(base).split())
def names(t):
    out = [re.sub(r'\s*\([^)]*\)', '', t['term']).strip()]
    for m in re.findall(r'\(([^)]+)\)', t['term']):
        if len(m) >= 2: out.append(m.strip())
    return [n for n in out if n]
def rx(name):
    words = norm(name).split()
    if not words: return None
    parts = [re.escape(stem(w)) + ('(?:s|es)?' if len(w) > 2 else '') for w in words]
    return re.compile(r'\b' + r'[\W_]+'.join(parts) + r'\b', re.I)

# 1. duplicate terms
terms, remap, seen = [], {}, {}
for t in d['terms']:
    k = key(t['term'])
    if k in seen: remap[t['id']] = seen[k]; print('merge term', t['id'], t['term'], '->', seen[k])
    else: seen[k] = t['id']; terms.append(t)
tid = {t['id']: t for t in terms}
pat = {t['id']: [p for p in (rx(n) for n in names(t)) if p] for t in terms}
def mentions(t_id, text): return any(p.search(text) for p in pat[t_id])

# 2. relink questions
relinked = 0
for q in d['questions']:
    q['term'] = remap.get(q['term'], q['term'])
    right = ' '.join(q['choices'][i] for i in q['answer'] if i < len(q['choices']))
    full = q['prompt'] + ' ' + right + ' ' + q['explain']
    if q['term'] in tid and mentions(q['term'], full): continue
    best, bs = '', 0
    for t in terms:
        s = 0
        if mentions(t['id'], q['prompt']): s += 3
        if mentions(t['id'], right): s += 2
        if mentions(t['id'], q['explain']): s += 1
        if s and t['objective'] == q['objective']: s += 1.5
        s += len(t['term']) / 1000
        if s > bs: best, bs = t['id'], s
    old = q['term']
    if best and bs >= 1: q['term'] = best
    elif old not in tid:
        o = next((o for o in d['objectives'] if o['id'] == q['objective']), None)
        q['term'] = next((x for x in (o['terms'] if o else []) if x in tid), '')
    if q['term'] != old:
        relinked += 1
        print(f"relink {q['id']:13} {old:7} -> {q['term']:7} {tid[q['term']]['term'] if q['term'] in tid else '-':28} | {q['prompt'][:60]}")
print('relinked', relinked)

# 3. near-duplicate questions (same objective, same type, same right answer, very similar wording)
def toks(s): return set(re.findall(r'[a-z0-9]+', s.lower())) - {'the','a','an','of','to','and','or','is','are','in','on','for','which','what','true','false','following','that','this','by','with','as'}
def jac(a, b): return len(a & b) / max(1, len(a | b))
kept, dropped = [], []
for q in d['questions']:
    tq = toks(q['prompt']); rq = {norm(q['choices'][i]) for i in q['answer'] if i < len(q['choices'])}
    dup = None
    for k in kept:
        if k['objective'] != q['objective'] or k['type'] != q['type']: continue
        rk = {norm(k['choices'][i]) for i in k['answer'] if i < len(k['choices'])}
        if q['type'] == 'tf' and rk != rq: continue
        if q['type'] != 'tf' and not (rk & rq): continue
        if jac(tq, toks(k['prompt'])) >= 0.8: dup = k; break
    if dup: dropped.append(q); print(f"dup {q['id']:13} ~ {dup['id']:13} | {q['prompt'][:70]}")
    else: kept.append(q)
print('questions', len(d['questions']), '->', len(kept))
# 4. duplicate cards
ck, cd = [], 0
for c in d['cards']:
    if any(k['objective'] == c['objective'] and jac(toks(c['front']), toks(k['front'])) >= 0.85 for k in ck): cd += 1; print('dup card', c['front'])
    else: ck.append(c)
print('cards', len(d['cards']), '->', len(ck))
