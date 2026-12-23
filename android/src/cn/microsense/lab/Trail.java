package cn.microsense.lab;

/** Causal wrist posture transitions. No position or contact is inferred from a pose alone. */
final class Trail {
    static final int APPROACH=1, MICRO=2, EXIT=4, OFFSET=8;
    long far,approach,held,last;
    boolean complete;
    int bits;
    double[] selected;
    void reset(){far=approach=held=last=0;bits=0;complete=false;selected=null;}
    static double[] coupling(float[] x){
        double[] m=new double[6],sd=new double[6],c=new double[15];
        for(int i=0;i<900;i+=6)for(int k=0;k<6;k++)m[k]+=x[i+k]/150.;
        for(int i=0;i<900;i+=6){
            int j=0;
            for(int k=0;k<6;k++){
                double a=x[i+k]-m[k];sd[k]+=a*a;
                for(int l=k+1;l<6;l++)c[j++]+=a*(x[i+l]-m[l]);
            }
        }
        for(int i=0;i<6;i++)sd[i]=Math.sqrt(Math.max(.00015,sd[i]));
        int j=0;
        for(int k=0;k<6;k++)for(int l=k+1;l<6;l++)c[j++]/=sd[k]*sd[l];
        return c;
    }
    static double difference(double[] a,double[] b){
        double d=0;for(int j=0;j<15;j++)d+=Math.abs(a[j]-b[j]);return d/15;
    }
    static boolean balanced(float[] raw,float[] f){
        int active=0;
        double[] axis={f[0],f[1],f[2]},part=new double[3];
        for(int i=0;i<900;i+=150){
            part[0]=part[1]=part[2]=0;double spin=0;
            for(int k=i;k<i+150;k+=6){
                double sq=0;
                for(int j=0;j<3;j++){part[j]+=raw[k+j];double v=raw[k+3+j];sq+=v*v;}
                spin+=Math.sqrt(sq);
            }
            if(spin>75)active++;
            if(WristMotion.angle(axis,part)>=14)return false;
        }
        return active>=3;
    }
    static boolean inconsistent(float[] x,Brief.Profile profile,Brief.Result e){
        // Two independent signs of a confuser: abnormal range/posture and unrelated axis dynamics.
        return (e.angle>=14||e.amp>.9||e.motion>=.18)&&difference(coupling(x),profile.cross[0])>.34;
    }
    static boolean extra(float[] raw,float[] f,Brief.Profile profile,Brief.Result e,double aux,double near){
        if(e.veto()||near<.32||e.near<.33||e.angle>=21||e.other<=e.angle+2||
            e.pos>=.8||e.motion>=.16||aux<.2||e.prob+aux<.80||!balanced(raw,f))return false;
        double[] c=coupling(raw);
        double target=difference(c,profile.cross[0]),other=100;
        for(int k=1;k<16;k++)if(profile.counts[k]>0)other=Math.min(other,difference(c,profile.cross[k]));
        return target<.28&&target+.02<other;
    }
    void observe(long t,double angle,double spin){
        if(last!=0&&(t<=last||t-last>1500))reset();
        last=t;
        if(angle>=28){
            if(held!=0&&t-held<=3000&&approach!=0&&spin>5)complete=true;
            far=t;approach=held=0;
        }else if(angle<17){
            if(far!=0&&t-far<=3000&&spin>6){approach=t;far=0;}
            if(approach!=0&&t-approach<=8000&&spin>=3&&spin<65)held=t;
        }
    }
    static float[] shifted(float[] prior,float[] current,int offset){
        float[] w=new float[900];
        int n=offset*300;
        System.arraycopy(prior,n,w,0,900-n);
        System.arraycopy(current,0,w,900-n,n);
        return w;
    }
    // Three 1 s hops are processed together. Only one decision can enter the 3 s accounting clock.
    boolean scan(WristModel m,float[][] w,double[][] refs,long t,boolean search,Journal.Detector d){
        selected=null;complete=false;bits=0;
        Brief.Profile p=m.brief==null||m.contrast==null?null:m.brief.profile;
        if(p==null){reset();return false;}
        boolean near=false;
        for(int s=0;s<3;s++){
            double[] axis=new double[3];double spin=0;
            for(int i=s*300;i<(s+1)*300;i+=6){
                double q=0;
                for(int a=0;a<3;a++){axis[a]+=w[0][i+a];double v=w[0][i+a+3];q+=v*v;}
                spin+=Math.sqrt(q);
            }
            double angle=180;
            for(double[] pose:p.poses)if(pose[3]==0)angle=Math.min(angle,WristMotion.angle(axis,pose));
            observe(t-(2-s)*1000L,angle,spin/50);
            if(angle<21&&spin>100)near=true;
        }
        if(complete)bits=APPROACH|MICRO|EXIT;
        else if(approach!=0&&t-approach<=8000)bits=APPROACH|(held!=0?MICRO:0);
        if(!search||w.length<2||(!near&&!complete))return false;
        for(int offset=1;offset<=2;offset++){
            float[] x=shifted(w[1],w[0],offset),f=WristModel.features(x);
            double power=0;for(int a=0;a<3;a++)power+=f[a]*f[a]+f[a+8]*f[a+8];
            if(power<.36||power>9||!balanced(x,f))continue;
            Brief.Result e=p.compare(f);
            if(e.veto()||e.angle>=21||e.motion>=.16||e.other<=e.angle+2||inconsistent(x,p,e))continue;
            double[] z=m.singleWindow(f);
            double closest=100;
            for(int k=1;k<refs.length;k++)if((k<=3||k>=7)&&refs[k]!=null)closest=Math.min(closest,Personal.distance(z,refs[k]));
            if(closest<.32||d.rejectsShort(z))continue;
            double aux=m.contrast.scoreFeatures(f);
            if(extra(x,f,p,e,aux,closest)||(complete&&e.fast(aux)&&e.prob+aux>=.90&&e.pos<e.neg)){
                if(m.temporal!=null&&Temporal.reject(e,m.temporal.score(x,p.temporal)))continue;
                selected=z;bits|=OFFSET|MICRO;return true;
            }
        }
        return false;
    }
}
