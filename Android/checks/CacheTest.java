package cn.homelens.gallery;
import java.io.*;
import java.nio.file.Files;
import java.util.Arrays;
class CacheTest {
    public static void main(String[] args)throws Exception{
        File dir=Files.createTempDirectory("lens-cache-test").toFile();
        String a="/img/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/s";
        String b=a.replace('a','b'),c=a.replace('a','c');
        byte[] bytes={(byte)255,(byte)216,1,2,3};
        ThumbStore store=new ThumbStore(dir,10);
        store.put(a,bytes);store.put(b,bytes);
        store.put(c,bytes);
        assert store.get(a)==null && Arrays.equals(store.get(c),bytes);
        assert dir.list().length==2;
        ThumbStore next=new ThumbStore(dir,10);
        assert Arrays.equals(next.get(b),bytes);
        assert ThumbStore.key("/img/../s")==null;
        assert ThumbStore.key(a.substring(0,a.length()-1)+"l")==null;
        for(File f:dir.listFiles())Files.delete(f.toPath());
        Files.delete(dir.toPath());
        PhotoTransform p=new PhotoTransform();p.layout(1080,2400,12000,8000);
        assert p.region()==null;
        p.scale(4,540,1200);
        int[] center=p.region();assert center[0]>0&&center[0]+center[2]<10000;
        for(int i=-10;i<=10;i++){
            p.move(i*400,-i*700);
            int[] r=p.region();
            assert r[0]>=0&&r[1]>=0&&r[2]>0&&r[3]>0&&r[0]+r[2]<=10000&&r[1]+r[3]<=10000;
        }
        System.out.println("PASS thumbnail quota, FIFO, restart, key validation and viewport regions");
    }
}
