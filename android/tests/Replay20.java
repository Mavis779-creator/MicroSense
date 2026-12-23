package cn.microsense.lab;
import java.io.*;
import java.util.*;

public class Replay20 {
    static WristModel model;
    static Temporal temporal;
    static DataInputStream neural;
    static boolean noHops;
    static class Calibration {
        double[][] refs=new double[16][];
        Brief.Profile profile=model.brief.new Profile();
        double[] target;
        Calibration(){}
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
        Journal.Detector det=new Journal.Detector(9);WristMotion motion=new WristMotion();
        WristModel.Sequence seq=new WristModel.Sequence();
        double error=0;
        neural=read("scores17");DataInputStream second=read("scores19");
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
                double[] three=new double[5];
                for(int k=0;k<3;k++)for(int l=0;l<5;l++){double v=cold.readDouble();if(k==0)three[l]=v;if(!warm&&clip>0&&j==k)val[l]=v;}
                j++;total++;if(label)windows++;
                float[] f=WristModel.features(raw);
                Brief.Result e=templates.get(u).profile.compare(f);
                double[] feat=new double[Brief.WIDTH];for(int k=0;k<feat.length;k++)feat[k]=parity.readDouble();
                double prob=parity.readDouble();
                error=Math.max(error,Math.max(Math.abs(prob-model.brief.predict(feat)),Math.abs(prob-e.prob)));
                e.prob=b.readDouble();e.pos=b.readDouble();e.neg=b.readDouble();e.near=b.readDouble();
                long t=3000L*(id+1);motion.update(raw,t,true,true,false,15);
                double score=aux.readDouble();
                boolean valid=val[4]>=.30&&motion.state>1;
                boolean hit=valid&&seq.decide(t,det.run,val[0],val[1],val[2],val[3],score,e,clip==0||warm);
                boolean instant=valid&&det.run<2&&(WristModel.Sequence.shortMatch(e,score,three[0],three[1],three[2],three[3],three[4])||Trail.extra(raw,f,templates.get(u).profile,e,score,three[4]));
                if(hit&&!instant&&det.run<2&&(clip!=0&&!warm||e.amp>.9||e.motion>=.18)&&Trail.inconsistent(raw,templates.get(u).profile,e))hit=false;
                double score17=neural.readFloat(),score19=second.readFloat();
                if(!previous&&valid&&det.run<2&&e.angle<28){
                    if(Temporal.reject(e,score17)||Temporal.disagree(e,score17,score19))instant=false;
                    else if(e.pos<.80&&e.angle<23&&(score>=.20||score17>=.97&&score>=.12)&&(e.angle<21&&score>=.20&&Temporal.promote(e,score,f[7],three[4],three[1],score17)||Temporal.corroborate(e,score17,score19,score,three[4],f[7])))instant=true;
                }
                if(instant){seq.strongAt=t;hit=true;}
                if(hit){if(label)good++;else bad++;}
                det.step(t,hit,null,instant);
                if(clip>0){
                    if(det.newEvent)confirmed=true;
                    if(j==clip&&confirmed){if(label)tp++;else fp++;}
                }else if(det.newEvent){
                    if(!label){fp++;falseAt.add(id);}
                    else if(confirmed)extras++;
                    else{tp++;delay.add(j*3);}
                    confirmed=true;
                }
            }
        }
        neural.close();second.close();
        if(clip==0||j==clip){n++;if(lastY)pos++;}
        System.out.printf(Locale.ROOT,"%s v%d clip=%d blocks=%d targets=%d tp=%d fp=%d extra=%d windows=%d/%d wrong=%d precision=%.4f recall=%.4f parity=%.3g%n",tag,previous?16:20,warm?-clip:clip,n,pos,tp,fp,extras,good,windows,bad,good/(double)(good+bad),good/(double)windows,error);
        if(clip==0)System.out.println(delay+" falseAt="+falseAt);
        if(total!=3528||error>1e-6)throw new AssertionError();
    }
    static void drink(boolean radians,boolean previous)throws Exception{
        model.temporal=previous?null:temporal;
        int events=0,pairs=0,hits=0,any=0,early=0;
        try(DataInputStream in=read("drink13")){
            while(in.available()>0){
                in.readInt();int duration=in.readInt(),n=in.readInt();float[][] data=new float[n][900];
                for(float[] row:data)for(int k=0;k<900;k++)row[k]=(float)(in.readFloat()*(radians&&k%6>=3?180/Math.PI:1));
                boolean found=false;events++;
                for(Calibration cal:templates.values()){
                    pairs++;cal.use();
                    Journal.Detector det=new Journal.Detector(9);
                    WristMotion motion=new WristMotion();
                    WristModel.Sequence seq=new WristModel.Sequence();seq.extended=true;Trail trail=new Trail();
                    boolean alarm=false,maybe=false;
                    for(int i=3;i<n;i++){
                        float[][] w={data[i],data[i-1],data[i-2],data[i-3]};
                        double[] z=model.standardize(w);long t=3000L*(i+1);
                        motion.update(data[i],t,true,true,false,15);
                        double score=Personal.adjust(model.scoreOf(z),z,cal.refs);
                        double neg=100,near=100;
                        for(int k=1;k<7;k++){double v=Personal.distance(z,cal.refs[k]);neg=Math.min(neg,v);if(k<=3)near=Math.min(near,v);}
                        boolean hit=motion.state>1&&near>=.30&&(previous?model.track(seq,t,det.run,score,z,cal.refs,data[i],true):model.track(seq,t,det.run,score,z,cal.refs,data[i],true));
                        if(trail.scan(model,w,cal.refs,t,!hit&&det.run==0,det)){hit=true;seq.instant=true;}
                        det.step(t,hit,null,hit&&seq.instant);
                        if(i>=4&&hit){maybe=true;if(det.confirmed)alarm=true;}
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
        temporal=new Temporal(new FileInputStream("assets/temporal.bin"));temporal.cross=new Temporal(new FileInputStream("assets/cross19.bin"));
        for(String tag:new String[]{"fold"}){
            for(int span:new int[]{0,1}){grouped(tag,span,true);grouped(tag,span,false);}
            for(int span:new int[]{}){grouped(tag,span,true);grouped(tag,span,false);}
        }
        if(new File("build/hold15.bin").exists())holdout();
        if(new File("build/ext14.bin").exists())external();
        if(new File("build/drink13.bin").exists())for(boolean rad:new boolean[]{true,false})for(boolean old:new boolean[]{true,false})drink(rad,old);
    }

    static boolean replay(float[][] raw,int from,int span,Calibration cal,boolean old){
        return replay(raw,from,span,cal,old,null);
    }
    static boolean replay(float[][] raw,int from,int span,Calibration cal,boolean old,List<double[][]> corrections){
        cal.use();model.temporal=old?null:temporal;
        Journal.Detector d=new Journal.Detector(9);
        WristMotion motion=new WristMotion();
        WristModel.Sequence seq=new WristModel.Sequence();
        seq.extended=true;Trail trail=new Trail();
        for(int i=0;i<span;i++){
            float[][] w=new float[Math.min(4,i+1)][];
            for(int k=0;k<w.length;k++)w[k]=raw[from+i-k];
            float[] cached=WristModel.features(w[0]);
            double[] z=model.standardize(w,cached);
            if(!Arrays.equals(z,model.standardize(w)))throw new AssertionError("feature mismatch");
            double score=Personal.adjust(model.scoreOf(z),z,cal.refs);
            long t=(i+1)*3000L;
            motion.update(w[0],t,true,true,false,15);
            double near=100;
            for(int k=1;k<cal.refs.length;k++)if((k<=3||k>=7)&&cal.refs[k]!=null)near=Math.min(near,Personal.distance(z,cal.refs[k]));
            boolean hit=motion.state>1&&near>=.30&&(old?model.track(seq,t,d.run,score,z,cal.refs,w[0],w.length==4):model.trackFeatures(seq,t,d.run,score,z,cal.refs,w[0],w.length==4,cached));
            boolean offset=!noHops&&trail.scan(model,w,cal.refs,t,!hit&&d.run==0,d);
            if(offset){hit=true;seq.instant=true;seq.strongAt=t;z=trail.selected;}
            double[] single=offset?z:model.singleWindow(WristModel.features(w[0]));
            if(corrections!=null)for(double[][] pair:corrections)
                if(Personal.distance(pair[0],z)<.40||Personal.distance(pair[1],single)<.40)hit=false;
            d.step(t,hit,z,hit&&seq.instant);
            if(hit&&d.run==1)d.shortExample=single;
            if(d.newEvent){
                if(corrections!=null)corrections.add(new double[][]{d.exemplar,d.shortExample});
                return true;
            }
        }
        return false;
    }
    static void holdout()throws Exception{
        Map<Integer,int[]> counts=new TreeMap<>();
        try(DataInputStream in=read("hold15")){
            while(in.available()>0){
                int[] row=counts.computeIfAbsent(in.readInt(),u->new int[5]);
                float[][] raw=new float[1][900];
                for(int i=0;i<900;i++)raw[0][i]=in.readFloat();
                row[0]++;
                boolean old=false,now=false;
                for(Calibration c:templates.values()){
                    if(replay(raw,0,1,c,true)){old=true;row[3]++;}
                    if(replay(raw,0,1,c,false)){now=true;row[4]++;}
                }
                if(old)row[1]++;if(now)row[2]++;
            }
        }
        counts.forEach((k,v)->System.out.println("Hold "+k+" "+Arrays.toString(v)));
    }
    static void external()throws Exception{
        Map<Integer,Calibration> users=new TreeMap<>();
        Map<Integer,List<float[]>> positives=new TreeMap<>();
        int[][] totals=new int[5][4];
        List<float[][]> face=new ArrayList<>();
        try(DataInputStream in=read("ext14")){
            while(in.available()>0){
                int user=in.readInt(),tag=in.readInt(),n=in.readInt();
                float[][] raw=new float[n][900];
                for(float[] x:raw)for(int j=0;j<900;j++)x[j]=in.readFloat();
                if(tag==0){
                    Calibration c=new Calibration();
                    for(int i=0;i<4;i++){
                        float[][] w=new float[4][];
                        for(int k=0;k<4;k++)w[k]=raw[i*4+3-k];
                        c.refs[i]=model.standardize(w);c.profile.add(i,w);
                        if(i==0)c.target=model.contrast.encode(w[0]);
                    }
                    users.put(user,c);
                }else if(tag==1)positives.computeIfAbsent(user,k->new ArrayList<>()).add(raw[0]);
                else{
                    totals[tag][0]++;
                    for(Calibration cal:templates.values()){
                        totals[tag][1]++;
                        if(replay(raw,0,n,cal,true))totals[tag][2]++;
                        if(replay(raw,0,n,cal,false))totals[tag][3]++;
                    }
                    if(tag==2&&users.containsKey(user)){
                        if(user==3)face.add(raw);
                        totals[4][0]++;
                        if(replay(raw,0,n,users.get(user),true))totals[4][2]++;
                        if(replay(raw,0,n,users.get(user),false))totals[4][3]++;
                    }
                }
            }
        }
        for(int key:positives.keySet()){
            float[][] data=positives.get(key).toArray(new float[0][]);
            for(int len:new int[]{1,2}){
                int old=0,now=0,count=0;
                for(int i=0;i+len<=data.length;i+=len){
                    count++;if(replay(data,i,len,users.get(key),true))old++;
                    if(replay(data,i,len,users.get(key),false))now++;
                }
                System.out.println("Samsung "+key+" clip "+len+" count "+count+" old "+old+" now "+now);
            }
        }
        // First complete 12 s face control. Compare only subsequent bouts.
        Calibration c=users.get(3);
        if(c!=null){
            List<double[][]> corrections=new ArrayList<>();
            for(float[][] episode:face)replay(episode,0,episode.length,c,false,corrections);
            int ok=0;
            for(float[] x:positives.get(3))if(replay(new float[][]{x},0,1,c,false,new ArrayList<>(corrections)))ok++;
            System.out.println("Immediate negative feedback face errors="+corrections.size()+" target3="+ok);
        }
        for(int i=0;c!=null&&i<face.size();i++){
            float[][] first=face.get(i);
            if(first.length<4)continue;
            int before=0,after=0;
            for(int k=i+1;k<face.size();k++)if(replay(face.get(k),0,face.get(k).length,c,false))before++;
            float[][] w={first[3],first[2],first[1],first[0]};
            c.refs[15]=model.standardize(w);c.profile.add(15,w);
            for(int k=i+1;k<face.size();k++)if(replay(face.get(k),0,face.get(k).length,c,false))after++;
            int kept=0;
            for(float[] x:positives.get(3))if(replay(new float[][]{x},0,1,c,false))kept++;
            System.out.println("Face control n="+(face.size()-i-1)+" fp="+before+" -> "+after+" target3="+kept);
            break;
        }
        for(int k=2;k<5;k++)System.out.println("external "+k+" "+Arrays.toString(totals[k]));
    }
}
