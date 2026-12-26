package cn.homelens.gallery;
import java.util.*;
class PhotoPlanTest {
    public static void main(String[] args){
        PhotoPlan p=new PhotoPlan();
        int pages=0;
        for(int i=0;i<211;i++){
            if(i%60==0)pages++;
            if(i%20!=0)p.add(i,"id"+i); // mixed folders and videos
        }
        assert pages==4 && p.photos.size()==200;
        assert p.choose(1,10)==1;
        assert p.choose(92,101)==92;
        for(int i=92;i<=101;i++)if(p.photos.containsKey(i))p.complete(i,"id"+i,true);
        assert p.choose(92,101)==102;
        assert p.choose(92,101,true)==91;
        for(int i=0;i<20;i++){
            int k=p.choose(92,101);assert k==102+i+(i>=18?1:0):k;
            p.complete(k,"id"+k,true);
        }
        assert p.choose(92,101)==1;
        assert p.nearby(59).equals(Arrays.asList("id61","id58","id62","id57"));
        assert p.nearby(1).equals(Arrays.asList("id2","id3"));
        while(!p.pending.isEmpty()){int k=p.choose(92,101);p.complete(k,p.photos.get(k),true);}
        assert p.ready.size()==200&&p.choose(1,10)==-1;
        p.add(211,"id211");p.clear();p.complete(211,"id211",true);
        assert p.ready.isEmpty()&&p.pending.isEmpty()&&p.nearby(1).isEmpty();
        System.out.println("PASS 200 photos, 4 pages, visible first, next 20, +/-2 across boundary, reset/late completion");
    }
}
