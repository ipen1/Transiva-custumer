#!/usr/bin/env python3
"""Offline routing benchmark comparator and discrete resource model. No network or real order writes."""
import argparse, csv, heapq, itertools, json, math, random
from collections import defaultdict

def percentile(seq,p):
    return round(sorted(seq)[max(0,math.ceil(len(seq)*p)-1)],2) if seq else None

def compare(rows):
    # Same fixed fixture pins, vehicle, stops, provider fixture, tariff revision and route choice.
    # A case must contain exactly one measurement per version and source.
    groups=defaultdict(list); cases=defaultdict(dict)
    for r in rows:
        v,source=r['version'],r['origin']
        if v not in ('v9','v10') or source not in ('gps','manual'): raise ValueError('version/origin')
        ms=float(r['duration_ms'])
        if not math.isfinite(ms) or ms<0: raise ValueError('duration')
        if r['success'] not in ('0','1'): raise ValueError('success')
        k=(v,source)
        if k in cases[r['case_id']]: raise ValueError('duplicate case')
        cases[r['case_id']][k]=r
        groups[k].append(ms)
    changed=[]; incomplete=[]
    for name,case in cases.items():
        if len(case)!=4 or any(r['success']!='1' for r in case.values()):
            incomplete.append(name);continue
        outputs={(r['route_hash'],r['fare']) for r in case.values()}
        if len(outputs)!=1 or any(not h or not f for h,f in outputs): changed.append(name)
    return {'groups':{f'{v}/{s}':{'n':len(ms),'p50_ms':percentile(ms,.5),'p95_ms':percentile(ms,.95)} for (v,s),ms in groups.items()},
        'changed_route_or_fare_cases':changed,'incomplete_or_failed_cases':incomplete,'comparable_cases':len(cases)-len(incomplete)}

def simulate(active,version,entry,db,reserve,seconds=120):
    """Assumptions: GPS/5s, state read/10s, optional poll/20s per active order;
    one additional quote/120s per active order, half manual. All times synthetic.
    PHP entry cap and DB pool independent. Preview is low priority and has one slot.
    Models scheduling, not external providers, SQL cost, PHP CPU or order correctness."""
    rng=random.Random(1000+active)
    events=[];queue=[];seq=itertools.count();ready=set();stats=defaultdict(list);denied=defaultdict(int)
    ep=0;busy=0;preview_busy=False;last_preview=-99
    def event(t,kind,job):heapq.heappush(events,(t,next(seq),kind,job))
    def arrival(t,kind,ident,db1,external=0,db2=0):
        event(t,'arrival',dict(kind=kind,ident=ident,t=t,db1=db1,external=external,db2=db2))
    for i in range(active):
        for interval,kind in [(5,'gps'),(10,'state'),(20,'poll')]:
            t=rng.random()*interval
            while t<seconds:
                arrival(t,kind,i,rng.uniform(.025,.100));t+=interval
        t=rng.uniform(3,seconds-2)
        manual=i%2==0; external=rng.uniform(.4,3.0)
        # Same confirmation timing and provider service time for both releases.
        if manual:arrival(t-.75,'preview',i,.04,external,.04)
        arrival(t,'manual' if manual else 'gps_quote',i,.08,external,.08)
    def dispatch(t):
        nonlocal busy
        while queue and busy<db:
            _,_,j,phase=heapq.heappop(queue);busy+=1
            event(t+j[phase],'db_done',(j,phase))
    def need_db(t,j,phase):
        priority={'gps':0,'state':1,'manual':1,'gps_quote':1,'poll':2,'preview':3}[j['kind']]
        heapq.heappush(queue,(priority,next(seq),j,phase));dispatch(t)
    def finish(t,j):
        nonlocal ep,preview_busy
        ep-=1;stats[j['kind']].append(1000*(t-j['t']))
        if j['kind']=='preview':preview_busy=False;ready.add(j['ident'])
    while events:
        t,_,kind,payload=heapq.heappop(events)
        if kind=='arrival':
            j=payload;k=j['kind'];optional=k in ('preview','poll')
            cooldown=4 if version=='v10' and ep<entry//2 and busy<max(1,db-reserve) else 6
            if ep>=entry or optional and ep>=entry-reserve or k=='preview' and (preview_busy or t-last_preview<cooldown):
                denied[k]+=1;continue
            ep+=1
            if k=='preview':preview_busy=True;last_preview=t
            if k=='manual' and j['ident'] in ready:j['external']=.06
            need_db(t,j,'db1')
        elif kind=='db_done':
            j,phase=payload;busy-=1
            if phase=='db1' and j['external']>0:event(t+j['external'],'external_done',j)
            else:finish(t,j)
            dispatch(t)
        else:
            j=payload
            if j['db2']>0:need_db(t,j,'db2')
            else:finish(t,j)
    assert ep==0 and busy==0 and not queue
    return {'active_orders':active,'version':version,'entry_limit':entry,'db_slots':db,'reserve':reserve,
            'groups':{k:{'finished':len(v),'p95_model_ms':percentile(v,.95),'denied':denied[k]} for k,v in sorted(stats.items())},'denied':dict(denied)}

def self_test():
    rows=[dict(case_id='fixed',version=v,origin=o,duration_ms='1000',success='1',route_hash='fixture',fare='10000')
          for v in ('v9','v10') for o in ('gps','manual')]
    assert compare(rows)['comparable_cases']==1
    rows[-1]['fare']='20000';assert compare(rows)['changed_route_or_fare_cases']==['fixed']
    rows[-1]['success']='0';assert compare(rows)['incomplete_or_failed_cases']==['fixed']
    for n in (50,100,200):
        for v in ('v9','v10'):
            a=simulate(n,v,20,12,4);assert a==simulate(n,v,20,12,4)
            assert a['groups']['gps']['finished']>0
    print('PASS fixed-input fare/route comparison, incomplete samples and deterministic 50/100/200 synthetic workload')

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--self-test',action='store_true');p.add_argument('--csv');p.add_argument('--simulate',action='store_true')
    p.add_argument('--entry',type=int,default=20);p.add_argument('--db',type=int,default=12);p.add_argument('--reserve',type=int,default=4)
    a=p.parse_args()
    if a.self_test:self_test()
    if a.csv:
        with open(a.csv,newline='',encoding='utf-8') as f:r=compare(list(csv.DictReader(f)))
        print(json.dumps(r,indent=2));return 1 if r['changed_route_or_fare_cases'] or r['incomplete_or_failed_cases'] or not r['comparable_cases'] else 0
    if a.simulate:
        if not 1<=a.db<=a.entry<=100 or not 0<=a.reserve<a.entry:p.error('invalid capacity')
        print(json.dumps({'notice':'SYNTHETIC MODEL — NOT PRODUCTION CAPACITY OR BENCHMARK','scenarios':[simulate(n,v,a.entry,a.db,a.reserve) for n in (50,100,200) for v in ('v9','v10')]},indent=2))
    return 0
if __name__=='__main__':raise SystemExit(main())
