#!/usr/bin/env python3
"""
Extrae un subconjunto de presets de un SoundFont 2 y lo guarda en el formato compacto
de Musyn (.msf): regiones ya resueltas (generadores de preset + instrumento combinados)
y un único bloque de muestras PCM 16 bits.

Uso: sf2_extract.py entrada.sf2 salida.msf
"""
import struct, sys, math

# (banco, programa) que necesita la app
WANTED = [(0, p) for p in (0, 19, 24, 32, 33, 40, 42, 52, 56, 73, 89)] + [(128, 0)]

GEN = {0:'startAddrsOffset',1:'endAddrsOffset',2:'startloopAddrsOffset',3:'endloopAddrsOffset',
       4:'startAddrsCoarseOffset',8:'initialFilterFc',9:'initialFilterQ',12:'endAddrsCoarseOffset',
       17:'pan',33:'delayVolEnv',34:'attackVolEnv',35:'holdVolEnv',36:'decayVolEnv',37:'sustainVolEnv',
       38:'releaseVolEnv',41:'instrument',43:'keyRange',44:'velRange',45:'startloopAddrsCoarseOffset',
       46:'keynum',47:'velocity',48:'initialAttenuation',50:'endloopAddrsCoarseOffset',51:'coarseTune',
       52:'fineTune',53:'sampleID',54:'sampleModes',56:'scaleTuning',57:'exclusiveClass',58:'overridingRootKey'}
DEFAULTS = {'initialFilterFc':13500,'initialFilterQ':0,'pan':0,'delayVolEnv':-12000,'attackVolEnv':-12000,
            'holdVolEnv':-12000,'decayVolEnv':-12000,'sustainVolEnv':0,'releaseVolEnv':-12000,
            'initialAttenuation':0,'coarseTune':0,'fineTune':0,'sampleModes':0,'scaleTuning':100,
            'exclusiveClass':0,'overridingRootKey':-1,'startAddrsOffset':0,'endAddrsOffset':0,
            'startloopAddrsOffset':0,'endloopAddrsOffset':0,'startAddrsCoarseOffset':0,'endAddrsCoarseOffset':0,
            'startloopAddrsCoarseOffset':0,'endloopAddrsCoarseOffset':0}
# generadores que no se suman a nivel de preset
NON_ADDITIVE = {'instrument','sampleID','keyRange','velRange','sampleModes','exclusiveClass','overridingRootKey',
                'keynum','velocity','startAddrsOffset','endAddrsOffset','startloopAddrsOffset','endloopAddrsOffset',
                'startAddrsCoarseOffset','endAddrsCoarseOffset','startloopAddrsCoarseOffset','endloopAddrsCoarseOffset'}

def chunks(data, off, end):
    while off < end:
        cid = data[off:off+4]; size = struct.unpack('<I', data[off+4:off+8])[0]
        yield cid, off+8, size
        off += 8 + size + (size & 1)

def parse(path):
    data = open(path,'rb').read()
    assert data[:4]==b'RIFF' and data[8:12]==b'sfbk'
    smpl=None; pd={}
    for cid,o,s in chunks(data,12,len(data)):
        if cid==b'LIST':
            kind=data[o:o+4]
            for c2,o2,s2 in chunks(data,o+4,o+s):
                if kind==b'sdta' and c2==b'smpl': smpl=(o2,s2)
                if kind==b'pdta': pd[c2.decode()]=data[o2:o2+s2]
    def recs(name,fmt):
        sz=struct.calcsize(fmt); b=pd[name]; return [struct.unpack(fmt,b[i:i+sz]) for i in range(0,len(b),sz)]
    phdr=recs('phdr','<20sHHHIII'); pbag=recs('pbag','<HH'); pgen=recs('pgen','<HH')
    inst=recs('inst','<20sH'); ibag=recs('ibag','<HH'); igen=recs('igen','<HH')
    shdr=recs('shdr','<20sIIIIIBbHH')
    samples=memoryview(data)[smpl[0]:smpl[0]+smpl[1]]
    return data,phdr,pbag,pgen,inst,ibag,igen,shdr,samples

def gen_value(oper, amount):
    if oper in (43,44): return (amount & 0xFF, (amount>>8)&0xFF)
    v = amount - 65536 if amount >= 32768 else amount
    return v

def zones(bags, gens, start, end):
    out=[]
    for b in range(start,end):
        g0=bags[b][0]; g1=bags[b+1][0]
        z={}
        for g in range(g0,g1):
            oper,amt=gens[g]
            if oper in GEN: z[GEN[oper]]=gen_value(oper,amt)
        out.append(z)
    return out

def tc2sec(tc): return 0.0 if tc <= -12000 else 2.0 ** (tc/1200.0)

def main(src,dst):
    data,phdr,pbag,pgen,inst,ibag,igen,shdr,samples = parse(src)
    regions=[]; sample_pool=bytearray(); sample_map={}
    presets=[]
    for i in range(len(phdr)-1):
        name,prog,bank,bagi,_,_,_=phdr[i]
        if (bank,prog) not in WANTED: continue
        pz=zones(pbag,pgen,bagi,phdr[i+1][3])
        pglobal={}
        if pz and 'instrument' not in pz[0]: pglobal=pz.pop(0)
        start_region=len(regions)
        for pzone in pz:
            if 'instrument' not in pzone: continue
            p={**pglobal, **pzone}
            ii=p['instrument']
            iz=zones(ibag,igen,inst[ii][1],inst[ii+1][1])
            iglobal={}
            if iz and 'sampleID' not in iz[0]: iglobal=iz.pop(0)
            for izone in iz:
                if 'sampleID' not in izone: continue
                r=dict(DEFAULTS); r.update(iglobal); r.update(izone)
                for k,v in p.items():
                    if k in NON_ADDITIVE: continue
                    r[k]=r.get(k,0)+v
                kr=(max(r.get('keyRange',(0,127))[0], p.get('keyRange',(0,127))[0]),
                    min(r.get('keyRange',(0,127))[1], p.get('keyRange',(0,127))[1]))
                vr=(max(r.get('velRange',(0,127))[0], p.get('velRange',(0,127))[0]),
                    min(r.get('velRange',(0,127))[1], p.get('velRange',(0,127))[1]))
                if kr[0]>kr[1] or vr[0]>vr[1]: continue
                sh=shdr[r['sampleID']]
                sname,sstart,send,sls,sle,srate,opitch,pcorr,_,stype=sh
                if stype & 0x8000: continue  # ROM
                s0=sstart + r['startAddrsOffset'] + 32768*r['startAddrsCoarseOffset']
                s1=send + r['endAddrsOffset'] + 32768*r['endAddrsCoarseOffset']
                l0=sls + r['startloopAddrsOffset'] + 32768*r['startloopAddrsCoarseOffset']
                l1=sle + r['endloopAddrsOffset'] + 32768*r['endloopAddrsCoarseOffset']
                key=(s0,s1)
                if key not in sample_map:
                    pcm=bytes(samples[s0*2:s1*2])
                    sample_map[key]=len(sample_pool)//2
                    sample_pool+=pcm
                base=sample_map[key]
                root = r['overridingRootKey'] if r['overridingRootKey']>=0 else opitch
                tune = r['coarseTune']*100 + r['fineTune'] + pcorr
                mode = r['sampleModes'] & 3
                regions.append(dict(
                    klo=kr[0],khi=kr[1],vlo=vr[0],vhi=vr[1],
                    start=base,end=base+(s1-s0),ls=base+(l0-s0),le=base+(l1-s0),
                    mode=mode,rate=srate,root=root,tune=tune,scale=r['scaleTuning'],
                    atten=max(0,r['initialAttenuation'])/10.0,pan=max(-500,min(500,r['pan']))/500.0,
                    delay=tc2sec(r['delayVolEnv']),attack=tc2sec(r['attackVolEnv']),hold=tc2sec(r['holdVolEnv']),
                    decay=tc2sec(r['decayVolEnv']),sustain=max(0,min(1440,r['sustainVolEnv']))/10.0,
                    release=tc2sec(r['releaseVolEnv']),
                    fc=8.176*2**(r['initialFilterFc']/1200.0), q=max(0,r['initialFilterQ'])/10.0,
                    excl=r['exclusiveClass']))
        presets.append((bank,prog,name.split(b'\0')[0].decode('latin1'),start_region,len(regions)-start_region))
        print(f"preset {bank}:{prog} {presets[-1][2]!r}: {len(regions)-start_region} regiones")
    with open(dst,'wb') as f:
        f.write(b'MSF1'); f.write(struct.pack('<III',len(presets),len(regions),len(sample_pool)//2))
        for bank,prog,name,s,n in presets:
            nb=name.encode('utf8')[:31]; f.write(struct.pack('<HHII',bank,prog,s,n)); f.write(nb.ljust(32,b'\0'))
        for r in regions:
            f.write(struct.pack('<BBBBIIIIBIhhhffffffffffff i'.replace(' ',''),
                r['klo'],r['khi'],r['vlo'],r['vhi'],r['start'],r['end'],r['ls'],r['le'],r['mode'],r['rate'],
                r['root'],r['tune'],r['scale'],r['atten'],r['pan'],r['delay'],r['attack'],r['hold'],r['decay'],
                r['sustain'],r['release'],min(r['fc'],22000.0),r['q'],0.0,0.0,r['excl']))
        f.write(sample_pool)
    print(f"{len(regions)} regiones, {len(sample_pool)/1e6:.1f} MB de muestras")

if __name__=='__main__':
    main(sys.argv[1],sys.argv[2])
