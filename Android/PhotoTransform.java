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
        if(!Float.isFinite(factor)||factor<=0)return;
        float next=Math.max(1,Math.min(8,zoom*factor)),k=next/zoom;
        zoom=next;
        move(x*k+(focusX-width/2f)*(1-k),y*k+(focusY-height/2f)*(1-k));
    }
    void move(float dx,float dy){
        x=clamp(dx,(displayWidth*zoom-width)/2);
        y=clamp(dy,(displayHeight*zoom-height)/2);
    }
    private static float clamp(float v,float limit){
        return limit<=0?0:Math.min(limit,Math.max(-limit,v));
    }
}
