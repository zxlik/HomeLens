package cn.homelens.gallery;

import java.io.*;
import java.util.*;

// Private cache directory. Only server-generated thumbnail IDs are accepted.
final class ThumbStore {
    private final File dir;
    private final long limit;
    private final LinkedHashMap<String,Long> sizes=new LinkedHashMap<>();
    private long used;
    private boolean loaded;
    ThumbStore(File dir,long limit){this.dir=dir;this.limit=limit;}
    private void init(){
        if(loaded)return;
        dir.mkdirs();
        File[] files=dir.listFiles((d,n)->n.matches("[a-f0-9]{32}\\.jpg"));
        if(files==null)return;
        Map<File,Long> dates=new HashMap<>();
        for(File f:files)dates.put(f,f.lastModified());
        Arrays.sort(files,Comparator.comparingLong(dates::get));
        for(File f:files){long n=f.length();sizes.put(f.getName(),n);used+=n;}
        loaded=true;
        trim(0);
    }
    private void trim(int add){
        Iterator<Map.Entry<String,Long>> it=sizes.entrySet().iterator();
        while(used+add>limit&&it.hasNext()){
            Map.Entry<String,Long> e=it.next();
            File f=new File(dir,e.getKey());
            if(!f.exists()||f.delete()){used-=e.getValue();it.remove();}
        }
    }
    static String key(String path){
        if(!path.matches("/img/[0-9a-f]{32}/s"))return null;
        return path.substring(5,37)+".jpg";
    }
    synchronized byte[] get(String path){
        String k=key(path);if(k==null)return null;
        init();Long n=sizes.get(k);
        if(n==null)return null;
        try(DataInputStream in=new DataInputStream(new FileInputStream(new File(dir,k)))){
            if(n<3||n>1048576)throw new IOException();
            byte[] b=new byte[n.intValue()];in.readFully(b);
            if(b[0]!=(byte)255||b[1]!=(byte)216)throw new IOException();
            return b;
        }catch(IOException ex){used-=sizes.remove(k);return null;}
    }
    synchronized void put(String path,byte[] b){
        String k=key(path);
        if(k==null||b==null||b.length<3||b.length>1048576||b[0]!=(byte)255||b[1]!=(byte)216)return;
        init();
        if(!loaded||sizes.containsKey(k)||dir.getUsableSpace()<128L*1024*1024+b.length)return;
        trim(b.length);if(used+b.length>limit)return;
        File tmp=new File(dir,"pending.tmp");
        try{
            try(FileOutputStream out=new FileOutputStream(tmp)){out.write(b);}
            if(tmp.renameTo(new File(dir,k))){sizes.put(k,(long)b.length);used+=b.length;}
        }catch(IOException ignored){}finally{tmp.delete();}
    }
}
