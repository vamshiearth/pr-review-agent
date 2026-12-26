"""Turns words in a handwriting typeface into the strokes a hand would make: points with a width, in writing order."""
import json, math, sys
import numpy as np
from PIL import Image, ImageDraw, ImageFont
from fontTools.ttLib import TTFont
from scipy import ndimage
from skimage.morphology import skeletonize
f=TTFont('/tmp/fonts/node_modules/@fontsource/nanum-pen-script/files/nanum-pen-script-latin-400-normal.woff2'); f.flavor=None; f.save('/tmp/pen.ttf')
SIZE=360
def strokes(text):
    font=ImageFont.truetype('/tmp/pen.ttf',SIZE); w=int(font.getlength(text))+80
    im=Image.new('L',(w,SIZE+160),0); ImageDraw.Draw(im).text((40,60),text,font=font,fill=255)
    ink=np.array(im)>110; dist=ndimage.distance_transform_edt(ink); sk=skeletonize(ink)
    lab,n=ndimage.label(sk,np.ones((3,3))); out=[]
    comps=[]
    for c in range(1,n+1):
        ys,xs=np.where(lab==c); comps.append((xs.min(),c))
    for _,c in sorted(comps):
        pts=set(zip(*[a.tolist() for a in np.where(lab==c)]))
        def nb(p): return [(p[0]+dy,p[1]+dx) for dy,dx in((0,1),(1,0),(0,-1),(-1,0),(1,1),(1,-1),(-1,-1),(-1,1)) if (p[0]+dy,p[1]+dx) in pts]
        left=set(pts)
        while left:
            ends=[p for p in left if sum(q in left for q in nb(p))<=1]
            p=min(ends or left,key=lambda p:p[0]+p[1]*.55)   # starts at the top left
            path=[p]; left.discard(p); d=(1,0)
            while True:
                opts=[q for q in nb(path[-1]) if q in left]
                if not opts: break
                if len(path)>6: a,b=path[-7],path[-1]; d=(b[0]-a[0],b[1]-a[1])
                q=max(opts,key=lambda q:((q[0]-path[-1][0])*d[0]+(q[1]-path[-1][1])*d[1])/max(1e-6,math.hypot(q[0]-path[-1][0],q[1]-path[-1][1])))   # goes straight on at a crossing
                path.append(q); left.discard(q)
                for r in nb(q):
                    if r in left and r!=q and len([1 for t in nb(r) if t in left])==0 and len(opts)>1: left.discard(r)
            if len(path)<9 and out: continue
            a=np.array(path,float); r=np.array([dist[int(y),int(x)] for y,x in path])
            k=9
            if len(a)>k:
                pad=np.pad(a,((k//2,k//2),(0,0)),'edge'); a=np.stack([np.convolve(pad[:,i],np.ones(k)/k,'valid') for i in(0,1)],1); r=np.convolve(np.pad(r,k//2,'edge'),np.ones(k)/k,'valid')
            step=max(1,len(a)//max(2,round(len(a)/9))); idx=sorted(set(list(range(0,len(a),step))+[len(a)-1]))
            out.append([[round((a[i][1]-40)/SIZE,3),round((a[i][0]-60)/SIZE,3),round(r[i]/SIZE,4)] for i in idx])
    return out
words={k:strokes(v) for k,v in json.loads(sys.argv[1]).items()}
json.dump(words,open(sys.argv[2],'w'),separators=(',',':')); print({k:(len(v),sum(map(len,v))) for k,v in words.items()})
