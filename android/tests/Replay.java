package cn.microsense.lab;
import java.io.*;
import java.util.*;
public class Replay {
    public static void main(String[] args)throws Exception{
        for(double cut:new double[]{.25,.30,.35,.40,.45,.55}){
            int prev=-2,total=0,neg=0,tp=0,fp=0,fn=0,delay=0,extra=0;
            boolean positive=false,found=false;
            int begin=0;
            WristMotion m=new WristMotion();
            Journal.Detector d=new Journal.Detector();
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream("build/replay08.bin")))){
                while(in.available()>0){
                    int i=in.readInt();boolean label=in.readBoolean();double p=in.readDouble(),distance=in.readDouble();
                    float[] x=new float[900];for(int j=0;j<900;j++)x[j]=in.readFloat();
                    if(i!=prev+1||label!=positive){
                        if(positive&&!found)fn++;
                        positive=label;found=false;begin=i;d.reset();m.reset();
                    }
                    m.update(x,i*3000L,true,true,false,15);total++;if(!label)neg++;
                    boolean hit=p>=cut&&(cut==.25||(distance>=.30&&m.state!=1&&m.state!=0));
                    d.step(i*3000L,hit,null);
                    if(hit&&d.run==(cut==.25?1:2)){
                        if(!label)fp++;
                        else if(found)extra++;
                        else{tp++;found=true;delay+=(i-begin+1)*3;}
                    }
                    prev=i;
                }
            }
            if(positive&&!found)fn++;
            System.out.printf(Locale.ROOT,"cut %.2f windows %d negatives %d detected %d missed %d repeat %d false %d false/hour %.2f meanFirstHitSeconds %.2f%n",cut,total,neg,tp,fn,extra,fp,1200.0*fp/total,delay/(double)tp);
        }
    }
}
