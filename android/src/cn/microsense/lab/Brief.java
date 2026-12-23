package cn.microsense.lab;
import java.io.*;
import java.util.*;

/** Three seconds of motion compared with the user's calibration windows. */
final class Brief {
    static final int WIDTH=268;
    final double[] mean=new double[112],scale=new double[112];
    final Contrast.Tree[] forest=new Contrast.Tree[96];
    volatile Profile profile;
    Brief(InputStream input)throws IOException{
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(input))){
            if(in.readInt()!=0x5a574231)throw new IOException("brief");
            for(int i=0;i<112;i++)mean[i]=in.readDouble();
            for(int i=0;i<112;i++)scale[i]=in.readDouble();
            if(in.readInt()!=forest.length)throw new IOException("forest");
            for(int i=0;i<forest.length;i++)forest[i]=new Contrast.Tree(in,WIDTH);
            if(in.read()!=-1)throw new IOException("length");
        }
    }
    double predict(double[] x){
        double sum=0;
        for(Contrast.Tree t:forest)sum+=t.probability(x);
        return sum/forest.length;
    }
    double[] encode(float[] raw){
        double[] z=new double[123];
        for(int i=0;i<112;i++)z[i]=Math.min(5,Math.max(-5,(raw[i]-mean[i])/scale[i]));
        for(int i=0;i<8;i++)z[112+i]=Math.log(.001+raw[8+i]);
        for(int i=0;i<3;i++)z[120+i]=raw[i];
        return z;
    }
    final class Profile {
        final double[][] centers=new double[16][120];
        final Temporal.Reference temporal=new Temporal.Reference();
        final double[][] cross=new double[16][15];
        final int[] counts=new int[16];
        final ArrayList<double[]> poses=new ArrayList<>();
        // Retain the last labeled 3 s separately: earlier windows may include approach or rest.
        final ArrayList<double[]> negatives=new ArrayList<>(),targets=new ArrayList<>();
        void add(int k,float[][] windows){
            for(float[] window:windows){
                double[] z=encode(WristModel.features(window));
                if(window==windows[0]){
                    if(k==0)targets.add(z);
                    if(k==7||k==8||k==9||k==10||k==15)negatives.add(z);
                }
                temporal.add(k,window);counts[k]++;
                double[] corr=Trail.coupling(window);
                for(int j=0;j<15;j++)cross[k][j]+=(corr[j]-cross[k][j])/counts[k];
                for(int j=0;j<120;j++)centers[k][j]+=(z[j]-centers[k][j])/counts[k];
                poses.add(new double[]{z[120],z[121],z[122],k});
            }
        }
        Result compare(float[] raw){
            double[] z=encode(raw),features=new double[WIDTH],orient={raw[0],raw[1],raw[2]};
            Result out=new Result();
            for(double[] pose:poses){
                double a=WristMotion.angle(orient,pose);
                if(pose[3]==0)out.angle=Math.min(out.angle,a);
                else out.other=Math.min(out.other,a);
            }
            System.arraycopy(z,0,features,112,112);
            Arrays.fill(features,238,252,Double.POSITIVE_INFINITY);
            features[267]=Double.POSITIVE_INFINITY;
            for(int k=0;k<counts.length;k++){
                if(counts[k]==0)continue;
                double[] c=centers[k];
                double dist=Personal.distance(z,c),amp=0;
                for(int j=0;j<14;j++){
                    double block=0;
                    for(int i=j*8;i<j*8+8;i++){
                        double dx=Math.abs(z[i]-c[i]);
                        if(k==0)features[i]=dx;
                        block+=dx/8;
                    }
                    if(k==0)features[224+j]=block;
                    else features[238+j]=Math.min(features[238+j],block);
                }
                for(int j=0;j<8;j++){
                    double v=Math.abs(z[112+j]-c[112+j]);
                    if(k==0)features[258+j]=v;
                    amp+=v/8;
                }
                if(k==0){out.pos=dist;features[266]=amp;}
                else{
                    out.neg=Math.min(out.neg,dist);
                    if(k==4)out.still=dist;
                    features[267]=Math.min(features[267],amp);
                    if(k<=3||k>=7)out.near=Math.min(out.near,dist);
                    if(k==7||k==8||k==10||k==15)out.confuser=Math.min(out.confuser,dist);
                }
            }
            for(int j=0;j<14;j++)features[238+j]=features[224+j]-features[238+j];
            features[252]=out.pos;features[253]=out.neg;features[254]=out.pos-out.neg;
            features[255]=out.angle;features[256]=out.other;features[257]=out.angle-out.other;
            out.amp=features[266];out.altAmp=features[267];
            if(!negatives.isEmpty()&&!targets.isEmpty()){
                double hit=100,miss=100;
                for(double[] x:targets)hit=Math.min(hit,Personal.distance(z,x));
                for(double[] x:negatives)miss=Math.min(miss,Personal.distance(z,x));
                out.personalReject=miss<.36&&miss<=hit||miss<.70&&miss+.06<hit;
            }
            out.prob=predict(features);
            out.motion=Math.sqrt(raw[8]*raw[8]+raw[9]*raw[9]+raw[10]*raw[10]);
            return out;
        }
    }
    static final class Result {
        double still=100,pos,prob,motion,neg=100,near=100,confuser=100,angle=180,other=180;
        double amp=100,altAmp=100;
        boolean personalReject;
        boolean veto(){return personalReject||confuser<.45||confuser<pos*1.08;}
        boolean fast(double aux){
            return !veto()&&near>=.32&&angle<12&&angle<other&&prob+aux>=.75&&(pos<.65||motion<.05);
        }
        boolean allow(){return !veto()&&near>=.33&&angle<28&&(angle<other+2||prob>=.45);}
    }
}
