package cn.homelens.gallery;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** The header illustration adapts to both the sign-in card and the compact library banner. */
final class LakeView extends View {
    private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    LakeView(Context context){super(context);}
    void ridge(Canvas c,int color,float... points){
        path.reset();
        path.moveTo(0,180);
        for(int i=0;i<points.length;i+=2)path.lineTo(points[i],points[i+1]);
        path.lineTo(400,180);path.close();
        brush.setColor(color);c.drawPath(path,brush);
    }
    @Override protected void onDraw(Canvas c){
        float x=getWidth()/400f,y=getHeight()/180f;
        c.scale(x,y);
        brush.setShader(new LinearGradient(0,0,0,170,new int[]{0xff17314b,0xff43878a,0xffffcf94},null,Shader.TileMode.CLAMP));
        c.drawRect(0,0,400,180,brush);
        brush.setShader(null);brush.setColor(0xffffe2aa);
        c.drawOval(310-23*y/x,34,310+23*y/x,80,brush);
        for(int i=0;i<26;i++)c.drawCircle(165+i*71%231,7+i*i*13%48,i%4==0?1:.55f,brush);
        ridge(c,0xff3b747e,0,70,160,90,210,63,230,73,268,49,316,89,353,69,400,90);
        ridge(c,0xff275563,0,85,165,60,193,81,235,91,270,75,299,95,365,58,400,65);
        ridge(c,0xff183d48,0,62,150,86,195,72,253,105,301,110,350,93,400,76);
        brush.setShader(new LinearGradient(0,108,0,180,0xff6ab7ac,0xff1d4a56,Shader.TileMode.CLAMP));
        c.drawRect(0,108,400,180,brush);brush.setShader(null);
        brush.setColor(0x99ffdfa4);
        for(int i=0;i<13;i++){
            float mid=308+i*23%11-5,half=(16-i)*.85f;
            c.drawRect(mid-half,110+i*3,mid+half,111+i*3,brush);
        }
        ridge(c,0xff102c39,0,56,132,77,220,121,282,140,351,162,400,145);
        ridge(c,0xff0e2330,0,110,220,157,322,148,385,106,400,100);
        brush.setShader(new LinearGradient(0,0,340,40,new int[]{0xff10222e,0xe617303c,0x00152736},new float[]{0,.42f,1},Shader.TileMode.CLAMP));
        c.drawRect(0,0,400,180,brush);brush.setShader(null);
    }
}
