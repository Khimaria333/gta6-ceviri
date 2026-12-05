from PIL import Image, ImageDraw, ImageFilter, ImageFont
import math, sys
S=1024
def lerp(a,b,t): return tuple(int(a[i]+(b[i]-a[i])*t) for i in range(3))
def make(size, banner=False):
    W,H=((1280,720) if banner else (size,size))
    im=Image.new('RGBA',(W,H))
    top,mid,bot=(32,10,62),(122,24,108),(255,94,98)
    px=im.load()
    for y in range(H):
        t=y/(H-1)
        c=lerp(top,mid,t/0.6) if t<0.6 else lerp(mid,bot,(t-0.6)/0.4)
        for x in range(W): px[x,y]=c+(255,)
    d=ImageDraw.Draw(im)
    # Güneş: turuncudan sarıya, alt yarısı yatay şeritlerle kesik (synthwave)
    cx=W*0.5 if not banner else W*0.27; r=(min(W,H)*0.30); cy=H*0.56
    sun=Image.new('RGBA',(W,H),(0,0,0,0)); sp=sun.load()
    for y in range(int(cy-r),int(cy+r)+1):
        t=(y-(cy-r))/(2*r); col=lerp((255,214,92),(255,92,140),t)
        dx=math.sqrt(max(0,r*r-(y-cy)**2))
        rel=(y-cy)/r
        if rel>0.05:
            band=r*0.16; k=((y-cy)%band)/band; gap=0.18+0.5*rel
            if k<gap*0.6: continue
        for x in range(int(cx-dx),int(cx+dx)+1):
            if 0<=x<W and 0<=y<H: sp[x,y]=col+(255,)
    glow=sun.filter(ImageFilter.GaussianBlur(r*0.18))
    im=Image.alpha_composite(im,glow); im=Image.alpha_composite(im,sun)
    d=ImageDraw.Draw(im)
    # Ufuk çizgisi ve palmiye silueti (sade)
    hy=cy+r*0.98
    d.rectangle([0,hy,W,H],fill=(26,6,48,255))
    for i in range(1,7):
        y=hy+(H-hy)*(i/7)**1.6; d.line([0,y,W,y],fill=(255,94,180,150),width=max(1,int(S*0.004*W/S)))
    for i in range(-6,7):
        x0=cx+i*W*0.07; d.line([cx+i*W*0.012,hy,x0*1.0+(x0-cx)*2.5,H],fill=(255,94,180,120),width=max(1,int(W*0.004)))
    # Konuşma balonu + TR
    bw=W*0.42 if not banner else H*0.46; bh=bw*0.62
    bx=(W*0.70 if not banner else W*0.27+r*0.55)-bw/2 if banner else W*0.56-bw/2
    by=H*0.10 if not banner else H*0.10
    if not banner: bx=W*0.50-bw/2+W*0.13; by=H*0.11
    rad=bh*0.32
    d.rounded_rectangle([bx,by,bx+bw,by+bh],radius=rad,fill=(255,255,255,250))
    tail=[(bx+bw*0.22,by+bh-2),(bx+bw*0.10,by+bh+bh*0.38),(bx+bw*0.42,by+bh-2)]
    d.polygon(tail,fill=(255,255,255,250))
    try: f=ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf',int(bh*0.62))
    except: f=ImageFont.load_default()
    tb=d.textbbox((0,0),'TR',font=f)
    d.text((bx+(bw-(tb[2]-tb[0]))/2-tb[0], by+(bh-(tb[3]-tb[1]))/2-tb[1]),'TR',font=f,fill=(227,10,23,255))
    if banner:
        try: f2=ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf',int(H*0.145))
        except: f2=ImageFont.load_default()
        tx=W*0.50
        for dx,dy in [(6,6)]: d.text((tx+dx,H*0.30+dy),'Vays Siti',font=f2,fill=(60,0,60,200))
        d.text((tx,H*0.30),'Vays Siti',font=f2,fill=(255,236,250,255))
        f3=ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf',int(H*0.065))
        d.text((tx+4,H*0.53),'GTA 6 Türkçe',font=f3,fill=(255,200,120,255))
    return im
icon=make(S)
mask=Image.new('L',(S,S),0); ImageDraw.Draw(mask).rounded_rectangle([0,0,S-1,S-1],radius=int(S*0.22),fill=255)
icon.putalpha(mask)
icon.resize((512,512),Image.LANCZOS).save('icon512.png')
icon.resize((130,130),Image.LANCZOS).save('icon130.png'); icon.resize((80,80),Image.LANCZOS).save('icon80.png')
make(0,banner=True).convert('RGB').resize((320,180),Image.LANCZOS).save('banner.png')
make(0,banner=True).convert('RGB').save('banner_big.png')
