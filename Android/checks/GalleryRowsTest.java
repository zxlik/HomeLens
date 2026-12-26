package cn.homelens.gallery;

class GalleryRowsTest {
    public static void main(String[] args){
        GalleryRows rows=new GalleryRows();
        for(int columns=2;columns<=10;columns++){
            rows.columns=columns;
            for(int folders:new int[]{0,1,59,60,61,260}){
                for(int files:new int[]{0,1,2,13,60,107,300}){
                    int total=folders+files;
                    for(int page=0;page<=total+59;page+=60){
                        int size=Math.min(page,total);
                        rows.fullWidth=Math.min(folders,size);
                        int cursor=0;
                        for(int row=0;row<rows.count(size);row++){
                            assert rows.first(row)==cursor;
                            int last=rows.last(row,size);
                            assert last<size;
                            assert last-cursor+1==(cursor<folders?1:Math.min(columns,size-cursor));
                            while(cursor<=last){assert rows.rowOf(cursor)==row;cursor++;}
                        }
                        assert cursor==size;
                    }
                }
            }
        }
        System.out.println("PASS full-width folders, including 260 folders across five pages, mixed rows and 2-10 columns");
    }
}
