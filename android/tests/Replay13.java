package cn.microsense.lab;
import java.io.*;
import java.util.*;

public class Replay13 {
    static WristModel model;
    static class Calibration {
        double[][] refs=new double[16][];
        Brief.Profile profile=model.brief.new Profile();
        double[] target;
        Calibration(DataInputStream in)throws Exception{
            for(int k=0;k<7;k++){
                float[][] w=new float[4][900];
                for(int i=3;i>=0;i--)for(int j=0;j<900;j++)w[i][j]=in.readFloat();
                refs[k]=model.standardize(w);profile.add(k,w);
                if(k==0)target=model.contrast.encode(w[0]);
            }
        }
        void use(){model.brief.profile=profile;model.contrast.target=target;}
    }
    static Map<Integer,Calibration> templates=new TreeMap<>();
    static DataInputStream read(String name)throws Exception{return new DataInputStream(new BufferedInputStream(new FileInputStream("build/"+name+".bin")));}
    static void grouped(String tag,int clip,boolean previous)throws Exception{
        boolean warm=clip<0;clip=Math.abs(clip);
        int last=-2,user=-1,n=0,pos=0,tp=0,fp=0,extras=0,windows=0,total=0,good=0,bad=0;
        boolean lastY=false,confirmed=false;
        int j=0;
        ArrayList<Integer> delay=new ArrayList<>(),falseAt=new ArrayList<>();
        Journal.Detector det=new Journal.Detector(previous?4:6);WristMotion motion=new WristMotion();
        WristModel.Sequence seq=new WristModel.Sequence();
        double error=0;
        try(DataInputStream in=read(tag+"9");DataInputStream aux=read(tag+"12");DataInputStream b=read(tag+"13");
            DataInputStream cold=read(tag+"clips");DataInputStream parity=read("brief_check")){
            while(in.available()>0){
                int id=in.readInt(),u=in.readInt();boolean label=in.readBoolean();
                double[] val=new double[5];for(int k=0;k<5;k++)val[k]=in.readDouble();
                float[] raw=new float[900];for(int i=0;i<900;i++)raw[i]=in.readFloat();
                boolean boundary=last+1!=id||user!=u||label!=lastY||j==clip;
                if(boundary){
                    if(clip==0||j==clip){if(j>0){n++;if(lastY)pos++;}}
                    j=0;det.reset();motion.reset();seq.reset();confirmed=false;
                }
                last=id;user=u;lastY=label;
                for(int k=0;k<3;k++)for(int l=0;l<5;l++){double v=cold.readDouble();if(!warm&&clip>0&&j==k)val[l]=v;}
                j++;total++;if(label)windows++;
                float[] f=WristModel.features(raw);
                Brief.Result e=templates.get(u).profile.compare(f);
                double[] feat=new double[Brief.WIDTH];for(int k=0;k<feat.length;k++)feat[k]=parity.readDouble();
                double prob=parity.readDouble();
                error=Math.max(error,Math.max(Math.abs(prob-model.brief.predict(feat)),Math.abs(prob-e.prob)));
                e.prob=b.readDouble();e.pos=b.readDouble();e.neg=b.readDouble();e.near=b.readDouble();
                long t=3000L*(id+1);motion.update(raw,t,true,true,false,15);
                double score=aux.readDouble();
                boolean hit=val[4]>=.30&&motion.state>1&&(previous?seq.fused(t,det.run,val[0],val[1],val[2],val[3],score):
                    seq.decide(t,det.run,val[0],val[1],val[2],val[3],score,e,clip==0||warm));
                if(hit){if(label)good++;else bad++;}
                det.step(t,hit,null);
                if(clip>0){
                    if(hit&&det.run==2)confirmed=true;
                    if(j==clip&&confirmed){if(label)tp++;else fp++;}
                }else if(hit&&det.run==2){
                    if(!label){fp++;falseAt.add(id);}
                    else if(confirmed)extras++;
                    else{tp++;delay.add(j*3);}
                    confirmed=true;
                }
            }
        }
        if(clip==0||j==clip){n++;if(lastY)pos++;}
        System.out.printf(Locale.ROOT,"%s v%d clip=%d blocks=%d targets=%d tp=%d fp=%d extra=%d windows=%d/%d wrong=%d precision=%.4f recall=%.4f parity=%.3g%n",tag,previous?12:13,warm?-clip:clip,n,pos,tp,fp,extras,good,windows,bad,good/(double)(good+bad),good/(double)windows,error);
        if(clip==0)System.out.println(delay+" falseAt="+falseAt);
        if(total!=3528||error>1e-6)throw new AssertionError();
    }
    static void drink(boolean radians,boolean previous)throws Exception{
        int events=0,pairs=0,hits=0,any=0,early=0;
        try(DataInputStream in=read("drink13")){
            while(in.available()>0){
                in.readInt();int duration=in.readInt(),n=in.readInt();float[][] data=new float[n][900];
                for(float[] row:data)for(int k=0;k<900;k++)row[k]=(float)(in.readFloat()*(radians&&k%6>=3?180/Math.PI:1));
                boolean found=false;events++;
                for(Calibration cal:templates.values()){
                    pairs++;cal.use();
                    Journal.Detector det=new Journal.Detector(previous?4:6);
                    WristMotion motion=new WristMotion();
                    WristModel.Sequence seq=new WristModel.Sequence();
                    boolean alarm=false,maybe=false;
                    for(int i=3;i<n;i++){
                        float[][] w={data[i],data[i-1],data[i-2],data[i-3]};
                        double[] z=model.standardize(w);long t=3000L*(i+1);
                        motion.update(data[i],t,true,true,false,15);
                        double score=Personal.adjust(model.scoreOf(z),z,cal.refs);
                        double neg=100,near=100;
                        for(int k=1;k<7;k++){double v=Personal.distance(z,cal.refs[k]);neg=Math.min(neg,v);if(k<=3)near=Math.min(near,v);}
                        boolean hit=motion.state>1&&near>=.30&&(previous?seq.fused(t,det.run,score,model.pair(z,cal.refs),Personal.distance(z,cal.refs[0]),neg,model.contrast.evidence(data[i])):
                            model.track(seq,t,det.run,score,z,cal.refs,data[i],true,false));
                        det.step(t,hit,null);
                        if(i>=4&&hit){maybe=true;if(det.run>=2)alarm=true;}
                    }
                    if(alarm){hits++;found=true;}if(maybe)early++;
                }
                if(found)any++;
            }
        }
        System.out.println("Drink old="+previous+" rad="+radians+" episodes="+events+" any="+any+" profiles x episodes="+pairs+" hits="+hits+" single="+early);
    }
    public static void main(String[] args)throws Exception{
        model=new WristModel(new FileInputStream("assets/pair.bin"));model.contrast=new Contrast(new FileInputStream("assets/contrast.bin"));model.brief=new Brief(new FileInputStream("assets/brief.bin"));
        try(DataInputStream in=read("brief_refs")){while(in.available()>0)templates.put(in.readInt(),new Calibration(in));}
        for(String tag:new String[]{"fold","loo"}){
            grouped(tag,0,true);grouped(tag,0,false);grouped(tag,2,false);grouped(tag,3,false);
            for(int span:new int[]{-2,-3}){grouped(tag,span,true);grouped(tag,span,false);}
        }
        if(new File("build/drink13.bin").exists())for(boolean rad:new boolean[]{true,false})for(boolean old:new boolean[]{true,false})drink(rad,old);
    }
}
