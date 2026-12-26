package cn.homelens.gallery;

final class VideoFrame {
    // LibVLC orientations 4–7 exchange the horizontal and vertical axes.
    static boolean landscape(int width,int height,int sarNum,int sarDen,int orientation){
        double aspect=(double)width/height;
        if(sarNum>0&&sarDen>0)aspect*=((double)sarNum/sarDen);
        if(orientation>=4&&orientation<=7)aspect=1/aspect;
        return aspect>1;
    }
}
