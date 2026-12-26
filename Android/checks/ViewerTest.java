package cn.homelens.gallery;

class ViewerTest {
    static void close(float actual,float expected){
        if(Math.abs(actual-expected)>.01)throw new AssertionError(actual+" != "+expected);
    }
    public static void main(String[] args){
        assert VideoFrame.landscape(1920,1080,1,1,0);
        assert !VideoFrame.landscape(1080,1920,1,1,0);
        for(int i=0;i<=7;i++)assert VideoFrame.landscape(1920,1080,0,0,i)==(i<4);
        assert VideoFrame.landscape(1080,1920,1,1,6);
        assert VideoFrame.landscape(720,720,4,3,0);
        assert !VideoFrame.landscape(720,540,1,2,0);
        for(int[] size:new int[][]{{1080,2400,8000,6000},{2400,1080,6000,8000},{1080,2400,1000,16000},{1080,2400,19000,700}}){
            PhotoTransform z=new PhotoTransform();z.layout(size[0],size[1],size[2],size[3]);
            java.util.Random random=new java.util.Random(11);
            for(int round=0;round<500;round++){
                float fx=random.nextFloat()*size[0],fy=random.nextFloat()*size[1];
                z.scale(2.75f,fx,fy);
                float tx=z.x,ty=z.y;
                for(int frame=0;frame<17;frame++){
                    float f=frame/16f;
                    z.frame(1+1.75f*f,tx*f,ty*f);
                    if(round%2==1&&frame==7)break;
                }
                z.pinch(4,fx,fy,40,-30);z.move(fx*20,fy*-10);
                if(round%3==0)z.pinch(.01f,fx,fy,-100,20);
                float start=z.zoom;tx=z.x;ty=z.y;
                for(int frame=0;frame<=16;frame++){
                    float f=frame/16f;
                    z.frame(start+(1-start)*f,tx*(1-f),ty*(1-f));
                    assert Float.isFinite(z.x+z.y+z.zoom);
                    assert Math.abs(z.x)<(size[0]+z.displayWidth*z.zoom)/2;
                    assert Math.abs(z.y)<(size[1]+z.displayHeight*z.zoom)/2;
                }
                z.frame(1,0,0);assert z.zoom==1&&z.x==0&&z.y==0&&z.region()==null;
            }
        }
        System.out.println("PASS 2000 zoom, interrupt, pan, rebound and fit cycles");
        AutoNext a=new AutoNext();
        a.end();assert a.take(true,false,-1,0)==-1;
        assert a.take(false,true,0,3)==-1;
        assert a.take(true,true,0,3)==1;
        assert a.take(true,true,0,3)==-1;
        a.end();assert a.take(true,true,2,3)==-1&&!a.pending;
        a.end();a.cancel();assert a.take(true,true,0,3)==-1;
        PhotoTransform first=new PhotoTransform();
        first.layout(0,0,416,208);first.layout(1080,2400,416,208);
        close(first.displayWidth,1080);
        first.scale(2.5f,800,1200);first.layout(1080,2400,2560,1280);
        close(first.zoom,2.5f);close(first.x,-390);
        first.scale(1.2f,540,1200);close(first.zoom,3);
        System.out.println("PASS late playlist, foreground, last, duplicate, cancel, first layout and zoom");
        PhotoTransform v=new PhotoTransform();
        v.layout(1080,2400,1920,1080);
        close(v.displayWidth,1080);close(v.displayHeight,607.5f);
        v.scale(2.5f,810,1200);close(v.x,-405);close(v.y,0);
        v.move(-9000,4000);close(v.x,-810);close(v.y,0);
        v.layout(1080,2400,3840,2160);close(v.x,-810);
        v.layout(2400,1080,3840,2160);close(v.x,-1200);close(v.y,0);
        v.scale(.1f,0,0);close(v.zoom,1);close(v.x,0);close(v.y,0);
        v.layout(2400,1080,1080,1920);
        v.scale(99,1200,540);close(v.zoom,8);
        v.move(1e5f,-1e5f);close(v.x,1230);close(v.y,-3780);
        v.scale(.125f,222,333);close(v.x,0);close(v.y,0);
        System.out.println("PASS display aspect, rotation, focal zoom, panning limits, preview replacement and resize");
    }
}
