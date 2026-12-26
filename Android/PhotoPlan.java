package cn.homelens.gallery;
import java.util.*;

// UI-thread only. Only direct photo children enter this plan, never folders or videos.
final class PhotoPlan {
    final TreeMap<Integer,String> photos=new TreeMap<>(), pending=new TreeMap<>();
    final HashSet<String> ready=new HashSet<>(),failed=new HashSet<>();
    void clear(){photos.clear();pending.clear();ready.clear();failed.clear();}
    void add(int index,String id){photos.put(index,id);pending.put(index,id);}
    void complete(int index,String id,boolean ok){
        if(!id.equals(photos.get(index)))return;
        pending.remove(index);
        if(ok){ready.add(id);failed.remove(id);}
        else if(!ready.contains(id))failed.add(id);
    }
    int choose(int first,int last){return choose(first,last,false);}
    int choose(int first,int last,boolean backwards){
        Integer visible=pending.ceilingKey(first);
        if(visible!=null&&visible<=last)return visible;
        int n=0;
        for(int i:backwards?photos.headMap(first,false).descendingKeySet():photos.tailMap(last,false).keySet()){
            if(++n>20)break;
            if(pending.containsKey(i))return i;
        }
        return pending.isEmpty()?-1:pending.firstKey();
    }
    List<String> nearby(int current){
        List<String> ids=new ArrayList<>(4);
        Integer before=current,after=current;
        for(int n=0;n<2;n++){
            if(after!=null)after=photos.higherKey(after);
            if(before!=null)before=photos.lowerKey(before);
            if(after!=null)ids.add(photos.get(after));
            if(before!=null)ids.add(photos.get(before));
        }
        return ids;
    }
}
