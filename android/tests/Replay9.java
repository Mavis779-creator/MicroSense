package cn.microsense.lab;
import java.io.*;
import java.util.*;
public final class Replay9 {
    static DataInputStream open(String name)throws IOException{
        return new DataInputStream(new BufferedInputStream(new FileInputStream("build/"+name+".bin")));
    }
    static final Map<Integer,double[]> old=new HashMap<>();
    static void test(String fold,int version)throws Exception{
        int previous=-2,group=-1,total=0,targets=0,wp=0,wfp=0,fp=0,tp=0,fn=0,extra=0,delay=0,start=0;
        boolean last=false,found=false;
        WristModel.Sequence seq=new WristModel.Sequence();WristMotion motion=new WristMotion();Journal.Detector detector=new Journal.Detector(version>=9?4:2);
        Map<Integer,Integer> falseAt=new LinkedHashMap<>();
        try(DataInputStream in=open(fold);DataInputStream aux=version==12?open(fold.replace("9","12")):null){
            while(in.available()>0){
                int i=in.readInt(),user=in.readInt();
                boolean label=in.readBoolean();
                double score=in.readDouble(),pair=in.readDouble(),pos=in.readDouble(),neg=in.readDouble(),near=in.readDouble();
                float[] raw=new float[900];for(int j=0;j<900;j++)raw[j]=in.readFloat();
                if(version==8){score=old.get(i)[0];near=old.get(i)[1];}
                if(previous+1!=i||last!=label||user!=group){
                    if(last&&!found)fn++;
                    start=i;found=false;last=label;group=user;motion.reset();detector.reset();seq.reset();
                }
                previous=i;total++;if(label)targets++;
                motion.update(raw,i*3000L,true,true,false,15);
                double evidence=aux==null?0:aux.readDouble();
                boolean hit=near>=.30&&motion.state>1&&(version==12?seq.fused(3000L*i,detector.run,score,pair,pos,neg,evidence):version==10?seq.hit(3000L*i,detector.run,score,pair,pos,neg)
                        :version==9?WristModel.candidate(score,pair,pos,neg):score>=.55);
                if(hit){if(label)wp++;else wfp++;}
                detector.step(i*3000L,hit,null);
                if(hit&&detector.run==2){
                    if(!label){fp++;falseAt.put(i,user);}
                    else if(found)extra++;
                    else{
                        found=true;tp++;delay+=(i-start+1)*3;
                        if(user==16)System.out.printf(Locale.ROOT,"Recovered %d %.4f %.4f %.4f %.4f%n",i,score,pair,pos,neg);
                    }
                }
            }
        }
        if(last&&!found)fn++;
        System.out.printf(Locale.ROOT,"%s v%d windows %d positive %d TP %d FP %d precision %.4f recall %.4f segments %d missed %d false %d extra %d FP/h %.3f delay %.2f%n",
            fold,version,total,targets,wp,wfp,wp/(double)(wp+wfp),wp/(double)targets,tp,fn,fp,extra,fp*1200./total,delay/(double)tp);
        System.out.println(falseAt);
    }
    public static void main(String[] args)throws Exception{
        boolean legacy=new File("build/replay08.bin").exists();
        if(legacy)try(DataInputStream in=open("replay08")){
            while(in.available()>0){
                int i=in.readInt();in.readBoolean();old.put(i,new double[]{in.readDouble(),in.readDouble()});
                if(in.skipBytes(3600)!=3600)throw new EOFException();
            }
        }
        if(legacy)test("fold9",8);test("fold9",0);test("fold9",9);test("loo9",0);test("loo9",9);test("fold9",10);test("loo9",10);
        if(new File("build/check12.bin").exists()){
            test("fold9",12);test("loo9",12);
            Contrast model=new Contrast(new FileInputStream("assets/contrast.bin"));
            try(DataInputStream in=open("check12")){
                int n=0;double max=0;
                while(in.available()>0){
                    double[] delta=new double[112];
                    for(int i=0;i<112;i++)delta[i]=in.readDouble();
                    max=Math.max(max,Math.abs(model.probability(delta)-in.readDouble()));n++;
                }
                if(max>1e-8||n!=3528)throw new AssertionError();
                System.out.println("Contrast parity "+n+" max error="+max);
            }
        }
        WristModel model=new WristModel(new FileInputStream("assets/pair.bin"));
        try(DataInputStream in=open("parity9")){
            double max=0;int n=0;
            while(in.available()>0){
                double[] z=new double[112],ref=new double[112];
                for(int i=0;i<112;i++)z[i]=in.readDouble();
                for(int i=0;i<112;i++)ref[i]=in.readDouble();
                max=Math.max(max,Math.abs(model.pair(z,new double[][]{ref,z,z,z})-in.readDouble()));n++;
            }
            if(max>1e-8||n!=3528)throw new AssertionError();
            System.out.println("Pair parity "+n+" max error="+max);
        }
    }
}
