package cn.microsense.lab;
import java.io.*;
import java.util.*;
public class Compare20 extends Replay20 {
    static final int[] keys={0,15,11,4};
    static final Map<Integer,Calibration> refs=new TreeMap<>();
    public static void main(String[] args)throws Exception{
        model=new WristModel(new FileInputStream("assets/pair.bin"));model.contrast=new Contrast(new FileInputStream("assets/contrast.bin"));model.brief=new Brief(new FileInputStream("assets/brief.bin"));
        temporal=new Temporal(new FileInputStream("assets/temporal.bin"));temporal.cross=new Temporal(new FileInputStream("assets/cross19.bin"));
        Map<Integer,Map<Integer,float[][]>> groups=new TreeMap<>();
        try(DataInputStream in=read("stress16")){
            while(in.available()>0){
                int id=in.readInt(),kind=in.readInt(),n=in.readInt();float[][] raw=new float[n][900];
                for(float[] x:raw)for(int j=0;j<900;j++)x[j]=in.readFloat();
                Calibration c=refs.computeIfAbsent(id,k->new Calibration());
                if(kind<4){
                    float[][] w={raw[3],raw[2],raw[1],raw[0]};
                    c.profile.add(keys[kind],w);c.refs[keys[kind]]=model.standardize(w);
                    if(kind==0)c.target=model.contrast.encode(w[0]);
                }
                groups.computeIfAbsent(id,k->new TreeMap<>()).put(kind,raw);
            }
        }
        int[][] total=new int[5][7];double error=0;
        try(DataInputStream score=read("scores19")){
            score.skipBytes(3528*4);
            for(int u:groups.keySet())for(int k:groups.get(u).keySet()){
                float[][] x=groups.get(u).get(k);Calibration c=refs.get(u);
                int[] row=new int[7];int first=k<4?4:0;
                for(int i=first;i<x.length;i++){
                    double p=score.readFloat();if(u<=9)continue;
                    double value=temporal.cross.score(x[i],c.profile.temporal);
                    error=Math.max(error,Math.abs(p-value));
                    row[0]++;if(replay(x,i,1,c,true))row[1]++;
                    if(value>=.97)row[2]++;
                    if(replay(x,i,1,c,false))row[3]++;
                    if((i-first)%2==0&&i+1<x.length){
                        row[4]++;if(replay(x,i,2,c,true))row[5]++;
                        if(replay(x,i,2,c,false))row[6]++;
                    }
                }
                if(u<=9)continue;
                System.out.println("person "+u+" "+k+" "+Arrays.toString(row));
                for(int j=0;j<7;j++)total[k][j]+=row[j];
            }
            if(score.available()!=0||error>.00001)throw new AssertionError(error);
        }
        System.out.println("max delta "+error);
        for(int i=0;i<5;i++)System.out.println("Total "+i+" "+Arrays.toString(total[i]));
        Map<Character,int[]> wisdm=new TreeMap<>();
        try(DataInputStream in=read("wisdm17")){
            while(in.available()>0){
                int u=in.readInt();char k=(char)in.readInt();
                float[][] x=new float[1][900];for(int i=0;i<900;i++)x[0][i]=in.readFloat();
                Calibration c=refs.get(1+u%9);int[] row=wisdm.computeIfAbsent(k,n->new int[4]);
                row[0]++;if(replay(x,0,1,c,true))row[1]++;
                if(temporal.cross.score(x[0],c.profile.temporal)>=.97)row[2]++;
                if(replay(x,0,1,c,false))row[3]++;
            }
        }
        Map<Integer,int[]> smart=new TreeMap<>();
        try(DataInputStream in=read("negative20")){while(in.available()>0){
            int u=in.readInt(),k=in.readInt();float[][] x=new float[1][900];
            for(int i=0;i<900;i++)x[0][i]=in.readFloat();
            int[] row=smart.computeIfAbsent(k,j->new int[3]);row[0]++;
            Calibration c=refs.get(1+u%9); if(replay(x,0,1,c,false))row[1]++;
            for(int person=1;person<=9;person++)if(replay(x,0,1,refs.get(person),false))row[2]++;
        }}
        smart.forEach((k,v)->System.out.println("SmartFallMM "+k+" "+Arrays.toString(v)));
        wisdm.forEach((k,v)->System.out.println("WISDM "+k+" "+Arrays.toString(v)));
    }
}
