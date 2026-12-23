package cn.microsense.lab;

import java.io.*;

/** Fixed topology for the included synthetic checkpoint. Input is row-major [150,6]. */
final class HabitNet {
    static final int T = 150, C = 24;
    final float[] mean, std;
    final Layer[] conv = new Layer[9], heads = new Layer[4];

    private static float[] read(DataInputStream in, int n) throws IOException {
        float[] a = new float[n];
        for (int i=0; i<n; i++) a[i]=in.readFloat();
        return a;
    }

    private static final class Layer {
        final float[] w,b;
        final int channels;
        Layer(DataInputStream in,int inputs,int outputs,int kernel) throws IOException {
            channels = inputs;
            w = read(in,inputs*outputs*kernel);
            b = read(in,outputs);
        }
        float[] apply(float[] x, int dilation, boolean activate) {
            int times = dilation == 0 ? 1 : T;
            int k = dilation == 0 ? 1 : 5;
            float[] y = new float[times*b.length];
            for (int t=0;t<times;t++) {
                for (int o=0;o<b.length;o++) {
                    float s=b[o];
                    for (int j=0;j<k;j++) {
                        int time=t-(k-1-j)*dilation;
                        if (time < 0) continue;
                        int ix=time*channels, iw=o*channels*k+j;
                        for (int c=0;c<channels;c++) s+=x[ix+c]*w[iw+c*k];
                    }
                    y[t*b.length+o]=activate ? silu(s) : s;
                }
            }
            return y;
        }
    }

    HabitNet(InputStream input) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(input))) {
            if (in.readInt()!=0x4d534831) throw new IOException("model format");
            mean=read(in,6); std=read(in,6);
            for (int i=0;i<9;i++) conv[i]=new Layer(in,i==0?6:C,C,5);
            heads[0]=new Layer(in,48,24,1);
            heads[1]=new Layer(in,24,6,1);
            heads[2]=new Layer(in,48,16,1);
            heads[3]=new Layer(in,16,2,1);
            if (in.read()!=-1) throw new IOException("unexpected model size");
        }
    }

    static float silu(float x) { return (float)(x/(1+Math.exp(-x))); }

    float[] predict(float[] window) {
        if (window.length!=T*6) throw new IllegalArgumentException("150 x 6 required");
        float[] x=new float[window.length];
        for (int i=0;i<x.length;i++) {
            if (!Float.isFinite(window[i])) throw new IllegalArgumentException("nonfinite");
            x[i]=(window[i]-mean[i%6])/std[i%6];
        }
        x=conv[0].apply(x,1,true);
        for (int i=0;i<4;i++) {
            float[] y=conv[2*i+1].apply(x,1<<i,true);
            y=conv[2*i+2].apply(y,1<<i,true);
            for (int j=0;j<x.length;j++) x[j]=silu(x[j]+y[j]);
        }
        float[] pool=new float[2*C];
        for (int c=0;c<C;c++) {
            float max=x[c], sum=0;
            for (int t=0;t<T;t++) {
                sum+=x[t*C+c];
                max=Math.max(max,x[t*C+c]);
            }
            pool[c]=sum/T; pool[C+c]=max;
        }
        float[] output=new float[8];
        for (int k=0;k<4;k+=2) {
            float[] scores=heads[k+1].apply(heads[k].apply(pool,0,true),0,false);
            float max=scores[0];
            for (float v:scores) max=Math.max(v,max);
            double sum=0;
            for (float v:scores) sum+=Math.exp(v-max);
            for (int i=0;i<scores.length;i++)
                output[(k==0?0:6)+i]=(float)(Math.exp(scores[i]-max)/sum);
        }
        return output;
    }
}
