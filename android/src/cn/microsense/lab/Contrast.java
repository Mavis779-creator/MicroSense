package cn.microsense.lab;
import java.io.*;

/** Binary classifiers on absolute, within-user deviations from the calibrated reference. */
final class Contrast {
    static final class Tree {
        final short[] feature,left,right;
        final double[] value;
        Tree(DataInputStream in)throws IOException{this(in,112);}
        Tree(DataInputStream in,int width)throws IOException{
            int n=in.readInt();
            if(n<1||n>8191)throw new IOException("nodes");
            feature=new short[n];left=new short[n];right=new short[n];value=new double[n];
            for(int i=0;i<n;i++){
                feature[i]=in.readShort();left[i]=in.readShort();right[i]=in.readShort();value[i]=in.readDouble();
                if(!Double.isFinite(value[i])||(left[i]==-1?(value[i]<0||value[i]>1):
                    (feature[i]<0||feature[i]>=width||left[i]<=i||right[i]<=i||left[i]>=n||right[i]>=n)))throw new IOException("node");
            }
        }
        double probability(double[] delta){
            int i=0;
            while(left[i]!=-1)i=(float)delta[feature[i]]<=value[i]?left[i]:right[i];
            return value[i];
        }
    }
    final Tree[] trees;
    final double[] weights=new double[112];
    final double intercept;
    final double[] mean=new double[112],scale=new double[112];
    volatile double[] target;
    double[] encode(float[] window){return fromFeatures(WristModel.features(window));}
    double[] fromFeatures(float[] x){
        double[] z=new double[112];
        for(int i=0;i<112;i++)z[i]=Math.max(-5,Math.min(5,(x[i]-mean[i])/scale[i]));
        return z;
    }
    double evidence(float[] window){return scoreFeatures(WristModel.features(window));}
    double scoreFeatures(float[] x){
        double[] ref=target;
        if(ref==null)return -1;
        double[] delta=fromFeatures(x);
        for(int i=0;i<112;i++)delta[i]=Math.abs(delta[i]-ref[i]);
        return probability(delta);
    }
    Contrast(InputStream input)throws IOException{
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(input))){
            if(in.readInt()!=0x5a574332)throw new IOException("contrast");
            for(int i=0;i<112;i++)mean[i]=in.readDouble();
            for(int i=0;i<112;i++)scale[i]=in.readDouble();
            intercept=in.readDouble();
            for(int i=0;i<112;i++)weights[i]=in.readDouble();
            if(in.readInt()!=64)throw new IOException("size");
            trees=new Tree[64];
            for(int i=0;i<trees.length;i++)trees[i]=new Tree(in);
            if(in.read()!=-1)throw new IOException("trailing bytes");
        }
    }
    double probability(double[] delta){
        double score=intercept,sum=0;
        for(int i=0;i<112;i++)score+=weights[i]*delta[i];
        for(Tree tree:trees)sum+=tree.probability(delta);
        return .5*(1/(1+Math.exp(-score))+sum/trees.length);
    }
}
