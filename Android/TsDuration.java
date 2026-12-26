package cn.homelens.gallery;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.util.Locale;

// Only used when the TS demuxer could not determine a length over HTTP.
final class TsDuration {
    private static final int WINDOW=512*1024;
    private static final long WRAP=1L<<33;

    static boolean supports(String name){
        String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        return ext.equals("ts")||ext.equals("m2ts")||ext.equals("mts")||ext.equals("m2t")||ext.equals("trp");
    }

    static long probe(String ticket) throws IOException {
        URL url=new URL(ticket);
        TsDuration scan=new TsDuration();
        long size=scan.read(url,0,-1);
        if(size>WINDOW){
            boolean separate=size>=2*WINDOW;
            scan.video.beginTail(separate);scan.pcr.beginTail(separate);
            scan.read(url,size-WINDOW,size);
        }
        return scan.millis();
    }

    private long read(URL url,long start,long expected) throws IOException {
        HttpURLConnection c=(HttpURLConnection)url.openConnection(Proxy.NO_PROXY);
        try{
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(5000);c.setReadTimeout(6500);
            c.setRequestProperty("Accept-Encoding","identity");
            c.setRequestProperty("Range","bytes="+start+"-"+(start+WINDOW-1));
            if(c.getResponseCode()!=206)throw new IOException("Range unavailable");
            String range=c.getHeaderField("Content-Range");
            if(range==null)throw new IOException("Missing range");
            long size=Long.parseLong(range.substring(range.lastIndexOf('/')+1));
            long end=Math.min(size,start+WINDOW);
            if(size<=start||expected>0&&size!=expected||!range.equals("bytes "+start+"-"+(end-1)+"/"+size))
                throw new IOException("Unexpected range");
            byte[] data=new byte[(int)(end-start)];
            try(DataInputStream in=new DataInputStream(c.getInputStream())){in.readFully(data);}
            scan(data);
            return size;
        }finally{c.disconnect();}
    }

    private final Clock video=new Clock(),pcr=new Clock();
    private static final class Clock {
        int pid=-1;
        long first,low,high,step,headHigh;
        boolean tail,seen,reset;
        void beginTail(boolean separate){
            tail=true;seen=false;
            // Overlapping windows legitimately repeat some timestamps.
            if(separate)headHigh=high;
            else high=0;
        }
        void add(int id,long value){
            if(pid<0){if(!tail){pid=id;first=value;}return;}
            if(pid!=id)return;
            seen=true;
            long delta=value-first;
            // The 90 kHz clock rolls over after about 26.5 hours. A small
            // backwards jump may instead be a reordered B-frame or a reset.
            if(delta<-(WRAP/2))delta+=WRAP;
            if(delta>WRAP-90000L*5)delta-=WRAP;
            if(delta<high-5*90000L)reset=true;
            if(delta>high&&delta-high<=18000)step=delta-high;
            low=Math.min(low,delta);high=Math.max(high,delta);
        }
        long millis(){
            if(!seen||reset||high<=headHigh)return 0;
            return (high-low+step+45)/90;
        }
    }

    long millis(){long ms=video.millis();return ms>0?ms:pcr.millis();}

    // Synchronize each window independently (TS, Blu-ray M2TS or RS-protected TS).
    void scan(byte[] b){
        for(int i=0;i+376<b.length;i++){
            if(b[i]!=0x47)continue;
            for(int stride:new int[]{188,192,204}){
                if(i+2*stride>=b.length||b[i+stride]!=0x47||b[i+2*stride]!=0x47)continue;
                for(int n=i;n+188<=b.length;n+=stride){
                    if(b[n]!=0x47)break;
                    packet(b,n);
                }
                return;
            }
        }
    }

    private void packet(byte[] b,int n){
        if((b[n+1]&128)!=0)return;
        int pid=((b[n+1]&31)<<8)|(b[n+2]&255);
        int extra=(b[n+3]&32)==0?0:1+(b[n+4]&255);
        if(extra>184)return;
        if(extra>=8&&(b[n+5]&16)!=0){
            long base=((long)(b[n+6]&255)<<25)|((b[n+7]&255)<<17)|((b[n+8]&255)<<9)
                    |((b[n+9]&255)<<1)|((b[n+10]&128)>>7);
            pcr.add(pid,base);
        }
        if((b[n+1]&64)==0||(b[n+3]&16)==0||extra+18>188)return;
        int p=n+4+extra;
        if(b[p]!=0||b[p+1]!=0||b[p+2]!=1||(b[p+3]&240)!=224||
                (b[p+7]&128)==0||(b[p+8]&255)<5||(b[p+9]&b[p+11]&b[p+13]&1)==0)return;
        long pts=((long)(b[p+9]&14)<<29)|((b[p+10]&255)<<22)|((b[p+11]&254)<<14)
                |((b[p+12]&255)<<7)|((b[p+13]&255)>>1);
        video.add(pid,pts);
    }
}
