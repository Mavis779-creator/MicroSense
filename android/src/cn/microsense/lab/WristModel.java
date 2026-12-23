package cn.microsense.lab;

import java.io.*;

/** Multiclass wrist-window research model. A hand-held phone is outside the training domain. */
final class WristModel {
    Contrast contrast;
    Brief brief;
    Temporal temporal;
    final int target;
    final double[] mean,scale,bias;
    final double[][] weights;
    double[][] pairWeights;double[] pairBias;
    private static double[] vector(DataInputStream in,int n) throws IOException {
        double[] a=new double[n];
        for(int i=0;i<n;i++){
            a[i]=in.readDouble();
            if(!Double.isFinite(a[i]))throw new IOException("nonfinite");
        }
        return a;
    }
    WristModel(InputStream stream) throws IOException {
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(stream))){
            int magic=in.readInt();
            boolean paired=magic==0x4d535031;
            if(!paired&&magic!=0x4d535732)throw new IOException("format");
            int classes=paired?11:in.readUnsignedShort();
            target=paired?6:in.readUnsignedShort();
            if(classes!=11||target>=classes)throw new IOException("classes");
            mean=vector(in,112);scale=vector(in,112);
            for(double v:scale)if(v<=0)throw new IOException("scale");
            bias=vector(in,classes);weights=new double[classes][];
            for(int i=0;i<classes;i++)weights[i]=vector(in,112);
            if(paired){
                pairBias=vector(in,classes);pairWeights=new double[classes][];
                for(int i=0;i<classes;i++)pairWeights[i]=vector(in,112);
            }
            if(in.read()!=-1)throw new IOException("size");
        }
    }
    static float[] features(float[] w){
        if(w.length!=900)throw new IllegalArgumentException();
        float[] out=new float[112];
        double[] x=new double[150];
        int[] offsets={1,5,15,35};
        for(int c=0;c<8;c++){
            double sum=0,min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
            for(int t=0;t<150;t++){
                int q=t*6;
                if(c<6)x[t]=w[q+c];
                else{
                    int j=q+(c-6)*3;
                    double a=w[j],b=w[j+1],d=w[j+2];
                    x[t]=Math.sqrt(a*a+b*b+d*d);
                }
                if(!Double.isFinite(x[t]))throw new IllegalArgumentException();
                min=Math.min(min,x[t]);max=Math.max(max,x[t]);sum+=x[t];
            }
            double mean=sum/150,ss=0,deltaMax=0,second=0;
            for(int t=0;t<150;t++){
                double r=x[t]-mean;ss+=r*r;
                if(t>=1)deltaMax=Math.max(deltaMax,Math.abs(x[t]-x[t-1]));
                if(t>=2)second+=Math.abs(x[t]-2*x[t-1]+x[t-2]);
            }
            double sd=Math.sqrt(ss/150);
            out[c]=(float)mean;out[8+c]=(float)sd;out[16+c]=(float)(max-min);
            double step=0;
            for(int i=0;i<offsets.length;i++){
                int k=offsets[i];double d=0;
                for(int t=k;t<150;t++)d+=Math.abs(x[t]-x[t-k]);
                d/=150-k;if(i==0)step=d;
                out[24+i*8+c]=(float)d;out[56+i*8+c]=(float)(d/(sd+1e-5));
            }
            out[88+c]=(float)(Math.max(max-mean,mean-min)/(sd+1e-5));
            out[96+c]=(float)(deltaMax/(step+1e-5));
            out[104+c]=(float)(second/148/(step+1e-5));
        }
        return out;
    }
    double score(float[][] windows){return scoreOf(standardize(windows));}
    double[] standardize(float[][] windows){return standardize(windows,null);}
    double[] standardize(float[][] windows,float[] latest){
        if(windows.length<1||windows.length>4)throw new IllegalArgumentException();
        double[] z=new double[112];
        for(float[] w:windows){
            float[] x=w==windows[0]&&latest!=null?latest:features(w);
            for(int i=0;i<112;i++)z[i]+=x[i];
        }
        for(int i=0;i<112;i++)
            z[i]=Math.max(-5,Math.min(5,(z[i]/windows.length-mean[i])/scale[i]));
        return z;
    }
    double[] singleWindow(float[] raw){
        double[] z=new double[112];
        for(int i=0;i<112;i++)z[i]=Math.max(-5,Math.min(5,(raw[i]-mean[i])/scale[i]));
        return z;
    }
    double scoreOf(double[] z){
        return probability(z,bias,weights);
    }
    double pair(double[] z,double[][] samples){
        if(samples==null||samples[0]==null||pairWeights==null)return -1;
        int n=0;
        for(double[] x:samples)if(x!=null)n++;
        if(n<4)return -1;
        double[] delta=new double[112];
        for(int i=0;i<112;i++)delta[i]=Math.abs(z[i]-samples[0][i]);
        return probability(delta,pairBias,pairWeights);
    }
    static boolean candidate(double adjusted,double similarity,double positive,double negative){
        if(similarity<0)return adjusted>=.55;
        boolean consensus=similarity>=.22&&(adjusted+similarity)*.5>=.35&&positive<=1.25*negative;
        boolean personal=similarity>=.50&&positive<.55&&positive<negative;
        return consensus||personal;
    }
    // Only fully confirmed episodes may bridge a weak window. Never bootstrap from weak hits.
    static final class Sequence {
        boolean instant,extended,reviewed;
        // A single complete 3 s window needs joint agreement, angular separation and a clear personal margin.
        static boolean direct(Brief.Result e,double aux,double adj,double pair,double pos,double neg,double near){
            return !e.veto()&&near>=.30&&e.near>=.32&&e.angle<15&&e.other>8&&e.angle<e.other&&
                e.motion<.16&&e.pos<.70&&e.pos<e.neg&&pos<neg&&aux>=.25&&pair>.18&&(
                    pos<.72&&adj>.10&&pair+aux+e.prob>=.9||
                    e.angle<12&&e.pos<.60&&e.pos<.92*e.neg&&adj+pair+aux+e.prob>=1.5);
        }
        static boolean shortMatch(Brief.Result e,double aux,double adj,double pair,double pos,double neg,double near){
            if(direct(e,aux,adj,pair,pos,neg,near))return true;
            return !e.veto()&&e.amp<.65&&e.amp+.10<e.altAmp&&near>=.32&&e.near>=.33
                &&e.angle<18&&e.angle<e.other&&e.other>8&&e.pos<.8&&e.motion<.16
                &&pair>.04&&aux>=.25&&e.prob+aux>=.82;
        }
        long strongAt;
        boolean fused(long t,int run,double adjusted,double sim,double pos,double neg,double contrast){
            if(run==0)reset();
            if(neg<=0||sim<0)return false;
            boolean consensus=sim>=.22&&adjusted+sim>=.70&&pos<=1.05*neg&&contrast>=.10;
            boolean personal=contrast>=.50&&sim>=.20&&pos<=1.10*neg;
            if(consensus||personal){strongAt=t;return true;}
            return run>=2&&strongAt>0&&t>strongAt&&t-strongAt<=12000&&sim>=.07&&pos<=1.25*neg
                &&(adjusted+sim>=.45||contrast>=.30);
        }
        boolean decide(long t,int run,double adj,double sim,double pos,double neg,double aux,Brief.Result evidence,boolean full){
            if(run==0)reset();
            if(evidence.veto())return false;
            if(evidence.fast(aux)){strongAt=t;return true;}
            if(!full){
                boolean early=evidence.near>=.33&&evidence.angle<28&&evidence.angle<evidence.other+2&&
                    sim>=.15&&pos<1.15*neg&&adj+sim+evidence.prob>=.90&&aux>=.08;
                if(early)strongAt=t;
                return early;
            }
            if(run>=2&&strongAt>0&&t>strongAt&&t-strongAt<=18000&&evidence.angle<18&&
                evidence.near>=.32&&evidence.angle<evidence.other+3&&evidence.prob+aux>=.52)return true;
            if(evidence.allow())return fused(t,run,adj,sim,pos,neg,aux);
            return run>=2&&strongAt>0&&t>strongAt&&t-strongAt<=12000&&evidence.angle<25&&
                sim>=.07&&pos<=1.25*neg&&(adj+sim>=.45||aux>=.30);
        }
        void reset(){strongAt=0;instant=false;}
        boolean hit(long t,int run,double adjusted,double similarity,double positive,double negative){
            if(run==0)reset();
            if(similarity<0){reset();return adjusted>=.55;}
            if(candidate(adjusted,similarity,positive,negative)&&positive<=1.1*negative){
                strongAt=t;return true;
            }
            return run>=2&&strongAt>0&&t>strongAt&&t-strongAt<=9000&&similarity>=.10
                &&adjusted+similarity>=.50&&positive<=1.25*negative;
        }
    }
    boolean track(Sequence s,long t,int run,double adjusted,double[] z,double[][] samples,float[] newest,boolean full){
        return track(s,t,run,adjusted,z,samples,newest,full,true);
    }
    boolean track(Sequence s,long t,int run,double adjusted,double[] z,double[][] samples,float[] newest,boolean full,boolean shortPath){
        s.instant=s.reviewed=false;
        return classify(s,t,run,adjusted,z,samples,newest,full,shortPath,true,null);
    }
    boolean replay14(Sequence s,long t,int run,double adjusted,double[] z,double[][] samples,float[] newest,boolean full){
        s.instant=s.reviewed=false;
        return classify(s,t,run,adjusted,z,samples,newest,full,true,false,null);
    }
    boolean trackFeatures(Sequence s,long t,int run,double adjusted,double[] z,double[][] samples,float[] newest,boolean full,float[] latest){
        s.instant=s.reviewed=false;
        return classify(s,t,run,adjusted,z,samples,newest,full,true,true,latest);
    }
    private boolean classify(Sequence s,long t,int run,double adjusted,double[] z,double[][] samples,float[] newest,boolean full,boolean shortPath,boolean current,float[] latest){
        double similarity=pair(z,samples);
        if(similarity<0){s.reset();return adjusted>=.55;}
        double neg=Double.POSITIVE_INFINITY;
        for(int i=1;i<samples.length;i++)if(samples[i]!=null)neg=Math.min(neg,Personal.distance(z,samples[i]));
        double pos=Personal.distance(z,samples[0]);
        if(contrast==null)return s.hit(t,run,adjusted,similarity,pos,neg);
        if(brief==null)return s.fused(t,run,adjusted,similarity,pos,neg,contrast.evidence(newest));
        Brief.Profile profile=brief.profile;
        if(profile==null)return false;
        float[] raw=latest==null?features(newest):latest;
        double aux=contrast.scoreFeatures(raw);
        Brief.Result evidence=profile.compare(raw);
        if(!current)evidence.personalReject=false;
        double temporalScore=-1;
        if(temporal!=null&&s.extended&&!evidence.veto()&&evidence.angle<28&&run<2){
            temporalScore=temporal.score(newest,profile.temporal);
            s.reviewed=true;

        }
        boolean accepted=s.decide(t,run,adjusted,similarity,pos,neg,aux,evidence,full);
        if(shortPath&&run<2&&!evidence.veto()&&evidence.angle<23&&evidence.pos<.80&&(aux>=.20||temporalScore>=.97&&aux>=.12)){
            double[] single=singleWindow(raw);
            double negative=100,near=100;
            for(int k=1;k<samples.length;k++)if(samples[k]!=null){
                double dist=Personal.distance(single,samples[k]);
                negative=Math.min(negative,dist);
                if(k<=3||k>=7)near=Math.min(near,dist);
            }
            double adj=Personal.adjust(scoreOf(single),single,samples),sim=pair(single,samples),dist=Personal.distance(single,samples[0]);
            boolean legacyGate=evidence.angle<21&&aux>=.20;
            s.instant=current?Sequence.shortMatch(evidence,aux,adj,sim,dist,negative,near)
                :Sequence.direct(evidence,aux,adj,sim,dist,negative,near);
            if(s.extended&&!s.instant)s.instant=Trail.extra(newest,raw,profile,evidence,aux,near);
            if(!s.instant&&temporalScore>=0)
                s.instant=Temporal.promote(evidence,aux,raw[7],near,sim,temporalScore);
            if(!legacyGate)s.instant=false;
            if(temporalScore>=0&&temporal.cross!=null&&(s.instant||temporalScore>=.8)){
                double second=temporal.cross.score(newest,profile.temporal);
                if(Temporal.disagree(evidence,temporalScore,second))s.instant=false;
                else if(!s.instant)s.instant=Temporal.corroborate(evidence,temporalScore,second,aux,near,raw[7]);
            }
            if(temporalScore>=0&&Temporal.reject(evidence,temporalScore))s.instant=false;
            if(s.instant)s.strongAt=t;
        }
        if(s.extended&&accepted&&!s.instant&&run<2&&(!full||evidence.amp>.9||evidence.motion>=.18)&&Trail.inconsistent(newest,profile,evidence))return false;
        return accepted||s.instant;
    }
    boolean candidate(double adjusted,double[] z,double[][] samples){
        double similarity=pair(z,samples);
        if(similarity<0)return adjusted>=.55;
        double neg=Double.POSITIVE_INFINITY;
        for(int i=1;i<samples.length;i++)if(samples[i]!=null)neg=Math.min(neg,Personal.distance(z,samples[i]));
        return candidate(adjusted,similarity,Personal.distance(z,samples[0]),neg);
    }
    double probability(double[] z,double[] bias,double[][] weights){
        double[] logits=bias.clone();
        double peak=Double.NEGATIVE_INFINITY,sum=0;
        for(int c=0;c<logits.length;c++){
            for(int i=0;i<112;i++)logits[c]+=z[i]*weights[c][i];
            peak=Math.max(peak,logits[c]);
        }
        for(double v:logits)sum+=Math.exp(v-peak);
        return Math.exp(logits[target]-peak)/sum;
    }
}
