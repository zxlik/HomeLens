package cn.homelens.gallery;

/** /browse returns folders before files, even when the boundary falls inside a page. */
final class GalleryRows {
    int fullWidth;
    int columns=1;
    int count(int size){
        return fullWidth+(size-fullWidth+columns-1)/columns;
    }
    int first(int row){
        return row<fullWidth?row:fullWidth+(row-fullWidth)*columns;
    }
    int rowOf(int item){
        return item<fullWidth?item:fullWidth+(item-fullWidth)/columns;
    }
    int last(int row,int size){
        return Math.min(size,first(row+1))-1;
    }
}
