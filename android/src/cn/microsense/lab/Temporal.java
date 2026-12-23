package cn.microsense.lab;
import java.io.*;

/** Two temporal convolutions on 15 non-overlapping 200 ms frames, no platform NN runtime. */
final class Temporal {
    final float[] weights=new float[893];
    private final double[][] frames=new double[15][16],hidden=new double[13][12];
    private final double[] mean=new double[6],axis=new double[3];
    Temporal(InputStream stream)throws IOException {
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(stream))){
            if(in.readInt()!=0x54434e31)throw new IOException("TCN1");
            for(int i=0;i<weights.length;i++){
                weights[i]=in.readFloat();
                if(!Float.isFinite(weights[i]))throw new IOException("TCN weight");
            }
            if(in.read()!=-1)throw new IOException("TCN length");
        }
    }
    static void frame(float[] x,int start,double[] m,double[] a,double[] out){
        for(int k=0;k<6;k++){
            double sum=0,var=0;
            for(int t=start;t<start+60;t+=6)sum+=x[t+k];
            m[k]=sum*.1;
            for(int t=start;t<start+60;t+=6){double d=x[t+k]-m[k];var+=d*d;}
            out[k]=Math.log(Math.sqrt(var*.1)+(k<3?.003:.4));
        }
        double norm=Math.max(1e-6,Math.sqrt(m[0]*m[0]+m[1]*m[1]+m[2]*m[2]));
        for(int i=0;i<3;i++)a[i]=m[i]/norm;
    }
    static final class Reference {
        final double[][] values=new double[16][9];
        final int[] counts=new int[16];
        void add(int k,float[] x){
            double[] m=new double[6],a=new double[3],s=new double[6],ref=values[k];
            for(int i=0;i<900;i+=60){
                frame(x,i,m,a,s);counts[k]++;
                for(int j=0;j<9;j++)ref[j]+=((j<6?s[j]:a[j-6])-ref[j])/counts[k];
            }
        }
    }
    Temporal cross;
    static boolean corroborate(Brief.Result e,double primary,double second,double aux,double near,double spin){
        if(primary>=.97&&second>=.97&&!e.veto()&&e.angle<23&&e.angle+6<e.other&&e.pos<.90*e.neg
            &&e.motion>.006&&e.motion<.09&&near>.38&&spin>3&&aux+e.prob>.48)return true;
        return primary>=.92&&second>=.95&&!e.veto()&&e.angle<19&&e.angle+5<e.other&&e.near>.34
            &&e.pos<.90*e.neg&&e.motion>=.003&&e.motion<.09&&near>.33&&spin>2&&aux+e.prob>.58;
    }
    static boolean disagree(Brief.Result e,double score,double second){
        return second<.4||e.amp>e.altAmp+.12&&e.motion<.035&&e.pos>.6&&score<.96&&second<.94&&e.prob<.45;
    }
    static boolean reject(Brief.Result e,double score){
        boolean ambiguous=score<.96&&e.pos>=.9*e.still&&e.angle+6>e.other;
        return ambiguous||score<.20||(e.altAmp+.30<e.amp&&e.neg<e.pos+.05&&e.other<e.angle+6);
    }
    static boolean eligible(Brief.Result e,double aux,double spin){
        return !e.veto()&&e.near>.32&&e.motion<.15&&e.angle<20&&e.angle+4<e.other&&
            aux>.20&&e.prob>.20&&e.pos<.95*e.neg&&spin>3;
    }
    static boolean promote(Brief.Result e,double aux,double spin,double near,double pair,double score){
        if(near<=.32||e.motion<.003||e.veto())return false;
        // A strong temporal match may recover a short segment with weak whole-window similarity.
        boolean aligned=score>=.985&&e.angle<16&&e.angle+6<e.other&&e.pos<.90*e.neg
            &&e.motion<.09&&e.near>.34&&e.prob+aux>.70&&spin>2;
        return aligned||eligible(e,aux,spin)&&pair>.05&&score>=.97;
    }
    synchronized double score(float[] x,Reference refs){
        if(refs.counts[0]==0)return 0;
        for(int i=0;i<15;i++){
            double[] frame=frames[i];
            frame(x,i*60,mean,axis,frame);
            frame[13]=frame[15]=4;
            for(int k=0;k<16;k++)if(refs.counts[k]>0){
                double[] ref=refs.values[k];double delta=0,dot=0,length=0;
                for(int a=0;a<6;a++){
                    double z=Math.abs(frame[a]-ref[a]);
                    if(k==0)frame[a+6]=z;
                    delta+=z/6;
                }
                for(int a=0;a<3;a++){dot+=axis[a]*ref[a+6];length+=ref[a+6]*ref[a+6];}
                double angle=3*Math.sqrt(Math.max(0,2-2*dot/Math.max(1e-6,Math.sqrt(length))));
                if(k==0){frame[12]=delta;frame[14]=angle;}
                else{frame[13]=Math.min(frame[13],delta);frame[15]=Math.min(frame[15],angle);}
            }
            for(int a=0;a<16;a++)frame[a]=Math.max(-4,Math.min(4,frame[a]+(a<3?4:a<6?-2:0)));
        }
        for(int i=0;i<13;i++)for(int k=0;k<12;k++){
            int index=k*48;double h=weights[576+k];
            for(int j=0;j<16;j++)for(int t=0;t<3;t++)h+=frames[i+t][j]*weights[index++];
            hidden[i][k]=Math.max(0,h);
        }
        double sum=weights[892];
        for(int k=0;k<8;k++){
            double pool=0;
            for(int i=0;i<9;i++){
                int index=588+k*36;double h=weights[876+k];
                for(int j=0;j<12;j++)for(int t=0;t<3;t++)h+=hidden[i+t*2][j]*weights[index++];
                pool+=Math.max(0,h);
            }
            sum+=weights[884+k]*pool/9;
        }
        return 1/(1+Math.exp(-sum));
    }
}
