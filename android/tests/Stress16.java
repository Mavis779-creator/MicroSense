package cn.microsense.lab;
import java.io.*;
import java.util.*;
public class Stress16 extends Replay16 {
    // First four blocks per reference label reserved. No evaluation signal is fed back.
    static final int[] labels={0,15,11,4};
    public static void main(String[] args)throws Exception{
        model=new WristModel(new FileInputStream("assets/pair.bin"));
        model.contrast=new Contrast(new FileInputStream("assets/contrast.bin"));
        model.brief=new Brief(new FileInputStream("assets/brief.bin"));
        Map<Integer,Calibration> people=new TreeMap<>();
        int[][] totals=new int[5][11];
        try(DataInputStream in=read("stress16")){
            while(in.available()>0){
                int id=in.readInt(),kind=in.readInt(),n=in.readInt();
                float[][] raw=new float[n][900];
                for(float[] x:raw)for(int j=0;j<900;j++)x[j]=in.readFloat();
                Calibration c=people.computeIfAbsent(id,k->new Calibration());
                if(kind<4){
                    float[][] w={raw[3],raw[2],raw[1],raw[0]};
                    c.profile.add(labels[kind],w);
                    c.refs[labels[kind]]=model.standardize(w);
                    if(kind==0)c.target=model.contrast.encode(w[0]);
                }
                groups.computeIfAbsent(id,k->new TreeMap<>()).put(kind,raw);
            }
        }
        for(int id:people.keySet())for(Map.Entry<Integer,float[][]> row:groups.get(id).entrySet()){
            Calibration c=people.get(id);int kind=row.getKey(),n=row.getValue().length;
            float[][] raw=row.getValue();int first=kind<4?4:0;
            int[] record=new int[11];record[0]=n-first;
            for(int version=0;version<2;version++){
                boolean old=version==0;
                for(int i=first;i<n;i++){
                    if(replay(raw,i,1,c,old))record[1+version]++;
                    if((i-first)%2==0&&i+1<n&&replay(raw,i,2,c,old))record[4+version]++;
                }
                if(replay(raw,first,n-first,c,old))record[7+version]++;
                // Replay every non-overlapping 6 s pair again with hop search disabled.
                noHops=true;
                for(int i=first;i+1<n;i+=2)if(replay(raw,i,2,c,old))record[9+version]++;
                noHops=false;
            }
            record[3]=(n-first)/2;record[6]=1;
            System.out.println(id+" "+kind+" "+Arrays.toString(record));
            for(int i=0;i<11;i++)totals[kind][i]+=record[i];
        }
        for(int k=0;k<5;k++)System.out.println("Total "+k+" "+Arrays.toString(totals[k]));
    }
    static final Map<Integer,Map<Integer,float[][]>> groups=new TreeMap<>();
}
