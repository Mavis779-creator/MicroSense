package cn.microsense.lab;
import java.util.*;
/** Artificially offset the stream start, never mix subjects. Report separately from real recordings. */
public class Boundary16 extends Stress16 {
    public static void main(String[] args)throws Exception{
        Stress16.main(args);
        int[][] count=new int[2][4];
        for(Map<Integer,float[][]> runs:groups.values()){
            Calibration c=new Calibration();
            for(int j=0;j<4;j++){
                float[][] a=runs.get(j),w={a[3],a[2],a[1],a[0]};
                c.profile.add(labels[j],w);
                c.refs[labels[j]]=model.standardize(w);
                if(j==0)c.target=model.contrast.encode(w[0]);
            }
            float[][] rest=runs.get(3);
            for(int kind=0;kind<2;kind++){
                float[][] a=runs.get(kind);
                for(int i=4;i<a.length;i++){
                    float[] b=rest[4+(i-4)%(rest.length-4)];
                    int offset=1+(i%2);
                    float[][] x={Trail.shifted(b,a[i],offset),Trail.shifted(a[i],b,offset)};
                    count[kind][0]++;
                    if(replay(x,0,2,c,true))count[kind][1]++;
                    noHops=true;
                    if(replay(x,0,2,c,false))count[kind][2]++;
                    noHops=false;
                    if(replay(x,0,2,c,false))count[kind][3]++;
                }
            }
        }
        System.out.println("Constructed nail and face: n, old, current fixed, current sliding "+Arrays.deepToString(count));
    }
}
