package cn.homelens.gallery;

/** Coordinates are relative to the viewport centre, in physical pixels. */
final class PhotoTransform {
    float zoom=1, x, y, fit;
    float displayWidth,displayHeight;
    private int width,height,iw,ih;

    void layout(int w,int h,int imageWidth,int imageHeight){
        if(w<=0||h<=0||imageWidth<=0||imageHeight<=0)return;
        if(w==width&&h==height&&imageWidth==iw&&imageHeight==ih)return;
        iw=imageWidth;ih=imageHeight;
        width=w;height=h;
        fit=Math.min((float)w/imageWidth,(float)h/imageHeight);
        float oldWidth=displayWidth,oldHeight=displayHeight;
        displayWidth=imageWidth*fit;displayHeight=imageHeight*fit;
        if(oldWidth>0&&oldHeight>0)move(x*displayWidth/oldWidth,y*displayHeight/oldHeight);
    }
    void scale(float factor,float focusX,float focusY){
        if(!Float.isFinite(factor)||factor<=0||!Float.isFinite(focusX)||!Float.isFinite(focusY))return;
        float next=Math.max(1,Math.min(8,zoom*factor)),k=next/zoom;
        zoom=next;
        move(x*k+(focusX-width/2f)*(1-k),y*k+(focusY-height/2f)*(1-k));
    }
    // Pinch may cross the fitted size slightly. Release springs back to exactly 1.
    void pinch(float factor,float focusX,float focusY,float dx,float dy){
        if(!Float.isFinite(factor)||factor<=0||!Float.isFinite(focusX)||!Float.isFinite(focusY))return;
        float next=Math.max(.86f,Math.min(8f,zoom*factor)),k=next/zoom;
        zoom=next;
        move((x+dx)*k+(focusX-width/2f)*(1-k),(y+dy)*k+(focusY-height/2f)*(1-k));
    }
    void frame(float z,float tx,float ty){
        if(!Float.isFinite(z)||z<=0||z==1){zoom=1;x=y=0;return;}
        zoom=Math.max(.86f,Math.min(8,z));move(tx,ty);
    }
    void move(float dx,float dy){
        if(!Float.isFinite(dx)||!Float.isFinite(dy)){x=y=0;return;}
        x=clamp(dx,(displayWidth*zoom-width)/2);
        y=clamp(dy,(displayHeight*zoom-height)/2);
    }
    // Coordinates in ten-thousandths of the auto-oriented original.
    int[] region(){
        if(zoom<1.6f||width<=0||height<=0)return null;
        float w=displayWidth*zoom,h=displayHeight*zoom;
        int l=Math.max(0,(int)(5000-10000*(width*.55f+x)/w));
        int t=Math.max(0,(int)(5000-10000*(height*.55f+y)/h));
        int r=Math.min(10000,(int)Math.ceil(5000+10000*(width*.55f-x)/w));
        int b=Math.min(10000,(int)Math.ceil(5000+10000*(height*.55f-y)/h));
        return new int[]{l,t,r-l,b-t};
    }
    private static float clamp(float v,float limit){
        return limit<=0?0:Math.min(limit,Math.max(-limit,v));
    }
}
