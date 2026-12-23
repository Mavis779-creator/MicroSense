package cn.microsense.lab;
import java.util.ArrayDeque;
/** Recent verified, resampled wrist frames. No camera images are received. */
final class ClipCache {
    static final long TTL=180000L;
    static final class Block{
        final long end;final float[] data;
        Block(long t,float[] x){end=t;data=x;}
    }
    final ArrayDeque<Block> blocks=new ArrayDeque<>();
    void clear(){blocks.clear();}
    void add(long end,float[] x){
        if(x==null||x.length!=900){clear();return;}
        if(!blocks.isEmpty()){
            long gap=end-blocks.getLast().end;
            if(gap<2900||gap>3100)clear();
        }
        blocks.add(new Block(end,x));
        while(blocks.size()>66)blocks.removeFirst();
    }
    float[][] ending(long end){
        if(blocks.size()<4||blocks.getLast().end<end)return null;
        Block[] arr=blocks.toArray(new Block[0]);int i=0;
        while(i<arr.length&&arr[i].end<end)i++;
        if(i==arr.length)return null;
        int skip=(int)Math.round((arr[i].end-end)/20.);
        if(skip<0||skip>155||i*150+150-skip<600)return null;
        float[][] w=new float[4][900];
        for(int a=0;a<4;a++){
            int first=(i-a)*150-skip;
            for(int b=0;b<150;b++){
                int at=first+b;
                Block src=arr[at/150];
                if(Math.abs(src.end-(149-at%150)*20L-(end-a*3000L-(149-b)*20L))>180)return null;
                System.arraycopy(src.data,(at%150)*6,w[a],b*6,6);
            }
        }
        return w;
    }
}
