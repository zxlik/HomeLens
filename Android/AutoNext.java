package cn.homelens.gallery;
final class AutoNext {
    boolean pending;
    void end(){pending=true;}
    void cancel(){pending=false;}
    int take(boolean foreground,boolean loaded,int index,int count){
        if(!pending||!foreground||!loaded)return -1;
        pending=false;
        return index>=0&&index+1<count?index+1:-1;
    }
}
