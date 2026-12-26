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
