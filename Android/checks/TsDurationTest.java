package cn.homelens.gallery;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

class TsDurationTest {
    static byte[] packets(int stride,long first){
        byte[] data=new byte[4+stride*250];
        for(int i=0;i<250;i++){
            int n=4+i*stride;
            data[n]=0x47;data[n+1]=0x41;data[n+3]=0x10;
            int p=n+4;
            data[p+2]=1;data[p+3]=(byte)0xe0;data[p+7]=(byte)128;data[p+8]=5;
            long pts=(first+i*3600)&((1L<<33)-1);
            data[p+9]=(byte)(0x21|((pts>>29)&14));
            data[p+10]=(byte)(pts>>22);data[p+11]=(byte)(1|(pts>>14));
            data[p+12]=(byte)(pts>>7);data[p+13]=(byte)(1|(pts<<1));
        }
        return data;
    }

    static long probe(byte[] data) throws Exception {
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        AtomicInteger total=new AtomicInteger();
        server.createContext("/file/sample",e->{
            String[] range=e.getRequestHeaders().getFirst("Range").substring(6).split("-");
            int start=Integer.parseInt(range[0]),end=Math.min(data.length-1,Integer.parseInt(range[1]));
            total.addAndGet(end-start+1);
            e.getResponseHeaders().set("Content-Range","bytes "+start+"-"+end+"/"+data.length);
            e.sendResponseHeaders(206,end-start+1);
            try(java.io.OutputStream out=e.getResponseBody()){out.write(data,start,end-start+1);}
        });
        server.start();
        try{
            long duration=TsDuration.probe("http://127.0.0.1:"+server.getAddress().getPort()+"/file/sample?exp=1");
            assert total.get()<=1024*1024;
            return duration;
        }finally{server.stop(0);}
    }

    public static void main(String[] args)throws Exception{
        assert TsDuration.supports("01.TS")&&TsDuration.supports("movie.m2ts")&&!TsDuration.supports("test.mp4");
        for(int stride:new int[]{188,192,204}){
            assert probe(packets(stride,126000))==10000;
            assert probe(packets(stride,(1L<<33)-90000))==10000;
        }
        assert probe(new byte[5000])==0;
        assert probe(Arrays.copyOf(packets(188,0),1200000))==0;
        byte[] repeated=packets(188,126000);
        byte[] joined=Arrays.copyOf(repeated,1200000);
        System.arraycopy(repeated,0,joined,joined.length-repeated.length,repeated.length);
        assert probe(joined)==0;
        byte[] pcr=new byte[188*100];
        for(int i=0;i<100;i++){
            int n=i*188;
            long base=9000L*i;
            pcr[n]=0x47;pcr[n+1]=1;pcr[n+3]=0x20;pcr[n+4]=(byte)183;pcr[n+5]=16;
            for(int j=0;j<5;j++)pcr[n+6+j]=(byte)((base<<7)>>(32-j*8));
        }
        assert probe(pcr)==10000;
        System.out.println("PASS TS range requests, packet sizes, timestamp wrap and missing timestamps");
        // Optional 12-second FFmpeg samples.
        for(String file:args){
            long ms=probe(Files.readAllBytes(Paths.get(file)));
            System.out.println(file+" "+ms+" ms");
            assert Math.abs(ms-12000)<=200;
        }
    }
}
