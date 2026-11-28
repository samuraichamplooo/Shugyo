import json, re, math, random, sys
d = json.load(open('sys.argv[1]'))['deck']
STOP=set("the and for are with that this from into they their them its can has have been was were will not but all any each which what when how why who also such than then these those there other more most some only one two may use used using like your you our out about over between both after before during".split())
def tokens(t):
    out=[]
    for w in re.findall(r'[a-z0-9]+', t.lower()):
        if (len(w)>=3 or any(c.isdigit() for c in w)) and w not in STOP:
            out.append(w[:-1] if len(w)>3 and w.endswith('s') and not w.endswith('ss') else w)
    return out
# fake book: each objective's lesson steps become paragraphs under a heading; tables too; order shuffled by section
paras=[]
for o in d['objectives']:
    paras.append((o['id'], "## "+o['lesson'][0]['title']+"\n"+"\n\n".join(s['text'] for s in o['lesson'])))
for t in d['tables']:
    paras.append((t['objective'], "TABLE: "+t['title']+"\n"+"\n".join("| "+" | ".join(r)+" |" for r in t['rows'])))
random.seed(1); random.shuffle(paras)
# chunk each para separately (simulating ~2000 char chunks)
chunks=[p for _,p in paras]; truth=[o for o,_ in paras]
# queries WITHOUT lesson text (to avoid trivially matching itself): objective text, simple, explain, terms, cards, table titles
termsById={t['id']:t for t in d['terms']}
def query(o):
    q={}
    def add(s,w):
        for t in tokens(s): q[t]=q.get(t,0)+w
    add(o['text'],3); add(o['simple'],1); add(o['explain'],1)
    for tid in o['terms']:
        t=termsById.get(tid)
        if t: add(t['term'],3); add(t['definition'],.5)
    for t in d['terms']:
        if t['objective']==o['id'] and t['id'] not in o['terms']: add(t['term'],3); add(t['definition'],.5)
    for c in d['cards']:
        if c['objective']==o['id']: add(c['front'],.5)
    for tb in d['tables']:
        if tb['objective']==o['id']: add(tb['title'],1.5)
    return q
tf=[{} for _ in chunks]
for i,c in enumerate(chunks):
    for t in tokens(c): tf[i][t]=tf[i].get(t,0)+1
ln=[sum(m.values()) for m in tf]; avg=sum(ln)/len(ln)
df={}
for m in tf:
    for t in m: df[t]=df.get(t,0)+1
n=len(chunks); idf={t:math.log(1+(n-f+.5)/(f+.5)) for t,f in df.items()}
fit={}
for o in d['objectives']:
    q=query(o); raw=[]
    for i in range(n):
        s=0
        for t,w in q.items():
            f=tf[i].get(t)
            if f: s+=math.sqrt(w)*idf[t]*f*2.2/(f+1.2*(.25+.75*ln[i]/avg))
        raw.append(s)
    top=max(raw) or 1; fit[o['id']]=[r/top for r in raw]
owner=[max(d['objectives'], key=lambda o: fit[o['id']][i])['id'] for i in range(n)]
right=sum(1 for a,b in zip(owner,truth) if a==b)
print(f"passages assigned to the right objective: {right}/{n}")
for a,b,c in zip(owner,truth,chunks):
    if a!=b: print("  ", b, "->", a, "|", c[:70].replace("\n"," "))
